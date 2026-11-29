package com.atoncode.app.core.agent

import com.atoncode.app.core.ai.AiProviderAdapter
import com.atoncode.app.core.ai.ApiKeySelectionManager
import com.atoncode.app.core.ai.ChatCompletionRequest
import com.atoncode.app.core.ai.ChatContextBuilder
import com.atoncode.app.core.ai.ChatImageAttachment
import com.atoncode.app.core.ai.ChatImageAttachmentHelper
import com.atoncode.app.core.ai.ChatStreamEvent
import com.atoncode.app.core.ai.ProviderChatMessage
import com.atoncode.app.core.ai.ProviderError
import com.atoncode.app.core.ai.ProviderErrorType
import com.atoncode.app.core.ai.ProviderToolCall
import com.atoncode.app.core.ai.TokenUsage
import com.atoncode.app.core.database.AgentTaskEntity
import com.atoncode.app.core.database.AgentTaskStatus
import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.core.database.MessageEntity
import com.atoncode.app.core.database.MessageStatus
import com.atoncode.app.core.database.ProviderConnectionEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.domain.model.AgentMode
import com.atoncode.app.domain.model.ApiProtocol
import com.atoncode.app.domain.model.ConnectionStatus
import com.atoncode.app.domain.model.ContextStrategy
import com.atoncode.app.domain.model.PermissionDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.round

/**
 * Autonomous multi-step AI agent loop controller.
 * Connects real provider adapters (streaming + native tool calls or structured-output fallback)
 * to [AgentToolExecutor] inside a bounded, cancellable, duplicate-guarded execution loop.
 */
class AgentLoopController(
    private val store: AgentStore,
    private val toolRegistry: AgentToolRegistry,
    private val toolExecutor: AgentToolExecutor,
    private val secretRetriever: (String) -> String,
    private val adapterProvider: (ProviderEntity) -> AiProviderAdapter?,
    private val keySelectionManager: ApiKeySelectionManager = ApiKeySelectionManager()
) {

    suspend fun runTask(
        context: AgentExecutionContext,
        userPrompt: String,
        attachments: List<ChatImageAttachment> = emptyList(),
        contextStrategy: ContextStrategy = ContextStrategy.SLIDING_WINDOW,
        onEvent: suspend (AgentEvent) -> Unit,
        approvalRequester: suspend (PendingApprovalRequest) -> PermissionDecision
    ): AgentTaskEntity {
        val session = store.getSession(context.sessionId)
            ?: return failEarlyTask(context, userPrompt, "Session not found.", ProviderErrorType.BAD_REQUEST.name, onEvent)

        val task = AgentTaskEntity(
            id = context.taskId,
            sessionId = context.sessionId,
            projectId = context.projectId,
            taskDescription = userPrompt.take(500),
            mode = context.agentMode.name,
            status = AgentTaskStatus.RUNNING,
            startedAt = System.currentTimeMillis()
        )
        store.upsertAgentTask(task)
        onEvent(AgentEvent.TaskStarted(task))

        val provider = store.getProvider(session.providerId)
        if (provider == null || !provider.isEnabled) {
            val err = if (provider == null) {
                "Provider '${session.providerId}' is not configured. Select an active provider in Settings → AI Providers."
            } else {
                "Provider '${provider.name}' is disabled. Enable it in Settings → AI Providers."
            }
            return failWithMessage(task, context, null, null, err, ProviderErrorType.ENDPOINT_ERROR.name, onEvent)
        }

        val resolvedModel = session.modelId.ifBlank { provider.customModelId.ifBlank { provider.defaultModelId } }
        if (resolvedModel.isBlank()) {
            return failWithMessage(
                task, context, provider.id, null,
                "No model selected for ${provider.name}. Choose a model before running agent tasks.",
                ProviderErrorType.MODEL_UNAVAILABLE.name, onEvent
            )
        }

        val adapter = adapterProvider(provider)
            ?: return failWithMessage(
                task, context, provider.id, resolvedModel,
                "Protocol '${provider.protocol}' is unsupported.",
                ProviderErrorType.UNSUPPORTED_PROTOCOL.name, onEvent
            )

        val models = store.getModelsForProvider(provider.id)
        val modelEntity = models.firstOrNull { it.modelId == resolvedModel }
        val adapterCaps = adapter.capabilities(provider)

        if (attachments.isNotEmpty()) {
            val imgSupport = ChatImageAttachmentHelper.assessImageSupport(provider, modelEntity, resolvedModel, adapterCaps)
            if (!imgSupport.isSupported) {
                return failWithMessage(
                    task, context, provider.id, resolvedModel,
                    imgSupport.reason, ProviderErrorType.BAD_REQUEST.name, onEvent
                )
            }
        }

        val keys = store.getEnabledKeysForProvider(provider.id)
        val requiresKey = !provider.isLocal && !provider.isCustom
        if (requiresKey && keys.isEmpty()) {
            return failWithMessage(
                task, context, provider.id, resolvedModel,
                "No enabled API key configured for ${provider.name}. Add an API key in Settings → Providers.",
                ProviderErrorType.INVALID_API_KEY.name, onEvent
            )
        }

        val nativeToolSupport = provider.supportsToolCalling &&
            adapterCaps.supportsToolCalling &&
            (modelEntity?.supportsToolCalling != false)
        val structuredFallbackAllowed = !nativeToolSupport &&
            (modelEntity?.supportsStructuredOutput == true || adapterCaps.supportsStructuredOutput == true)
        val useStructuredFallback = !nativeToolSupport && structuredFallbackAllowed
        val toolsEnabled = nativeToolSupport || useStructuredFallback

        val effectiveRegistry = toolRegistry.withDynamicTools(context.dynamicTools)
        val activeTools = if (toolsEnabled) effectiveRegistry.toolsForMode(context.agentMode) else emptyList()
        val providerToolDefs = if (nativeToolSupport) activeTools.map { it.toProviderDefinition() } else emptyList()
        val systemPrompt = AgentPromptBuilder.buildSystemPrompt(
            context = context,
            tools = activeTools,
            useStructuredToolFallback = useStructuredFallback
        )

        val persistedMessages = store.getMessagesForSession(context.sessionId)
        val contextBuild = ChatContextBuilder.buildContext(
            allMessages = persistedMessages,
            systemPrompt = systemPrompt,
            model = modelEntity,
            maxHistoryMessages = context.maxHistoryMessages,
            strategy = contextStrategy,
            latestAttachments = attachments
        )
        if (contextBuild.exceedsKnownLimit) {
            return failWithMessage(
                task, context, provider.id, resolvedModel,
                contextBuild.errorMessage ?: "Prompt exceeds model context window.",
                ProviderErrorType.PAYLOAD_TOO_LARGE.name, onEvent
            )
        }

        val workingMessages = contextBuild.messages.toMutableList()
        val sessionState = ToolExecutionSessionState()
        val recentCallSignatures = ArrayDeque<String>()
        var consecutiveDuplicates = 0
        var totalToolCalls = 0
        var iterations = 0
        var totalUsage = TokenUsage(0, 0, 0, resolvedModel, provider.id)
        var currentTask = task
        val assistantMsgId = UUID.randomUUID().toString()
        val assistantCreatedAt = System.currentTimeMillis()
        var assistantPersisted = false

        val attemptedKeyIds = mutableSetOf<String>()
        var currentKey: ApiKeyMetadataEntity? = if (keys.isEmpty()) null else {
            val initSel = keySelectionManager.selectInitialKey(keys, session.preferredApiKeyId, attemptedKeyIds)
            initSel.selectedKey ?: return failWithMessage(
                task, context, provider.id, resolvedModel,
                initSel.blockedReason ?: "No usable API keys available.",
                ProviderErrorType.RATE_LIMITED.name, onEvent
            )
        }

        try {
            while (iterations < context.maxIterations) {
                currentCoroutineContext().ensureActive()
                iterations++
                currentTask = currentTask.copy(iterationsUsed = iterations, toolCallsCount = totalToolCalls)
                store.upsertAgentTask(currentTask)
                onEvent(
                    AgentEvent.StatusUpdated(
                        phase = AgentPhase.THINKING,
                        statusText = if (iterations == 1) "Analyzing request…" else "Thinking (step $iterations/${context.maxIterations})…",
                        iteration = iterations
                    )
                )

                // Execute single model step (with pre-output API key fallback on rate-limit/quota)
                var turnResult: SingleTurnOutcome? = null
                while (turnResult == null) {
                    currentCoroutineContext().ensureActive()
                    val rawKey = currentKey?.let { secretRetriever(it.id) }
                    if (currentKey != null && rawKey.isNullOrBlank() && requiresKey) {
                        return failWithMessage(
                            currentTask, context, provider.id, resolvedModel,
                            "Encrypted secret for key '${currentKey.label}' is unavailable.",
                            ProviderErrorType.INVALID_API_KEY.name, onEvent
                        )
                    }

                    val protocol = runCatching { ApiProtocol.valueOf(provider.protocol) }.getOrNull()
                    val isOpenAiCompatible = protocol == ApiProtocol.OPENAI_CHAT_COMPLETIONS || protocol == ApiProtocol.OPENAI_RESPONSES
                    val effectiveMaxTokens = if (isOpenAiCompatible) context.maxOutputTokens.takeIf { it > 0 } else null
                    val effectiveTemperature = if (isOpenAiCompatible) {
                        context.temperature?.let { round(it * 100.0) / 100.0 }
                    } else null
                    val request = ChatCompletionRequest(
                        modelId = resolvedModel,
                        messages = workingMessages.toList(),
                        systemPrompt = systemPrompt,
                        stream = provider.supportsStreaming,
                        tools = providerToolDefs,
                        temperature = effectiveTemperature,
                        maxTokens = effectiveMaxTokens
                    )

                    val accumText = StringBuilder()
                    var completedText = ""
                    var turnToolCalls: List<ProviderToolCall> = emptyList()
                    var turnUsage: TokenUsage? = null
                    var turnError: ProviderError? = null
                    var streamCompleted = false

                    adapter.streamChat(provider, rawKey, request).collect { ev ->
                        when (ev) {
                            is ChatStreamEvent.TextDelta -> {
                                accumText.append(ev.text)
                                if (!useStructuredFallback) {
                                    onEvent(AgentEvent.TextStreaming(accumText.toString(), assistantMsgId))
                                }
                            }
                            is ChatStreamEvent.ReasoningDelta -> Unit
                            is ChatStreamEvent.ToolCallDelta -> Unit
                            is ChatStreamEvent.Usage -> {
                                turnUsage = ev.usage
                                onEvent(AgentEvent.UsageReported(ev.usage))
                            }
                            is ChatStreamEvent.Completed -> {
                                streamCompleted = true
                                completedText = ev.fullText.ifBlank { accumText.toString() }
                                turnToolCalls = ev.toolCalls
                                turnUsage = ev.usage ?: turnUsage
                            }
                            is ChatStreamEvent.Error -> {
                                turnError = ev.error
                            }
                        }
                    }

                    if (streamCompleted) {
                        currentKey?.let { k -> store.upsertApiKeyMetadata(keySelectionManager.applySuccessMetadata(k)) }
                        store.upsertProvider(provider.copy(connectionStatus = ConnectionStatus.CONNECTED.name, lastTestedAt = System.currentTimeMillis()))
                        turnUsage?.let { u ->
                            totalUsage = TokenUsage(
                                inputTokens = totalUsage.inputTokens + u.inputTokens,
                                outputTokens = totalUsage.outputTokens + u.outputTokens,
                                totalTokens = totalUsage.totalTokens + u.totalTokens,
                                modelId = u.modelId,
                                providerId = u.providerId
                            )
                            store.recordSessionTokenUsage(context.sessionId, u.inputTokens, u.outputTokens, u.totalTokens)
                        }
                        turnResult = SingleTurnOutcome(completedText, turnToolCalls, turnUsage)
                    } else {
                        val err = turnError ?: ProviderError(ProviderErrorType.NETWORK_ERROR, "Connection closed unexpectedly. The stream ended before the model finished (network/VPN drop, proxy limit or server restart). Text received so far was kept.")
                        val failedKey = currentKey
                        if (failedKey != null) {
                            attemptedKeyIds.add(failedKey.id)
                            store.upsertApiKeyMetadata(keySelectionManager.applyFailureMetadata(failedKey, err))
                        }
                        if (accumText.isEmpty() && failedKey != null && err.isEligibleForKeyFallback) {
                            val next = keySelectionManager.selectNextFallbackKey(keys, failedKey, err, context.autoFallbackEnabled, attemptedKeyIds)
                            if (next.selectedKey != null) {
                                next.fallbackNotice?.let { notice ->
                                    store.upsertProviderConnection(
                                        ProviderConnectionEntity(
                                            providerId = provider.id,
                                            status = ConnectionStatus.RATE_LIMITED.name,
                                            diagnosticMessage = notice,
                                            errorType = err.type.name,
                                            lastFallbackNotice = notice,
                                            lastTestedAt = System.currentTimeMillis()
                                        )
                                    )
                                    onEvent(AgentEvent.FallbackNotice(notice))
                                }
                                currentKey = next.selectedKey
                                continue
                            }
                        }
                        return failWithMessage(
                            currentTask, context, provider.id, resolvedModel,
                            err.message, err.type.name, onEvent
                        )
                    }
                }

                // Decide whether model invoked tools natively or via structured fallback
                var requestedCalls = turnResult.toolCalls
                var assistantTextForHistory = turnResult.text
                var finalResponseText = turnResult.text

                if (requestedCalls.isEmpty() && useStructuredFallback) {
                    when (val parsed = StructuredToolCallParser.parse(turnResult.text)) {
                        is StructuredToolParseResult.ToolCalls -> {
                            requestedCalls = parsed.calls
                            assistantTextForHistory = parsed.preambleText
                            finalResponseText = parsed.preambleText
                        }
                        is StructuredToolParseResult.MalformedToolEnvelope -> {
                            if (iterations < context.maxIterations) {
                                workingMessages.add(ProviderChatMessage(role = "assistant", content = turnResult.text))
                                workingMessages.add(
                                    ProviderChatMessage(
                                        role = "user",
                                        content = "Your tool JSON envelope was invalid (${parsed.reason}). Retry with valid JSON matching {\"aton_tool_calls\":[{\"name\":\"...\",\"arguments\":{...}}]} or reply directly to the user."
                                    )
                                )
                                continue
                            }
                        }
                        StructuredToolParseResult.NotAToolCall -> Unit
                    }
                }

                // No tool calls -> final answer reached!
                if (requestedCalls.isEmpty()) {
                    val trimmed = finalResponseText.trim()
                    if (trimmed.isEmpty()) {
                        return failWithMessage(
                            currentTask, context, provider.id, resolvedModel,
                            "${provider.name} returned an empty response.",
                            ProviderErrorType.ENDPOINT_ERROR.name, onEvent
                        )
                    }
                    val finalMsg = MessageEntity(
                        id = assistantMsgId,
                        sessionId = context.sessionId,
                        role = "assistant",
                        content = trimmed,
                        isError = false,
                        status = MessageStatus.COMPLETED,
                        providerId = provider.id,
                        modelId = resolvedModel,
                        inputTokens = totalUsage.inputTokens.takeIf { it > 0 },
                        outputTokens = totalUsage.outputTokens.takeIf { it > 0 },
                        totalTokens = totalUsage.totalTokens.takeIf { it > 0 },
                        createdAt = assistantCreatedAt
                    )
                    store.upsertMessage(finalMsg)
                    assistantPersisted = true
                    refreshSessionSummary(context.sessionId, trimmed)

                    val finalStatus = when {
                        context.agentMode == AgentMode.PLAN -> AgentTaskStatus.PLAN_READY
                        sessionState.failedOperations > 0 && sessionState.completedOperations > 0 -> AgentTaskStatus.PARTIAL
                        sessionState.failedOperations > 0 && sessionState.completedOperations == 0 -> AgentTaskStatus.FAILED
                        else -> AgentTaskStatus.COMPLETED
                    }

                    val completedTask = currentTask.copy(
                        status = finalStatus,
                        planText = if (context.agentMode == AgentMode.PLAN) trimmed else null,
                        iterationsUsed = iterations,
                        toolCallsCount = totalToolCalls,
                        completedAt = System.currentTimeMillis()
                    )
                    store.upsertAgentTask(completedTask)
                    onEvent(
                        AgentEvent.StatusUpdated(
                            phase = AgentPhase.COMPLETED,
                            statusText = if (context.agentMode == AgentMode.PLAN) "Plan ready for review" else "Completed",
                            iteration = iterations
                        )
                    )
                    onEvent(AgentEvent.TaskFinished(completedTask, assistantMsgId))
                    return completedTask
                }

                // Execute requested tool calls sequentially
                if (totalToolCalls + requestedCalls.size > context.maxToolCalls) {
                    return finishWithLimitMessage(
                        task = currentTask,
                        context = context,
                        providerId = provider.id,
                        modelId = resolvedModel,
                        assistantMsgId = assistantMsgId,
                        createdAt = assistantCreatedAt,
                        sessionState = sessionState,
                        iterations = iterations,
                        totalToolCalls = totalToolCalls,
                        limitReason = "Reached maximum tool call budget (${context.maxToolCalls}).",
                        onEvent = onEvent
                    )
                }

                // Append assistant message with tool_calls for native providers
                if (!useStructuredFallback) {
                    workingMessages.add(
                        ProviderChatMessage(
                            role = "assistant",
                            content = assistantTextForHistory,
                            toolCalls = requestedCalls
                        )
                    )
                } else {
                    workingMessages.add(
                        ProviderChatMessage(
                            role = "assistant",
                            content = turnResult.text
                        )
                    )
                }

                // Reset transient streaming text before executing tools
                onEvent(AgentEvent.TextStreaming("", assistantMsgId))

                val structuredObservations = mutableListOf<String>()
                for (call in requestedCalls) {
                    currentCoroutineContext().ensureActive()
                    totalToolCalls++
                    val signature = "${call.name}:${call.argumentsJson.trim()}"
                    val isRepeatedConsecutively = recentCallSignatures.lastOrNull() == signature
                    recentCallSignatures.addLast(signature)
                    if (recentCallSignatures.size > 8) recentCallSignatures.removeFirst()

                    if (isRepeatedConsecutively) {
                        consecutiveDuplicates++
                        if (consecutiveDuplicates >= 2) {
                            return finishWithLimitMessage(
                                task = currentTask,
                                context = context,
                                providerId = provider.id,
                                modelId = resolvedModel,
                                assistantMsgId = assistantMsgId,
                                createdAt = assistantCreatedAt,
                                sessionState = sessionState,
                                iterations = iterations,
                                totalToolCalls = totalToolCalls,
                                limitReason = "Stopped repeated identical tool call loop (${call.name}).",
                                onEvent = onEvent
                            )
                        }
                        val dupWarning = "Duplicate tool call '${call.name}' with identical arguments was blocked to avoid an infinite loop. Choose a different step or summarize your findings."
                        if (!useStructuredFallback) {
                            workingMessages.add(
                                ProviderChatMessage(
                                    role = "tool",
                                    content = dupWarning,
                                    toolCallId = call.id,
                                    toolName = call.name
                                )
                            )
                        } else {
                            structuredObservations.add("Tool ${call.name} SKIPPED: $dupWarning")
                        }
                        continue
                    } else {
                        consecutiveDuplicates = 0
                    }

                    val toolMeta = effectiveRegistry.getTool(call.name)
                    val phase = when (toolMeta?.operationKind) {
                        ToolOperationKind.CREATE, ToolOperationKind.EDIT, ToolOperationKind.RENAME, ToolOperationKind.DELETE,
                        ToolOperationKind.GITHUB_WRITE, ToolOperationKind.GITHUB_ADMIN -> AgentPhase.APPLYING_CHANGES
                        else -> AgentPhase.INSPECTING
                    }
                    onEvent(
                        AgentEvent.StatusUpdated(
                            phase = phase,
                            statusText = toolMeta?.summarizeCall(
                                runCatching { kotlinx.serialization.json.Json.parseToJsonElement(call.argumentsJson) as? kotlinx.serialization.json.JsonObject }.getOrNull()
                                    ?: kotlinx.serialization.json.JsonObject(emptyMap())
                            ) ?: "Running ${call.name}…",
                            iteration = iterations,
                            activeToolName = call.name
                        )
                    )

                    val result = toolExecutor.execute(
                        call = call,
                        messageId = assistantMsgId,
                        context = context,
                        sessionState = sessionState,
                        onEvent = onEvent,
                        approvalRequester = approvalRequester
                    )

                    val toolContentForLlm = if (result.isSuccess) {
                        "[TOOL RESULT ${result.toolName} OK]\n${result.outputText}"
                    } else {
                        "[TOOL RESULT ${result.toolName} ERROR]\n${result.errorMessage ?: "Unknown tool error."}"
                    }

                    if (!useStructuredFallback) {
                        workingMessages.add(
                            ProviderChatMessage(
                                role = "tool",
                                content = toolContentForLlm,
                                toolCallId = call.id,
                                toolName = result.toolName
                            )
                        )
                    } else {
                        structuredObservations.add(toolContentForLlm)
                    }
                }

                if (useStructuredFallback && structuredObservations.isNotEmpty()) {
                    workingMessages.add(
                        ProviderChatMessage(
                            role = "user",
                            content = "Observed tool results:\n\n${structuredObservations.joinToString("\n\n")}\n\nContinue with the next tool call JSON or provide your final user response."
                        )
                    )
                }

                currentTask = currentTask.copy(iterationsUsed = iterations, toolCallsCount = totalToolCalls)
                store.upsertAgentTask(currentTask)
            }

            // Reached maxIterations without natural final response
            return finishWithLimitMessage(
                task = currentTask,
                context = context,
                providerId = provider.id,
                modelId = resolvedModel,
                assistantMsgId = assistantMsgId,
                createdAt = assistantCreatedAt,
                sessionState = sessionState,
                iterations = iterations,
                totalToolCalls = totalToolCalls,
                limitReason = "Reached maximum reasoning iterations (${context.maxIterations}).",
                onEvent = onEvent
            )
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                val cancelledTask = currentTask.copy(
                    status = AgentTaskStatus.CANCELLED,
                    errorSummary = "Stopped by user.",
                    iterationsUsed = iterations,
                    toolCallsCount = totalToolCalls,
                    completedAt = System.currentTimeMillis()
                )
                store.upsertAgentTask(cancelledTask)
                if (!assistantPersisted) {
                    store.upsertMessage(
                        MessageEntity(
                            id = assistantMsgId,
                            sessionId = context.sessionId,
                            role = "assistant",
                            content = buildStopSummary(sessionState),
                            isError = false,
                            status = MessageStatus.STOPPED,
                            providerId = provider.id,
                            modelId = resolvedModel,
                            createdAt = assistantCreatedAt
                        )
                    )
                }
                onEvent(AgentEvent.StatusUpdated(AgentPhase.CANCELLED, "Agent stopped", iterations))
                onEvent(AgentEvent.TaskFinished(cancelledTask, assistantMsgId))
            }
            throw ce
        }
    }

    private suspend fun finishWithLimitMessage(
        task: AgentTaskEntity,
        context: AgentExecutionContext,
        providerId: String,
        modelId: String,
        assistantMsgId: String,
        createdAt: Long,
        sessionState: ToolExecutionSessionState,
        iterations: Int,
        totalToolCalls: Int,
        limitReason: String,
        onEvent: suspend (AgentEvent) -> Unit
    ): AgentTaskEntity {
        val status = if (sessionState.completedOperations > 0) AgentTaskStatus.PARTIAL else AgentTaskStatus.FAILED
        val summaryBody = buildString {
            appendLine(limitReason)
            if (sessionState.inspectedFiles.isNotEmpty()) {
                appendLine("Inspected files (${sessionState.inspectedFiles.size}): ${sessionState.inspectedFiles.joinToString(", ")}")
            }
            if (sessionState.modifiedFiles.isNotEmpty()) {
                appendLine("Modified files (${sessionState.modifiedFiles.size}): ${sessionState.modifiedFiles.joinToString(", ")}")
            }
            append("Completed tool steps: ${sessionState.completedOperations}, Failed/denied: ${sessionState.failedOperations}.")
        }

        store.upsertMessage(
            MessageEntity(
                id = assistantMsgId,
                sessionId = context.sessionId,
                role = "assistant",
                content = summaryBody,
                isError = status == AgentTaskStatus.FAILED,
                status = if (status == AgentTaskStatus.FAILED) MessageStatus.ERROR else MessageStatus.COMPLETED,
                providerId = providerId,
                modelId = modelId,
                errorMessage = if (status == AgentTaskStatus.FAILED) limitReason else null,
                createdAt = createdAt
            )
        )
        refreshSessionSummary(context.sessionId, summaryBody)

        val updated = task.copy(
            status = status,
            errorSummary = limitReason,
            iterationsUsed = iterations,
            toolCallsCount = totalToolCalls,
            completedAt = System.currentTimeMillis()
        )
        store.upsertAgentTask(updated)
        onEvent(AgentEvent.StatusUpdated(if (status == AgentTaskStatus.FAILED) AgentPhase.FAILED else AgentPhase.COMPLETED, limitReason, iterations))
        onEvent(AgentEvent.TaskFinished(updated, assistantMsgId))
        return updated
    }

    private fun buildStopSummary(state: ToolExecutionSessionState): String = buildString {
        append("Agent stopped by user.")
        if (state.inspectedFiles.isNotEmpty() || state.modifiedFiles.isNotEmpty()) {
            append("\n")
            if (state.inspectedFiles.isNotEmpty()) append("Inspected: ${state.inspectedFiles.joinToString(", ")}. ")
            if (state.modifiedFiles.isNotEmpty()) append("Modified: ${state.modifiedFiles.joinToString(", ")}.")
        }
    }

    private suspend fun failEarlyTask(
        context: AgentExecutionContext,
        prompt: String,
        errorMessage: String,
        errorType: String,
        onEvent: suspend (AgentEvent) -> Unit
    ): AgentTaskEntity {
        val task = AgentTaskEntity(
            id = context.taskId,
            sessionId = context.sessionId,
            projectId = context.projectId,
            taskDescription = prompt.take(500),
            mode = context.agentMode.name,
            status = AgentTaskStatus.FAILED,
            errorSummary = errorMessage,
            completedAt = System.currentTimeMillis()
        )
        store.upsertAgentTask(task)
        onEvent(AgentEvent.TaskStarted(task))
        return failWithMessage(task, context, null, null, errorMessage, errorType, onEvent)
    }

    private suspend fun failWithMessage(
        task: AgentTaskEntity,
        context: AgentExecutionContext,
        providerId: String?,
        modelId: String?,
        errorMessage: String,
        errorType: String,
        onEvent: suspend (AgentEvent) -> Unit
    ): AgentTaskEntity {
        val msgId = UUID.randomUUID().toString()
        store.upsertMessage(
            MessageEntity(
                id = msgId,
                sessionId = context.sessionId,
                role = "assistant",
                content = errorMessage,
                isError = true,
                status = MessageStatus.ERROR,
                providerId = providerId,
                modelId = modelId,
                errorMessage = errorMessage,
                errorType = errorType
            )
        )
        val failed = task.copy(
            status = AgentTaskStatus.FAILED,
            errorSummary = errorMessage,
            completedAt = System.currentTimeMillis()
        )
        store.upsertAgentTask(failed)
        onEvent(AgentEvent.StatusUpdated(AgentPhase.FAILED, errorMessage, failed.iterationsUsed))
        onEvent(AgentEvent.TaskFinished(failed, msgId))
        return failed
    }

    private suspend fun refreshSessionSummary(sessionId: String, summarySeed: String) {
        val latest = store.getSession(sessionId) ?: return
        val count = store.getMessagesForSession(sessionId).size
        store.upsertSession(
            latest.copy(
                messageCount = count,
                lastActivitySummary = summarySeed.take(80).ifBlank { latest.lastActivitySummary },
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private data class SingleTurnOutcome(
        val text: String,
        val toolCalls: List<ProviderToolCall>,
        val usage: TokenUsage?
    )
}

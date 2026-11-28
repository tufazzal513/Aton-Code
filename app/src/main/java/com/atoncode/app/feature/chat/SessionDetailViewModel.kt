package com.atoncode.app.feature.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atoncode.app.core.agent.AgentState
import com.atoncode.app.core.agent.UndoResult
import com.atoncode.app.core.ai.ChatImageAttachment
import com.atoncode.app.core.ai.ChatImageAttachmentHelper
import com.atoncode.app.core.ai.ImageSupportAssessment
import com.atoncode.app.core.ai.ProviderAdapterRegistry
import com.atoncode.app.core.ai.TokenUsage
import com.atoncode.app.core.commands.CustomCommandDispatch
import com.atoncode.app.core.database.AgentTaskEntity
import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.core.database.CustomCommandEntity
import com.atoncode.app.core.database.FileChangeEntity
import com.atoncode.app.core.database.MessageEntity
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.database.SessionEntity
import com.atoncode.app.core.database.ToolExecutionEntity
import com.atoncode.app.data.preferences.UserPreferencesRepository
import com.atoncode.app.data.repository.AtonRepository
import com.atoncode.app.data.repository.SessionStreamUpdate
import com.atoncode.app.domain.model.AgentMode
import com.atoncode.app.domain.model.ContextStrategy
import com.atoncode.app.domain.model.PermissionDecision
import com.atoncode.app.domain.model.PermissionMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SessionDetailUiState(
    val session: SessionEntity? = null,
    val messages: List<MessageEntity> = emptyList(),
    val toolExecutions: List<ToolExecutionEntity> = emptyList(),
    val agentTasks: List<AgentTaskEntity> = emptyList(),
    val fileChanges: List<FileChangeEntity> = emptyList(),
    val agentState: AgentState = AgentState(),
    val permissionMode: PermissionMode = PermissionMode.ASK_EVERY_TIME,
    val providers: List<ProviderEntity> = emptyList(),
    val apiKeys: List<ApiKeyMetadataEntity> = emptyList(),
    val models: List<ModelEntity> = emptyList(),
    val commands: List<CustomCommandEntity> = emptyList(),
    val isStreaming: Boolean = false,
    val streamingMessageId: String? = null,
    val streamingText: String = "",
    val streamingReasoning: String = "",
    val fallbackNotice: String? = null,
    val liveUsage: TokenUsage? = null,
    val pendingAttachments: List<ChatImageAttachment> = emptyList(),
    val attachmentWarning: String? = null,
    val imageSupport: ImageSupportAssessment = ImageSupportAssessment(false, "Checking model capabilities…"),
    val contextStrategy: ContextStrategy = ContextStrategy.SLIDING_WINDOW,
    val contextLimit: Int = 24,
    val knownContextWindow: Int? = null,
    val activeContextNotice: String? = null,
    val isSummarizing: Boolean = false,
    val snackbarEvent: String? = null,
    val backgroundNotificationsEnabled: Boolean = true,
    val backgroundWorkEnabled: Boolean = true
)

private data class StreamingRuntimeState(
    val isStreaming: Boolean = false,
    val streamingMessageId: String? = null,
    val streamingText: String = "",
    val streamingReasoning: String = "",
    val fallbackNotice: String? = null,
    val liveUsage: TokenUsage? = null,
    val pendingAttachments: List<ChatImageAttachment> = emptyList(),
    val attachmentWarning: String? = null,
    val activeContextNotice: String? = null,
    val isSummarizing: Boolean = false,
    val snackbarEvent: String? = null
)

class SessionDetailViewModel(
    private val sessionId: String,
    private val repository: AtonRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val adapterRegistry: ProviderAdapterRegistry = ProviderAdapterRegistry()
) : ViewModel() {

    private val runtimeState = MutableStateFlow(StreamingRuntimeState())
    private var activeStreamJob: Job? = null

    private val sessionBundle = combine(
        repository.observeSession(sessionId),
        repository.observeMessages(sessionId),
        repository.observeToolExecutions(sessionId),
        repository.observeAgentTasks(sessionId),
        repository.observeFileChanges(sessionId)
    ) { session, messages, tools, tasks, changes ->
        SessionBundle(session, messages, tools, tasks, changes)
    }

    private val configBundle = combine(
        repository.providers,
        repository.allApiKeys,
        repository.allModels,
        repository.customCommands,
        preferencesRepository.preferencesFlow
    ) { providers, keys, models, commands, prefs ->
        ConfigBundle(
            providers = providers,
            keys = keys,
            models = models,
            commands = commands.filter { it.isEnabled },
            contextStrategy = prefs.contextStrategy,
            contextLimit = prefs.contextCompactionLimit,
            permissionMode = prefs.permissionMode,
            backgroundWorkEnabled = prefs.backgroundWorkEnabled,
            backgroundNotificationsEnabled = prefs.backgroundNotificationsEnabled
        )
    }

    private val agentRuntimeBundle = combine(
        repository.agentRunManager.agentStates,
        repository.agentRunManager.streamingPreviewBySession
    ) { states, previews ->
        (states[sessionId] ?: AgentState()) to previews[sessionId]
    }

    val uiState: StateFlow<SessionDetailUiState> = combine(
        sessionBundle,
        configBundle,
        runtimeState,
        agentRuntimeBundle
    ) { sess, cfg, stream, agentPair ->
        val session = sess.session
        val agentState = agentPair.first
        val agentStreamPreview = agentPair.second

        val activeProvider = cfg.providers.firstOrNull { it.id == session?.providerId }
        val resolvedModelId = session?.modelId?.ifBlank {
            activeProvider?.customModelId?.ifBlank { activeProvider.defaultModelId }.orEmpty()
        }.orEmpty()
        val modelEntity = cfg.models.firstOrNull {
            it.providerId == activeProvider?.id && it.modelId == resolvedModelId
        }
        val adapterCaps = activeProvider?.let { adapterRegistry.adapterFor(it)?.capabilities(it) }
        val imageSupport = ChatImageAttachmentHelper.assessImageSupport(
            provider = activeProvider,
            model = modelEntity,
            modelId = resolvedModelId,
            adapterCapabilities = adapterCaps
        )

        val effectiveStreaming = stream.isStreaming || agentState.isRunning
        val effectiveStreamingMsgId = stream.streamingMessageId ?: agentStreamPreview?.first
        val effectiveStreamingText = if (stream.isStreaming) stream.streamingText else agentStreamPreview?.second.orEmpty()

        SessionDetailUiState(
            session = session,
            messages = sess.messages,
            toolExecutions = sess.toolExecutions,
            agentTasks = sess.agentTasks,
            fileChanges = sess.fileChanges,
            agentState = agentState,
            permissionMode = cfg.permissionMode,
            providers = cfg.providers,
            apiKeys = cfg.keys,
            models = cfg.models,
            commands = cfg.commands,
            isStreaming = effectiveStreaming,
            streamingMessageId = effectiveStreamingMsgId,
            streamingText = effectiveStreamingText,
            streamingReasoning = stream.streamingReasoning,
            fallbackNotice = stream.fallbackNotice,
            liveUsage = agentState.lastUsage ?: stream.liveUsage,
            pendingAttachments = stream.pendingAttachments,
            attachmentWarning = stream.attachmentWarning,
            imageSupport = imageSupport,
            contextStrategy = cfg.contextStrategy,
            contextLimit = cfg.contextLimit,
            knownContextWindow = modelEntity?.contextWindow,
            activeContextNotice = stream.activeContextNotice,
            isSummarizing = stream.isSummarizing,
            snackbarEvent = stream.snackbarEvent,
            backgroundNotificationsEnabled = cfg.backgroundNotificationsEnabled,
            backgroundWorkEnabled = cfg.backgroundWorkEnabled
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SessionDetailUiState()
    )

    private data class SessionBundle(
        val session: SessionEntity?,
        val messages: List<MessageEntity>,
        val toolExecutions: List<ToolExecutionEntity>,
        val agentTasks: List<AgentTaskEntity>,
        val fileChanges: List<FileChangeEntity>
    )

    private data class ConfigBundle(
        val providers: List<ProviderEntity>,
        val keys: List<ApiKeyMetadataEntity>,
        val models: List<ModelEntity>,
        val commands: List<CustomCommandEntity>,
        val contextStrategy: ContextStrategy,
        val contextLimit: Int,
        val permissionMode: PermissionMode,
        val backgroundWorkEnabled: Boolean,
        val backgroundNotificationsEnabled: Boolean
    )

    fun sendPrompt(promptText: String) {
        val trimmed = promptText.trim()
        val attachments = runtimeState.value.pendingAttachments
        val currentlyBusy = runtimeState.value.isStreaming || repository.agentRunManager.stateForSession(sessionId).isRunning
        if ((trimmed.isEmpty() && attachments.isEmpty()) || currentlyBusy) return

        val currentImageSupport = uiState.value.imageSupport
        if (attachments.isNotEmpty() && !currentImageSupport.isSupported) {
            runtimeState.value = runtimeState.value.copy(attachmentWarning = currentImageSupport.reason)
            return
        }

        val effectiveRawPrompt = trimmed.ifBlank { "Analyze the attached image." }
        val activeSession = uiState.value.session
        val modeLabel = runCatching {
            AgentMode.valueOf(activeSession?.agentMode ?: AgentMode.BUILD.name).label
        }.getOrDefault("Build")

        viewModelScope.launch {
            when (
                val dispatch = repository.customCommandExecutor.prepareDispatch(
                    rawInput = effectiveRawPrompt,
                    projectName = activeSession?.projectName,
                    agentModeLabel = modeLabel
                )
            ) {
                is CustomCommandDispatch.RejectedDisabled -> {
                    runtimeState.value = runtimeState.value.copy(snackbarEvent = dispatch.message)
                    return@launch
                }
                is CustomCommandDispatch.ExecuteCommand -> {
                    runtimeState.value = runtimeState.value.copy(
                        pendingAttachments = emptyList(),
                        attachmentWarning = null
                    )
                    val prefs = preferencesRepository.preferencesFlow.first()
                    repository.agentRunManager.startAgentPrompt(
                        sessionId = sessionId,
                        prompt = dispatch.context.expandedPrompt,
                        attachments = attachments,
                        permissionMode = prefs.permissionMode,
                        maxIterations = prefs.maxAgentIterations,
                        autoFallbackEnabled = prefs.autoKeyFallback,
                        maxHistoryMessages = prefs.contextCompactionLimit,
                        contextStrategy = prefs.contextStrategy,
                        visibleUserMessage = dispatch.context.rawUserMessage,
                        resolvedCommand = dispatch.context
                    )
                }
                is CustomCommandDispatch.ExecutePlainPrompt -> {
                    runtimeState.value = runtimeState.value.copy(
                        pendingAttachments = emptyList(),
                        attachmentWarning = null,
                        snackbarEvent = dispatch.infoNotice
                    )
                    val prefs = preferencesRepository.preferencesFlow.first()
                    repository.agentRunManager.startAgentPrompt(
                        sessionId = sessionId,
                        prompt = dispatch.promptText,
                        attachments = attachments,
                        permissionMode = prefs.permissionMode,
                        maxIterations = prefs.maxAgentIterations,
                        autoFallbackEnabled = prefs.autoKeyFallback,
                        maxHistoryMessages = prefs.contextCompactionLimit,
                        contextStrategy = prefs.contextStrategy
                    )
                }
            }
        }
    }

    fun approvePlanAndExecute(planTask: AgentTaskEntity) {
        if (uiState.value.isStreaming) return
        viewModelScope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            repository.agentRunManager.approvePlanAndExecuteBuild(
                sessionId = sessionId,
                planTask = planTask,
                permissionMode = prefs.permissionMode,
                maxIterations = prefs.maxAgentIterations,
                autoFallbackEnabled = prefs.autoKeyFallback,
                maxHistoryMessages = prefs.contextCompactionLimit,
                contextStrategy = prefs.contextStrategy
            )
        }
    }

    fun resolveApproval(approvalId: String, decision: PermissionDecision) {
        repository.agentRunManager.resolveApproval(approvalId, decision)
    }

    fun undoLastFileChange() {
        if (uiState.value.isStreaming) return
        viewModelScope.launch {
            when (val res = repository.agentRunManager.undoLastChange(sessionId)) {
                is UndoResult.Success -> postFeedback(res.message)
                is UndoResult.Conflict -> postFeedback("Undo conflict: ${res.reason}")
                is UndoResult.Failure -> postFeedback("Undo failed: ${res.reason}")
            }
        }
    }

    fun undoFileChange(changeId: String) {
        if (uiState.value.isStreaming) return
        viewModelScope.launch {
            when (val res = repository.agentRunManager.undoSpecificChange(sessionId, changeId)) {
                is UndoResult.Success -> postFeedback(res.message)
                is UndoResult.Conflict -> postFeedback("Undo conflict: ${res.reason}")
                is UndoResult.Failure -> postFeedback("Undo failed: ${res.reason}")
            }
        }
    }

    fun rollbackTask(taskId: String) {
        if (uiState.value.isStreaming) return
        viewModelScope.launch {
            repository.agentRunManager.rollbackTask(sessionId, taskId).fold(
                onSuccess = { report ->
                    val summary = when {
                        report.totalAttempted == 0 -> "No active file changes to roll back for this task."
                        report.isFullyReverted -> "Rolled back all ${report.succeededCount} file change(s)."
                        else -> "Rollback finished: ${report.succeededCount} reverted, ${report.conflictCount} conflicts, ${report.failedCount} failed."
                    }
                    postFeedback(summary)
                },
                onFailure = { err ->
                    postFeedback(err.message ?: "Rollback failed.")
                }
            )
        }
    }

    fun regenerateLastResponse() {
        if (uiState.value.isStreaming) return
        launchStream { prefs ->
            repository.regenerateLastResponse(
                sessionId = sessionId,
                autoFallbackEnabled = prefs.autoFallback,
                maxHistoryMessages = prefs.contextLimit,
                contextStrategy = prefs.contextStrategy
            )
        }
    }

    fun retryMessage(failedMessageId: String) {
        if (uiState.value.isStreaming) return
        launchStream { prefs ->
            repository.retryFailedMessage(
                sessionId = sessionId,
                failedMessageId = failedMessageId,
                autoFallbackEnabled = prefs.autoFallback,
                maxHistoryMessages = prefs.contextLimit,
                contextStrategy = prefs.contextStrategy
            )
        }
    }

    fun deleteMessage(messageId: String) {
        if (uiState.value.isStreaming) return
        viewModelScope.launch {
            repository.deleteMessage(sessionId, messageId)
            runtimeState.value = runtimeState.value.copy(snackbarEvent = "Message deleted")
        }
    }

    private data class StreamPrefs(
        val autoFallback: Boolean,
        val contextLimit: Int,
        val contextStrategy: ContextStrategy
    )

    private fun launchStream(flowFactory: (StreamPrefs) -> Flow<SessionStreamUpdate>) {
        activeStreamJob?.cancel()
        activeStreamJob = viewModelScope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            runtimeState.value = runtimeState.value.copy(
                isStreaming = true,
                streamingMessageId = null,
                streamingText = "",
                streamingReasoning = "",
                fallbackNotice = null,
                liveUsage = null
            )
            try {
                flowFactory(
                    StreamPrefs(
                        autoFallback = prefs.autoKeyFallback,
                        contextLimit = prefs.contextCompactionLimit,
                        contextStrategy = prefs.contextStrategy
                    )
                ).collect { update ->
                    when (update) {
                        is SessionStreamUpdate.FallbackNotice -> {
                            runtimeState.value = runtimeState.value.copy(fallbackNotice = update.message)
                        }
                        is SessionStreamUpdate.ContextPrepared -> {
                            val note = if (update.omittedCount > 0) {
                                "Context: ${update.includedCount} recent messages sent (${update.omittedCount} older preserved in history)"
                            } else {
                                null
                            }
                            runtimeState.value = runtimeState.value.copy(activeContextNotice = note)
                        }
                        is SessionStreamUpdate.StreamingText -> {
                            runtimeState.value = runtimeState.value.copy(
                                streamingMessageId = update.assistantMessageId.ifBlank { runtimeState.value.streamingMessageId },
                                streamingText = update.partialText,
                                streamingReasoning = update.reasoningText
                            )
                        }
                        is SessionStreamUpdate.UsageReported -> {
                            runtimeState.value = runtimeState.value.copy(liveUsage = update.usage)
                        }
                        is SessionStreamUpdate.Finished -> {
                            runtimeState.value = runtimeState.value.copy(
                                isStreaming = false,
                                streamingMessageId = null,
                                streamingText = "",
                                streamingReasoning = "",
                                liveUsage = update.usage ?: runtimeState.value.liveUsage
                            )
                        }
                        is SessionStreamUpdate.Failed -> {
                            runtimeState.value = runtimeState.value.copy(
                                isStreaming = false,
                                streamingMessageId = null,
                                streamingText = "",
                                streamingReasoning = ""
                            )
                        }
                    }
                }
            } finally {
                runtimeState.value = runtimeState.value.copy(
                    isStreaming = false,
                    streamingMessageId = null,
                    streamingText = "",
                    streamingReasoning = ""
                )
            }
        }
    }

    fun stopStreaming() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        repository.agentRunManager.stopAgent(sessionId)
        runtimeState.value = runtimeState.value.copy(
            isStreaming = false,
            streamingMessageId = null,
            streamingText = "",
            streamingReasoning = ""
        )
    }

    fun attachImageFromUri(context: Context, uri: Uri) {
        val currentAttachments = runtimeState.value.pendingAttachments
        if (currentAttachments.size >= ChatImageAttachmentHelper.MAX_IMAGES_PER_MESSAGE) {
            runtimeState.value = runtimeState.value.copy(
                attachmentWarning = "Up to ${ChatImageAttachmentHelper.MAX_IMAGES_PER_MESSAGE} images can be attached per message."
            )
            return
        }
        viewModelScope.launch {
            ChatImageAttachmentHelper.loadFromUri(context, uri).fold(
                onSuccess = { att ->
                    val support = uiState.value.imageSupport
                    val warning = if (!support.isSupported) support.reason else null
                    runtimeState.value = runtimeState.value.copy(
                        pendingAttachments = runtimeState.value.pendingAttachments + att,
                        attachmentWarning = warning
                    )
                },
                onFailure = { err ->
                    runtimeState.value = runtimeState.value.copy(
                        attachmentWarning = err.message ?: "Unable to attach image."
                    )
                }
            )
        }
    }

    fun removeAttachment(attachmentId: String) {
        runtimeState.value = runtimeState.value.copy(
            pendingAttachments = runtimeState.value.pendingAttachments.filterNot { it.id == attachmentId }
        )
    }

    fun showUnsupportedImageNotice() {
        runtimeState.value = runtimeState.value.copy(attachmentWarning = uiState.value.imageSupport.reason)
    }

    fun dismissAttachmentWarning() {
        runtimeState.value = runtimeState.value.copy(attachmentWarning = null)
    }

    fun dismissFallbackNotice() {
        runtimeState.value = runtimeState.value.copy(fallbackNotice = null)
    }

    fun postFeedback(message: String) {
        runtimeState.value = runtimeState.value.copy(snackbarEvent = message)
    }

    fun consumeSnackbar() {
        runtimeState.value = runtimeState.value.copy(snackbarEvent = null)
    }

    fun setAgentMode(mode: AgentMode) {
        viewModelScope.launch {
            repository.updateSessionAgentMode(sessionId, mode)
        }
    }

    fun setPermissionMode(mode: PermissionMode) {
        viewModelScope.launch {
            preferencesRepository.setPermissionMode(mode)
            postFeedback("Permission mode: ${mode.label}")
        }
    }

    fun setProviderAndModel(providerId: String, modelId: String, preferredApiKeyId: String? = null) {
        viewModelScope.launch {
            repository.updateSessionProviderModel(sessionId, providerId, modelId, preferredApiKeyId)
            runtimeState.value = runtimeState.value.copy(
                attachmentWarning = null,
                snackbarEvent = "Switched to $providerId ($modelId)"
            )
        }
    }

    fun setContextStrategy(strategy: ContextStrategy) {
        viewModelScope.launch {
            preferencesRepository.setContextStrategy(strategy)
        }
    }

    fun setContextLimit(limit: Int) {
        viewModelScope.launch {
            preferencesRepository.setContextCompactionLimit(limit)
        }
    }

    fun summarizeOlderContext() {
        if (runtimeState.value.isSummarizing || uiState.value.isStreaming) return
        viewModelScope.launch {
            runtimeState.value = runtimeState.value.copy(isSummarizing = true)
            repository.summarizeOlderContext(sessionId).fold(
                onSuccess = {
                    runtimeState.value = runtimeState.value.copy(
                        isSummarizing = false,
                        snackbarEvent = "Added AI context summary while preserving history."
                    )
                },
                onFailure = { err ->
                    runtimeState.value = runtimeState.value.copy(
                        isSummarizing = false,
                        snackbarEvent = err.message ?: "Unable to summarize context."
                    )
                }
            )
        }
    }

    class Factory(
        private val sessionId: String,
        private val repository: AtonRepository,
        private val preferencesRepository: UserPreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SessionDetailViewModel(sessionId, repository, preferencesRepository) as T
        }
    }
}

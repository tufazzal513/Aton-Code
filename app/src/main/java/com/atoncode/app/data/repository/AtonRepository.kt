package com.atoncode.app.data.repository

import android.net.Uri
import com.atoncode.app.core.ai.ApiKeySelectionManager
import com.atoncode.app.core.ai.ChatCompletionRequest
import com.atoncode.app.core.ai.ChatStreamEvent
import com.atoncode.app.core.ai.DiscoveredModel
import com.atoncode.app.core.ai.ProviderAdapterRegistry
import com.atoncode.app.core.ai.ProviderCatalog
import com.atoncode.app.core.ai.ProviderChatMessage
import com.atoncode.app.core.ai.ProviderConnectionResult
import com.atoncode.app.core.ai.ProviderError
import com.atoncode.app.core.ai.ProviderErrorClassifier
import com.atoncode.app.core.ai.ProviderErrorType
import com.atoncode.app.core.ai.ProviderException
import com.atoncode.app.core.ai.ProviderValidator
import com.atoncode.app.core.ai.TokenUsage
import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.core.database.AtonDatabase
import com.atoncode.app.core.database.CustomCommandEntity
import com.atoncode.app.core.database.McpServerEntity
import com.atoncode.app.core.database.MessageEntity
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.PermissionRuleEntity
import com.atoncode.app.core.database.ProjectEntity
import com.atoncode.app.core.database.ProviderConnectionEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.database.SessionEntity
import com.atoncode.app.core.database.SkillEntity
import com.atoncode.app.core.database.ToolExecutionEntity
import com.atoncode.app.core.files.ProjectFileManager
import com.atoncode.app.core.security.SecureKeyStore
import com.atoncode.app.domain.model.AgentMode
import com.atoncode.app.domain.model.ApiProtocol
import com.atoncode.app.domain.model.ConnectionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface SessionStreamUpdate {
    data class FallbackNotice(val message: String) : SessionStreamUpdate
    data class StreamingText(val partialText: String) : SessionStreamUpdate
    data class UsageReported(val usage: TokenUsage) : SessionStreamUpdate
    data class Finished(val message: MessageEntity, val usage: TokenUsage?) : SessionStreamUpdate
    data class Failed(val errorMessage: String) : SessionStreamUpdate
}

class AtonRepository(
    private val db: AtonDatabase,
    private val keyStore: SecureKeyStore,
    private val fileManager: ProjectFileManager,
    private val adapterRegistry: ProviderAdapterRegistry = ProviderAdapterRegistry(),
    private val keySelectionManager: ApiKeySelectionManager = ApiKeySelectionManager()
) {
    // Sessions
    val sessions: Flow<List<SessionEntity>> = db.sessionDao().observeAll()
    fun observeSession(id: String): Flow<SessionEntity?> = db.sessionDao().observeById(id)
    fun observeMessages(sessionId: String): Flow<List<MessageEntity>> = db.messageDao().observeForSession(sessionId)
    fun observeToolExecutions(sessionId: String): Flow<List<ToolExecutionEntity>> = db.toolExecutionDao().observeForSession(sessionId)

    suspend fun createSession(
        title: String,
        project: ProjectEntity?,
        providerId: String,
        modelId: String,
        agentMode: AgentMode,
        preferredApiKeyId: String? = null
    ): SessionEntity {
        val now = System.currentTimeMillis()
        val session = SessionEntity(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { project?.name ?: "Untitled Session" },
            projectId = project?.id,
            projectName = project?.name,
            providerId = providerId,
            modelId = modelId,
            preferredApiKeyId = preferredApiKeyId,
            agentMode = agentMode.name,
            lastActivitySummary = if (project != null) "Attached to ${project.name}" else "No project attached",
            createdAt = now,
            updatedAt = now
        )
        db.sessionDao().upsert(session)
        return session
    }

    suspend fun renameSession(sessionId: String, newTitle: String) {
        if (newTitle.isNotBlank()) {
            db.sessionDao().rename(sessionId, newTitle.trim())
        }
    }

    suspend fun updateSessionAgentMode(sessionId: String, mode: AgentMode) {
        db.sessionDao().updateAgentMode(sessionId, mode.name)
    }

    suspend fun updateSessionProviderModel(
        sessionId: String,
        providerId: String,
        modelId: String,
        preferredApiKeyId: String? = null
    ) {
        db.sessionDao().updateProviderModel(sessionId, providerId, modelId, preferredApiKeyId)
    }

    suspend fun deleteSession(sessionId: String) {
        db.messageDao().deleteForSession(sessionId)
        db.sessionDao().deleteById(sessionId)
    }

    suspend fun clearAllSessions() {
        db.messageDao().clearAll()
        db.sessionDao().clearAll()
    }

    suspend fun appendUserMessageAndCheckProvider(
        sessionId: String,
        content: String,
        attachmentSummary: String? = null
    ) {
        streamSessionReply(
            sessionId = sessionId,
            content = content,
            attachmentSummary = attachmentSummary,
            autoFallbackEnabled = true
        ).collect { /* default consumer when called fire-and-forget */ }
    }

    fun streamSessionReply(
        sessionId: String,
        content: String,
        attachmentSummary: String? = null,
        autoFallbackEnabled: Boolean = true
    ): Flow<SessionStreamUpdate> = flow {
        val now = System.currentTimeMillis()
        val userMsg = MessageEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            role = "user",
            content = content,
            attachmentSummary = attachmentSummary,
            createdAt = now
        )
        db.messageDao().insert(userMsg)

        val session = db.sessionDao().getById(sessionId) ?: return@flow
        val provider = db.providerDao().getById(session.providerId)
        if (provider == null || !provider.isEnabled) {
            val errText = if (provider == null) {
                "Provider '${session.providerId}' is not configured. Select an active provider in Settings → AI Providers."
            } else {
                "Provider '${provider.name}' is currently disabled. Enable it in Settings → AI Providers."
            }
            val msg = insertAssistantMessage(sessionId, errText, isError = true, now + 1)
            updateSessionSummary(session, content, session.messageCount + 1, now)
            emit(SessionStreamUpdate.Failed(errText))
            emit(SessionStreamUpdate.Finished(msg, null))
            return@flow
        }

        val resolvedModel = session.modelId.ifBlank {
            provider.customModelId.ifBlank { provider.defaultModelId }
        }
        if (resolvedModel.isBlank()) {
            val errText = "No model selected for ${provider.name}. Open the Model Selector or Settings → Models to pick or enter a model ID."
            val msg = insertAssistantMessage(sessionId, errText, isError = true, now + 1)
            updateSessionSummary(session, content, session.messageCount + 1, now)
            emit(SessionStreamUpdate.Failed(errText))
            emit(SessionStreamUpdate.Finished(msg, null))
            return@flow
        }

        val adapter = adapterRegistry.adapterFor(provider)
        if (adapter == null) {
            val errText = "Protocol '${provider.protocol}' is unsupported."
            val msg = insertAssistantMessage(sessionId, errText, isError = true, now + 1)
            emit(SessionStreamUpdate.Failed(errText))
            emit(SessionStreamUpdate.Finished(msg, null))
            return@flow
        }

        val keys = db.apiKeyMetadataDao().getEnabledForProvider(provider.id)
        val requiresKey = !provider.isLocal && !provider.isCustom
        if (requiresKey && keys.isEmpty()) {
            val errText = "No enabled API key is configured for ${provider.name}. Open Settings → Providers & API Keys to add your key."
            val msg = insertAssistantMessage(sessionId, errText, isError = true, now + 1)
            updateSessionSummary(session, content, session.messageCount + 1, now)
            emit(SessionStreamUpdate.Failed(errText))
            emit(SessionStreamUpdate.Finished(msg, null))
            return@flow
        }

        val historyMessages = db.messageDao().observeForSession(sessionId).first()
            .filter { !it.isError && (it.role == "user" || it.role == "assistant") }
            .takeLast(20)
            .map { ProviderChatMessage(role = it.role, content = it.content) }

        val systemPrompt = buildString {
            append("You are ATON CODE, an Android coding assistant operating in ${session.agentMode} mode.")
            if (!session.projectName.isNullOrBlank()) {
                append(" Active project: ${session.projectName}.")
            }
            if (session.agentMode == AgentMode.PLAN.name) {
                append(" Do not propose destructive mutations; analyze and outline a clear plan.")
            }
        }

        val request = ChatCompletionRequest(
            modelId = resolvedModel,
            messages = historyMessages,
            systemPrompt = systemPrompt,
            stream = provider.supportsStreaming
        )

        val attemptedKeyIds = mutableSetOf<String>()
        var currentKey: ApiKeyMetadataEntity? = if (keys.isEmpty()) null else {
            val initial = keySelectionManager.selectInitialKey(keys, session.preferredApiKeyId, attemptedKeyIds)
            if (initial.selectedKey == null) {
                val blocked = initial.blockedReason ?: "No usable API keys available."
                val msg = insertAssistantMessage(sessionId, blocked, isError = true, now + 1)
                updateSessionSummary(session, content, session.messageCount + 1, now)
                emit(SessionStreamUpdate.Failed(blocked))
                emit(SessionStreamUpdate.Finished(msg, null))
                return@flow
            }
            initial.selectedKey
        }

        var completed = false
        while (!completed) {
            val rawKey = currentKey?.let { keyStore.retrieveSecret(it.id) }
            if (currentKey != null && rawKey.isNullOrBlank() && requiresKey) {
                val errText = "Encrypted secret for key '${currentKey.label}' is unavailable. Re-save this API key."
                val msg = insertAssistantMessage(sessionId, errText, isError = true, now + 1)
                emit(SessionStreamUpdate.Failed(errText))
                emit(SessionStreamUpdate.Finished(msg, null))
                return@flow
            }

            val accumulated = StringBuilder()
            var streamUsage: TokenUsage? = null
            var streamError: ProviderError? = null

            adapter.streamChat(provider, rawKey, request).collect { ev ->
                when (ev) {
                    is ChatStreamEvent.TextDelta -> {
                        accumulated.append(ev.text)
                        emit(SessionStreamUpdate.StreamingText(accumulated.toString()))
                    }
                    is ChatStreamEvent.ReasoningDelta -> Unit
                    is ChatStreamEvent.ToolCallDelta -> Unit
                    is ChatStreamEvent.Usage -> {
                        streamUsage = ev.usage
                        emit(SessionStreamUpdate.UsageReported(ev.usage))
                    }
                    is ChatStreamEvent.Completed -> {
                        val finalText = ev.fullText.ifBlank { accumulated.toString() }
                        val finalUsage = ev.usage ?: streamUsage
                        currentKey?.let { usedKey ->
                            db.apiKeyMetadataDao().upsert(keySelectionManager.applySuccessMetadata(usedKey))
                        }
                        db.providerDao().upsert(
                            provider.copy(
                                connectionStatus = ConnectionStatus.CONNECTED.name,
                                lastTestedAt = System.currentTimeMillis()
                            )
                        )
                        if (finalUsage != null) {
                            db.sessionDao().recordTokenUsage(
                                id = sessionId,
                                inputTokens = finalUsage.inputTokens,
                                outputTokens = finalUsage.outputTokens,
                                totalTokens = finalUsage.totalTokens
                            )
                        }
                        val assistantMsg = insertAssistantMessage(
                            sessionId = sessionId,
                            text = finalText.ifBlank { "(Empty response from ${provider.name})" },
                            isError = false,
                            timestamp = System.currentTimeMillis()
                        )
                        updateSessionSummary(session, content, session.messageCount + 2, System.currentTimeMillis())
                        emit(SessionStreamUpdate.Finished(assistantMsg, finalUsage))
                        completed = true
                    }
                    is ChatStreamEvent.Error -> {
                        streamError = ev.error
                    }
                }
            }

            if (!completed) {
                val err = streamError ?: ProviderError(ProviderErrorType.NETWORK_ERROR, "Connection closed unexpectedly.")
                val failedKey = currentKey
                if (failedKey != null) {
                    attemptedKeyIds.add(failedKey.id)
                    db.apiKeyMetadataDao().upsert(keySelectionManager.applyFailureMetadata(failedKey, err))
                }

                // Attempt automatic fallback ONLY before emitting response text and ONLY for eligible errors within same provider
                if (accumulated.isEmpty() && failedKey != null && err.isEligibleForKeyFallback) {
                    val fallback = keySelectionManager.selectNextFallbackKey(
                        keys = keys,
                        failedKey = failedKey,
                        error = err,
                        autoFallbackEnabled = autoFallbackEnabled,
                        attemptedKeyIds = attemptedKeyIds
                    )
                    if (fallback.selectedKey != null) {
                        fallback.fallbackNotice?.let { notice ->
                            db.providerConnectionDao().upsert(
                                ProviderConnectionEntity(
                                    providerId = provider.id,
                                    status = ConnectionStatus.RATE_LIMITED.name,
                                    diagnosticMessage = notice,
                                    errorType = err.type.name,
                                    lastFallbackNotice = notice,
                                    lastTestedAt = System.currentTimeMillis()
                                )
                            )
                            emit(SessionStreamUpdate.FallbackNotice(notice))
                        }
                        currentKey = fallback.selectedKey
                        continue
                    }
                }

                val errMsg = insertAssistantMessage(sessionId, err.message, isError = true, System.currentTimeMillis())
                updateSessionSummary(session, content, session.messageCount + 2, System.currentTimeMillis())
                emit(SessionStreamUpdate.Failed(err.message))
                emit(SessionStreamUpdate.Finished(errMsg, streamUsage))
                completed = true
            }
        }
    }

    private suspend fun insertAssistantMessage(
        sessionId: String,
        text: String,
        isError: Boolean,
        timestamp: Long
    ): MessageEntity {
        val msg = MessageEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            role = "assistant",
            content = text,
            isError = isError,
            createdAt = timestamp
        )
        db.messageDao().insert(msg)
        return msg
    }

    private suspend fun updateSessionSummary(
        session: SessionEntity,
        userContent: String,
        newCount: Int,
        timestamp: Long
    ) {
        val latest = db.sessionDao().getById(session.id) ?: session
        db.sessionDao().upsert(
            latest.copy(
                messageCount = newCount,
                lastActivitySummary = userContent.take(80),
                updatedAt = timestamp
            )
        )
    }

    // Projects
    val projects: Flow<List<ProjectEntity>> = db.projectDao().observeAll()
    fun observeProject(projectId: String): Flow<ProjectEntity?> = db.projectDao().observeById(projectId)

    suspend fun inspectSafFolder(treeUri: Uri) = run {
        fileManager.takePersistablePermission(treeUri)
        fileManager.inspectFolder(treeUri)
    }

    suspend fun registerSafProject(
        treeUri: Uri,
        customName: String? = null,
        description: String = ""
    ): ProjectEntity {
        fileManager.takePersistablePermission(treeUri)
        val existing = db.projectDao().getByTreeUri(treeUri.toString())
        val folderName = customName?.trim()?.takeIf { it.isNotBlank() } ?: fileManager.getDisplayName(treeUri)
        val displayPath = fileManager.formatDisplayPath(treeUri)
        val now = System.currentTimeMillis()
        val entity = if (existing != null) {
            existing.copy(
                name = folderName,
                description = description.trim().ifBlank { existing.description },
                displayPath = displayPath,
                lastOpenedAt = now
            )
        } else {
            ProjectEntity(
                id = UUID.randomUUID().toString(),
                name = folderName,
                description = description.trim(),
                treeUri = treeUri.toString(),
                displayPath = displayPath,
                lastOpenedAt = now,
                createdAt = now
            )
        }
        db.projectDao().upsert(entity)
        return entity
    }

    suspend fun updateProjectMetadata(projectId: String, name: String, description: String) {
        val cleanName = name.trim()
        if (cleanName.isNotBlank()) {
            db.projectDao().updateMetadata(projectId, cleanName, description.trim())
        }
    }

    suspend fun regrantProjectUri(projectId: String, newTreeUri: Uri) {
        fileManager.takePersistablePermission(newTreeUri)
        db.projectDao().updateTreeUri(
            id = projectId,
            treeUri = newTreeUri.toString(),
            displayPath = fileManager.formatDisplayPath(newTreeUri)
        )
    }

    fun hasProjectPermission(treeUriString: String): Boolean {
        return runCatching { fileManager.hasPersistedPermission(Uri.parse(treeUriString)) }
            .getOrDefault(false)
    }

    suspend fun getProject(projectId: String): ProjectEntity? = db.projectDao().getById(projectId)
    suspend fun touchProject(projectId: String) = db.projectDao().touch(projectId)
    suspend fun deleteProject(projectId: String) = db.projectDao().deleteById(projectId)

    // Providers, Keys, Models & Diagnostics
    val providers: Flow<List<ProviderEntity>> = db.providerDao().observeAll()
    val allApiKeys: Flow<List<ApiKeyMetadataEntity>> = db.apiKeyMetadataDao().observeAll()
    val allModels: Flow<List<ModelEntity>> = db.modelDao().observeAll()
    val providerConnections: Flow<List<ProviderConnectionEntity>> = db.providerConnectionDao().observeAll()

    fun observeProvider(providerId: String): Flow<ProviderEntity?> = db.providerDao().observeById(providerId)
    fun observeKeysForProvider(providerId: String): Flow<List<ApiKeyMetadataEntity>> = db.apiKeyMetadataDao().observeForProvider(providerId)
    fun observeModelsForProvider(providerId: String): Flow<List<ModelEntity>> = db.modelDao().observeForProvider(providerId)
    fun observeProviderConnection(providerId: String): Flow<ProviderConnectionEntity?> = db.providerConnectionDao().observeForProvider(providerId)

    suspend fun saveProvider(provider: ProviderEntity) {
        db.providerDao().upsert(provider)
    }

    suspend fun setProviderEnabled(provider: ProviderEntity, enabled: Boolean) {
        db.providerDao().upsert(provider.copy(isEnabled = enabled))
    }

    suspend fun upsertProviderFromForm(
        existingId: String?,
        presetId: String?,
        name: String,
        baseUrl: String,
        protocol: ApiProtocol,
        defaultModelId: String,
        customModelId: String,
        customHeadersInput: String,
        allowInsecureHttp: Boolean,
        supportsStreaming: Boolean,
        supportsToolCalling: Boolean,
        rawApiKey: String
    ): Result<ProviderEntity> = runCatching {
        val preset = presetId?.let { ProviderCatalog.findPreset(it) }
        val isCustom = existingId?.startsWith("custom_") == true || (preset?.isCustom == true) || existingId == null && preset == null
        val isLocal = preset?.isLocal == true || ProviderValidator.validateEndpoint(baseUrl, allowInsecureHttp).isLocalHost
        val supportsDiscovery = preset?.supportsModelDiscovery ?: (protocol != ApiProtocol.ANTHROPIC_MESSAGES || presetId == "anthropic")

        val validation = ProviderValidator.validateProviderConfig(
            name = name,
            baseUrl = baseUrl,
            protocol = protocol,
            defaultModelId = defaultModelId,
            customModelId = customModelId,
            supportsModelDiscovery = supportsDiscovery,
            allowInsecureHttp = allowInsecureHttp,
            customHeadersInput = customHeadersInput
        )
        require(validation.isValid) { validation.errors.joinToString("\n") }

        val targetId = existingId ?: if (preset != null && !preset.isCustom && db.providerDao().getById(preset.id) == null) {
            preset.id
        } else {
            "custom_${UUID.randomUUID().toString().take(8)}"
        }

        val existing = db.providerDao().getById(targetId)
        val hasExistingKeys = db.apiKeyMetadataDao().getEnabledForProvider(targetId).isNotEmpty()
        val hasKey = rawApiKey.isNotBlank() || hasExistingKeys

        val entity = ProviderEntity(
            id = targetId,
            name = name.trim(),
            category = existing?.category ?: preset?.category ?: "Custom",
            baseUrl = validation.endpointValidation.normalizedUrl,
            protocol = protocol.name,
            defaultModelId = defaultModelId.trim(),
            customModelId = customModelId.trim(),
            customHeadersJson = ProviderValidator.formatHeadersForStorage(customHeadersInput),
            isEnabled = existing?.isEnabled ?: true,
            isCustom = existing?.isCustom ?: isCustom,
            isLocal = existing?.isLocal ?: isLocal,
            supportsModelDiscovery = existing?.supportsModelDiscovery ?: supportsDiscovery,
            supportsStreaming = supportsStreaming,
            supportsToolCalling = supportsToolCalling,
            allowInsecureHttp = allowInsecureHttp,
            capabilitiesNotes = existing?.capabilitiesNotes?.ifBlank { preset?.capabilitiesNotes.orEmpty() }
                ?: preset?.capabilitiesNotes.orEmpty(),
            connectionStatus = when {
                existing?.connectionStatus == ConnectionStatus.CONNECTED.name &&
                    existing.baseUrl == validation.endpointValidation.normalizedUrl -> ConnectionStatus.CONNECTED.name
                hasKey || isLocal -> ConnectionStatus.CONFIGURED.name
                else -> ConnectionStatus.UNCONFIGURED.name
            },
            lastTestedAt = existing?.lastTestedAt
        )
        db.providerDao().upsert(entity)
        if (rawApiKey.isNotBlank()) {
            addApiKey(targetId, "Primary Key", rawApiKey, isDefault = !hasExistingKeys)
        }
        val effectiveModel = customModelId.trim().ifBlank { defaultModelId.trim() }
        if (effectiveModel.isNotBlank()) {
            addManualModel(targetId, effectiveModel, setAsDefault = true)
        }
        entity
    }

    suspend fun createCustomProvider(
        name: String,
        endpoint: String,
        protocol: ApiProtocol,
        modelId: String,
        rawApiKey: String,
        customHeadersInput: String = "",
        allowInsecureHttp: Boolean = false
    ): ProviderEntity {
        val result = upsertProviderFromForm(
            existingId = null,
            presetId = if (protocol == ApiProtocol.ANTHROPIC_MESSAGES) ProviderCatalog.CUSTOM_ANTHROPIC_PRESET_ID else ProviderCatalog.CUSTOM_OPENAI_PRESET_ID,
            name = name,
            baseUrl = endpoint,
            protocol = protocol,
            defaultModelId = modelId,
            customModelId = modelId,
            customHeadersInput = customHeadersInput,
            allowInsecureHttp = allowInsecureHttp,
            supportsStreaming = true,
            supportsToolCalling = true,
            rawApiKey = rawApiKey
        )
        return result.getOrThrow()
    }

    suspend fun deleteProvider(providerId: String) {
        val keys = db.apiKeyMetadataDao().observeForProvider(providerId).first()
        keys.forEach { keyStore.deleteSecret(it.id) }
        db.apiKeyMetadataDao().deleteForProvider(providerId)
        db.providerConnectionDao().deleteForProvider(providerId)
        db.providerDao().deleteById(providerId)
    }

    suspend fun deleteCustomProvider(providerId: String) {
        deleteProvider(providerId)
    }

    suspend fun addApiKey(providerId: String, label: String, rawKey: String, isDefault: Boolean = false) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return
        val existing = db.apiKeyMetadataDao().getEnabledForProvider(providerId)
        val makeDefault = isDefault || existing.isEmpty()
        val keyId = UUID.randomUUID().toString()
        val stored = keyStore.storeSecret(keyId, trimmed)
        check(stored) { "Unable to encrypt API key in Android Keystore." }
        val masked = keyStore.maskKey(trimmed)

        db.apiKeyMetadataDao().upsert(
            ApiKeyMetadataEntity(
                id = keyId,
                providerId = providerId,
                label = label.trim().ifBlank { "API Key" },
                maskedPreview = masked,
                isEnabled = true,
                isDefault = makeDefault,
                connectionStatus = ConnectionStatus.CONFIGURED.name
            )
        )
        if (makeDefault) {
            db.apiKeyMetadataDao().setDefaultKey(providerId, keyId)
        }
        val provider = db.providerDao().getById(providerId)
        if (provider != null && provider.connectionStatus == ConnectionStatus.UNCONFIGURED.name) {
            db.providerDao().upsert(provider.copy(connectionStatus = ConnectionStatus.CONFIGURED.name))
        }
    }

    suspend fun updateApiKey(keyId: String, newLabel: String, newRawSecret: String?) {
        val existing = db.apiKeyMetadataDao().getById(keyId) ?: return
        val cleanSecret = newRawSecret?.trim().orEmpty()
        val updatedPreview = if (cleanSecret.isNotEmpty()) {
            val stored = keyStore.storeSecret(keyId, cleanSecret)
            check(stored) { "Unable to encrypt updated API key." }
            keyStore.maskKey(cleanSecret)
        } else {
            existing.maskedPreview
        }
        db.apiKeyMetadataDao().upsert(
            existing.copy(
                label = newLabel.trim().ifBlank { existing.label },
                maskedPreview = updatedPreview,
                connectionStatus = if (cleanSecret.isNotEmpty()) ConnectionStatus.CONFIGURED.name else existing.connectionStatus,
                lastError = if (cleanSecret.isNotEmpty()) null else existing.lastError,
                failureCount = if (cleanSecret.isNotEmpty()) 0 else existing.failureCount,
                cooldownUntilMs = if (cleanSecret.isNotEmpty()) 0L else existing.cooldownUntilMs
            )
        )
    }

    suspend fun toggleApiKey(key: ApiKeyMetadataEntity, enabled: Boolean) {
        db.apiKeyMetadataDao().upsert(key.copy(isEnabled = enabled))
    }

    suspend fun setDefaultApiKey(providerId: String, keyId: String) {
        db.apiKeyMetadataDao().setDefaultKey(providerId, keyId)
    }

    suspend fun deleteApiKey(keyId: String) {
        keyStore.deleteSecret(keyId)
        db.apiKeyMetadataDao().deleteById(keyId)
    }

    suspend fun testSingleApiKey(provider: ProviderEntity, key: ApiKeyMetadataEntity): Result<ProviderConnectionResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val adapter = adapterRegistry.adapterFor(provider)
                    ?: throw ProviderException(ProviderError(ProviderErrorType.UNSUPPORTED_PROTOCOL, "Unsupported protocol: ${provider.protocol}"))
                val rawKey = keyStore.retrieveSecret(key.id)
                if (rawKey.isBlank()) {
                    throw ProviderException(ProviderError(ProviderErrorType.INVALID_API_KEY, "Stored secret missing for '${key.label}'. Please edit and re-enter this key."))
                }
                val result = adapter.testConnection(provider, rawKey)
                val updatedKey = if (result.status == ConnectionStatus.CONNECTED) {
                    keySelectionManager.applySuccessMetadata(key)
                } else {
                    val err = result.error ?: ProviderError(ProviderErrorType.NETWORK_ERROR, result.message)
                    keySelectionManager.applyFailureMetadata(key, err)
                }
                db.apiKeyMetadataDao().upsert(updatedKey)
                persistConnectionDiagnostic(provider, result, fallbackNotice = null)
                if (result.status != ConnectionStatus.CONNECTED) {
                    throw ProviderException(result.error ?: ProviderError(ProviderErrorType.NETWORK_ERROR, result.message))
                }
                result
            }
        }

    suspend fun testProviderConnection(
        provider: ProviderEntity,
        autoFallbackEnabled: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val adapter = adapterRegistry.adapterFor(provider)
                ?: throw ProviderException(ProviderError(ProviderErrorType.UNSUPPORTED_PROTOCOL, "Unsupported protocol: ${provider.protocol}"))

            db.providerConnectionDao().upsert(
                ProviderConnectionEntity(
                    providerId = provider.id,
                    status = ConnectionStatus.CONNECTING.name,
                    diagnosticMessage = "Connecting to ${provider.baseUrl}…",
                    lastTestedAt = System.currentTimeMillis()
                )
            )

            val keys = db.apiKeyMetadataDao().getEnabledForProvider(provider.id)
            val requiresKey = !provider.isLocal && !provider.isCustom
            if (requiresKey && keys.isEmpty()) {
                val err = ProviderError(ProviderErrorType.INVALID_API_KEY, "Add at least one enabled API key before testing connection.")
                val res = ProviderConnectionResult(ConnectionStatus.UNCONFIGURED, err.message, err)
                persistConnectionDiagnostic(provider, res, null)
                error(err.message)
            }

            if (keys.isEmpty()) {
                val res = adapter.testConnection(provider, null)
                persistConnectionDiagnostic(provider, res, null)
                if (res.status != ConnectionStatus.CONNECTED) error(res.message)
                return@runCatching res.message
            }

            val attempted = mutableSetOf<String>()
            var selection = keySelectionManager.selectInitialKey(keys, attemptedKeyIds = attempted)
            var fallbackNotice: String? = null

            while (selection.selectedKey != null) {
                val key = selection.selectedKey!!
                val rawKey = keyStore.retrieveSecret(key.id)
                val res = if (rawKey.isBlank()) {
                    ProviderConnectionResult(
                        ConnectionStatus.INVALID_API_KEY,
                        "Key '${key.label}' secret is missing from secure storage.",
                        ProviderError(ProviderErrorType.INVALID_API_KEY, "Stored secret missing for '${key.label}'.")
                    )
                } else {
                    adapter.testConnection(provider, rawKey)
                }

                if (res.status == ConnectionStatus.CONNECTED) {
                    db.apiKeyMetadataDao().upsert(keySelectionManager.applySuccessMetadata(key))
                    persistConnectionDiagnostic(provider, res, fallbackNotice)
                    return@runCatching if (fallbackNotice != null) "${res.message}\n$fallbackNotice" else res.message
                }

                val err = res.error ?: ProviderError(ProviderErrorType.NETWORK_ERROR, res.message)
                attempted.add(key.id)
                db.apiKeyMetadataDao().upsert(keySelectionManager.applyFailureMetadata(key, err))

                val next = keySelectionManager.selectNextFallbackKey(keys, key, err, autoFallbackEnabled, attempted)
                if (next.selectedKey != null) {
                    fallbackNotice = next.fallbackNotice
                    selection = next
                } else {
                    persistConnectionDiagnostic(provider, res, fallbackNotice)
                    error(res.message)
                }
            }

            val blocked = selection.blockedReason ?: "No healthy API keys available."
            val res = ProviderConnectionResult(ConnectionStatus.RATE_LIMITED, blocked)
            persistConnectionDiagnostic(provider, res, fallbackNotice)
            error(blocked)
        }
    }

    suspend fun testUnsavedProviderConnection(
        presetId: String?,
        name: String,
        baseUrl: String,
        protocol: ApiProtocol,
        defaultModelId: String,
        customModelId: String,
        customHeadersInput: String,
        allowInsecureHttp: Boolean,
        supportsStreaming: Boolean,
        supportsToolCalling: Boolean,
        rawApiKey: String
    ): Result<ProviderConnectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val preset = presetId?.let { ProviderCatalog.findPreset(it) }
            val endpointCheck = ProviderValidator.validateEndpoint(baseUrl, allowInsecureHttpForRemote = allowInsecureHttp)
            require(endpointCheck.isValid) { endpointCheck.errorMessage ?: "Invalid endpoint URL." }

            val validation = ProviderValidator.validateProviderConfig(
                name = name.ifBlank { preset?.name ?: "Custom Provider" },
                baseUrl = baseUrl,
                protocol = protocol,
                defaultModelId = defaultModelId,
                customModelId = customModelId,
                supportsModelDiscovery = preset?.supportsModelDiscovery ?: true,
                allowInsecureHttp = allowInsecureHttp,
                customHeadersInput = customHeadersInput
            )
            require(validation.isValid) { validation.errors.joinToString("\n") }

            val isLocal = preset?.isLocal == true || endpointCheck.isLocalHost
            val isCustom = preset?.isCustom == true || preset == null
            val probeProvider = ProviderEntity(
                id = preset?.id ?: "probe_custom",
                name = name.trim().ifBlank { "Custom Provider" },
                category = preset?.category ?: "Custom",
                baseUrl = endpointCheck.normalizedUrl,
                protocol = protocol.name,
                defaultModelId = defaultModelId.trim(),
                customModelId = customModelId.trim(),
                customHeadersJson = ProviderValidator.formatHeadersForStorage(customHeadersInput),
                isEnabled = true,
                isCustom = isCustom,
                isLocal = isLocal,
                supportsModelDiscovery = preset?.supportsModelDiscovery ?: true,
                supportsStreaming = supportsStreaming,
                supportsToolCalling = supportsToolCalling,
                allowInsecureHttp = allowInsecureHttp
            )

            val adapter = adapterRegistry.adapterFor(probeProvider)
                ?: throw ProviderException(ProviderError(ProviderErrorType.UNSUPPORTED_PROTOCOL, "Unsupported protocol: ${protocol.label}"))

            val cleanKey = rawApiKey.trim().takeIf { it.isNotEmpty() }
            if (!isLocal && !isCustom && cleanKey == null) {
                throw ProviderException(ProviderError(ProviderErrorType.INVALID_API_KEY, "Enter an API key to test this provider."))
            }

            val result = adapter.testConnection(probeProvider, cleanKey)
            if (result.status != ConnectionStatus.CONNECTED) {
                throw ProviderException(result.error ?: ProviderError(ProviderErrorType.NETWORK_ERROR, result.message))
            }
            result
        }
    }

    private suspend fun persistConnectionDiagnostic(
        provider: ProviderEntity,
        result: ProviderConnectionResult,
        fallbackNotice: String?
    ) {
        val now = System.currentTimeMillis()
        db.providerDao().upsert(
            provider.copy(
                connectionStatus = result.status.name,
                lastTestedAt = now
            )
        )
        db.providerConnectionDao().upsert(
            ProviderConnectionEntity(
                providerId = provider.id,
                status = result.status.name,
                diagnosticMessage = result.message,
                errorType = result.error?.type?.name,
                latencyMs = result.latencyMs,
                discoveredModelsCount = result.discoveredModelsCount,
                supportsStreaming = result.detectedCapabilities?.supportsStreaming,
                supportsToolCalling = result.detectedCapabilities?.supportsToolCalling,
                lastFallbackNotice = fallbackNotice,
                lastTestedAt = now
            )
        )
    }

    suspend fun discoverModels(providerId: String): Result<List<ModelEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val provider = db.providerDao().getById(providerId) ?: error("Provider not found")
            val adapter = adapterRegistry.adapterFor(provider)
                ?: throw ProviderException(ProviderError(ProviderErrorType.UNSUPPORTED_PROTOCOL, "Unsupported protocol: ${provider.protocol}"))

            val keys = db.apiKeyMetadataDao().getEnabledForProvider(providerId)
            val key = keySelectionManager.selectInitialKey(keys).selectedKey
            val rawKey = key?.let { keyStore.retrieveSecret(it.id) }
            if (!provider.isLocal && !provider.isCustom && rawKey.isNullOrBlank()) {
                error("Add an enabled API key before discovering models.")
            }

            val discovered: List<DiscoveredModel> = adapter.discoverModels(provider, rawKey).getOrThrow()
            val existingModels = db.modelDao().observeForProvider(providerId).first()
            val defaultId = existingModels.firstOrNull { it.isDefault }?.modelId ?: provider.defaultModelId
            val now = System.currentTimeMillis()

            db.modelDao().clearDiscoveredForProvider(providerId)
            val entities = discovered.map { m ->
                ModelEntity(
                    id = "${providerId}_${m.modelId}",
                    providerId = providerId,
                    modelId = m.modelId,
                    displayName = m.displayName,
                    isCustom = false,
                    isDefault = m.modelId == defaultId,
                    contextWindow = m.contextWindow,
                    supportsText = m.supportsText,
                    supportsStreaming = m.supportsStreaming,
                    supportsImageInput = m.supportsImageInput,
                    supportsToolCalling = m.supportsToolCalling,
                    supportsStructuredOutput = m.supportsStructuredOutput,
                    discoveredAt = now
                )
            }
            db.modelDao().upsertAll(entities)
            if (entities.isNotEmpty() && provider.defaultModelId.isBlank()) {
                val preferred = entities.first().modelId
                db.providerDao().upsert(provider.copy(defaultModelId = preferred))
                db.modelDao().setDefaultModel(providerId, preferred)
            }
            entities
        }
    }

    suspend fun addManualModel(
        providerId: String,
        modelId: String,
        displayName: String? = null,
        setAsDefault: Boolean = true
    ): ModelEntity {
        val cleanId = modelId.trim()
        require(cleanId.isNotBlank()) { "Model ID cannot be blank" }
        val entity = ModelEntity(
            id = "${providerId}_${cleanId}",
            providerId = providerId,
            modelId = cleanId,
            displayName = displayName?.trim()?.ifBlank { cleanId } ?: cleanId,
            isCustom = true,
            isDefault = setAsDefault,
            supportsText = true
        )
        db.modelDao().upsert(entity)
        if (setAsDefault) {
            setDefaultModelForProvider(providerId, cleanId)
        }
        return entity
    }

    suspend fun setDefaultModelForProvider(providerId: String, modelId: String) {
        val cleanId = modelId.trim()
        db.modelDao().setDefaultModel(providerId, cleanId)
        val provider = db.providerDao().getById(providerId)
        if (provider != null) {
            db.providerDao().upsert(provider.copy(defaultModelId = cleanId))
        }
    }

    suspend fun deleteModel(modelId: String) {
        db.modelDao().deleteById(modelId)
    }

    // Permissions, Commands, Skills, MCP
    val permissionRules: Flow<List<PermissionRuleEntity>> = db.permissionRuleDao().observeAll()
    suspend fun upsertPermissionRule(rule: PermissionRuleEntity) = db.permissionRuleDao().upsert(rule)
    suspend fun deletePermissionRule(id: String) = db.permissionRuleDao().deleteById(id)

    val customCommands: Flow<List<CustomCommandEntity>> = db.customCommandDao().observeAll()
    suspend fun upsertCustomCommand(cmd: CustomCommandEntity) = db.customCommandDao().upsert(cmd)
    suspend fun deleteCustomCommand(id: String) = db.customCommandDao().deleteById(id)

    val skills: Flow<List<SkillEntity>> = db.skillDao().observeAll()
    suspend fun upsertSkill(skill: SkillEntity) = db.skillDao().upsert(skill)
    suspend fun deleteSkill(id: String) = db.skillDao().deleteById(id)

    val mcpServers: Flow<List<McpServerEntity>> = db.mcpServerDao().observeAll()
    suspend fun upsertMcpServer(server: McpServerEntity) = db.mcpServerDao().upsert(server)
    suspend fun deleteMcpServer(id: String) = db.mcpServerDao().deleteById(id)
}

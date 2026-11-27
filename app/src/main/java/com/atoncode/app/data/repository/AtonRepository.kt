package com.atoncode.app.data.repository

import android.net.Uri
import com.atoncode.app.core.database.ApiKeyEntity
import com.atoncode.app.core.database.AtonDatabase
import com.atoncode.app.core.database.CustomCommandEntity
import com.atoncode.app.core.database.McpServerEntity
import com.atoncode.app.core.database.MessageEntity
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.PermissionRuleEntity
import com.atoncode.app.core.database.ProjectEntity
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.UUID
import java.util.concurrent.TimeUnit

class AtonRepository(
    private val db: AtonDatabase,
    private val keyStore: SecureKeyStore,
    private val fileManager: ProjectFileManager
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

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
        agentMode: AgentMode
    ): SessionEntity {
        val now = System.currentTimeMillis()
        val session = SessionEntity(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { project?.name ?: "Untitled Session" },
            projectId = project?.id,
            projectName = project?.name,
            providerId = providerId,
            modelId = modelId,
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

    suspend fun updateSessionProviderModel(sessionId: String, providerId: String, modelId: String) {
        db.sessionDao().updateProviderModel(sessionId, providerId, modelId)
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

        val session = db.sessionDao().getById(sessionId)
        if (session != null) {
            val keys = db.apiKeyDao().getEnabledForProvider(session.providerId)
            val provider = db.providerDao().getById(session.providerId)
            val needsKey = provider?.isLocal != true

            val newCount = session.messageCount + 1
            val updatedSummary = content.take(80)
            db.sessionDao().upsert(
                session.copy(
                    messageCount = newCount,
                    lastActivitySummary = updatedSummary,
                    updatedAt = now
                )
            )

            if (needsKey && keys.isEmpty()) {
                val guidance = MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = "assistant",
                    content = "No active API key is configured for ${provider?.name ?: session.providerId}. Open Settings → Providers & API Keys to add your key, then tap Retry.",
                    isError = true,
                    createdAt = now + 1
                )
                db.messageDao().insert(guidance)
            } else {
                val info = MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = "assistant",
                    content = "Prompt saved in ${session.agentMode} mode (${provider?.name ?: session.providerId}${if (session.modelId.isNotBlank()) " · ${session.modelId}" else ""}). Streaming provider adapter execution & autonomous file tools will be wired in Phases 3–5.",
                    createdAt = now + 1
                )
                db.messageDao().insert(info)
            }
        }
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

    // Providers & Keys
    val providers: Flow<List<ProviderEntity>> = db.providerDao().observeAll()
    val allApiKeys: Flow<List<ApiKeyEntity>> = db.apiKeyDao().observeAll()
    fun observeProvider(providerId: String): Flow<ProviderEntity?> = db.providerDao().observeById(providerId)
    fun observeKeysForProvider(providerId: String): Flow<List<ApiKeyEntity>> = db.apiKeyDao().observeForProvider(providerId)
    fun observeModelsForProvider(providerId: String): Flow<List<ModelEntity>> = db.modelDao().observeForProvider(providerId)

    suspend fun saveProvider(provider: ProviderEntity) {
        db.providerDao().upsert(provider)
    }

    suspend fun createCustomProvider(
        name: String,
        endpoint: String,
        protocol: ApiProtocol,
        modelId: String,
        rawApiKey: String
    ): ProviderEntity {
        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val provider = ProviderEntity(
            id = id,
            name = name.trim(),
            category = "Custom",
            baseUrl = endpoint.trim().trimEnd('/'),
            protocol = protocol.name,
            defaultModelId = modelId.trim(),
            customModelId = modelId.trim(),
            isEnabled = true,
            isCustom = true,
            supportsModelDiscovery = protocol != ApiProtocol.ANTHROPIC_MESSAGES,
            connectionStatus = if (rawApiKey.isNotBlank()) ConnectionStatus.CONFIGURED.name else ConnectionStatus.UNCONFIGURED.name
        )
        db.providerDao().upsert(provider)
        if (rawApiKey.isNotBlank()) {
            addApiKey(id, "Primary Key", rawApiKey, isDefault = true)
        }
        return provider
    }

    suspend fun deleteCustomProvider(providerId: String) {
        db.providerDao().deleteCustomById(providerId)
    }

    suspend fun addApiKey(providerId: String, label: String, rawKey: String, isDefault: Boolean = false) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return
        val encrypted = keyStore.encrypt(trimmed)
        val masked = keyStore.maskKey(trimmed)
        val existing = db.apiKeyDao().getEnabledForProvider(providerId)
        val makeDefault = isDefault || existing.isEmpty()
        val keyId = UUID.randomUUID().toString()
        db.apiKeyDao().upsert(
            ApiKeyEntity(
                id = keyId,
                providerId = providerId,
                label = label.trim().ifBlank { "API Key" },
                encryptedValue = encrypted,
                maskedPreview = masked,
                isEnabled = true,
                isDefault = makeDefault,
                connectionStatus = ConnectionStatus.CONFIGURED.name
            )
        )
        if (makeDefault) {
            db.apiKeyDao().setDefaultKey(providerId, keyId)
        }
        val provider = db.providerDao().getById(providerId)
        if (provider != null && provider.connectionStatus == ConnectionStatus.UNCONFIGURED.name) {
            db.providerDao().upsert(provider.copy(connectionStatus = ConnectionStatus.CONFIGURED.name))
        }
    }

    suspend fun toggleApiKey(key: ApiKeyEntity, enabled: Boolean) {
        db.apiKeyDao().upsert(key.copy(isEnabled = enabled))
    }

    suspend fun setDefaultApiKey(providerId: String, keyId: String) {
        db.apiKeyDao().setDefaultKey(providerId, keyId)
    }

    suspend fun deleteApiKey(keyId: String) {
        db.apiKeyDao().deleteById(keyId)
    }

    suspend fun testProviderConnection(provider: ProviderEntity): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = provider.baseUrl.trim().trimEnd('/')
            require(base.startsWith("http://") || base.startsWith("https://")) {
                "Invalid endpoint URL: must start with http:// or https://"
            }
            val keys = db.apiKeyDao().getEnabledForProvider(provider.id)
            val rawKey = keys.firstOrNull()?.let { keyStore.decrypt(it.encryptedValue) }.orEmpty()
            if (!provider.isLocal && rawKey.isBlank()) {
                error("Add at least one enabled API key before testing connection.")
            }

            val protocol = runCatching { ApiProtocol.valueOf(provider.protocol) }.getOrDefault(ApiProtocol.OPENAI_CHAT_COMPLETIONS)
            val reqBuilder = Request.Builder()
            when (protocol) {
                ApiProtocol.ANTHROPIC_MESSAGES -> {
                    reqBuilder.url("$base/v1/models")
                        .addHeader("x-api-key", rawKey)
                        .addHeader("anthropic-version", "2023-06-01")
                }
                ApiProtocol.GOOGLE_GEMINI -> {
                    reqBuilder.url("$base/v1beta/models?key=$rawKey")
                }
                ApiProtocol.OLLAMA_LOCAL -> {
                    reqBuilder.url("$base/api/tags")
                }
                else -> {
                    reqBuilder.url("$base/models")
                        .addHeader("Authorization", "Bearer $rawKey")
                }
            }

            httpClient.newCall(reqBuilder.get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val code = response.code
                    val status = when (code) {
                        401, 403 -> "Authentication failed (HTTP $code). Verify your API key."
                        429 -> "Rate limited or quota exceeded (HTTP 429)."
                        404 -> "Endpoint reached, but models route returned 404. Verify Base URL."
                        else -> "Provider returned HTTP $code."
                    }
                    db.providerDao().upsert(
                        provider.copy(
                            connectionStatus = if (code == 429) ConnectionStatus.RATE_LIMITED.name else ConnectionStatus.ERROR.name,
                            lastTestedAt = System.currentTimeMillis()
                        )
                    )
                    error(status)
                }
                db.providerDao().upsert(
                    provider.copy(
                        connectionStatus = ConnectionStatus.CONNECTED.name,
                        lastTestedAt = System.currentTimeMillis()
                    )
                )
                "Connected successfully (HTTP ${response.code})"
            }
        }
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

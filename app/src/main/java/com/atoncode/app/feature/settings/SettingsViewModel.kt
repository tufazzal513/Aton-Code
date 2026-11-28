package com.atoncode.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.core.database.CustomCommandEntity
import com.atoncode.app.core.database.McpServerEntity
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.PermissionRuleEntity
import com.atoncode.app.core.database.ProviderConnectionEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.database.SkillEntity
import com.atoncode.app.data.preferences.UserPreferences
import com.atoncode.app.data.preferences.UserPreferencesRepository
import com.atoncode.app.data.repository.AtonRepository
import com.atoncode.app.domain.model.AgentMode
import com.atoncode.app.domain.model.PermissionCategory
import com.atoncode.app.domain.model.PermissionDecision
import com.atoncode.app.domain.model.PermissionMode
import com.atoncode.app.domain.model.ReasoningEffort
import com.atoncode.app.domain.model.TerminalApprovalMode
import com.atoncode.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val providers: List<ProviderEntity> = emptyList(),
    val apiKeys: List<ApiKeyMetadataEntity> = emptyList(),
    val models: List<ModelEntity> = emptyList(),
    val providerConnections: List<ProviderConnectionEntity> = emptyList(),
    val permissionRules: List<PermissionRuleEntity> = emptyList(),
    val customCommands: List<CustomCommandEntity> = emptyList(),
    val skills: List<SkillEntity> = emptyList(),
    val mcpServers: List<McpServerEntity> = emptyList(),
    val isTestingConnection: Boolean = false,
    val statusMessage: String? = null
)

class SettingsViewModel(
    private val repository: AtonRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val asyncState = MutableStateFlow(Pair<Boolean, String?>(false, null))

    private val configFlows = combine(
        preferencesRepository.preferencesFlow,
        repository.providers,
        repository.allApiKeys,
        repository.allModels,
        repository.providerConnections
    ) { prefs, providers, keys, models, connections ->
        ConfigBundle(prefs, providers, keys, models, connections)
    }

    private val toolFlows = combine(
        repository.permissionRules,
        repository.customCommands,
        repository.skills,
        repository.mcpServers,
        asyncState
    ) { rules, cmds, skills, mcp, async ->
        ToolBundle(rules, cmds, skills, mcp, async.first, async.second)
    }

    val uiState: StateFlow<SettingsUiState> = combine(configFlows, toolFlows) { cfg, tools ->
        SettingsUiState(
            preferences = cfg.prefs,
            providers = cfg.providers,
            apiKeys = cfg.keys,
            models = cfg.models,
            providerConnections = cfg.connections,
            permissionRules = tools.rules,
            customCommands = tools.cmds,
            skills = tools.skills,
            mcpServers = tools.mcp,
            isTestingConnection = tools.isTesting,
            statusMessage = tools.statusMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState()
    )

    private data class ConfigBundle(
        val prefs: UserPreferences,
        val providers: List<ProviderEntity>,
        val keys: List<ApiKeyMetadataEntity>,
        val models: List<ModelEntity>,
        val connections: List<ProviderConnectionEntity>
    )

    private data class ToolBundle(
        val rules: List<PermissionRuleEntity>,
        val cmds: List<CustomCommandEntity>,
        val skills: List<SkillEntity>,
        val mcp: List<McpServerEntity>,
        val isTesting: Boolean,
        val statusMessage: String?
    )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setDefaultAgentMode(mode: AgentMode) {
        viewModelScope.launch { preferencesRepository.setDefaultAgentMode(mode) }
    }

    fun setReasoningEffort(effort: ReasoningEffort) {
        viewModelScope.launch { preferencesRepository.setReasoningEffort(effort) }
    }

    fun setMaxIterations(iterations: Int) {
        viewModelScope.launch { preferencesRepository.setMaxAgentIterations(iterations) }
    }

    fun setContextCompactionLimit(limit: Int) {
        viewModelScope.launch { preferencesRepository.setContextCompactionLimit(limit) }
    }

    fun setAutoKeyFallback(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoKeyFallback(enabled) }
    }

    fun setBackgroundWorkEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setBackgroundWorkEnabled(enabled) }
    }

    fun setBackgroundNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setBackgroundNotificationsEnabled(enabled) }
    }

    fun setWebSearchConfig(enabled: Boolean, provider: String, apiUrl: String) {
        viewModelScope.launch {
            preferencesRepository.setWebSearchConfig(enabled, provider, apiUrl)
            asyncState.value = asyncState.value.copy(second = "Web search settings saved")
        }
    }

    fun setDefaultProviderAndModel(providerId: String, modelId: String) {
        viewModelScope.launch {
            preferencesRepository.setDefaultProviderAndModel(providerId, modelId)
            if (modelId.isNotBlank()) {
                repository.addManualModel(providerId, modelId, setAsDefault = true)
            }
            asyncState.value = asyncState.value.copy(second = "Default model updated")
        }
    }

    fun testDefaultProviderConnection() {
        val state = uiState.value
        val provider = state.providers.firstOrNull { it.id == state.preferences.defaultProviderId }
            ?: state.providers.firstOrNull()
        if (provider == null) {
            asyncState.value = false to "No provider configured yet."
            return
        }
        viewModelScope.launch {
            asyncState.value = true to null
            repository.testProviderConnection(provider, state.preferences.autoKeyFallback).fold(
                onSuccess = { msg -> asyncState.value = false to "${provider.name}: $msg" },
                onFailure = { err -> asyncState.value = false to "${provider.name}: ${err.message ?: "Connection failed"}" }
            )
        }
    }

    fun setPermissionMode(mode: PermissionMode) {
        viewModelScope.launch {
            preferencesRepository.setPermissionMode(mode)
            asyncState.value = asyncState.value.copy(second = "Permission mode: ${mode.label}")
        }
    }

    fun updatePermissionRule(category: PermissionCategory, scope: String, decision: PermissionDecision) {
        viewModelScope.launch {
            repository.upsertPermissionRule(
                PermissionRuleEntity(
                    id = "${scope.lowercase()}_${category.name.lowercase()}",
                    category = category.name,
                    scope = scope,
                    decision = decision.name
                )
            )
        }
    }

    fun saveTerminalSettings(
        defaultWorkingDir: String,
        approvalMode: TerminalApprovalMode,
        timeoutSeconds: Int,
        outputLineLimit: Int,
        fontSizeSp: Int,
        historyEnabled: Boolean,
        autoScroll: Boolean
    ) {
        viewModelScope.launch {
            val trimmedDir = defaultWorkingDir.trim()
            if (trimmedDir.isNotEmpty()) {
                val validation = repository.terminalEngine.validateCustomDefaultDirectory(trimmedDir)
                if (validation.isFailure) {
                    asyncState.value = asyncState.value.copy(
                        second = validation.exceptionOrNull()?.message ?: "Invalid terminal working directory"
                    )
                    return@launch
                }
            }
            preferencesRepository.setTerminalDefaultWorkingDir(trimmedDir)
            preferencesRepository.setTerminalApprovalMode(approvalMode)
            preferencesRepository.setTerminalTimeoutSeconds(timeoutSeconds)
            preferencesRepository.setTerminalOutputLineLimit(outputLineLimit)
            preferencesRepository.setTerminalFontSizeSp(fontSizeSp)
            preferencesRepository.setTerminalHistoryEnabled(historyEnabled)
            preferencesRepository.setTerminalAutoScroll(autoScroll)
            asyncState.value = asyncState.value.copy(second = "Terminal settings saved")
        }
    }

    fun resetTerminalDefaults() {
        viewModelScope.launch {
            preferencesRepository.setTerminalDefaultWorkingDir("")
            preferencesRepository.setTerminalApprovalMode(TerminalApprovalMode.ASK_EVERY_TIME)
            preferencesRepository.setTerminalTimeoutSeconds(30)
            preferencesRepository.setTerminalOutputLineLimit(1000)
            preferencesRepository.setTerminalFontSizeSp(13)
            preferencesRepository.setTerminalHistoryEnabled(true)
            preferencesRepository.setTerminalAutoScroll(true)
            asyncState.value = asyncState.value.copy(second = "Terminal settings reset to defaults")
        }
    }

    fun defaultTerminalWorkspacePath(): String =
        repository.terminalEngine.defaultWorkspaceDir().absolutePath

    fun saveCustomCommand(id: String?, name: String, description: String, instructions: String, enabled: Boolean) {
        viewModelScope.launch {
            val cleanName = name.trim().let { if (it.startsWith("/")) it else "/$it" }
            repository.upsertCustomCommand(
                CustomCommandEntity(
                    id = id ?: "cmd_${UUID.randomUUID().toString().take(8)}",
                    name = cleanName,
                    description = description.trim(),
                    promptInstructions = instructions.trim(),
                    isEnabled = enabled
                )
            )
        }
    }

    fun deleteCustomCommand(id: String) {
        viewModelScope.launch { repository.deleteCustomCommand(id) }
    }

    fun saveSkill(id: String?, name: String, description: String, instructions: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.upsertSkill(
                SkillEntity(
                    id = id ?: "skill_${UUID.randomUUID().toString().take(8)}",
                    name = name.trim(),
                    description = description.trim(),
                    instructions = instructions.trim(),
                    isEnabled = enabled
                )
            )
        }
    }

    fun deleteSkill(id: String) {
        viewModelScope.launch { repository.deleteSkill(id) }
    }

    fun saveMcpServer(id: String?, name: String, endpoint: String, authHeader: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.upsertMcpServer(
                McpServerEntity(
                    id = id ?: "mcp_${UUID.randomUUID().toString().take(8)}",
                    name = name.trim(),
                    endpoint = endpoint.trim(),
                    transport = "HTTP_SSE",
                    authHeader = authHeader.trim(),
                    isEnabled = enabled
                )
            )
        }
    }

    fun deleteMcpServer(id: String) {
        viewModelScope.launch { repository.deleteMcpServer(id) }
    }

    fun clearSessionHistory() {
        viewModelScope.launch {
            repository.clearAllSessions()
            asyncState.value = asyncState.value.copy(second = "All session history cleared")
        }
    }

    fun exportWorkspaceJson(): String {
        val s = uiState.value
        return buildString {
            appendLine("{")
            appendLine("  \"app\": \"ATON CODE\",")
            appendLine("  \"themeMode\": \"${s.preferences.themeMode.name}\",")
            appendLine("  \"defaultAgentMode\": \"${s.preferences.defaultAgentMode.name}\",")
            appendLine("  \"providersConfigured\": ${s.providers.count { it.connectionStatus != "UNCONFIGURED" }},")
            appendLine("  \"apiKeysConfigured\": ${s.apiKeys.size},")
            appendLine("  \"modelsCached\": ${s.models.size},")
            appendLine("  \"customCommandsCount\": ${s.customCommands.size},")
            appendLine("  \"skillsCount\": ${s.skills.size},")
            appendLine("  \"mcpServersCount\": ${s.mcpServers.size}")
            appendLine("}")
        }
    }

    fun clearStatusMessage() {
        asyncState.value = asyncState.value.copy(second = null)
    }

    class Factory(
        private val repository: AtonRepository,
        private val preferencesRepository: UserPreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(repository, preferencesRepository) as T
        }
    }
}

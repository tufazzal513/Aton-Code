package com.atoncode.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atoncode.app.core.database.ApiKeyEntity
import com.atoncode.app.core.database.CustomCommandEntity
import com.atoncode.app.core.database.McpServerEntity
import com.atoncode.app.core.database.PermissionRuleEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.database.SkillEntity
import com.atoncode.app.data.preferences.UserPreferences
import com.atoncode.app.data.preferences.UserPreferencesRepository
import com.atoncode.app.data.repository.AtonRepository
import com.atoncode.app.domain.model.AgentMode
import com.atoncode.app.domain.model.PermissionCategory
import com.atoncode.app.domain.model.PermissionDecision
import com.atoncode.app.domain.model.ReasoningEffort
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
    val apiKeys: List<ApiKeyEntity> = emptyList(),
    val permissionRules: List<PermissionRuleEntity> = emptyList(),
    val customCommands: List<CustomCommandEntity> = emptyList(),
    val skills: List<SkillEntity> = emptyList(),
    val mcpServers: List<McpServerEntity> = emptyList(),
    val statusMessage: String? = null
)

class SettingsViewModel(
    private val repository: AtonRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.preferencesFlow,
        repository.providers,
        repository.allApiKeys,
        repository.permissionRules,
        repository.customCommands,
        repository.skills,
        repository.mcpServers,
        statusMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        SettingsUiState(
            preferences = values[0] as UserPreferences,
            providers = values[1] as List<ProviderEntity>,
            apiKeys = values[2] as List<ApiKeyEntity>,
            permissionRules = values[3] as List<PermissionRuleEntity>,
            customCommands = values[4] as List<CustomCommandEntity>,
            skills = values[5] as List<SkillEntity>,
            mcpServers = values[6] as List<McpServerEntity>,
            statusMessage = values[7] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState()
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
            statusMessage.value = "Web search settings saved"
        }
    }

    fun setDefaultProviderAndModel(providerId: String, modelId: String) {
        viewModelScope.launch {
            preferencesRepository.setDefaultProviderAndModel(providerId, modelId)
            statusMessage.value = "Default model updated"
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
            statusMessage.value = "All session history cleared"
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
            appendLine("  \"customCommandsCount\": ${s.customCommands.size},")
            appendLine("  \"skillsCount\": ${s.skills.size},")
            appendLine("  \"mcpServersCount\": ${s.mcpServers.size}")
            appendLine("}")
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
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

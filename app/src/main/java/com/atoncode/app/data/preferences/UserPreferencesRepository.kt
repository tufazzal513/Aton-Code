package com.atoncode.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.atoncode.app.domain.model.AgentMode
import com.atoncode.app.domain.model.ContextStrategy
import com.atoncode.app.domain.model.PermissionMode
import com.atoncode.app.domain.model.ReasoningEffort
import com.atoncode.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.atonDataStore: DataStore<Preferences> by preferencesDataStore(name = "aton_preferences")

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val defaultAgentMode: AgentMode = AgentMode.BUILD,
    val reasoningEffort: ReasoningEffort = ReasoningEffort.MEDIUM,
    val maxAgentIterations: Int = 15,
    val autoKeyFallback: Boolean = true,
    val backgroundWorkEnabled: Boolean = true,
    val backgroundNotificationsEnabled: Boolean = true,
    val webSearchEnabled: Boolean = false,
    val webSearchProvider: String = "Tavily",
    val webSearchApiUrl: String = "https://api.tavily.com/search",
    val defaultProviderId: String = "anthropic",
    val defaultModelId: String = "",
    val contextCompactionLimit: Int = 24,
    val contextStrategy: ContextStrategy = ContextStrategy.SLIDING_WINDOW,
    val permissionMode: PermissionMode = PermissionMode.ASK_EVERY_TIME
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DEFAULT_AGENT_MODE = stringPreferencesKey("default_agent_mode")
        val REASONING_EFFORT = stringPreferencesKey("reasoning_effort")
        val MAX_ITERATIONS = intPreferencesKey("max_agent_iterations")
        val AUTO_KEY_FALLBACK = booleanPreferencesKey("auto_key_fallback")
        val BACKGROUND_WORK = booleanPreferencesKey("background_work_enabled")
        val BACKGROUND_NOTIFICATIONS = booleanPreferencesKey("background_notifications")
        val WEB_SEARCH_ENABLED = booleanPreferencesKey("web_search_enabled")
        val WEB_SEARCH_PROVIDER = stringPreferencesKey("web_search_provider")
        val WEB_SEARCH_API_URL = stringPreferencesKey("web_search_api_url")
        val DEFAULT_PROVIDER_ID = stringPreferencesKey("default_provider_id")
        val DEFAULT_MODEL_ID = stringPreferencesKey("default_model_id")
        val CONTEXT_LIMIT = intPreferencesKey("context_compaction_limit")
        val CONTEXT_STRATEGY = stringPreferencesKey("context_strategy")
        val PERMISSION_MODE = stringPreferencesKey("permission_mode")
    }

    val preferencesFlow: Flow<UserPreferences> = context.atonDataStore.data.map { prefs ->
        UserPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            defaultAgentMode = prefs[Keys.DEFAULT_AGENT_MODE]?.let { runCatching { AgentMode.valueOf(it) }.getOrNull() } ?: AgentMode.BUILD,
            reasoningEffort = prefs[Keys.REASONING_EFFORT]?.let { runCatching { ReasoningEffort.valueOf(it) }.getOrNull() } ?: ReasoningEffort.MEDIUM,
            maxAgentIterations = prefs[Keys.MAX_ITERATIONS] ?: 15,
            autoKeyFallback = prefs[Keys.AUTO_KEY_FALLBACK] ?: true,
            backgroundWorkEnabled = prefs[Keys.BACKGROUND_WORK] ?: true,
            backgroundNotificationsEnabled = prefs[Keys.BACKGROUND_NOTIFICATIONS] ?: true,
            webSearchEnabled = prefs[Keys.WEB_SEARCH_ENABLED] ?: false,
            webSearchProvider = prefs[Keys.WEB_SEARCH_PROVIDER] ?: "Tavily",
            webSearchApiUrl = prefs[Keys.WEB_SEARCH_API_URL] ?: "https://api.tavily.com/search",
            defaultProviderId = prefs[Keys.DEFAULT_PROVIDER_ID] ?: "anthropic",
            defaultModelId = prefs[Keys.DEFAULT_MODEL_ID] ?: "",
            contextCompactionLimit = prefs[Keys.CONTEXT_LIMIT] ?: 24,
            contextStrategy = prefs[Keys.CONTEXT_STRATEGY]?.let { runCatching { ContextStrategy.valueOf(it) }.getOrNull() } ?: ContextStrategy.SLIDING_WINDOW,
            permissionMode = prefs[Keys.PERMISSION_MODE]?.let { runCatching { PermissionMode.valueOf(it) }.getOrNull() } ?: PermissionMode.ASK_EVERY_TIME
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.atonDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDefaultAgentMode(mode: AgentMode) {
        context.atonDataStore.edit { it[Keys.DEFAULT_AGENT_MODE] = mode.name }
    }

    suspend fun setReasoningEffort(effort: ReasoningEffort) {
        context.atonDataStore.edit { it[Keys.REASONING_EFFORT] = effort.name }
    }

    suspend fun setMaxAgentIterations(iterations: Int) {
        context.atonDataStore.edit { it[Keys.MAX_ITERATIONS] = iterations.coerceIn(1, 50) }
    }

    suspend fun setAutoKeyFallback(enabled: Boolean) {
        context.atonDataStore.edit { it[Keys.AUTO_KEY_FALLBACK] = enabled }
    }

    suspend fun setBackgroundWorkEnabled(enabled: Boolean) {
        context.atonDataStore.edit { it[Keys.BACKGROUND_WORK] = enabled }
    }

    suspend fun setBackgroundNotificationsEnabled(enabled: Boolean) {
        context.atonDataStore.edit { it[Keys.BACKGROUND_NOTIFICATIONS] = enabled }
    }

    suspend fun setWebSearchConfig(enabled: Boolean, provider: String, apiUrl: String) {
        context.atonDataStore.edit {
            it[Keys.WEB_SEARCH_ENABLED] = enabled
            it[Keys.WEB_SEARCH_PROVIDER] = provider
            it[Keys.WEB_SEARCH_API_URL] = apiUrl
        }
    }

    suspend fun setDefaultProviderAndModel(providerId: String, modelId: String) {
        context.atonDataStore.edit {
            it[Keys.DEFAULT_PROVIDER_ID] = providerId
            it[Keys.DEFAULT_MODEL_ID] = modelId
        }
    }

    suspend fun setContextCompactionLimit(limit: Int) {
        context.atonDataStore.edit { it[Keys.CONTEXT_LIMIT] = limit.coerceIn(4, 100) }
    }

    suspend fun setContextStrategy(strategy: ContextStrategy) {
        context.atonDataStore.edit { it[Keys.CONTEXT_STRATEGY] = strategy.name }
    }

    suspend fun setPermissionMode(mode: PermissionMode) {
        context.atonDataStore.edit { it[Keys.PERMISSION_MODE] = mode.name }
    }
}

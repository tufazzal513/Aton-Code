package com.atoncode.app.feature.sessions

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.ProjectEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.database.SessionEntity
import com.atoncode.app.data.preferences.UserPreferences
import com.atoncode.app.data.preferences.UserPreferencesRepository
import com.atoncode.app.data.repository.AtonRepository
import com.atoncode.app.domain.model.AgentMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SessionsUiState(
    val sessions: List<SessionEntity> = emptyList(),
    val projects: List<ProjectEntity> = emptyList(),
    val providers: List<ProviderEntity> = emptyList(),
    val apiKeys: List<ApiKeyMetadataEntity> = emptyList(),
    val models: List<ModelEntity> = emptyList(),
    val preferences: UserPreferences = UserPreferences(),
    val searchQuery: String = ""
)

class SessionsViewModel(
    private val repository: AtonRepository,
    preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")

    private val coreDataFlow = combine(
        repository.sessions,
        repository.projects,
        repository.providers,
        repository.allApiKeys,
        repository.allModels
    ) { sessions, projects, providers, keys, models ->
        SessionDataBundle(sessions, projects, providers, keys, models)
    }

    val uiState: StateFlow<SessionsUiState> = combine(
        coreDataFlow,
        preferencesRepository.preferencesFlow,
        searchQuery
    ) { data, prefs, query ->
        val filtered = if (query.isBlank()) {
            data.sessions
        } else {
            val q = query.trim().lowercase()
            data.sessions.filter {
                it.title.lowercase().contains(q) ||
                    (it.projectName?.lowercase()?.contains(q) == true) ||
                    it.providerId.lowercase().contains(q) ||
                    it.modelId.lowercase().contains(q)
            }
        }
        SessionsUiState(
            sessions = filtered,
            projects = data.projects,
            providers = data.providers,
            apiKeys = data.keys,
            models = data.models,
            preferences = prefs,
            searchQuery = query
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SessionsUiState()
    )

    private data class SessionDataBundle(
        val sessions: List<SessionEntity>,
        val projects: List<ProjectEntity>,
        val providers: List<ProviderEntity>,
        val keys: List<ApiKeyMetadataEntity>,
        val models: List<ModelEntity>
    )

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun startNewSession(
        title: String,
        existingProject: ProjectEntity?,
        newFolderUri: Uri?,
        newProjectName: String,
        providerId: String,
        modelId: String,
        preferredApiKeyId: String?,
        agentMode: AgentMode,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            val resolvedProject = when {
                newFolderUri != null -> repository.registerSafProject(newFolderUri, newProjectName)
                existingProject != null -> {
                    repository.touchProject(existingProject.id)
                    existingProject
                }
                else -> null
            }
            val session = repository.createSession(
                title = title,
                project = resolvedProject,
                providerId = providerId,
                modelId = modelId,
                agentMode = agentMode,
                preferredApiKeyId = preferredApiKeyId
            )
            onCreated(session.id)
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameSession(sessionId, newTitle)
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            repository.deleteSession(sessionId)
        }
    }

    class Factory(
        private val repository: AtonRepository,
        private val preferencesRepository: UserPreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SessionsViewModel(repository, preferencesRepository) as T
        }
    }
}

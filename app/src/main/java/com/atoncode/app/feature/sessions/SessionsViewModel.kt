package com.atoncode.app.feature.sessions

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
    val preferences: UserPreferences = UserPreferences(),
    val searchQuery: String = ""
)

class SessionsViewModel(
    private val repository: AtonRepository,
    preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")

    val uiState: StateFlow<SessionsUiState> = combine(
        repository.sessions,
        repository.projects,
        repository.providers,
        preferencesRepository.preferencesFlow,
        searchQuery
    ) { sessions, projects, providers, prefs, query ->
        val filtered = if (query.isBlank()) {
            sessions
        } else {
            val q = query.trim().lowercase()
            sessions.filter {
                it.title.lowercase().contains(q) ||
                    (it.projectName?.lowercase()?.contains(q) == true) ||
                    it.providerId.lowercase().contains(q) ||
                    it.modelId.lowercase().contains(q)
            }
        }
        SessionsUiState(
            sessions = filtered,
            projects = projects,
            providers = providers,
            preferences = prefs,
            searchQuery = query
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SessionsUiState()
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
                agentMode = agentMode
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

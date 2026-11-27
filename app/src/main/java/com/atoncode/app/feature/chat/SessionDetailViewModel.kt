package com.atoncode.app.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atoncode.app.core.database.CustomCommandEntity
import com.atoncode.app.core.database.MessageEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.database.SessionEntity
import com.atoncode.app.core.database.ToolExecutionEntity
import com.atoncode.app.data.repository.AtonRepository
import com.atoncode.app.domain.model.AgentMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SessionDetailUiState(
    val session: SessionEntity? = null,
    val messages: List<MessageEntity> = emptyList(),
    val toolExecutions: List<ToolExecutionEntity> = emptyList(),
    val providers: List<ProviderEntity> = emptyList(),
    val commands: List<CustomCommandEntity> = emptyList()
)

class SessionDetailViewModel(
    private val sessionId: String,
    private val repository: AtonRepository
) : ViewModel() {

    val uiState: StateFlow<SessionDetailUiState> = combine(
        repository.observeSession(sessionId),
        repository.observeMessages(sessionId),
        repository.observeToolExecutions(sessionId),
        repository.providers,
        repository.customCommands
    ) { session, messages, tools, providers, commands ->
        SessionDetailUiState(
            session = session,
            messages = messages,
            toolExecutions = tools,
            providers = providers,
            commands = commands.filter { it.isEnabled }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SessionDetailUiState()
    )

    fun sendPrompt(promptText: String) {
        val trimmed = promptText.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.appendUserMessageAndCheckProvider(sessionId, trimmed)
        }
    }

    fun setAgentMode(mode: AgentMode) {
        viewModelScope.launch {
            repository.updateSessionAgentMode(sessionId, mode)
        }
    }

    fun setProviderAndModel(providerId: String, modelId: String) {
        viewModelScope.launch {
            repository.updateSessionProviderModel(sessionId, providerId, modelId)
        }
    }

    class Factory(
        private val sessionId: String,
        private val repository: AtonRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SessionDetailViewModel(sessionId, repository) as T
        }
    }
}

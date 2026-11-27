package com.atoncode.app.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atoncode.app.core.ai.TokenUsage
import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.core.database.CustomCommandEntity
import com.atoncode.app.core.database.MessageEntity
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.database.SessionEntity
import com.atoncode.app.core.database.ToolExecutionEntity
import com.atoncode.app.data.preferences.UserPreferencesRepository
import com.atoncode.app.data.repository.AtonRepository
import com.atoncode.app.data.repository.SessionStreamUpdate
import com.atoncode.app.domain.model.AgentMode
import kotlinx.coroutines.Job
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
    val providers: List<ProviderEntity> = emptyList(),
    val apiKeys: List<ApiKeyMetadataEntity> = emptyList(),
    val models: List<ModelEntity> = emptyList(),
    val commands: List<CustomCommandEntity> = emptyList(),
    val isStreaming: Boolean = false,
    val streamingText: String = "",
    val fallbackNotice: String? = null,
    val liveUsage: TokenUsage? = null
)

private data class StreamingRuntimeState(
    val isStreaming: Boolean = false,
    val streamingText: String = "",
    val fallbackNotice: String? = null,
    val liveUsage: TokenUsage? = null
)

class SessionDetailViewModel(
    private val sessionId: String,
    private val repository: AtonRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val streamingState = MutableStateFlow(StreamingRuntimeState())
    private var activeStreamJob: Job? = null

    private val sessionBundle = combine(
        repository.observeSession(sessionId),
        repository.observeMessages(sessionId),
        repository.observeToolExecutions(sessionId)
    ) { session, messages, tools ->
        Triple(session, messages, tools)
    }

    private val configBundle = combine(
        repository.providers,
        repository.allApiKeys,
        repository.allModels,
        repository.customCommands
    ) { providers, keys, models, commands ->
        ConfigBundle(providers, keys, models, commands.filter { it.isEnabled })
    }

    val uiState: StateFlow<SessionDetailUiState> = combine(
        sessionBundle,
        configBundle,
        streamingState
    ) { sessTriple, cfg, stream ->
        SessionDetailUiState(
            session = sessTriple.first,
            messages = sessTriple.second,
            toolExecutions = sessTriple.third,
            providers = cfg.providers,
            apiKeys = cfg.keys,
            models = cfg.models,
            commands = cfg.commands,
            isStreaming = stream.isStreaming,
            streamingText = stream.streamingText,
            fallbackNotice = stream.fallbackNotice,
            liveUsage = stream.liveUsage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SessionDetailUiState()
    )

    private data class ConfigBundle(
        val providers: List<ProviderEntity>,
        val keys: List<ApiKeyMetadataEntity>,
        val models: List<ModelEntity>,
        val commands: List<CustomCommandEntity>
    )

    fun sendPrompt(promptText: String) {
        val trimmed = promptText.trim()
        if (trimmed.isEmpty() || streamingState.value.isStreaming) return
        activeStreamJob?.cancel()
        activeStreamJob = viewModelScope.launch {
            val autoFallback = preferencesRepository.preferencesFlow.first().autoKeyFallback
            streamingState.value = StreamingRuntimeState(isStreaming = true, streamingText = "", fallbackNotice = null, liveUsage = null)
            repository.streamSessionReply(
                sessionId = sessionId,
                content = trimmed,
                autoFallbackEnabled = autoFallback
            ).collect { update ->
                when (update) {
                    is SessionStreamUpdate.FallbackNotice -> {
                        streamingState.value = streamingState.value.copy(fallbackNotice = update.message)
                    }
                    is SessionStreamUpdate.StreamingText -> {
                        streamingState.value = streamingState.value.copy(streamingText = update.partialText)
                    }
                    is SessionStreamUpdate.UsageReported -> {
                        streamingState.value = streamingState.value.copy(liveUsage = update.usage)
                    }
                    is SessionStreamUpdate.Finished -> {
                        streamingState.value = streamingState.value.copy(
                            isStreaming = false,
                            streamingText = "",
                            liveUsage = update.usage ?: streamingState.value.liveUsage
                        )
                    }
                    is SessionStreamUpdate.Failed -> {
                        streamingState.value = streamingState.value.copy(isStreaming = false, streamingText = "")
                    }
                }
            }
            streamingState.value = streamingState.value.copy(isStreaming = false, streamingText = "")
        }
    }

    fun stopStreaming() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        streamingState.value = streamingState.value.copy(isStreaming = false, streamingText = "")
    }

    fun dismissFallbackNotice() {
        streamingState.value = streamingState.value.copy(fallbackNotice = null)
    }

    fun setAgentMode(mode: AgentMode) {
        viewModelScope.launch {
            repository.updateSessionAgentMode(sessionId, mode)
        }
    }

    fun setProviderAndModel(providerId: String, modelId: String, preferredApiKeyId: String? = null) {
        viewModelScope.launch {
            repository.updateSessionProviderModel(sessionId, providerId, modelId, preferredApiKeyId)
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

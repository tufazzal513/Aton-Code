package com.atoncode.app.feature.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.atoncode.app.core.database.ApiKeyEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.data.repository.AtonRepository
import com.atoncode.app.domain.model.ApiProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProvidersListUiState(
    val providers: List<ProviderEntity> = emptyList(),
    val keyCounts: Map<String, Int> = emptyMap(),
    val searchQuery: String = ""
)

class ProvidersViewModel(
    private val repository: AtonRepository
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")

    val uiState: StateFlow<ProvidersListUiState> = combine(
        repository.providers,
        repository.allApiKeys,
        searchQuery
    ) { providers, keys, query ->
        val filtered = if (query.isBlank()) providers else {
            val q = query.trim().lowercase()
            providers.filter {
                it.name.lowercase().contains(q) ||
                    it.category.lowercase().contains(q) ||
                    it.baseUrl.lowercase().contains(q)
            }
        }
        val counts = keys.groupBy { it.providerId }.mapValues { it.value.size }
        ProvidersListUiState(providers = filtered, keyCounts = counts, searchQuery = query)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ProvidersListUiState()
    )

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun createCustomProvider(
        name: String,
        endpoint: String,
        protocol: ApiProtocol,
        modelId: String,
        apiKey: String,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            val created = repository.createCustomProvider(name, endpoint, protocol, modelId, apiKey)
            onCreated(created.id)
        }
    }

    class Factory(private val repository: AtonRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ProvidersViewModel(repository) as T
        }
    }
}

data class ProviderDetailUiState(
    val provider: ProviderEntity? = null,
    val keys: List<ApiKeyEntity> = emptyList(),
    val isTesting: Boolean = false,
    val testMessage: String? = null,
    val testSuccess: Boolean? = null
)

class ProviderDetailViewModel(
    private val providerId: String,
    private val repository: AtonRepository
) : ViewModel() {

    private val _testState = MutableStateFlow(Triple<Boolean, String?, Boolean?>(false, null, null))

    val uiState: StateFlow<ProviderDetailUiState> = combine(
        repository.observeProvider(providerId),
        repository.observeKeysForProvider(providerId),
        _testState
    ) { provider, keys, testTriple ->
        ProviderDetailUiState(
            provider = provider,
            keys = keys,
            isTesting = testTriple.first,
            testMessage = testTriple.second,
            testSuccess = testTriple.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ProviderDetailUiState()
    )

    fun saveProviderConfig(
        name: String,
        baseUrl: String,
        defaultModelId: String,
        customModelId: String,
        protocol: ApiProtocol,
        isEnabled: Boolean
    ) {
        val current = uiState.value.provider ?: return
        viewModelScope.launch {
            repository.saveProvider(
                current.copy(
                    name = name.trim().ifBlank { current.name },
                    baseUrl = baseUrl.trim().trimEnd('/'),
                    defaultModelId = defaultModelId.trim(),
                    customModelId = customModelId.trim(),
                    protocol = protocol.name,
                    isEnabled = isEnabled
                )
            )
        }
    }

    fun addApiKey(label: String, rawKey: String, makeDefault: Boolean) {
        viewModelScope.launch {
            repository.addApiKey(providerId, label, rawKey, makeDefault)
        }
    }

    fun toggleKey(key: ApiKeyEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.toggleApiKey(key, enabled)
        }
    }

    fun setDefaultKey(keyId: String) {
        viewModelScope.launch {
            repository.setDefaultApiKey(providerId, keyId)
        }
    }

    fun deleteKey(keyId: String) {
        viewModelScope.launch {
            repository.deleteApiKey(keyId)
        }
    }

    fun testConnection() {
        val provider = uiState.value.provider ?: return
        viewModelScope.launch {
            _testState.value = Triple(true, null, null)
            val result = repository.testProviderConnection(provider)
            result.fold(
                onSuccess = { msg -> _testState.value = Triple(false, msg, true) },
                onFailure = { err -> _testState.value = Triple(false, err.message ?: "Connection failed", false) }
            )
        }
    }

    fun deleteCustomProvider(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteCustomProvider(providerId)
            onDeleted()
        }
    }

    class Factory(
        private val providerId: String,
        private val repository: AtonRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ProviderDetailViewModel(providerId, repository) as T
        }
    }
}

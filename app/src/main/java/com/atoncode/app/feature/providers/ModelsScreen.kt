package com.atoncode.app.feature.providers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.ui.components.EmptyState
import com.atoncode.app.core.ui.components.PrimaryButton
import com.atoncode.app.core.ui.components.SecondaryButton
import com.atoncode.app.core.ui.theme.LocalAtonColors
import com.atoncode.app.data.preferences.UserPreferencesRepository
import com.atoncode.app.data.repository.AtonRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModelsUiState(
    val providers: List<ProviderEntity> = emptyList(),
    val selectedProvider: ProviderEntity? = null,
    val models: List<ModelEntity> = emptyList(),
    val searchQuery: String = "",
    val isDiscovering: Boolean = false,
    val statusMessage: String? = null,
    val statusSuccess: Boolean? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class ModelsViewModel(
    initialProviderId: String?,
    private val repository: AtonRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val selectedProviderId = MutableStateFlow(initialProviderId ?: "anthropic")
    private val searchQuery = MutableStateFlow("")
    private val discoveryState = MutableStateFlow(Triple<Boolean, String?, Boolean?>(false, null, null))

    private val modelsForSelected = selectedProviderId.flatMapLatest { pid ->
        repository.observeModelsForProvider(pid)
    }

    val uiState: StateFlow<ModelsUiState> = combine(
        repository.providers,
        selectedProviderId,
        modelsForSelected,
        searchQuery,
        discoveryState
    ) { providers, pid, models, query, disc ->
        val selected = providers.firstOrNull { it.id == pid } ?: providers.firstOrNull()
        val filtered = if (query.isBlank()) models else {
            val q = query.trim().lowercase()
            models.filter {
                it.modelId.lowercase().contains(q) || it.displayName.lowercase().contains(q)
            }
        }
        ModelsUiState(
            providers = providers,
            selectedProvider = selected,
            models = filtered,
            searchQuery = query,
            isDiscovering = disc.first,
            statusMessage = disc.second,
            statusSuccess = disc.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ModelsUiState()
    )

    fun selectProvider(providerId: String) {
        selectedProviderId.value = providerId
        discoveryState.value = Triple(false, null, null)
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun discoverModels() {
        val provider = uiState.value.selectedProvider ?: return
        viewModelScope.launch {
            discoveryState.value = Triple(true, null, null)
            repository.discoverModels(provider.id).fold(
                onSuccess = { list ->
                    discoveryState.value = Triple(
                        false,
                        if (list.isEmpty()) "Connected, but provider returned 0 models. Add a model ID manually."
                        else "Discovered ${list.size} model(s) from ${provider.name}.",
                        true
                    )
                },
                onFailure = { err ->
                    discoveryState.value = Triple(false, err.message ?: "Model discovery failed.", false)
                }
            )
        }
    }

    fun addManualModel(modelId: String, setAsDefault: Boolean) {
        val provider = uiState.value.selectedProvider ?: return
        val clean = modelId.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            repository.addManualModel(provider.id, clean, setAsDefault = setAsDefault)
            if (setAsDefault) {
                preferencesRepository.setDefaultProviderAndModel(provider.id, clean)
            }
            discoveryState.value = Triple(false, "Saved model '$clean'.", true)
        }
    }

    fun setDefaultModel(modelId: String) {
        val provider = uiState.value.selectedProvider ?: return
        viewModelScope.launch {
            repository.setDefaultModelForProvider(provider.id, modelId)
            preferencesRepository.setDefaultProviderAndModel(provider.id, modelId)
            discoveryState.value = Triple(false, "Default model set to $modelId.", true)
        }
    }

    class Factory(
        private val initialProviderId: String?,
        private val repository: AtonRepository,
        private val preferencesRepository: UserPreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ModelsViewModel(initialProviderId, repository, preferencesRepository) as T
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    viewModel: ModelsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val provider = uiState.selectedProvider
    var showAddManualDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text("Models", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = provider?.name ?: "Select Provider",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { showAddManualDialog = true },
                        modifier = Modifier.testTag("add_manual_model_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Manual")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                uiState.providers.forEach { p ->
                    FilterChip(
                        selected = p.id == provider?.id,
                        onClick = { viewModel.selectProvider(p.id) },
                        label = { Text(p.name) },
                        modifier = Modifier.testTag("models_provider_chip_${p.id}")
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = viewModel::updateSearchQuery,
                    placeholder = { Text("Filter models…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("models_search_input")
                )
                SecondaryButton(
                    text = if (uiState.isDiscovering) "Loading…" else "Discover",
                    enabled = !uiState.isDiscovering && provider != null,
                    onClick = viewModel::discoverModels,
                    leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    testTag = "discover_models_button"
                )
            }

            if (uiState.isDiscovering) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            uiState.statusMessage?.let { msg ->
                val isOk = uiState.statusSuccess == true
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isOk) LocalAtonColors.current.successContainer else MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isOk) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (isOk) LocalAtonColors.current.success else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOk) LocalAtonColors.current.success else MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            if (provider != null && !provider.supportsModelDiscovery) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${provider.name} does not expose a live model discovery endpoint. Tap '+ Manual' to enter an exact model ID.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (uiState.models.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "No models cached for ${provider?.name ?: "provider"}",
                        subtitle = "Tap Discover to fetch live models from the provider API, or tap Manual to enter a model ID.",
                        actionLabel = "Add Model ID",
                        onAction = { showAddManualDialog = true }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(uiState.models, key = { it.id }) { model ->
                        val isDefault = model.isDefault || model.modelId == provider?.defaultModelId
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isDefault) MaterialTheme.colorScheme.primary else LocalAtonColors.current.subtleBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("model_card_${model.modelId}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = model.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = model.modelId,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    if (isDefault) {
                                        Surface(
                                            shape = MaterialTheme.shapes.extraSmall,
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "Default",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    } else {
                                        TextButton(
                                            onClick = { viewModel.setDefaultModel(model.modelId) },
                                            modifier = Modifier.testTag("set_default_model_${model.modelId}")
                                        ) {
                                            Text("Set Default")
                                        }
                                    }
                                }

                                val badges = buildList {
                                    if (model.supportsText) add("Text")
                                    if (model.supportsStreaming == true) add("Streaming")
                                    if (model.supportsImageInput == true) add("Vision")
                                    if (model.supportsToolCalling == true) add("Tools")
                                    if (model.supportsStructuredOutput == true) add("JSON")
                                    model.contextWindow?.let { ctx ->
                                        add(if (ctx >= 1000) "${ctx / 1000}K ctx" else "$ctx ctx")
                                    }
                                    if (model.isCustom) add("Manual")
                                }
                                if (badges.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        badges.forEach { badge ->
                                            Surface(
                                                shape = MaterialTheme.shapes.extraSmall,
                                                color = MaterialTheme.colorScheme.surfaceVariant
                                            ) {
                                                Text(
                                                    text = badge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddManualDialog) {
        var modelIdInput by remember { mutableStateOf("") }
        var makeDefault by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showAddManualDialog = false },
            title = { Text("Add Model ID") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = modelIdInput,
                        onValueChange = { modelIdInput = it },
                        label = { Text("Model identifier") },
                        placeholder = { Text("e.g. gpt-4o, claude-sonnet-4-20250514") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_model_id_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Set as default model", style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.material3.Switch(
                            checked = makeDefault,
                            onCheckedChange = { makeDefault = it }
                        )
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showAddManualDialog = false }) { Text("Cancel") } },
            confirmButton = {
                PrimaryButton(
                    text = "Save",
                    enabled = modelIdInput.isNotBlank(),
                    testTag = "confirm_manual_model_button",
                    onClick = {
                        viewModel.addManualModel(modelIdInput, makeDefault)
                        showAddManualDialog = false
                    }
                )
            }
        )
    }
}

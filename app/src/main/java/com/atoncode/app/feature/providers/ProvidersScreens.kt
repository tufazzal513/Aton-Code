package com.atoncode.app.feature.providers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atoncode.app.core.ui.components.PrimaryButton
import com.atoncode.app.core.ui.components.ProviderCard
import com.atoncode.app.core.ui.components.SecondaryButton
import com.atoncode.app.core.ui.components.SettingsCard
import com.atoncode.app.core.ui.theme.LocalAtonColors
import com.atoncode.app.domain.model.ApiProtocol

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvidersListScreen(
    viewModel: ProvidersViewModel,
    onBack: () -> Unit,
    onOpenProvider: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showCustomDialog by remember { mutableStateOf(false) }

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
                title = { Text("AI Providers", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    TextButton(
                        onClick = { showCustomDialog = true },
                        modifier = Modifier.testTag("add_custom_provider_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Custom")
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
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text("Search Anthropic, OpenAI, Gemini, Ollama…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("providers_search_input")
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.providers, key = { it.id }) { provider ->
                    ProviderCard(
                        provider = provider,
                        keyCount = uiState.keyCounts[provider.id] ?: 0,
                        onClick = { onOpenProvider(provider.id) }
                    )
                }
            }
        }
    }

    if (showCustomDialog) {
        CustomProviderDialog(
            onDismiss = { showCustomDialog = false },
            onCreate = { name, endpoint, protocol, modelId, apiKey ->
                showCustomDialog = false
                viewModel.createCustomProvider(name, endpoint, protocol, modelId, apiKey) { newId ->
                    onOpenProvider(newId)
                }
            }
        )
    }
}

@Composable
private fun CustomProviderDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, endpoint: String, protocol: ApiProtocol, modelId: String, apiKey: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("https://") }
    var protocol by remember { mutableStateOf(ApiProtocol.OPENAI_CHAT_COMPLETIONS) }
    var modelId by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }

    val supportedProtocols = listOf(
        ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        ApiProtocol.OPENAI_RESPONSES,
        ApiProtocol.ANTHROPIC_MESSAGES
    )

    val endpointValid = endpoint.startsWith("http://") || endpoint.startsWith("https://")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Custom Provider") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Provider name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("API endpoint URL") },
                    isError = endpoint.isNotBlank() && !endpointValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Protocol", style = MaterialTheme.typography.titleSmall)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    supportedProtocols.forEach { p ->
                        FilterChip(
                            selected = protocol == p,
                            onClick = { protocol = p },
                            label = { Text(p.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text("Model identifier") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API key (encrypted on device)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            PrimaryButton(
                text = "Save",
                enabled = name.isNotBlank() && endpointValid,
                onClick = { onCreate(name, endpoint, protocol, modelId, apiKey) }
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderDetailScreen(
    viewModel: ProviderDetailViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val provider = uiState.provider

    var name by remember(provider?.id) { mutableStateOf(provider?.name.orEmpty()) }
    var baseUrl by remember(provider?.id) { mutableStateOf(provider?.baseUrl.orEmpty()) }
    var defaultModel by remember(provider?.id) { mutableStateOf(provider?.defaultModelId.orEmpty()) }
    var customModel by remember(provider?.id) { mutableStateOf(provider?.customModelId.orEmpty()) }
    var isEnabled by remember(provider?.id) { mutableStateOf(provider?.isEnabled ?: true) }
    var protocol by remember(provider?.id) {
        mutableStateOf(
            runCatching { ApiProtocol.valueOf(provider?.protocol.orEmpty()) }
                .getOrDefault(ApiProtocol.OPENAI_CHAT_COMPLETIONS)
        )
    }

    LaunchedEffect(provider?.id) {
        if (provider != null) {
            name = provider.name
            baseUrl = provider.baseUrl
            defaultModel = provider.defaultModelId
            customModel = provider.customModelId
            isEnabled = provider.isEnabled
            protocol = runCatching { ApiProtocol.valueOf(provider.protocol) }
                .getOrDefault(ApiProtocol.OPENAI_CHAT_COMPLETIONS)
        }
    }

    var showAddKeyDialog by remember { mutableStateOf(false) }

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
                        Text(provider?.name ?: "Provider", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = provider?.connectionStatus ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (provider?.isCustom == true) {
                        IconButton(onClick = { viewModel.deleteCustomProvider(onBack) }) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Delete custom provider",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                SettingsCard(title = "Connection & Protocol") {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable provider", style = MaterialTheme.typography.titleSmall)
                            Switch(checked = isEnabled, onCheckedChange = { isEnabled = it })
                        }
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Provider name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("API Base URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = defaultModel,
                            onValueChange = { defaultModel = it },
                            label = { Text("Default model ID") },
                            placeholder = { Text("Exact model ID from provider") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = customModel,
                            onValueChange = { customModel = it },
                            label = { Text("Custom model ID (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Protocol: ${protocol.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (provider?.isLocal == true) {
                            Text(
                                text = "Local server note: Your phone and model server must share network connectivity (LAN or loopback tunnel). Inference runs on the server, not on-device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SecondaryButton(
                                text = if (uiState.isTesting) "Testing…" else "Test Connection",
                                enabled = !uiState.isTesting,
                                onClick = {
                                    viewModel.saveProviderConfig(name, baseUrl, defaultModel, customModel, protocol, isEnabled)
                                    viewModel.testConnection()
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "test_provider_connection_button"
                            )
                            PrimaryButton(
                                text = "Save",
                                onClick = {
                                    viewModel.saveProviderConfig(name, baseUrl, defaultModel, customModel, protocol, isEnabled)
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "save_provider_button"
                            )
                        }

                        uiState.testMessage?.let { msg ->
                            val isOk = uiState.testSuccess == true
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (isOk) LocalAtonColors.current.successContainer else MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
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
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "API KEYS (KEYSTORE ENCRYPTED)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = { showAddKeyDialog = true },
                        modifier = Modifier.testTag("add_api_key_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Key")
                    }
                }
            }

            if (uiState.keys.isEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, LocalAtonColors.current.subtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (provider?.isLocal == true) {
                                "Optional for local servers unless authentication is enabled."
                            } else {
                                "No API keys added yet. Keys are encrypted with Android Keystore AES-256-GCM and sent directly to ${provider?.name ?: "the provider"}."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(uiState.keys, key = { it.id }) { key ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, LocalAtonColors.current.subtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Key,
                                contentDescription = null,
                                tint = if (key.isEnabled) MaterialTheme.colorScheme.primary else LocalAtonColors.current.mutedText,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = key.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${key.maskedPreview} • ${if (key.isDefault) "Default" else "Fallback"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { viewModel.setDefaultKey(key.id) }) {
                                Icon(
                                    imageVector = if (key.isDefault) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = "Set default key",
                                    tint = if (key.isDefault) LocalAtonColors.current.warning else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = key.isEnabled,
                                onCheckedChange = { viewModel.toggleKey(key, it) }
                            )
                            IconButton(onClick = { viewModel.deleteKey(key.id) }) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Delete key",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddKeyDialog) {
        var label by remember { mutableStateOf("Primary Key") }
        var rawKey by remember { mutableStateOf("") }
        var makeDefault by remember { mutableStateOf(uiState.keys.isEmpty()) }

        AlertDialog(
            onDismissRequest = { showAddKeyDialog = false },
            title = { Text("Add Encrypted API Key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Key label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = rawKey,
                        onValueChange = { rawKey = it },
                        label = { Text("API key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_api_key_value_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Set as default key", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = makeDefault, onCheckedChange = { makeDefault = it })
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showAddKeyDialog = false }) { Text("Cancel") } },
            confirmButton = {
                PrimaryButton(
                    text = "Save Key",
                    enabled = rawKey.isNotBlank(),
                    testTag = "confirm_save_api_key",
                    onClick = {
                        viewModel.addApiKey(label, rawKey, makeDefault)
                        showAddKeyDialog = false
                    }
                )
            }
        )
    }
}

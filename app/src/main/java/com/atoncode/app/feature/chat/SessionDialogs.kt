package com.atoncode.app.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.ui.theme.LocalAtonColors
import com.atoncode.app.domain.model.AgentMode

@Composable
fun AgentModePickerDialog(
    currentMode: AgentMode,
    onSelectMode: (AgentMode) -> Unit,
    onDismiss: () -> Unit
) {
    var agentSearch by remember { mutableStateOf("") }
    val filteredModes = AgentMode.entries.filter {
        agentSearch.isBlank() ||
            it.label.contains(agentSearch, ignoreCase = true) ||
            it.description.contains(agentSearch, ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Agent Mode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = agentSearch,
                    onValueChange = { agentSearch = it },
                    placeholder = { Text("Filter agents…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                filteredModes.forEach { mode ->
                    val selected = mode == currentMode
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectMode(mode)
                                onDismiss()
                            },
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else LocalAtonColors.current.subtleBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (mode == AgentMode.PLAN) Icons.Rounded.Description else Icons.Rounded.Code,
                                contentDescription = null,
                                tint = if (mode == AgentMode.PLAN) LocalAtonColors.current.planAccent else MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.padding(start = 10.dp))
                            Column {
                                Text(mode.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun ProviderModelPickerDialog(
    providers: List<ProviderEntity>,
    apiKeys: List<ApiKeyMetadataEntity>,
    models: List<ModelEntity>,
    initialProviderId: String,
    initialModelId: String,
    initialPreferredKeyId: String?,
    onOpenModels: (String) -> Unit,
    onApply: (providerId: String, modelId: String, preferredApiKeyId: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedProviderId by remember { mutableStateOf(initialProviderId) }
    var customModelInput by remember { mutableStateOf(initialModelId) }
    var selectedKeyId by remember { mutableStateOf(initialPreferredKeyId) }

    val providerKeys = remember(apiKeys, selectedProviderId) {
        apiKeys.filter { it.providerId == selectedProviderId && it.isEnabled }
    }
    val providerModels = remember(models, selectedProviderId) {
        models.filter { it.providerId == selectedProviderId }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Provider, Key & Model") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(providers, key = { it.id }) { p ->
                        val isSelected = p.id == selectedProviderId
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedProviderId = p.id
                                    selectedKeyId = null
                                    val fallbackModel = p.customModelId.ifBlank { p.defaultModelId }
                                    if (fallbackModel.isNotBlank()) {
                                        customModelInput = fallbackModel
                                    }
                                },
                            shape = MaterialTheme.shapes.small,
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(p.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    p.connectionStatus,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (providerKeys.isNotEmpty()) {
                    Text("API Key Selection", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedKeyId == null,
                            onClick = { selectedKeyId = null },
                            label = { Text("Auto / Default") }
                        )
                        providerKeys.forEach { k ->
                            FilterChip(
                                selected = selectedKeyId == k.id,
                                onClick = { selectedKeyId = k.id },
                                label = { Text("${k.label} (${k.maskedPreview})") }
                            )
                        }
                    }
                }

                if (providerModels.isNotEmpty()) {
                    Text("Available Models", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        providerModels.take(12).forEach { m ->
                            FilterChip(
                                selected = customModelInput == m.modelId,
                                onClick = { customModelInput = m.modelId },
                                label = { Text(m.modelId) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = customModelInput,
                    onValueChange = { customModelInput = it },
                    label = { Text("Model ID") },
                    placeholder = { Text("Enter exact provider model ID") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_model_input")
                )
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenModels(selectedProviderId)
                    }
                ) { Text("Discover") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onApply(selectedProviderId, customModelInput.trim(), selectedKeyId)
                    onDismiss()
                },
                modifier = Modifier.testTag("apply_session_model_button")
            ) { Text("Apply") }
        }
    )
}

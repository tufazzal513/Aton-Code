package com.atoncode.app.feature.sessions

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.FolderOpen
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.core.database.ModelEntity
import com.atoncode.app.core.database.ProjectEntity
import com.atoncode.app.core.database.ProviderEntity
import com.atoncode.app.core.ui.components.PrimaryButton
import com.atoncode.app.core.ui.components.SecondaryButton
import com.atoncode.app.core.ui.theme.LocalAtonColors
import com.atoncode.app.domain.model.AgentMode

private enum class ProjectBindingChoice { EXISTING, NEW_FOLDER, NO_PROJECT }

@Composable
fun NewSessionDialog(
    projects: List<ProjectEntity>,
    providers: List<ProviderEntity>,
    apiKeys: List<ApiKeyMetadataEntity>,
    models: List<ModelEntity>,
    defaultProviderId: String,
    defaultModelId: String,
    defaultAgentMode: AgentMode,
    onDismiss: () -> Unit,
    onStart: (
        title: String,
        existingProject: ProjectEntity?,
        newFolderUri: Uri?,
        newProjectName: String,
        providerId: String,
        modelId: String,
        preferredApiKeyId: String?,
        agentMode: AgentMode
    ) -> Unit
) {
    var choice by remember {
        mutableStateOf(if (projects.isNotEmpty()) ProjectBindingChoice.EXISTING else ProjectBindingChoice.NEW_FOLDER)
    }
    var selectedProject by remember { mutableStateOf(projects.firstOrNull()) }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var projectName by remember { mutableStateOf("") }
    var sessionTitle by remember { mutableStateOf("") }
    var agentMode by remember { mutableStateOf(defaultAgentMode) }

    val enabledProviders = remember(providers) { providers.filter { it.isEnabled }.ifEmpty { providers } }
    var selectedProviderId by remember { mutableStateOf(defaultProviderId) }
    val selectedProvider = enabledProviders.firstOrNull { it.id == selectedProviderId } ?: enabledProviders.firstOrNull()
    var modelInput by remember {
        mutableStateOf(
            defaultModelId.ifBlank {
                selectedProvider?.customModelId?.ifBlank { selectedProvider.defaultModelId }.orEmpty()
            }
        )
    }
    var selectedKeyId by remember { mutableStateOf<String?>(null) }

    val providerKeys = remember(apiKeys, selectedProviderId) {
        apiKeys.filter { it.providerId == selectedProviderId && it.isEnabled }
    }
    val providerModels = remember(models, selectedProviderId) {
        models.filter { it.providerId == selectedProviderId }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            pickedUri = uri
            if (projectName.isBlank()) {
                projectName = uri.lastPathSegment
                    ?.substringAfterLast(':')
                    ?.substringAfterLast('/')
                    ?: "New Project"
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Coding Session", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = sessionTitle,
                    onValueChange = { sessionTitle = it },
                    label = { Text("Session title (optional)") },
                    placeholder = { Text("e.g. Fix auth token refresh") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_session_title_input")
                )

                Text("Project Workspace", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (projects.isNotEmpty()) {
                        FilterChip(
                            selected = choice == ProjectBindingChoice.EXISTING,
                            onClick = { choice = ProjectBindingChoice.EXISTING },
                            label = { Text("Existing") }
                        )
                    }
                    FilterChip(
                        selected = choice == ProjectBindingChoice.NEW_FOLDER,
                        onClick = { choice = ProjectBindingChoice.NEW_FOLDER },
                        label = { Text("Folder") }
                    )
                    FilterChip(
                        selected = choice == ProjectBindingChoice.NO_PROJECT,
                        onClick = { choice = ProjectBindingChoice.NO_PROJECT },
                        label = { Text("No Project") }
                    )
                }

                when (choice) {
                    ProjectBindingChoice.EXISTING -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            projects.take(4).forEach { project ->
                                val isSelected = selectedProject?.id == project.id
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedProject = project },
                                    shape = MaterialTheme.shapes.small,
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) MaterialTheme.colorScheme.primary else LocalAtonColors.current.subtleBorder
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Rounded.FolderOpen,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = project.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                    ProjectBindingChoice.NEW_FOLDER -> {
                        OutlinedTextField(
                            value = projectName,
                            onValueChange = { projectName = it },
                            label = { Text("Project name") },
                            placeholder = { Text("MyProject") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SecondaryButton(
                            text = if (pickedUri == null) "Select Project Directory (SAF)" else "Folder Selected ✓",
                            onClick = { folderPicker.launch(null) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "select_project_directory_button",
                            leadingIcon = {
                                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        )
                    }
                    ProjectBindingChoice.NO_PROJECT -> {
                        Text(
                            text = "Start a standalone AI session without linking a local folder.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text("AI Provider", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    enabledProviders.forEach { p ->
                        FilterChip(
                            selected = p.id == selectedProviderId,
                            onClick = {
                                selectedProviderId = p.id
                                selectedKeyId = null
                                modelInput = p.customModelId.ifBlank { p.defaultModelId }
                            },
                            label = { Text(p.name) }
                        )
                    }
                }

                if (providerKeys.isNotEmpty()) {
                    Text("API Key", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedKeyId == null,
                            onClick = { selectedKeyId = null },
                            label = { Text("Auto (Default + Fallback)") }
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
                    Text("Saved / Discovered Models", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        providerModels.take(10).forEach { m ->
                            FilterChip(
                                selected = modelInput == m.modelId,
                                onClick = { modelInput = m.modelId },
                                label = { Text(m.modelId) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = modelInput,
                    onValueChange = { modelInput = it },
                    label = { Text("Model ID") },
                    placeholder = { Text("Enter exact provider model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Agent Mode", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgentMode.entries.forEach { mode ->
                        FilterChip(
                            selected = agentMode == mode,
                            onClick = { agentMode = mode },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("new_session_mode_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("new_session_cancel")
            ) {
                Text("Cancel")
            }
        },
        confirmButton = {
            val canStart = when (choice) {
                ProjectBindingChoice.EXISTING -> selectedProject != null
                ProjectBindingChoice.NEW_FOLDER -> pickedUri != null
                ProjectBindingChoice.NO_PROJECT -> true
            }
            PrimaryButton(
                text = "Start",
                enabled = canStart,
                testTag = "new_session_start",
                onClick = {
                    onStart(
                        sessionTitle,
                        if (choice == ProjectBindingChoice.EXISTING) selectedProject else null,
                        if (choice == ProjectBindingChoice.NEW_FOLDER) pickedUri else null,
                        projectName,
                        selectedProviderId,
                        modelInput.trim(),
                        selectedKeyId,
                        agentMode
                    )
                }
            )
        }
    )
}

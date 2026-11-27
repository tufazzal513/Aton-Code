package com.atoncode.app.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atoncode.app.core.ui.components.AtonLogoMark
import com.atoncode.app.core.ui.components.ChatMessage
import com.atoncode.app.core.ui.components.ModelSelector
import com.atoncode.app.core.ui.components.SecondaryButton
import com.atoncode.app.core.ui.components.ToolExecutionCard
import com.atoncode.app.core.ui.theme.LocalAtonColors
import com.atoncode.app.domain.model.AgentMode

private val SuggestedPrompts = listOf(
    "Explain this project." to "Map the architecture, modules, and entry points.",
    "Find and fix bugs." to "Scan code paths for defects and edge cases.",
    "Add features." to "Design and implement a new feature cleanly.",
    "Review my code." to "Audit correctness, readability, and security.",
    "Build something new." to "Scaffold a new component or module from scratch."
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    viewModel: SessionDetailViewModel,
    onBack: () -> Unit,
    onOpenProviders: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val session = uiState.session
    var inputText by remember { mutableStateOf("") }
    var showAgentSheet by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }

    val currentMode = runCatching {
        AgentMode.valueOf(session?.agentMode ?: AgentMode.BUILD.name)
    }.getOrDefault(AgentMode.BUILD)

    val providerName = uiState.providers
        .firstOrNull { it.id == session?.providerId }
        ?.name ?: (session?.providerId ?: "Provider")

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("session_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = session?.title ?: "Session",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = session?.projectName ?: "No project linked",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    val atonColors = LocalAtonColors.current
                    val isPlan = currentMode == AgentMode.PLAN
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (isPlan) atonColors.planContainer else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { showAgentSheet = true }
                            .testTag("agent_mode_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isPlan) Icons.Rounded.Psychology else Icons.Rounded.Build,
                                contentDescription = null,
                                tint = if (isPlan) atonColors.planAccent else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = currentMode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isPlan) atonColors.planAccent else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                if (inputText.startsWith("/") && uiState.commands.isNotEmpty()) {
                    val matches = uiState.commands.filter {
                        it.name.contains(inputText.trim(), ignoreCase = true)
                    }
                    if (matches.isNotEmpty()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, LocalAtonColors.current.subtleBorder)
                        ) {
                            Column {
                                matches.take(5).forEach { cmd ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { inputText = "${cmd.name} " }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = cmd.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = cmd.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModelSelector(
                        providerName = providerName,
                        modelId = session?.modelId.orEmpty(),
                        onClick = { showModelPicker = true }
                    )
                    TextButton(onClick = onOpenProviders) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "Configure providers",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("API Keys", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("Ask ATON CODE or type / for commands…") },
                        maxLines = 5,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_prompt_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (inputText.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(enabled = inputText.isNotBlank()) {
                                viewModel.sendPrompt(inputText)
                                inputText = ""
                            }
                            .testTag("chat_send_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Send prompt",
                                tint = if (inputText.isNotBlank()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        if (uiState.messages.isEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    AtonLogoMark(size = 56.dp)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "What do you want to build today?",
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Your AI coding agent is ready to help.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }

                items(SuggestedPrompts) { (title, desc) ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { viewModel.sendPrompt(title) }
                            .testTag("suggested_prompt_${title.lowercase().replace(" ", "_")}"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, LocalAtonColors.current.subtleBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.messages, key = { it.id }) { msg ->
                    ChatMessage(
                        message = msg,
                        onRetry = {
                            if (msg.isError) onOpenProviders()
                        }
                    )
                    if (msg.isError) {
                        Spacer(modifier = Modifier.height(6.dp))
                        SecondaryButton(
                            text = "Configure Provider API Key",
                            onClick = onOpenProviders,
                            testTag = "configure_provider_from_error"
                        )
                    }
                }
                items(uiState.toolExecutions, key = { it.id }) { exec ->
                    ToolExecutionCard(execution = exec)
                }
            }
        }
    }

    if (showAgentSheet) {
        var agentSearch by remember { mutableStateOf("") }
        val filteredModes = AgentMode.entries.filter {
            agentSearch.isBlank() ||
                it.label.contains(agentSearch, ignoreCase = true) ||
                it.description.contains(agentSearch, ignoreCase = true)
        }
        AlertDialog(
            onDismissRequest = { showAgentSheet = false },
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
                                    viewModel.setAgentMode(mode)
                                    showAgentSheet = false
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
                                Spacer(modifier = Modifier.width(10.dp))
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
            confirmButton = {
                TextButton(onClick = { showAgentSheet = false }) { Text("Close") }
            }
        )
    }

    if (showModelPicker) {
        var customModelInput by remember { mutableStateOf(session?.modelId.orEmpty()) }
        var selectedProviderId by remember { mutableStateOf(session?.providerId ?: "anthropic") }

        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            title = { Text("Provider & Model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(uiState.providers, key = { it.id }) { p ->
                            val isSelected = p.id == selectedProviderId
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedProviderId = p.id
                                        if (p.defaultModelId.isNotBlank()) {
                                            customModelInput = p.defaultModelId
                                        }
                                    },
                                shape = MaterialTheme.shapes.small,
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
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
                    OutlinedTextField(
                        value = customModelInput,
                        onValueChange = { customModelInput = it },
                        label = { Text("Model ID") },
                        placeholder = { Text("Enter exact provider model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showModelPicker = false }) { Text("Cancel") }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setProviderAndModel(selectedProviderId, customModelInput.trim())
                        showModelPicker = false
                    }
                ) { Text("Apply") }
            }
        )
    }
}

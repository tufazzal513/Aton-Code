package com.atoncode.app.feature.settings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atoncode.app.core.ui.components.SettingsCard
import com.atoncode.app.core.ui.components.SettingsItemRow
import com.atoncode.app.domain.model.ThemeMode
import java.nio.charset.StandardCharsets

private enum class ActiveSettingsDialog {
    AGENT, DEFAULT_MODEL, WEB_SEARCH, MCP, PERMISSIONS, COMMANDS, SKILLS,
    BATTERY_GUIDE, CLEAR_HISTORY, PRIVACY, LICENSES, DEVELOPER
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenProviders: () -> Unit,
    onOpenProviderDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = uiState.preferences
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var activeDialog by remember { mutableStateOf<ActiveSettingsDialog?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(viewModel.exportWorkspaceJson().toByteArray(StandardCharsets.UTF_8))
                }
            }
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val configuredProvidersCount = uiState.providers.count { it.connectionStatus != "UNCONFIGURED" }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Column {
                        Text("Settings", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "ATON CODE · Your AI. Your Code. Your Device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. PROVIDERS & API KEYS
            item {
                SettingsCard(title = "Providers & API Keys") {
                    SettingsItemRow(
                        title = "AI Providers & Custom Endpoints",
                        subtitle = "$configuredProvidersCount configured · ${uiState.providers.size} available",
                        icon = Icons.Rounded.Memory,
                        onClick = onOpenProviders,
                        testTag = "settings_providers_row"
                    )
                    SettingsItemRow(
                        title = "API Key Vault",
                        subtitle = "${uiState.apiKeys.size} Keystore-encrypted key(s) stored",
                        icon = Icons.Rounded.Key,
                        onClick = onOpenProviders
                    )
                    SettingsItemRow(
                        title = "Automatic Key Fallback",
                        subtitle = "Switch to backup key on eligible rate-limit/quota responses",
                        icon = Icons.Rounded.Tune,
                        showDivider = false,
                        trailingContent = {
                            Switch(
                                checked = prefs.autoKeyFallback,
                                onCheckedChange = viewModel::setAutoKeyFallback
                            )
                        }
                    )
                }
            }

            // 2. MODEL SETTINGS
            item {
                SettingsCard(title = "Model Settings") {
                    SettingsItemRow(
                        title = "Default Provider & Model",
                        subtitle = if (prefs.defaultModelId.isNotBlank()) "${prefs.defaultProviderId} · ${prefs.defaultModelId}" else "${prefs.defaultProviderId} (no default model set)",
                        icon = Icons.Rounded.AutoAwesome,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.DEFAULT_MODEL }
                    )
                }
            }

            // 3. AGENT SETTINGS
            item {
                SettingsCard(title = "Agent Settings") {
                    SettingsItemRow(
                        title = "Mode, Reasoning & Limits",
                        subtitle = "${prefs.defaultAgentMode.label} · Effort: ${prefs.reasoningEffort.label} · Max ${prefs.maxAgentIterations} iterations",
                        icon = Icons.Rounded.Psychology,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.AGENT }
                    )
                }
            }

            // 4. BACKGROUND WORK
            item {
                SettingsCard(title = "Background Work") {
                    SettingsItemRow(
                        title = "Foreground Task Execution",
                        subtitle = "Continue supported agent runs when screen is off",
                        icon = Icons.Rounded.Terminal,
                        trailingContent = {
                            Switch(
                                checked = prefs.backgroundWorkEnabled,
                                onCheckedChange = viewModel::setBackgroundWorkEnabled
                            )
                        }
                    )
                    SettingsItemRow(
                        title = "Persistent Task Notifications",
                        subtitle = "Show status & stop action in notification shade",
                        icon = Icons.Rounded.Notifications,
                        trailingContent = {
                            Switch(
                                checked = prefs.backgroundNotificationsEnabled,
                                onCheckedChange = viewModel::setBackgroundNotificationsEnabled
                            )
                        }
                    )
                    SettingsItemRow(
                        title = "Battery Optimization Guidance",
                        subtitle = "Understand Android background execution limits",
                        icon = Icons.Rounded.BatteryChargingFull,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.BATTERY_GUIDE }
                    )
                }
            }

            // 5. WEB SEARCH
            item {
                SettingsCard(title = "Web Search") {
                    SettingsItemRow(
                        title = "External Search Provider",
                        subtitle = if (prefs.webSearchEnabled) "${prefs.webSearchProvider} · Enabled" else "Disabled",
                        icon = Icons.Rounded.Language,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.WEB_SEARCH }
                    )
                }
            }

            // 6. MCP SERVERS
            item {
                SettingsCard(title = "MCP Servers") {
                    SettingsItemRow(
                        title = "Model Context Protocol Servers",
                        subtitle = "${uiState.mcpServers.size} server(s) configured",
                        icon = Icons.Rounded.Hub,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.MCP }
                    )
                }
            }

            // 7. PERMISSIONS
            item {
                SettingsCard(title = "Permissions") {
                    SettingsItemRow(
                        title = "Global & Project Permission Rules",
                        subtitle = "${uiState.permissionRules.size} rule(s) active",
                        icon = Icons.Rounded.Security,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.PERMISSIONS }
                    )
                }
            }

            // 8. CUSTOM COMMANDS
            item {
                SettingsCard(title = "Custom Commands") {
                    SettingsItemRow(
                        title = "Slash Commands",
                        subtitle = "${uiState.customCommands.count { it.isEnabled }} enabled (${uiState.customCommands.size} total)",
                        icon = Icons.Rounded.Code,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.COMMANDS }
                    )
                }
            }

            // 9. SKILLS
            item {
                SettingsCard(title = "Skills") {
                    SettingsItemRow(
                        title = "Reusable AI Skills",
                        subtitle = "${uiState.skills.count { it.isEnabled }} enabled",
                        icon = Icons.Rounded.AutoAwesome,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.SKILLS }
                    )
                }
            }

            // 10. APPEARANCE
            item {
                SettingsCard(title = "Appearance") {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                Icons.Rounded.DarkMode,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Theme", style = MaterialTheme.typography.titleSmall)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = prefs.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // 11. CONNECTIONS
            item {
                SettingsCard(title = "Connections") {
                    SettingsItemRow(
                        title = "Ollama Server",
                        subtitle = "Configure LAN/local Ollama endpoint & port",
                        icon = Icons.Rounded.Hub,
                        onClick = { onOpenProviderDetail("ollama") }
                    )
                    SettingsItemRow(
                        title = "LM Studio Server",
                        subtitle = "Configure OpenAI-compatible LM Studio endpoint",
                        icon = Icons.Rounded.Hub,
                        showDivider = false,
                        onClick = { onOpenProviderDetail("lmstudio") }
                    )
                }
            }

            // 12. DATA MANAGEMENT
            item {
                SettingsCard(title = "Data Management") {
                    SettingsItemRow(
                        title = "Export Workspace Summary (JSON)",
                        subtitle = "Save configuration snapshot via Storage Access Framework",
                        icon = Icons.Rounded.Download,
                        onClick = { exportLauncher.launch("aton-code-backup.json") }
                    )
                    SettingsItemRow(
                        title = "Clear Session History",
                        subtitle = "Delete all chat sessions & messages (keeps API keys & projects)",
                        icon = Icons.Rounded.DeleteForever,
                        iconTint = MaterialTheme.colorScheme.error,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.CLEAR_HISTORY }
                    )
                }
            }

            // 13. ABOUT
            item {
                SettingsCard(title = "About") {
                    SettingsItemRow(
                        title = "Application Version",
                        subtitle = "ATON CODE v1.0.0 (Native Kotlin + Jetpack Compose)",
                        icon = Icons.Rounded.Info,
                        onClick = { activeDialog = ActiveSettingsDialog.DEVELOPER }
                    )
                    SettingsItemRow(
                        title = "Privacy Policy",
                        subtitle = "Direct BYOK requests · No proxy · Local storage",
                        icon = Icons.Rounded.Policy,
                        onClick = { activeDialog = ActiveSettingsDialog.PRIVACY }
                    )
                    SettingsItemRow(
                        title = "Open-Source Licenses",
                        subtitle = "Jetpack Compose, Material 3, Room, OkHttp, Coroutines",
                        icon = Icons.Rounded.Code,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.LICENSES }
                    )
                }
            }
        }
    }

    when (activeDialog) {
        ActiveSettingsDialog.AGENT -> AgentSettingsDialog(
            prefs = prefs,
            onDismiss = { activeDialog = null },
            onSave = { mode, effort, iters, ctx ->
                viewModel.setDefaultAgentMode(mode)
                viewModel.setReasoningEffort(effort)
                viewModel.setMaxIterations(iters)
                viewModel.setContextCompactionLimit(ctx)
            }
        )
        ActiveSettingsDialog.DEFAULT_MODEL -> DefaultModelDialog(
            providers = uiState.providers,
            currentProviderId = prefs.defaultProviderId,
            currentModelId = prefs.defaultModelId,
            onDismiss = { activeDialog = null },
            onSave = viewModel::setDefaultProviderAndModel
        )
        ActiveSettingsDialog.WEB_SEARCH -> WebSearchConfigDialog(
            prefs = prefs,
            onSave = viewModel::setWebSearchConfig,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.MCP -> McpServersDialog(
            servers = uiState.mcpServers,
            onSave = viewModel::saveMcpServer,
            onDelete = viewModel::deleteMcpServer,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.PERMISSIONS -> PermissionsManagerDialog(
            rules = uiState.permissionRules,
            onUpdateRule = viewModel::updatePermissionRule,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.COMMANDS -> CustomCommandsDialog(
            commands = uiState.customCommands,
            onSave = viewModel::saveCustomCommand,
            onDelete = viewModel::deleteCustomCommand,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.SKILLS -> SkillsManagerDialog(
            skills = uiState.skills,
            onSave = viewModel::saveSkill,
            onDelete = viewModel::deleteSkill,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.BATTERY_GUIDE -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("Battery Optimization Guidance") },
            text = {
                Text("Android restricts long-running background network connections when battery optimization is enforced. For long agent loops, ATON CODE uses a Foreground Service with a persistent notification; you can optionally set battery usage to Unrestricted in Android Settings.")
            },
            dismissButton = {
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                    activeDialog = null
                }) { Text("Open Android Settings") }
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("OK") } }
        )
        ActiveSettingsDialog.CLEAR_HISTORY -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("Clear Session History?") },
            text = { Text("Deletes all AI coding sessions and chat messages. Your API keys, providers, and project folders remain intact.") },
            dismissButton = { TextButton(onClick = { activeDialog = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearSessionHistory()
                    activeDialog = null
                }) { Text("Clear All", color = MaterialTheme.colorScheme.error) }
            }
        )
        ActiveSettingsDialog.PRIVACY -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("Privacy & Security Architecture") },
            text = {
                Text("ATON CODE requires no account and routes zero traffic through an application-owned AI proxy. API keys are encrypted locally using Android Keystore AES-256-GCM. When you send a prompt, your device communicates directly with your selected AI provider, which receives the prompt and any project context or files you approve.")
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close") } }
        )
        ActiveSettingsDialog.LICENSES -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("Open-Source Licenses") },
            text = {
                Text("Built with Kotlin, Jetpack Compose, Material Design 3, AndroidX Room, DataStore, Navigation Compose, OkHttp, and Kotlinx Serialization under Apache 2.0.")
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close") } }
        )
        ActiveSettingsDialog.DEVELOPER -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("ATON CODE") },
            text = {
                Text("ATON CODE v1.0.0\nTagline: Your AI. Your Code. Your Device.\n\nNative Android AI coding agent built with Kotlin & Jetpack Compose.")
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close") } }
        )
        null -> Unit
    }
}

package com.atoncode.app.feature.settings

import android.Manifest
import android.content.Intent
import android.os.Build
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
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
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import com.atoncode.app.core.ai.ProviderCatalog
import com.atoncode.app.core.database.BackgroundTaskStatus
import com.atoncode.app.core.mcp.McpConnectionState
import com.atoncode.app.core.ui.components.SettingsCard
import com.atoncode.app.core.ui.components.SettingsItemRow
import com.atoncode.app.domain.model.ConnectionStatus
import com.atoncode.app.domain.model.ThemeMode
import java.nio.charset.StandardCharsets

private enum class ActiveSettingsDialog {
    AGENT, DEFAULT_MODEL, DIAGNOSTICS, WEB_SEARCH, MCP, PERMISSIONS, TERMINAL, COMMANDS, SKILLS,
    BACKGROUND_TASKS, BATTERY_GUIDE, CLEAR_HISTORY, PRIVACY, LICENSES, DEVELOPER
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenProviders: () -> Unit,
    onOpenProviderDetail: (String) -> Unit,
    onOpenAddProvider: (String?) -> Unit,
    onOpenModels: (String?) -> Unit,
    onOpenTerminal: () -> Unit = {},
    onOpenGitHub: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = uiState.preferences
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var activeDialog by remember { mutableStateOf<ActiveSettingsDialog?>(null) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* reflected automatically on next composition check */ }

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

    val configuredProvidersCount = uiState.providers.count { it.connectionStatus != ConnectionStatus.UNCONFIGURED.name }
    val defaultProvider = uiState.providers.firstOrNull { it.id == prefs.defaultProviderId }
    val defaultConn = uiState.providerConnections.firstOrNull { it.providerId == prefs.defaultProviderId }
    val defaultStatus = runCatching {
        ConnectionStatus.valueOf(defaultProvider?.connectionStatus ?: ConnectionStatus.UNCONFIGURED.name)
    }.getOrDefault(ConnectionStatus.UNCONFIGURED)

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
            // 1. AI PROVIDERS
            item {
                SettingsCard(title = "AI Providers") {
                    SettingsItemRow(
                        title = "Manage Providers",
                        subtitle = "$configuredProvidersCount configured · ${uiState.providers.size} available",
                        icon = Icons.Rounded.Memory,
                        onClick = onOpenProviders,
                        testTag = "settings_providers_row"
                    )
                    SettingsItemRow(
                        title = "Add Provider",
                        subtitle = "Configure a built-in provider or gateway",
                        icon = Icons.Rounded.AddCircleOutline,
                        onClick = { onOpenAddProvider(null) },
                        testTag = "settings_add_provider_row"
                    )
                    SettingsItemRow(
                        title = "Custom Provider",
                        subtitle = "Connect any OpenAI or Anthropic-compatible endpoint",
                        icon = Icons.Rounded.Tune,
                        showDivider = false,
                        onClick = { onOpenAddProvider(ProviderCatalog.CUSTOM_OPENAI_PRESET_ID) },
                        testTag = "settings_custom_provider_row"
                    )
                }
            }

            // 2. API KEYS
            item {
                SettingsCard(title = "API Keys") {
                    SettingsItemRow(
                        title = "Manage Keys",
                        subtitle = "${uiState.apiKeys.size} Keystore-encrypted key(s) stored",
                        icon = Icons.Rounded.Key,
                        onClick = onOpenProviders,
                        testTag = "settings_manage_keys_row"
                    )
                    SettingsItemRow(
                        title = "Add Key to Default Provider",
                        subtitle = "Add or test keys for ${defaultProvider?.name ?: prefs.defaultProviderId}",
                        icon = Icons.Rounded.Key,
                        onClick = { onOpenProviderDetail(defaultProvider?.id ?: prefs.defaultProviderId) },
                        testTag = "settings_add_key_row"
                    )
                    SettingsItemRow(
                        title = "Automatic Fallback",
                        subtitle = "Switch to backup key on rate limits or quota errors",
                        icon = Icons.Rounded.Tune,
                        showDivider = false,
                        trailingContent = {
                            Switch(
                                checked = prefs.autoKeyFallback,
                                onCheckedChange = viewModel::setAutoKeyFallback,
                                modifier = Modifier.testTag("settings_auto_fallback_switch")
                            )
                        }
                    )
                }
            }

            // 3. MODELS
            item {
                SettingsCard(title = "Models") {
                    SettingsItemRow(
                        title = "Default Model",
                        subtitle = if (prefs.defaultModelId.isNotBlank()) {
                            "${defaultProvider?.name ?: prefs.defaultProviderId} · ${prefs.defaultModelId}"
                        } else {
                            "${defaultProvider?.name ?: prefs.defaultProviderId} (not set)"
                        },
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = { activeDialog = ActiveSettingsDialog.DEFAULT_MODEL },
                        testTag = "settings_default_model_row"
                    )
                    SettingsItemRow(
                        title = "Model Selection & Discovery",
                        subtitle = "${uiState.models.size} cached/manual model(s) across providers",
                        icon = Icons.Rounded.AutoAwesome,
                        showDivider = false,
                        onClick = { onOpenModels(prefs.defaultProviderId) },
                        testTag = "settings_models_row"
                    )
                }
            }

            // 4. CONNECTION STATUS
            item {
                SettingsCard(title = "Connection Status") {
                    SettingsItemRow(
                        title = "Test Connection",
                        subtitle = defaultConn?.diagnosticMessage?.ifBlank { null }
                            ?: "${defaultProvider?.name ?: prefs.defaultProviderId}: ${defaultStatus.label}",
                        icon = Icons.Rounded.WifiTethering,
                        trailingContent = if (uiState.isTestingConnection) {
                            { CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp) }
                        } else null,
                        onClick = { viewModel.testDefaultProviderConnection() },
                        testTag = "settings_test_connection_row"
                    )
                    SettingsItemRow(
                        title = "Provider Diagnostics",
                        subtitle = "${uiState.providerConnections.count { it.status == ConnectionStatus.CONNECTED.name }} connected · view latency & errors",
                        icon = Icons.Rounded.Speed,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.DIAGNOSTICS },
                        testTag = "settings_diagnostics_row"
                    )
                }
            }

            // 5. AGENT SETTINGS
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

            // 6. BACKGROUND WORK
            item {
                val activeBgCount = uiState.backgroundTasks.count {
                    it.status == BackgroundTaskStatus.RUNNING || it.status == BackgroundTaskStatus.QUEUED
                }
                SettingsCard(title = "Background Work") {
                    SettingsItemRow(
                        title = "Foreground Task Execution",
                        subtitle = "Run supported agent tasks via Foreground Service (dataSync) + WorkManager",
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
                        subtitle = "Show status & Stop action in notification shade",
                        icon = Icons.Rounded.Notifications,
                        trailingContent = {
                            Switch(
                                checked = prefs.backgroundNotificationsEnabled,
                                onCheckedChange = viewModel::setBackgroundNotificationsEnabled
                            )
                        }
                    )
                    SettingsItemRow(
                        title = "Active & Recent Background Tasks",
                        subtitle = if (activeBgCount > 0) "$activeBgCount active · ${uiState.backgroundTasks.size} total" else "${uiState.backgroundTasks.size} recorded",
                        icon = Icons.Rounded.Speed,
                        onClick = { activeDialog = ActiveSettingsDialog.BACKGROUND_TASKS },
                        testTag = "settings_background_tasks_row"
                    )
                    SettingsItemRow(
                        title = "Battery Optimization Guidance",
                        subtitle = "Understand Android background execution & Doze limits",
                        icon = Icons.Rounded.BatteryChargingFull,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.BATTERY_GUIDE }
                    )
                }
            }

            // 7. WEB SEARCH
            item {
                val keyBadge = prefs.webSearchApiKeyPreview.takeIf { it.isNotBlank() }?.let { " · Key $it" }.orEmpty()
                SettingsCard(title = "Web Search") {
                    SettingsItemRow(
                        title = "External Search Provider",
                        subtitle = if (prefs.webSearchEnabled) "${prefs.webSearchProvider} · Enabled$keyBadge" else "Disabled",
                        icon = Icons.Rounded.Language,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.WEB_SEARCH },
                        testTag = "settings_web_search_row"
                    )
                }
            }

            // 8. MCP SERVERS
            item {
                val connectedMcpCount = uiState.mcpServers.count { srv ->
                    uiState.mcpSnapshots[srv.id]?.state == McpConnectionState.CONNECTED || srv.isConnected
                }
                val discoveredTotal = uiState.mcpServers.sumOf { srv ->
                    uiState.mcpSnapshots[srv.id]?.tools?.size ?: srv.discoveredToolsCount
                }
                SettingsCard(title = "MCP Servers") {
                    SettingsItemRow(
                        title = "Model Context Protocol Servers",
                        subtitle = "${uiState.mcpServers.size} configured · $connectedMcpCount connected · $discoveredTotal tool(s)",
                        icon = Icons.Rounded.Hub,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.MCP },
                        testTag = "settings_mcp_servers_row"
                    )
                }
            }

            // 8B. GITHUB CONTROL ENGINE
            item {
                SettingsCard(title = "GitHub Integration") {
                    SettingsItemRow(
                        title = "GitHub Control Center",
                        subtitle = if (prefs.githubSelectedOwner.isNotBlank() && prefs.githubSelectedRepo.isNotBlank()) {
                            "Active: ${prefs.githubSelectedOwner}/${prefs.githubSelectedRepo} (${prefs.githubSelectedBranch.ifBlank { "main" }})"
                        } else {
                            "Repositories, files, branches, commits, PRs, issues, Actions & releases"
                        },
                        icon = Icons.Rounded.Code,
                        showDivider = false,
                        onClick = onOpenGitHub,
                        testTag = "settings_github_row"
                    )
                }
            }

            // 9. PERMISSIONS
            item {
                SettingsCard(title = "Permissions") {
                    SettingsItemRow(
                        title = "Agent Permission Mode & Rules",
                        subtitle = "${prefs.permissionMode.label} · ${uiState.permissionRules.size} rule(s)",
                        icon = Icons.Rounded.Security,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.PERMISSIONS }
                    )
                }
            }

            // 9B. TERMINAL
            item {
                SettingsCard(title = "Terminal & Shell") {
                    SettingsItemRow(
                        title = "Open Native Terminal",
                        subtitle = "Launch interactive Android POSIX shell workspace",
                        icon = Icons.Rounded.Terminal,
                        onClick = onOpenTerminal,
                        testTag = "settings_open_terminal_row"
                    )
                    SettingsItemRow(
                        title = "Terminal Configuration",
                        subtitle = "${prefs.terminalApprovalMode.label} · ${prefs.terminalTimeoutSeconds}s timeout · ${prefs.terminalFontSizeSp}sp · ${prefs.terminalOutputLineLimit} lines",
                        icon = Icons.Rounded.Tune,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.TERMINAL },
                        testTag = "settings_terminal_config_row"
                    )
                }
            }

            // 10. CUSTOM COMMANDS & SKILLS
            item {
                SettingsCard(title = "Commands & Skills") {
                    SettingsItemRow(
                        title = "Slash Commands",
                        subtitle = "${uiState.customCommands.count { it.isEnabled }} enabled (${uiState.customCommands.size} total)",
                        icon = Icons.Rounded.Code,
                        onClick = { activeDialog = ActiveSettingsDialog.COMMANDS }
                    )
                    SettingsItemRow(
                        title = "Reusable AI Skills",
                        subtitle = "${uiState.skills.count { it.isEnabled }} enabled",
                        icon = Icons.Rounded.AutoAwesome,
                        showDivider = false,
                        onClick = { activeDialog = ActiveSettingsDialog.SKILLS }
                    )
                }
            }

            // 11. APPEARANCE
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

            // 12. CONNECTIONS (LOCAL SERVERS)
            item {
                SettingsCard(title = "Local Connections") {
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

            // 13. DATA MANAGEMENT & ABOUT
            item {
                SettingsCard(title = "Data & About") {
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
                        onClick = { activeDialog = ActiveSettingsDialog.CLEAR_HISTORY }
                    )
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
        ActiveSettingsDialog.DIAGNOSTICS -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("Provider Diagnostics") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (uiState.providerConnections.isEmpty()) {
                        Text(
                            "No connection tests have been run yet. Tap Test Connection in Settings or inside a provider detail screen.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        uiState.providerConnections.forEach { conn ->
                            val name = uiState.providers.firstOrNull { it.id == conn.providerId }?.name ?: conn.providerId
                            Text(
                                text = "$name (${conn.status}${conn.latencyMs?.let { ", ${it}ms" } ?: ""}): ${conn.diagnosticMessage}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close") } }
        )
        ActiveSettingsDialog.WEB_SEARCH -> WebSearchConfigDialog(
            prefs = prefs,
            isTesting = uiState.isTestingConnection,
            testStatus = uiState.webSearchTestStatus,
            onTestConnection = viewModel::testWebSearchConnection,
            onSave = viewModel::setWebSearchConfig,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.MCP -> McpServersDialog(
            servers = uiState.mcpServers,
            snapshots = uiState.mcpSnapshots,
            mcpToolRegistry = viewModel.mcpToolRegistry,
            inspectOutput = uiState.mcpInspectOutput,
            onClearInspectOutput = viewModel::clearMcpInspectOutput,
            onSave = viewModel::saveMcpServer,
            onConnect = viewModel::connectMcpServer,
            onDisconnect = viewModel::disconnectMcpServer,
            onSetToolPermission = viewModel::setMcpToolPermission,
            onReadResource = viewModel::readMcpResource,
            onPreviewPrompt = viewModel::previewMcpPrompt,
            onDelete = viewModel::deleteMcpServer,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.PERMISSIONS -> PermissionsManagerDialog(
            currentPermissionMode = prefs.permissionMode,
            rules = uiState.permissionRules,
            onUpdatePermissionMode = viewModel::setPermissionMode,
            onUpdateRule = viewModel::updatePermissionRule,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.TERMINAL -> TerminalSettingsDialog(
            prefs = prefs,
            defaultWorkspacePath = viewModel.defaultTerminalWorkspacePath(),
            onSave = viewModel::saveTerminalSettings,
            onResetDefaults = viewModel::resetTerminalDefaults,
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
            onImportMarkdown = viewModel::importSkillMarkdown,
            onDelete = viewModel::deleteSkill,
            onDismiss = { activeDialog = null }
        )
        ActiveSettingsDialog.BACKGROUND_TASKS -> BackgroundTasksDialog(
            tasks = uiState.backgroundTasks,
            hasNotificationPermission = viewModel.hasNotificationPermission(),
            onRequestNotificationPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onCancelTask = viewModel::cancelBackgroundTask,
            onClearCompleted = viewModel::clearCompletedBackgroundTasks,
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

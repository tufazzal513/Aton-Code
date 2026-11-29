package com.atoncode.app.feature.chat

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atoncode.app.core.database.MessageEntity
import com.atoncode.app.core.database.MessageStatus
import com.atoncode.app.core.ui.components.AtonLogoMark
import com.atoncode.app.core.ui.components.ToolExecutionCard
import com.atoncode.app.core.ui.components.connectionStatusColor
import com.atoncode.app.core.ui.theme.LocalAtonColors
import com.atoncode.app.domain.model.AgentMode
import com.atoncode.app.domain.model.ConnectionStatus
import kotlinx.coroutines.launch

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
    onOpenModels: (String) -> Unit,
    onOpenTerminal: (projectId: String?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val session = uiState.session
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var inputText by remember { mutableStateOf("") }
    var showAgentSheet by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showContextDialog by remember { mutableStateOf(false) }
    var showTaskHistory by remember { mutableStateOf(false) }
    var showPermissionModePicker by remember { mutableStateOf(false) }
    var promptedNotifPermission by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            viewModel.postFeedback("Notification permission denied; agent tasks still run while active in foreground.")
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachImageFromUri(context, uri)
        }
    }

    LaunchedEffect(uiState.snackbarEvent) {
        val msg = uiState.snackbarEvent ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    val currentMode = runCatching {
        AgentMode.valueOf(session?.agentMode ?: AgentMode.BUILD.name)
    }.getOrDefault(AgentMode.BUILD)

    val activeProvider = uiState.providers.firstOrNull { it.id == session?.providerId }
    val providerName = activeProvider?.name ?: (session?.providerId ?: "Provider")
    val providerStatus = runCatching {
        ConnectionStatus.valueOf(activeProvider?.connectionStatus ?: ConnectionStatus.UNCONFIGURED.name)
    }.getOrDefault(ConnectionStatus.UNCONFIGURED)

    // Track whether the user is near the bottom of the conversation list
    val isNearBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            if (totalItems == 0) true
            else {
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= totalItems - 2
            }
        }
    }

    val totalRenderableCount = uiState.messages.size + uiState.toolExecutions.size
    LaunchedEffect(uiState.messages.size, uiState.streamingText.length) {
        if (totalRenderableCount > 0 && isNearBottom) {
            val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            if (uiState.isStreaming) {
                listState.scrollToItem(lastIdx)
            } else {
                listState.animateScrollToItem(lastIdx)
            }
        }
    }

    val lastAssistantId = remember(uiState.messages) {
        uiState.messages.lastOrNull { it.role == "assistant" }?.id
    }

    val tokenUsageLine = remember(session) {
        if (session != null && (session.lastInputTokens > 0 || session.lastOutputTokens > 0 || session.totalTokensUsed > 0)) {
            "Last turn: ${session.lastInputTokens} in / ${session.lastOutputTokens} out · Session total: ${session.totalTokensUsed} tokens"
        } else {
            null
        }
    }

    val contextLabel = remember(uiState.contextStrategy, uiState.contextLimit, uiState.knownContextWindow) {
        val win = uiState.knownContextWindow?.let { " · ${it / 1000}k" }.orEmpty()
        "${uiState.contextLimit} msgs$win"
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = connectionStatusColor(providerStatus).copy(alpha = 0.2f),
                                modifier = Modifier.size(8.dp)
                            ) {}
                            val subtitle = buildString {
                                append(session?.projectName ?: "No project linked")
                                append(" · ")
                                append(providerStatus.label)
                                if (session != null && session.totalTokensUsed > 0) {
                                    append(" · ${session.totalTokensUsed} tok")
                                }
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onOpenTerminal(session?.projectId) },
                        modifier = Modifier.testTag("top_bar_terminal_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = "Open Terminal",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showContextDialog = true },
                        modifier = Modifier.testTag("top_bar_context_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Context settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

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
            ChatComposer(
                inputText = inputText,
                onInputChange = { inputText = it },
                providerName = providerName,
                modelId = session?.modelId.orEmpty(),
                isStreaming = uiState.isStreaming,
                pendingAttachments = uiState.pendingAttachments,
                imageSupport = uiState.imageSupport,
                attachmentWarning = uiState.attachmentWarning,
                fallbackNotice = uiState.fallbackNotice,
                contextLabel = contextLabel,
                tokenUsageLine = tokenUsageLine,
                commands = uiState.commands,
                onPickImage = {
                    if (uiState.imageSupport.isSupported) {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    } else {
                        viewModel.showUnsupportedImageNotice()
                    }
                },
                onRemoveAttachment = viewModel::removeAttachment,
                onDismissAttachmentWarning = viewModel::dismissAttachmentWarning,
                onDismissFallbackNotice = viewModel::dismissFallbackNotice,
                onOpenModelPicker = { showModelPicker = true },
                onOpenContextSettings = { showContextDialog = true },
                onOpenProviders = onOpenProviders,
                onSend = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !promptedNotifPermission &&
                        uiState.backgroundWorkEnabled &&
                        uiState.backgroundNotificationsEnabled &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        promptedNotifPermission = true
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    viewModel.sendPrompt(inputText)
                    inputText = ""
                },
                onStop = viewModel::stopStreaming
            )
        }
    ) { innerPadding ->
        val activeChangesCount = remember(uiState.fileChanges) {
            uiState.fileChanges.count { !it.isUndone }
        }
        val latestPlanTask = remember(uiState.agentState.latestPlanTask, uiState.agentTasks) {
            uiState.agentState.latestPlanTask ?: uiState.agentTasks.firstOrNull()
                ?.takeIf { it.status == com.atoncode.app.core.database.AgentTaskStatus.PLAN_READY && currentMode == AgentMode.PLAN }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AgentExecutionPanel(
                agentState = uiState.agentState,
                permissionMode = uiState.permissionMode,
                activeChangesCount = activeChangesCount,
                tasksCount = uiState.agentTasks.size,
                latestPlanTask = latestPlanTask,
                onStopAgent = viewModel::stopStreaming,
                onUndoLast = viewModel::undoLastFileChange,
                onOpenTaskHistory = { showTaskHistory = true },
                onOpenPermissionModePicker = { showPermissionModePicker = true },
                onApprovePlanAndBuild = viewModel::approvePlanAndExecute,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (uiState.messages.isEmpty() && !uiState.isStreaming) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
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
                            text = "Connected to $providerName${session?.modelId?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}",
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
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    uiState.activeContextNotice?.let { ctxNote ->
                        item(key = "context_window_notice") {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = ctxNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    items(uiState.messages, key = { it.id }) { msg ->
                        val msgProvider = uiState.providers.firstOrNull { it.id == msg.providerId }
                        val msgProviderName = msgProvider?.name
                        val isLiveRow = uiState.isStreaming && msg.id == uiState.streamingMessageId
                        val canContinueMsg = !uiState.isStreaming &&
                            msg.role == "assistant" &&
                            (msg.status == MessageStatus.ERROR || msg.status == MessageStatus.STOPPED) &&
                            msg.content.isNotBlank() &&
                            !(msg.isError && msg.content == msg.errorMessage) &&
                            !(msg.status == MessageStatus.STOPPED && msg.content == "Generation stopped.")
                        ChatMessageItem(
                            message = msg,
                            providerDisplayName = msgProviderName ?: providerName,
                            isLatestAssistant = msg.id == lastAssistantId,
                            isStreamingActive = uiState.isStreaming,
                            liveStreamingText = if (isLiveRow) uiState.streamingText else msg.content,
                            liveReasoningText = if (isLiveRow) uiState.streamingReasoning else "",
                            streamingStartedAtMs = if (isLiveRow) uiState.streamingStartedAtMs else null,
                            firstTokenAtMs = if (isLiveRow) uiState.firstTokenAtMs else null,
                            streamingPrefixChars = if (isLiveRow) uiState.streamingPrefixLength else 0,
                            providerBaseUrl = msgProvider?.baseUrl ?: activeProvider?.baseUrl,
                            errorElapsedSeconds = uiState.failedMessageDurationsSec[msg.id],
                            onCopied = { feedback -> viewModel.postFeedback(feedback) },
                            onRetry = if (msg.isError) {
                                { viewModel.retryMessage(msg.id) }
                            } else null,
                            onContinue = if (canContinueMsg) {
                                { viewModel.continueMessage(msg.id) }
                            } else null,
                            onRegenerate = if (msg.id == lastAssistantId && !uiState.isStreaming) {
                                { viewModel.regenerateLastResponse() }
                            } else null,
                            onDelete = { viewModel.deleteMessage(msg.id) },
                            onOpenProviders = onOpenProviders
                        )
                    }

                    if (uiState.isStreaming && uiState.messages.none { it.id == uiState.streamingMessageId }) {
                        item(key = "streaming_transient_bubble") {
                            ChatMessageItem(
                                message = MessageEntity(
                                    id = "streaming_live",
                                    sessionId = session?.id.orEmpty(),
                                    role = "assistant",
                                    content = uiState.streamingText,
                                    status = MessageStatus.STREAMING,
                                    providerId = session?.providerId,
                                    modelId = session?.modelId
                                ),
                                providerDisplayName = providerName,
                                isLatestAssistant = false,
                                isStreamingActive = true,
                                liveStreamingText = uiState.streamingText,
                                liveReasoningText = uiState.streamingReasoning,
                                streamingStartedAtMs = uiState.streamingStartedAtMs,
                                firstTokenAtMs = uiState.firstTokenAtMs,
                                providerBaseUrl = activeProvider?.baseUrl,
                                onCopied = { feedback -> viewModel.postFeedback(feedback) }
                            )
                        }
                    }

                    items(uiState.toolExecutions, key = { it.id }) { exec ->
                        ToolExecutionCard(execution = exec)
                    }
                }
            }

            // Scroll-to-bottom button when scrolled away
            androidx.compose.animation.AnimatedVisibility(
                visible = !isNearBottom && uiState.messages.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        scope.launch {
                            val target = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                            listState.animateScrollToItem(target)
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("scroll_to_bottom_fab")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Scroll to bottom"
                    )
                }
            }
        }
        }
    }

    uiState.agentState.pendingApproval?.let { req ->
        ApprovalDiffDialog(
            request = req,
            onDecision = { decision -> viewModel.resolveApproval(req.approvalId, decision) }
        )
    }

    if (showTaskHistory) {
        AgentTaskHistoryDialog(
            tasks = uiState.agentTasks,
            fileChanges = uiState.fileChanges,
            onUndoChange = viewModel::undoFileChange,
            onRollbackTask = viewModel::rollbackTask,
            onDismiss = { showTaskHistory = false }
        )
    }

    if (showPermissionModePicker) {
        PermissionModePickerDialog(
            currentMode = uiState.permissionMode,
            onSelectMode = viewModel::setPermissionMode,
            onDismiss = { showPermissionModePicker = false }
        )
    }

    if (showAgentSheet) {
        AgentModePickerDialog(
            currentMode = currentMode,
            onSelectMode = viewModel::setAgentMode,
            onDismiss = { showAgentSheet = false }
        )
    }

    if (showModelPicker) {
        ProviderModelPickerDialog(
            providers = uiState.providers,
            apiKeys = uiState.apiKeys,
            models = uiState.models,
            initialProviderId = session?.providerId ?: "anthropic",
            initialModelId = session?.modelId.orEmpty(),
            initialPreferredKeyId = session?.preferredApiKeyId,
            onOpenModels = onOpenModels,
            onApply = { pid, mid, kid -> viewModel.setProviderAndModel(pid, mid, kid) },
            onDismiss = { showModelPicker = false }
        )
    }

    if (showContextDialog) {
        ChatContextDialog(
            currentStrategy = uiState.contextStrategy,
            currentLimit = uiState.contextLimit,
            currentMaxOutputTokens = uiState.maxOutputTokens,
            currentTemperature = uiState.temperature,
            knownContextWindow = uiState.knownContextWindow,
            totalMessages = uiState.messages.size,
            isSummarizing = uiState.isSummarizing,
            onSetStrategy = viewModel::setContextStrategy,
            onSetLimit = viewModel::setContextLimit,
            onSetMaxOutputTokens = viewModel::setMaxOutputTokens,
            onSetTemperature = viewModel::setTemperature,
            onSummarizeOlder = viewModel::summarizeOlderContext,
            onDismiss = { showContextDialog = false }
        )
    }
}

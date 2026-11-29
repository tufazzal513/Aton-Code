package com.atoncode.app.feature.chat

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atoncode.app.core.database.MessageEntity
import com.atoncode.app.core.database.MessageStatus
import com.atoncode.app.core.ui.theme.LocalAtonColors
import com.example.BuildConfig
import kotlinx.coroutines.delay
import java.net.URI
import java.time.Instant
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatMessageItem(
    message: MessageEntity,
    providerDisplayName: String?,
    isLatestAssistant: Boolean,
    isStreamingActive: Boolean,
    liveStreamingText: String = "",
    liveReasoningText: String = "",
    streamingStartedAtMs: Long? = null,
    firstTokenAtMs: Long? = null,
    streamingPrefixChars: Int = 0,
    providerBaseUrl: String? = null,
    errorElapsedSeconds: Long? = null,
    onCopied: (String) -> Unit,
    onRetry: (() -> Unit)? = null,
    onContinue: (() -> Unit)? = null,
    onRegenerate: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onOpenProviders: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == "user"
    val isSystem = message.role == "system"
    val isLiveBubble = message.status == MessageStatus.STREAMING && isStreamingActive
    val displayContent = if (isLiveBubble) liveStreamingText else message.content

    val clipboard = LocalClipboardManager.current
    val atonColors = LocalAtonColors.current
    var copiedMessage by remember { mutableStateOf(false) }
    var showReasoning by remember { mutableStateOf(false) }

    LaunchedEffect(copiedMessage) {
        if (copiedMessage) {
            delay(1800)
            copiedMessage = false
        }
    }

    val formattedTime = remember(message.createdAt) {
        DateFormat.format("HH:mm", Date(message.createdAt)).toString()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat_message_${message.id}"),
        horizontalAlignment = when {
            isUser -> Alignment.End
            else -> Alignment.Start
        }
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(
                when {
                    isUser -> 0.88f
                    else -> 0.99f
                }
            ),
            shape = MaterialTheme.shapes.medium,
            color = when {
                isSystem -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                message.isError && displayContent == message.errorMessage -> MaterialTheme.colorScheme.errorContainer
                isUser -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.surface
            },
            border = BorderStroke(
                1.dp,
                when {
                    message.isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                    isLiveBubble -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    else -> atonColors.subtleBorder
                }
            )
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = when {
                                isUser -> "You"
                                isSystem -> "Context Summary"
                                else -> "ATON CODE"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isUser -> MaterialTheme.colorScheme.primary
                                isSystem -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.secondary
                            }
                        )
                        if (!isUser && !message.modelId.isNullOrBlank()) {
                            val badge = listOfNotNull(
                                providerDisplayName?.takeIf { it.isNotBlank() } ?: message.providerId,
                                message.modelId
                            ).joinToString(" · ")
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (message.status == MessageStatus.STOPPED) {
                            StatusBadge(
                                label = "Stopped",
                                icon = Icons.Rounded.PauseCircleOutline,
                                containerColor = atonColors.warningContainer,
                                contentColor = atonColors.warning
                            )
                        } else if (message.isError) {
                            StatusBadge(
                                label = "Error",
                                icon = Icons.Rounded.ErrorOutline,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        } else if (isLiveBubble) {
                            StatusBadge(
                                label = "Streaming",
                                icon = Icons.Rounded.AutoAwesome,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formattedTime,
                            style = MaterialTheme.typography.labelSmall,
                            color = atonColors.mutedText
                        )
                        if (displayContent.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(displayContent))
                                    copiedMessage = true
                                    onCopied("Message copied to clipboard")
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .testTag("copy_message_${message.id}")
                            ) {
                                Icon(
                                    imageVector = if (copiedMessage) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy message",
                                    tint = if (copiedMessage) atonColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        if (onDelete != null && !isLiveBubble) {
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .testTag("delete_message_${message.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete message",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }

                if (isLiveBubble) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (isLiveBubble && liveReasoningText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        onClick = { showReasoning = !showReasoning },
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Model reasoning",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Icon(
                                    imageVector = if (showReasoning) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            AnimatedVisibility(visible = showReasoning) {
                                Text(
                                    text = liveReasoningText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (!message.attachmentSummary.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = message.attachmentSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Body content
                if (isLiveBubble && displayContent.isBlank()) {
                    Text(
                        text = "Connecting to ${providerDisplayName ?: message.providerId ?: "provider"}…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (isUser) {
                    Text(
                        text = displayContent,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                } else {
                    val contentColor = if (message.isError && displayContent == message.errorMessage) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    MarkdownRenderer(
                        markdown = displayContent,
                        textColor = contentColor,
                        onCodeCopied = onCopied
                    )
                }

                if (isLiveBubble && streamingStartedAtMs != null) {
                    var nowMs by remember(streamingStartedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(isLiveBubble, streamingStartedAtMs) {
                        while (isLiveBubble) {
                            nowMs = System.currentTimeMillis()
                            delay(1000L)
                        }
                    }
                    val totalSec = ((nowMs - streamingStartedAtMs).coerceAtLeast(0L) / 1000L)
                    val receivedChars = (displayContent.length - streamingPrefixChars).coerceAtLeast(0)
                    val statusLine = if (firstTokenAtMs == null || receivedChars == 0) {
                        "Waiting for the model… ${totalSec}s"
                    } else {
                        val secSinceFirst = ((nowMs - firstTokenAtMs).coerceAtLeast(1000L)) / 1000.0
                        val tokPerSec = (receivedChars / 4.0) / secSinceFirst
                        String.format(Locale.US, "Writing… %ds · ≈%.1f tok/s", totalSec, tokPerSec)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = atonColors.mutedText,
                        modifier = Modifier.testTag("streaming_live_status")
                    )
                }

                // If partial text was preserved before an error occurred, render the error callout underneath
                if (message.isError && !message.errorMessage.isNullOrBlank() && displayContent != message.errorMessage) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = message.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                // Footer: actual reported usage + contextual actions
                val hasUsage = message.inputTokens != null || message.outputTokens != null || message.totalTokens != null
                val canContinue = !isUser && !isSystem &&
                    (message.status == MessageStatus.ERROR || message.status == MessageStatus.STOPPED) &&
                    message.content.isNotBlank() &&
                    !(message.isError && message.content == message.errorMessage) &&
                    !(message.status == MessageStatus.STOPPED && message.content == "Generation stopped.") &&
                    onContinue != null
                val showActionsRow = !isLiveBubble && !isUser &&
                    (hasUsage || message.isError || canContinue || (isLatestAssistant && onRegenerate != null))

                if (showActionsRow) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasUsage) {
                            val parts = buildList {
                                message.inputTokens?.let { add("${it} in") }
                                message.outputTokens?.let { add("${it} out") }
                                message.totalTokens?.let { add("${it} tok") }
                            }.joinToString(" · ")
                            Text(
                                text = parts,
                                style = MaterialTheme.typography.labelSmall,
                                color = atonColors.mutedText,
                                modifier = Modifier.testTag("message_usage_${message.id}")
                            )
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                            verticalArrangement = Arrangement.Center
                        ) {
                            if (canContinue) {
                                TextButton(
                                    onClick = onContinue,
                                    modifier = Modifier.testTag("continue_message_${message.id}")
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Continue", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (message.isError && onRetry != null) {
                                TextButton(
                                    onClick = onRetry,
                                    modifier = Modifier.testTag("retry_message_${message.id}")
                                ) {
                                    Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Retry", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (message.isError && onOpenProviders != null) {
                                TextButton(
                                    onClick = onOpenProviders,
                                    modifier = Modifier.testTag("configure_provider_from_error")
                                ) {
                                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Providers", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (message.isError) {
                                TextButton(
                                    onClick = {
                                        val details = buildErrorDetailsText(
                                            message = message,
                                            providerName = providerDisplayName?.takeIf { it.isNotBlank() }
                                                ?: message.providerId
                                                ?: "unknown",
                                            providerHost = extractSafeHost(providerBaseUrl),
                                            elapsedSeconds = errorElapsedSeconds
                                        )
                                        clipboard.setText(AnnotatedString(details))
                                        onCopied("Copied")
                                    },
                                    modifier = Modifier.testTag("copy_error_details_${message.id}")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Copy details", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (!message.isError && isLatestAssistant && onRegenerate != null) {
                                TextButton(
                                    onClick = onRegenerate,
                                    modifier = Modifier.testTag("regenerate_response_button")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Regenerate", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun extractSafeHost(rawUrl: String?): String {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) return "unknown"
    return runCatching {
        val uri = URI(trimmed)
        uri.host?.takeIf { it.isNotBlank() }
            ?: trimmed.substringAfter("://")
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore("#")
                .substringAfter("@")
                .substringBefore(":")
                .takeIf { it.isNotBlank() }
            ?: "unknown"
    }.getOrDefault("unknown")
}

private fun buildErrorDetailsText(
    message: MessageEntity,
    providerName: String,
    providerHost: String,
    elapsedSeconds: Long?
): String {
    val timeIso = Instant.ofEpochMilli(message.createdAt).toString()
    val receivedChars = if (message.content.isNotBlank() && message.content != message.errorMessage) {
        message.content.length
    } else {
        0
    }
    return buildString {
        appendLine("Time: $timeIso")
        appendLine("App version: ${BuildConfig.VERSION_NAME}")
        appendLine("Provider: $providerName")
        appendLine("Host: $providerHost")
        appendLine("Model: ${message.modelId?.ifBlank { null } ?: "unknown"}")
        appendLine("Error type: ${message.errorType?.ifBlank { null } ?: "UNKNOWN"}")
        appendLine("Error message: ${message.errorMessage?.ifBlank { null } ?: "Unknown error"}")
        if (elapsedSeconds != null) {
            appendLine("Elapsed: ${elapsedSeconds}s")
        }
        append("Chars received: $receivedChars")
    }
}

@Composable
private fun StatusBadge(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(12.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = contentColor)
        }
    }
}

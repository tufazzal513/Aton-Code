package com.atoncode.app.core.ai

import com.atoncode.app.core.database.ApiKeyMetadataEntity
import com.atoncode.app.domain.model.ConnectionStatus

data class KeySelectionOutcome(
    val selectedKey: ApiKeyMetadataEntity?,
    val fallbackNotice: String? = null,
    val blockedReason: String? = null
)

/**
 * Pure-Kotlin API key selection and automatic fallback manager.
 *
 * Rules:
 * - Only operates within a single provider (never switches to an unrelated provider).
 * - Respects manual/preferred key selection when healthy.
 * - Tracks temporary failure cooldowns (including Retry-After headers) and failure counts.
 * - Never falls back on invalid/expired credentials (401/403 auth failures).
 * - Prevents infinite retries via attemptedKeyIds.
 */
class ApiKeySelectionManager(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    fun selectInitialKey(
        keys: List<ApiKeyMetadataEntity>,
        preferredKeyId: String? = null,
        attemptedKeyIds: Set<String> = emptySet()
    ): KeySelectionOutcome {
        val now = clockMs()
        val enabled = keys.filter { it.isEnabled && it.id !in attemptedKeyIds }
        if (enabled.isEmpty()) {
            return KeySelectionOutcome(null, blockedReason = "No enabled API keys available.")
        }

        val healthy = enabled.filter { it.cooldownUntilMs <= now }
        if (healthy.isEmpty()) {
            val earliest = enabled.minByOrNull { it.cooldownUntilMs }
            val waitSec = earliest?.let { ((it.cooldownUntilMs - now) / 1000L).coerceAtLeast(1L) } ?: 30L
            return KeySelectionOutcome(
                selectedKey = null,
                blockedReason = "All enabled keys are temporarily rate-limited. Try again in ${waitSec}s."
            )
        }

        if (!preferredKeyId.isNullOrBlank()) {
            healthy.firstOrNull { it.id == preferredKeyId }?.let {
                return KeySelectionOutcome(it)
            }
        }

        val selected = healthy.firstOrNull { it.isDefault } ?: healthy.first()
        return KeySelectionOutcome(selected)
    }

    fun selectNextFallbackKey(
        keys: List<ApiKeyMetadataEntity>,
        failedKey: ApiKeyMetadataEntity,
        error: ProviderError,
        autoFallbackEnabled: Boolean,
        attemptedKeyIds: Set<String>
    ): KeySelectionOutcome {
        if (!autoFallbackEnabled) {
            return KeySelectionOutcome(
                selectedKey = null,
                blockedReason = "Automatic key fallback is disabled (${error.message})."
            )
        }
        if (!error.isEligibleForKeyFallback) {
            return KeySelectionOutcome(
                selectedKey = null,
                blockedReason = "Fallback skipped for non-retryable error (${error.type.userTitle}): ${error.message}"
            )
        }

        val updatedAttempted = attemptedKeyIds + failedKey.id
        val next = selectInitialKey(
            keys = keys.filter { it.providerId == failedKey.providerId },
            preferredKeyId = null,
            attemptedKeyIds = updatedAttempted
        )
        if (next.selectedKey == null) {
            return KeySelectionOutcome(
                selectedKey = null,
                blockedReason = next.blockedReason ?: "No alternate healthy API keys remaining for fallback."
            )
        }

        val notice = "Fallback: '${failedKey.label}' hit ${error.type.userTitle}" +
            (error.httpCode?.let { " (HTTP $it)" } ?: "") +
            "; switched to '${next.selectedKey.label}' (${next.selectedKey.maskedPreview})."

        return KeySelectionOutcome(
            selectedKey = next.selectedKey,
            fallbackNotice = notice
        )
    }

    fun applyFailureMetadata(
        key: ApiKeyMetadataEntity,
        error: ProviderError
    ): ApiKeyMetadataEntity {
        val now = clockMs()
        val newFailures = key.failureCount + 1
        val cooldownSeconds = when {
            !error.isEligibleForKeyFallback -> 0L
            error.retryAfterSeconds != null -> error.retryAfterSeconds
            else -> when (newFailures) {
                1 -> 30L
                2 -> 60L
                else -> 180L
            }
        }
        return key.copy(
            connectionStatus = error.type.connectionStatus.name,
            lastError = error.message,
            lastErrorType = error.type.name,
            failureCount = newFailures,
            cooldownUntilMs = if (cooldownSeconds > 0L) now + cooldownSeconds * 1000L else 0L
        )
    }

    fun applySuccessMetadata(key: ApiKeyMetadataEntity): ApiKeyMetadataEntity {
        return key.copy(
            connectionStatus = ConnectionStatus.CONNECTED.name,
            lastError = null,
            lastErrorType = null,
            failureCount = 0,
            cooldownUntilMs = 0L,
            lastUsedAt = clockMs()
        )
    }
}

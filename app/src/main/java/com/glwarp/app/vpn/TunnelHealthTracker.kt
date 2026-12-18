package com.glwarp.app.vpn

internal enum class TunnelHealthDecision {
    HEALTHY,
    RECOVER_HANDSHAKE_TIMEOUT,
    RECOVER_RX_STALL
}

internal sealed interface AutoRecoveryDecision {
    data class Delay(val delayMs: Long, val attemptNumber: Int) : AutoRecoveryDecision
    data class Paused(val pauseUntilMillis: Long, val justStarted: Boolean) : AutoRecoveryDecision
}

/**
 * Progressive backoff for automatic background reconnect attempts:
 * `15s -> 30s -> 60s -> 120s`, then a 10-minute pause so repeated failures never prolong an
 * operator/DPI ban. Manual connect and underlying network changes reset the ladder immediately.
 */
internal class AutoRecoveryBackoff(
    private val ladderMs: List<Long> = DEFAULT_LADDER_MS,
    val pauseDurationMs: Long = DEFAULT_PAUSE_MS
) {
    private var attemptCount: Int = 0
    private var pausedUntilMillis: Long = 0L

    @Synchronized
    fun nextDecision(nowMillis: Long = System.currentTimeMillis()): AutoRecoveryDecision {
        if (pausedUntilMillis > nowMillis) {
            return AutoRecoveryDecision.Paused(pausedUntilMillis, justStarted = false)
        }
        if (pausedUntilMillis > 0L) {
            // Pause elapsed: start a fresh ladder.
            pausedUntilMillis = 0L
            attemptCount = 0
        }
        val nextAttempt = attemptCount + 1
        if (nextAttempt > ladderMs.size) {
            attemptCount = 0
            pausedUntilMillis = nowMillis + pauseDurationMs
            return AutoRecoveryDecision.Paused(pausedUntilMillis, justStarted = true)
        }
        attemptCount = nextAttempt
        return AutoRecoveryDecision.Delay(ladderMs[nextAttempt - 1], nextAttempt)
    }

    @Synchronized
    fun reset() {
        attemptCount = 0
        pausedUntilMillis = 0L
    }

    @Synchronized
    fun isPausedAt(nowMillis: Long = System.currentTimeMillis()): Boolean =
        pausedUntilMillis > nowMillis

    fun delayForAttempt(attemptNumber: Int): Long? =
        ladderMs.getOrNull(attemptNumber - 1)

    companion object {
        val DEFAULT_LADDER_MS = listOf(15_000L, 30_000L, 60_000L, 120_000L)
        const val DEFAULT_PAUSE_MS = 10 * 60_000L
        const val PAUSED_MESSAGE =
            "Повторы приостановлены из-за ограничений сети. Подождите 10–15 мин или переключите авиарежим на 10–15 с для смены IP"
    }
}

/**
 * Pure state machine evaluated on each VPN stats polling tick to detect two common hang modes:
 * 1. Initial handshake never completes while an underlying internet network is available.
 * 2. Mid-session RX freeze while apps (e.g. Telegram) actively transmit packets (TX keeps growing).
 *
 * Includes cooldown and max consecutive recovery caps so offline states never cause reconnect loops.
 */
internal class TunnelHealthTracker(
    private val connectStartedAtMillis: Long,
    private val handshakeStallTimeoutMs: Long = DEFAULT_HANDSHAKE_STALL_TIMEOUT_MS,
    private val rxStallTimeoutMs: Long = DEFAULT_RX_STALL_TIMEOUT_MS,
    private val stallTxDeltaBytes: Long = DEFAULT_STALL_TX_DELTA_BYTES,
    private val recoveryCooldownMs: Long = DEFAULT_RECOVERY_COOLDOWN_MS,
    private val maxConsecutiveRecoveries: Int = DEFAULT_MAX_CONSECUTIVE_RECOVERIES,
    initialConsecutiveRecoveries: Int = 0,
    initialLastRecoveryMillis: Long = 0L
) {
    private var lastRxBytes: Long = 0L
    private var lastRxProgressMillis: Long = connectStartedAtMillis
    private var txAtLastRxProgress: Long = 0L
    private var lastRecoveryMillis: Long = initialLastRecoveryMillis

    var consecutiveRecoveries: Int = initialConsecutiveRecoveries
        private set

    fun onTick(
        nowMillis: Long,
        rxBytes: Long,
        txBytes: Long,
        latestHandshakeMillis: Long,
        hasUnderlyingNetwork: Boolean
    ): TunnelHealthDecision {
        if (rxBytes > lastRxBytes) {
            lastRxBytes = rxBytes
            lastRxProgressMillis = nowMillis
            txAtLastRxProgress = txBytes
            if (latestHandshakeMillis > 0L) {
                consecutiveRecoveries = 0
            }
            return TunnelHealthDecision.HEALTHY
        }

        if (!hasUnderlyingNetwork) {
            return TunnelHealthDecision.HEALTHY
        }

        if (consecutiveRecoveries >= maxConsecutiveRecoveries) {
            return TunnelHealthDecision.HEALTHY
        }

        if (latestHandshakeMillis <= 0L) {
            if (lastRecoveryMillis > 0L && nowMillis - lastRecoveryMillis < handshakeStallTimeoutMs) {
                return TunnelHealthDecision.HEALTHY
            }
            if (nowMillis - connectStartedAtMillis >= handshakeStallTimeoutMs) {
                consecutiveRecoveries += 1
                lastRecoveryMillis = nowMillis
                return TunnelHealthDecision.RECOVER_HANDSHAKE_TIMEOUT
            }
            return TunnelHealthDecision.HEALTHY
        }

        if (lastRecoveryMillis > 0L && nowMillis - lastRecoveryMillis < recoveryCooldownMs) {
            return TunnelHealthDecision.HEALTHY
        }

        val txDelta = txBytes - txAtLastRxProgress
        if (txDelta >= stallTxDeltaBytes && nowMillis - lastRxProgressMillis >= rxStallTimeoutMs) {
            consecutiveRecoveries += 1
            lastRecoveryMillis = nowMillis
            return TunnelHealthDecision.RECOVER_RX_STALL
        }

        return TunnelHealthDecision.HEALTHY
    }

    companion object {
        const val DEFAULT_HANDSHAKE_STALL_TIMEOUT_MS = 7_000L
        const val DEFAULT_RX_STALL_TIMEOUT_MS = 15_000L
        const val DEFAULT_STALL_TX_DELTA_BYTES = 2_048L
        const val DEFAULT_RECOVERY_COOLDOWN_MS = 20_000L
        const val DEFAULT_MAX_CONSECUTIVE_RECOVERIES = 4
    }
}

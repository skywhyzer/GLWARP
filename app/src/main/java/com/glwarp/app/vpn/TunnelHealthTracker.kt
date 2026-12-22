package com.glwarp.app.vpn

internal enum class TunnelHealthDecision {
    HEALTHY,
    RECOVER_HANDSHAKE_TIMEOUT,
    RECOVER_RX_STALL,
    RECOVER_STALE_HANDSHAKE
}

internal sealed interface AutoRecoveryDecision {
    data class Delay(val delayMs: Long, val attemptNumber: Int) : AutoRecoveryDecision
    data class Paused(val pauseUntilMillis: Long, val justStarted: Boolean) : AutoRecoveryDecision
}

/**
 * Progressive backoff for automatic background reconnect attempts:
 * `15s -> 30s -> 60s -> 120s`, then a 10-minute pause so repeated failures never prolong an
 * operator/DPI ban. Manual connect and underlying network changes reset the ladder immediately.
 *
 * A manual connect may arm [armFastFirstRecovery] so the first [fastAttemptsCount] automatic
 * recoveries happen after a short delay (e.g. `2s -> 2s -> 2s` to quickly rotate past dead
 * operator endpoints/SNIs) before continuing the progressive ladder from the second rung
 * (`30s -> 60s -> 120s`, then the pause).
 */
internal class AutoRecoveryBackoff(
    private val ladderMs: List<Long> = DEFAULT_LADDER_MS,
    val pauseDurationMs: Long = DEFAULT_PAUSE_MS,
    val fastFirstDelayMs: Long = DEFAULT_FAST_FIRST_DELAY_MS,
    val fastAttemptsCount: Int = DEFAULT_FAST_ATTEMPTS
) {
    private var attemptCount: Int = 0
    private var pausedUntilMillis: Long = 0L
    private var fastRemaining: Int = 0
    private var fastAttemptCounter: Int = 0

    /** Arms a short-delay recovery burst; consumed down to zero and cleared by [reset]. */
    @Synchronized
    fun armFastFirstRecovery(attempts: Int = fastAttemptsCount) {
        fastRemaining = attempts.coerceAtLeast(0)
        fastAttemptCounter = 0
    }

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
        if (fastRemaining > 0) {
            // Fast burst counts as the first rung of a fresh ladder, so once exhausted the next
            // decision continues at 30s (second rung) instead of restarting at 15s.
            fastRemaining -= 1
            fastAttemptCounter += 1
            attemptCount = 1
            return AutoRecoveryDecision.Delay(fastFirstDelayMs, attemptNumber = fastAttemptCounter)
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
        fastRemaining = 0
        fastAttemptCounter = 0
    }

    @Synchronized
    fun isPausedAt(nowMillis: Long = System.currentTimeMillis()): Boolean =
        pausedUntilMillis > nowMillis

    /** Ladder rung for [attemptNumber] (1-based), ignoring an armed fast-first prelude. */
    fun delayForAttempt(attemptNumber: Int): Long? =
        ladderMs.getOrNull(attemptNumber - 1)

    companion object {
        val DEFAULT_LADDER_MS = listOf(15_000L, 30_000L, 60_000L, 120_000L)
        const val DEFAULT_FAST_FIRST_DELAY_MS = 2_000L
        const val DEFAULT_FAST_ATTEMPTS = 3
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
    private val staleHandshakeTimeoutMs: Long = DEFAULT_STALE_HANDSHAKE_MS,
    private val stallTxDeltaBytes: Long = DEFAULT_STALL_TX_DELTA_BYTES,
    private val recoveryCooldownMs: Long = DEFAULT_RECOVERY_COOLDOWN_MS,
    private val maxConsecutiveRecoveries: Int = DEFAULT_MAX_CONSECUTIVE_RECOVERIES,
    initialConsecutiveRecoveries: Int = 0,
    initialLastRecoveryMillis: Long = 0L
) {
    private var lastRxBytes: Long = 0L
    private var lastTxBytes: Long = 0L
    private var lastRxProgressMillis: Long = connectStartedAtMillis
    private var txAtLastRxProgress: Long = 0L
    private var lastRecoveryMillis: Long = initialLastRecoveryMillis
    private var stalledTxTicks: Int = 0

    var consecutiveRecoveries: Int = initialConsecutiveRecoveries
        private set

    fun onTick(
        nowMillis: Long,
        rxBytes: Long,
        txBytes: Long,
        latestHandshakeMillis: Long,
        hasUnderlyingNetwork: Boolean
    ): TunnelHealthDecision {
        val txDelta = (txBytes - lastTxBytes).coerceAtLeast(0L)
        lastTxBytes = txBytes

        if (rxBytes > lastRxBytes) {
            lastRxBytes = rxBytes
            lastRxProgressMillis = nowMillis
            txAtLastRxProgress = txBytes
            stalledTxTicks = 0
            if (latestHandshakeMillis > 0L) {
                consecutiveRecoveries = 0
            }
            return TunnelHealthDecision.HEALTHY
        }

        if (txDelta > 0L) {
            stalledTxTicks += 1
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

        val totalTxSinceRx = txBytes - txAtLastRxProgress
        if (totalTxSinceRx >= stallTxDeltaBytes && nowMillis - lastRxProgressMillis >= rxStallTimeoutMs) {
            consecutiveRecoveries += 1
            lastRecoveryMillis = nowMillis
            return TunnelHealthDecision.RECOVER_RX_STALL
        }

        if (latestHandshakeMillis > 0L &&
            nowMillis - latestHandshakeMillis > staleHandshakeTimeoutMs &&
            (txDelta > 0L || stalledTxTicks > 0)
        ) {
            consecutiveRecoveries += 1
            lastRecoveryMillis = nowMillis
            return TunnelHealthDecision.RECOVER_STALE_HANDSHAKE
        }

        return TunnelHealthDecision.HEALTHY
    }

    companion object {
        const val DEFAULT_HANDSHAKE_STALL_TIMEOUT_MS = 7_000L
        const val DEFAULT_RX_STALL_TIMEOUT_MS = 15_000L
        const val DEFAULT_STALE_HANDSHAKE_MS = 200_000L
        const val DEFAULT_STALL_TX_DELTA_BYTES = 2_048L
        const val DEFAULT_RECOVERY_COOLDOWN_MS = 20_000L
        const val DEFAULT_MAX_CONSECUTIVE_RECOVERIES = 4
    }
}

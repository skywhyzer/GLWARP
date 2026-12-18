package com.glwarp.app.vpn

internal enum class TunnelHealthDecision {
    HEALTHY,
    RECOVER_HANDSHAKE_TIMEOUT,
    RECOVER_RX_STALL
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

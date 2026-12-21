package com.glwarp.app.model

enum class WarpScanMode(
    val id: String,
    val label: String,
    val subtitle: String,
    val candidateCount: Int,
    val probesPerEndpoint: Int
) {
    QUICK(
        id = "quick",
        label = "Быстрый",
        subtitle = "~60 адресов • ~5 сек",
        candidateCount = 60,
        probesPerEndpoint = 2
    ),
    DEEP(
        id = "deep",
        label = "Глубокий",
        subtitle = "~180 адресов • ~15 сек",
        candidateCount = 180,
        probesPerEndpoint = 3
    )
}

enum class WarpScanPhase {
    IDLE,
    PREPARING,
    SCANNING,
    COMPLETED,
    CANCELLED,
    ERROR
}

data class WarpScanResult(
    val endpoint: String,
    val ip: String,
    val port: Int,
    val avgRttMs: Long,
    val minRttMs: Long,
    val lossPercent: Int,
    val responses: Int,
    val probesSent: Int,
    val respondedWithCookie: Boolean = false
)

data class WarpScannerUiState(
    val phase: WarpScanPhase = WarpScanPhase.IDLE,
    val mode: WarpScanMode = WarpScanMode.QUICK,
    val useAwgMask: Boolean = true,
    val statusMessage: String = "",
    val errorMessage: String? = null,
    val scannedCount: Int = 0,
    val totalCandidates: Int = 0,
    val foundCount: Int = 0,
    val elapsedMs: Long = 0L,
    val results: List<WarpScanResult> = emptyList(),
    val savedTopToMemory: Boolean = false,
    val appliedEndpoint: String? = null,
    val usedSniDomain: String? = null,
    val networkLabel: String = ""
) {
    val isRunning: Boolean
        get() = phase == WarpScanPhase.PREPARING || phase == WarpScanPhase.SCANNING

    val progressFraction: Float
        get() = if (totalCandidates <= 0) 0f else (scannedCount.toFloat() / totalCandidates).coerceIn(0f, 1f)
}

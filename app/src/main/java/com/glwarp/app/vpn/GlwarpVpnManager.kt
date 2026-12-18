package com.glwarp.app.vpn

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.glwarp.app.core.NetworkBucketResolver
import com.glwarp.app.data.EndpointStatsRepository
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.resolveSniDomain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.amnezia.awg.backend.BackendException
import org.amnezia.awg.backend.GoBackend
import org.amnezia.awg.backend.Tunnel
import org.amnezia.awg.config.BadConfigException
import org.amnezia.awg.config.Config
import java.io.BufferedReader
import java.io.IOException
import java.io.StringReader
import java.util.Locale

class GlwarpVpnManager private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val endpointStatsRepo = EndpointStatsRepository.getInstance(appContext)

    private val _vpnStatus = MutableStateFlow(VpnStatus())
    val vpnStatus: StateFlow<VpnStatus> = _vpnStatus.asStateFlow()

    private val _vpnTrafficStats = MutableStateFlow(VpnTrafficStats())
    val vpnTrafficStats: StateFlow<VpnTrafficStats> = _vpnTrafficStats.asStateFlow()

    @Volatile
    private var statsJob: Job? = null

    @Volatile
    private var sessionGeneration: Long = 0L

    @Volatile
    private var ignoringExpectedDown: Boolean = false

    private val goBackend: GoBackend by lazy {
        GoBackend(appContext)
    }

    private val tunnel = object : Tunnel {
        override fun getName(): String = "glwarp"

        override fun onStateChange(newState: Tunnel.State) {
            if (newState == Tunnel.State.DOWN && !ignoringExpectedDown) {
                scope.launch {
                    handleExternalDown()
                }
            }
        }
    }

    fun getBackendVersion(): String = runCatching { goBackend.version }.getOrDefault("AWG 3.1")

    private suspend fun stopStatsPolling() {
        val job = statsJob
        statsJob = null
        job?.cancelAndJoin()
    }

    private fun tearDownTunnelUnlocked() {
        ignoringExpectedDown = true
        try {
            runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }
        } finally {
            ignoringExpectedDown = false
        }
    }

    private suspend fun handleExternalDown() {
        mutex.withLock {
            val actualState = runCatching { goBackend.getState(tunnel) }.getOrNull()
            if (actualState != Tunnel.State.UP &&
                _vpnStatus.value.state != VpnConnectionState.DISCONNECTED
            ) {
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats(sessionId = nextGen)
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
            }
        }
    }

    fun prepareVpnIntent(context: Context): Intent? = VpnService.prepare(context)

    suspend fun connect(
        config: GeneratedConfig,
        appSplitMode: AppSplitMode = AppSplitMode.ALL,
        splitAppPackages: Set<String> = emptySet()
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!config.target.supportsBuiltInVpn) {
                return@withLock Result.failure(
                    IllegalArgumentException(
                        "Формат ${config.target.displayTitle} не поддерживается встроенным VPN"
                    )
                )
            }

            val validPackages = if (appSplitMode == AppSplitMode.ALL || splitAppPackages.isEmpty()) {
                emptySet()
            } else {
                val pm = appContext.packageManager
                splitAppPackages.filterTo(mutableSetOf()) { pkg ->
                    pkg != appContext.packageName && isPackageInstalled(pm, pkg)
                }
            }
            if (appSplitMode == AppSplitMode.INCLUDE && validPackages.isEmpty()) {
                val reason = if (splitAppPackages.isEmpty()) {
                    "В режиме «Только выбранные» нужно выбрать хотя бы одно приложение"
                } else {
                    "Ни одно из выбранных приложений для режима «Только выбранные» сейчас не установлено"
                }
                return@withLock Result.failure(IllegalArgumentException(reason))
            }

            try {
                val sanitized = AwgConfigSanitizer.sanitizeForAwg2Backend(config.content)
                val finalConfigText = AwgConfigSanitizer.applyAppSplitTunneling(
                    rawConfig = sanitized.sanitizedConfig,
                    mode = appSplitMode,
                    packages = validPackages
                )
                val parsedConfig = Config.parse(
                    BufferedReader(StringReader(finalConfigText))
                )
                val endpoint = AwgConfigSanitizer.extractEndpoint(config.content)
                val displayLabel = endpoint.ifBlank { config.fileName }

                val myGeneration = ++sessionGeneration
                stopStatsPolling()
                tearDownTunnelUnlocked()

                _vpnTrafficStats.value = VpnTrafficStats(sessionId = myGeneration)
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.CONNECTING,
                    activeConfig = config,
                    endpoint = endpoint,
                    strippedAwg3Notice = sanitized.strippedAwg3Keys
                )

                startTunnelService(
                    title = "GLWARP VPN",
                    subtitle = "Подключение к $displayLabel..."
                )

                goBackend.setState(tunnel, Tunnel.State.UP, parsedConfig)

                val actualState = runCatching { goBackend.getState(tunnel) }.getOrNull()
                if (actualState != Tunnel.State.UP) {
                    throw IllegalStateException("Туннель был остановлен системой во время подключения")
                }

                val connectedAt = System.currentTimeMillis()
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.CONNECTED,
                    activeConfig = config,
                    endpoint = endpoint,
                    connectedSinceMillis = connectedAt,
                    strippedAwg3Notice = sanitized.strippedAwg3Keys
                )

                updateTunnelServiceNotification(
                    title = "GLWARP VPN • $displayLabel",
                    subtitle = "Подключено"
                )

                val networkBucket = NetworkBucketResolver.currentBucket(appContext)
                val resolvedSni = config.resolveSniDomain()

                startStatsPolling(
                    endpoint = endpoint,
                    resolvedSni = resolvedSni,
                    networkBucket = networkBucket,
                    displayLabel = displayLabel,
                    connectStartedAtMillis = connectedAt,
                    generation = myGeneration
                )
                Result.success(Unit)
            } catch (e: CancellationException) {
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                tearDownTunnelUnlocked()
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats(sessionId = nextGen)
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
                throw e
            } catch (e: Exception) {
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                tearDownTunnelUnlocked()
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats(sessionId = nextGen)
                val failedEndpoint = AwgConfigSanitizer.extractEndpoint(config.content)
                if (failedEndpoint.isNotBlank() && shouldRecordEndpointFailure(e)) {
                    endpointStatsRepo.recordFailure(
                        endpoint = failedEndpoint,
                        bucket = NetworkBucketResolver.currentBucket(appContext)
                    )
                }
                val readableError = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: e.javaClass.simpleName
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.ERROR,
                    activeConfig = config,
                    endpoint = failedEndpoint,
                    errorMessage = readableError
                )
                Result.failure(e)
            }
        }
    }

    suspend fun disconnect() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                _vpnStatus.update {
                    it.copy(
                        state = VpnConnectionState.DISCONNECTING,
                        errorMessage = null
                    )
                }
                tearDownTunnelUnlocked()
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats(sessionId = nextGen)
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
            }
        }
    }

    fun disconnectAsync() {
        scope.launch {
            disconnect()
        }
    }

    private fun startStatsPolling(
        endpoint: String,
        resolvedSni: String?,
        networkBucket: NetworkBucket,
        displayLabel: String,
        connectStartedAtMillis: Long,
        generation: Long
    ) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var lastNotificationUpdateMillis = 0L
            var lastSubtitle = ""
            var handshakeSeen = false
            var trafficVerified = false
            while (isActive && sessionGeneration == generation) {
                delay(if (trafficVerified) STATS_POLL_INTERVAL_MS else HANDSHAKE_POLL_INTERVAL_MS)
                if (!isActive ||
                    sessionGeneration != generation ||
                    _vpnStatus.value.state != VpnConnectionState.CONNECTED
                ) {
                    break
                }
                val stats = runCatching { goBackend.getStatistics(tunnel) }.getOrNull() ?: continue
                val rx = stats.totalRx()
                val tx = stats.totalTx()
                val latestHandshake = stats.peers()
                    .maxOfOrNull { key -> stats.peer(key)?.latestHandshakeEpochMillis() ?: 0L }
                    ?: 0L

                if (!isActive ||
                    sessionGeneration != generation ||
                    _vpnStatus.value.state != VpnConnectionState.CONNECTED
                ) {
                    break
                }

                if (!handshakeSeen && latestHandshake > 0L) {
                    handshakeSeen = true
                }

                if (!trafficVerified && latestHandshake > 0L && rx >= VERIFIED_RX_BYTES_THRESHOLD) {
                    trafficVerified = true
                    val latencyMs = (System.currentTimeMillis() - connectStartedAtMillis).coerceAtLeast(1L)
                    if (endpoint.isNotBlank()) {
                        endpointStatsRepo.recordSuccess(endpoint, latencyMs, networkBucket)
                    }
                    resolvedSni?.takeIf { it.isNotBlank() }?.let { sni ->
                        endpointStatsRepo.recordSuccessfulSni(sni, networkBucket)
                    }
                }

                _vpnTrafficStats.update { current ->
                    val nextHandshake = maxOf(current.lastHandshakeMillis, latestHandshake)
                    if (current.rxBytes == rx &&
                        current.txBytes == tx &&
                        current.lastHandshakeMillis == nextHandshake &&
                        current.sessionId == generation
                    ) {
                        current
                    } else {
                        VpnTrafficStats(
                            rxBytes = rx,
                            txBytes = tx,
                            lastHandshakeMillis = nextHandshake,
                            sessionId = generation
                        )
                    }
                }

                val now = System.currentTimeMillis()
                val subtitle = "↓ ${formatBytes(rx)}  ↑ ${formatBytes(tx)}"
                if (now - lastNotificationUpdateMillis >= NOTIFICATION_UPDATE_INTERVAL_MS &&
                    subtitle != lastSubtitle
                ) {
                    lastNotificationUpdateMillis = now
                    lastSubtitle = subtitle
                    runCatching {
                        GlwarpTunnelService.updateNotificationIfRunning(
                            context = appContext,
                            title = "GLWARP VPN • $displayLabel",
                            subtitle = subtitle
                        )
                    }
                }
            }
        }
    }

    private fun startTunnelService(title: String, subtitle: String) {
        val intent = Intent(appContext, GlwarpTunnelService::class.java).apply {
            action = GlwarpTunnelService.ACTION_START
            putExtra(GlwarpTunnelService.EXTRA_TITLE, title)
            putExtra(GlwarpTunnelService.EXTRA_SUBTITLE, subtitle)
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    private fun updateTunnelServiceNotification(title: String, subtitle: String) {
        runCatching {
            val intent = Intent(appContext, GlwarpTunnelService::class.java).apply {
                action = GlwarpTunnelService.ACTION_UPDATE
                putExtra(GlwarpTunnelService.EXTRA_TITLE, title)
                putExtra(GlwarpTunnelService.EXTRA_SUBTITLE, subtitle)
            }
            appContext.startService(intent)
        }
    }

    private fun stopTunnelService() {
        runCatching {
            val intent = Intent(appContext, GlwarpTunnelService::class.java).apply {
                action = GlwarpTunnelService.ACTION_STOP
            }
            appContext.startService(intent)
        }.onFailure {
            runCatching {
                appContext.stopService(Intent(appContext, GlwarpTunnelService::class.java))
            }
        }
    }

    private fun isPackageInstalled(packageManager: PackageManager, packageName: String): Boolean {
        return try {
            packageManager.getApplicationInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    companion object {
        private const val HANDSHAKE_POLL_INTERVAL_MS = 1000L
        private const val STATS_POLL_INTERVAL_MS = 2000L
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = 5000L
        private const val VERIFIED_RX_BYTES_THRESHOLD = 2048L

        @Volatile
        private var instance: GlwarpVpnManager? = null

        fun getInstance(context: Context): GlwarpVpnManager {
            return instance ?: synchronized(this) {
                instance ?: GlwarpVpnManager(context.applicationContext).also { instance = it }
            }
        }

        internal fun shouldRecordEndpointFailure(error: Throwable): Boolean = when (error) {
            is BadConfigException,
            is IllegalArgumentException,
            is SecurityException,
            is IllegalStateException -> false
            is BackendException -> error.reason == BackendException.Reason.DNS_RESOLUTION_FAILURE
            is IOException -> true
            else -> false
        }
    }
}

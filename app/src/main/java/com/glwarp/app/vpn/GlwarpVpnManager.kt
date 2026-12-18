package com.glwarp.app.vpn

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.glwarp.app.data.EndpointStatsRepository
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import org.amnezia.awg.backend.GoBackend
import org.amnezia.awg.backend.Tunnel
import org.amnezia.awg.backend.TunnelActionHandler
import org.amnezia.awg.config.Config
import java.io.BufferedReader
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

    private var statsJob: Job? = null

    private val noOpHandler = object : TunnelActionHandler {
        override fun runPreUp(commands: Collection<String>) {}
        override fun runPostUp(commands: Collection<String>) {}
        override fun runPreDown(commands: Collection<String>) {}
        override fun runPostDown(commands: Collection<String>) {}
    }

    private val goBackend: GoBackend by lazy {
        GoBackend(appContext, noOpHandler)
    }

    private val tunnel = object : Tunnel {
        override fun getName(): String = "glwarp"

        override fun onStateChange(newState: Tunnel.State) {
            if (newState == Tunnel.State.DOWN &&
                _vpnStatus.value.state == VpnConnectionState.CONNECTED
            ) {
                statsJob?.cancel()
                statsJob = null
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats()
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
            }
        }

        override fun isIpv4ResolutionPreferred(): Boolean = true

        override fun isMetered(): Boolean = false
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

            try {
                val sanitized = AwgConfigSanitizer.sanitizeForAwg2Backend(config.content)
                val validPackages = if (appSplitMode == AppSplitMode.ALL || splitAppPackages.isEmpty()) {
                    emptySet()
                } else {
                    val pm = appContext.packageManager
                    splitAppPackages.filterTo(mutableSetOf()) { pkg ->
                        pkg != appContext.packageName && isPackageInstalled(pm, pkg)
                    }
                }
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

                statsJob?.cancel()
                statsJob = null
                runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }

                _vpnTrafficStats.value = VpnTrafficStats()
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

                startStatsPolling(
                    config = config,
                    endpoint = endpoint,
                    displayLabel = displayLabel,
                    connectStartedAtMillis = connectedAt
                )
                Result.success(Unit)
            } catch (e: CancellationException) {
                statsJob?.cancel()
                statsJob = null
                runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats()
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
                throw e
            } catch (e: Exception) {
                statsJob?.cancel()
                statsJob = null
                runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats()
                val failedEndpoint = AwgConfigSanitizer.extractEndpoint(config.content)
                if (failedEndpoint.isNotBlank()) {
                    endpointStatsRepo.recordFailure(failedEndpoint)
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
                statsJob?.cancel()
                statsJob = null
                _vpnStatus.update {
                    it.copy(
                        state = VpnConnectionState.DISCONNECTING,
                        errorMessage = null
                    )
                }
                runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats()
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
        config: GeneratedConfig,
        endpoint: String,
        displayLabel: String,
        connectStartedAtMillis: Long
    ) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var lastNotificationUpdateMillis = 0L
            var lastSubtitle = ""
            var handshakeRecorded = false
            while (isActive) {
                delay(if (handshakeRecorded) STATS_POLL_INTERVAL_MS else HANDSHAKE_POLL_INTERVAL_MS)
                if (_vpnStatus.value.state != VpnConnectionState.CONNECTED) continue
                val stats = runCatching { goBackend.getStatistics(tunnel) }.getOrNull() ?: continue
                val rx = stats.totalRx()
                val tx = stats.totalTx()
                val latestHandshake = stats.peers()
                    .maxOfOrNull { key -> stats.peer(key)?.latestHandshakeEpochMillis ?: 0L }
                    ?: 0L

                if (_vpnStatus.value.state != VpnConnectionState.CONNECTED) continue

                if (!handshakeRecorded && latestHandshake > 0L) {
                    handshakeRecorded = true
                    val latencyMs = (System.currentTimeMillis() - connectStartedAtMillis).coerceAtLeast(1L)
                    if (endpoint.isNotBlank()) {
                        endpointStatsRepo.recordSuccess(endpoint, latencyMs)
                    }
                    config.usedSniDomain?.takeIf { it.isNotBlank() }?.let { sni ->
                        endpointStatsRepo.recordSuccessfulSni(sni)
                    }
                }

                _vpnTrafficStats.update { current ->
                    val nextHandshake = maxOf(current.lastHandshakeMillis, latestHandshake)
                    if (current.rxBytes == rx &&
                        current.txBytes == tx &&
                        current.lastHandshakeMillis == nextHandshake
                    ) {
                        current
                    } else {
                        VpnTrafficStats(
                            rxBytes = rx,
                            txBytes = tx,
                            lastHandshakeMillis = nextHandshake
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

        @Volatile
        private var instance: GlwarpVpnManager? = null

        fun getInstance(context: Context): GlwarpVpnManager {
            return instance ?: synchronized(this) {
                instance ?: GlwarpVpnManager(context.applicationContext).also { instance = it }
            }
        }
    }
}

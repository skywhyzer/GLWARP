package com.glwarp.app.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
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

    private val _vpnStatus = MutableStateFlow(VpnStatus())
    val vpnStatus: StateFlow<VpnStatus> = _vpnStatus.asStateFlow()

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
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
            }
        }

        override fun isIpv4ResolutionPreferred(): Boolean = true

        override fun isMetered(): Boolean = false
    }

    fun prepareVpnIntent(context: Context): Intent? = VpnService.prepare(context)

    suspend fun connect(config: GeneratedConfig): Result<Unit> = withContext(Dispatchers.IO) {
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
                val parsedConfig = Config.parse(
                    BufferedReader(StringReader(sanitized.sanitizedConfig))
                )
                val endpoint = AwgConfigSanitizer.extractEndpoint(config.content)
                val displayLabel = endpoint.ifBlank { config.fileName }

                statsJob?.cancel()
                statsJob = null
                runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }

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

                startStatsPolling(displayLabel)
                Result.success(Unit)
            } catch (e: CancellationException) {
                statsJob?.cancel()
                statsJob = null
                runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }
                stopTunnelService()
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
                throw e
            } catch (e: Exception) {
                statsJob?.cancel()
                statsJob = null
                runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }
                stopTunnelService()
                val readableError = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: e.javaClass.simpleName
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.ERROR,
                    activeConfig = config,
                    endpoint = AwgConfigSanitizer.extractEndpoint(config.content),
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
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
            }
        }
    }

    fun disconnectAsync() {
        scope.launch {
            disconnect()
        }
    }

    private fun startStatsPolling(displayLabel: String) {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive) {
                delay(STATS_POLL_INTERVAL_MS)
                val stats = runCatching { goBackend.getStatistics(tunnel) }.getOrNull() ?: continue
                val rx = stats.totalRx()
                val tx = stats.totalTx()
                val latestHandshake = stats.peers()
                    .maxOfOrNull { key -> stats.peer(key)?.latestHandshakeEpochMillis ?: 0L }
                    ?: 0L

                var isConnected = false
                _vpnStatus.update { current ->
                    if (current.state == VpnConnectionState.CONNECTED) {
                        isConnected = true
                        current.copy(
                            rxBytes = rx,
                            txBytes = tx,
                            lastHandshakeMillis = maxOf(current.lastHandshakeMillis, latestHandshake)
                        )
                    } else {
                        current
                    }
                }

                if (isConnected) {
                    updateTunnelServiceNotification(
                        title = "GLWARP VPN • $displayLabel",
                        subtitle = "↓ ${formatBytes(rx)}  ↑ ${formatBytes(tx)}"
                    )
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
        private const val STATS_POLL_INTERVAL_MS = 1000L

        @Volatile
        private var instance: GlwarpVpnManager? = null

        fun getInstance(context: Context): GlwarpVpnManager {
            return instance ?: synchronized(this) {
                instance ?: GlwarpVpnManager(context.applicationContext).also { instance = it }
            }
        }
    }
}

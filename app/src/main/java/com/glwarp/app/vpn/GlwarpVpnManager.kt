package com.glwarp.app.vpn

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.glwarp.app.core.AwgConfigValidator
import com.glwarp.app.core.ConfigGenerator
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.core.NetworkBucketResolver
import com.glwarp.app.core.ProtocolMaskGenerator
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.core.VlessSingBoxConfigBuilder
import com.glwarp.app.data.EndpointStatsRepository
import com.glwarp.app.data.RoscomGeoIpRepository
import com.glwarp.app.data.SettingsRepository
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeoIpBypassMode
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.TunnelVerificationState
import com.glwarp.app.model.VlessCascadeMode
import com.glwarp.app.model.VlessNode
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.displayTitle
import com.glwarp.app.model.resolveSniDomain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import org.amnezia.awg.backend.BackendException
import org.amnezia.awg.backend.GoBackend
import org.amnezia.awg.backend.Tunnel
import org.amnezia.awg.config.BadConfigException
import org.amnezia.awg.config.Config
import java.io.BufferedReader
import java.io.IOException
import java.io.StringReader
import java.util.Locale

internal enum class RecoveryMaskProtocol(val displayLabel: String) {
    QUIC("QUIC"),
    STUN("маска STUN"),
    DNS("маска DNS")
}

class GlwarpVpnManager private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val endpointStatsRepo = EndpointStatsRepository.getInstance(appContext)
    private val geoIpRepo = RoscomGeoIpRepository.getInstance(appContext)
    private val glBoxClient = GlBoxClient(appContext)

    private fun applyGeoIpExcludedRoutes() {
        val mode = SettingsRepository.readGeoIpBypassMode(appContext)
        if (mode == GeoIpBypassMode.OFF || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            goBackend.setExtraExcludedRoutes(emptyList())
            return
        }
        val routes = geoIpRepo.loadCachedExcludedRoutes(mode)
        goBackend.setExtraExcludedRoutes(routes)
        if (routes.isNotEmpty()) {
            logStore.info(
                "GeoIP-обход (${mode.shortLabel})",
                "Исключено ${routes.size} подсетей roscomvpn-geoip"
            )
        } else {
            logStore.warning(
                "GeoIP-обход (${mode.shortLabel})",
                "Кэш подсетей пуст — обновите базу в Настройках"
            )
        }
    }

    private val _vpnStatus = MutableStateFlow(VpnStatus())
    val vpnStatus: StateFlow<VpnStatus> = _vpnStatus.asStateFlow()

    private val _vpnTrafficStats = MutableStateFlow(VpnTrafficStats())
    val vpnTrafficStats: StateFlow<VpnTrafficStats> = _vpnTrafficStats.asStateFlow()

    init {
        scope.launch {
            _vpnStatus
                .map { it.state to it.activeConfig?.customTitle }
                .distinctUntilChanged()
                .collect {
                    GlwarpTileService.requestListeningState(appContext)
                }
        }
    }

    fun updateActiveConfigMetadata(updated: GeneratedConfig) {
        val session = activeSession
        if (session != null && session.config.id == updated.id) {
            val newTitle = updated.displayTitle()
            activeSession = session.copy(
                config = updated,
                displayLabel = newTitle
            )
            _vpnStatus.update { current ->
                if (current.activeConfig?.id == updated.id) {
                    current.copy(activeConfig = updated)
                } else {
                    current
                }
            }
            if (_vpnStatus.value.state == VpnConnectionState.CONNECTED) {
                GlwarpTunnelService.updateNotificationIfRunning(
                    appContext,
                    "GLWARP • $newTitle",
                    session.endpoint
                )
            }
        }
    }

    private val logStore = VpnLogStore()
    val vpnLogs: StateFlow<List<VpnLogEntry>> = logStore.logs

    fun clearLogs() = logStore.clear()

    fun logWarning(title: String, detail: String? = null) = logStore.warning(title, detail)

    fun formatLogsForExport(providerLabel: String): String {
        val bucket = NetworkBucketResolver.currentBucket(appContext)
        val networkLabel = when (bucket) {
            NetworkBucket.MOBILE -> "Мобильная сеть (LTE/5G)"
            NetworkBucket.WIFI -> "Wi-Fi"
            NetworkBucket.OTHER -> "Другая сеть"
        }
        val deviceInfo = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE})"
        return logStore.formatExportText(
            deviceInfo = deviceInfo,
            networkLabel = networkLabel,
            providerLabel = providerLabel
        )
    }

    private data class ActiveSession(
        // Root profile the user originally connected to. Never overwritten by failover.
        val rootOriginalConfig: GeneratedConfig,
        val rootOriginalFinalConfigText: String,
        // Base of the profile currently being tried (changes only when failing over).
        val originalConfig: GeneratedConfig,
        val originalFinalConfigText: String,
        val originalPort: Int?,
        val config: GeneratedConfig,
        val finalConfigText: String,
        val parsedConfig: Config,
        val endpoint: String,
        val displayLabel: String,
        val strippedAwg3Keys: Boolean,
        val connectedSinceMillis: Long,
        val appSplitMode: AppSplitMode,
        val validPackages: Set<String>,
        val fallbackConfigs: List<GeneratedConfig>,
        val fallbackIndex: Int = 0,
        val serverAttempt: Int = 0,
        val triedEndpoints: Set<String> = emptySet(),
        val telegramRecoveryAttempts: Int = 0,
        val recoveryStepText: String? = null,
        @Volatile var autoRecoveryEnabled: Boolean
    )

    @Volatile
    private var statsJob: Job? = null

    @Volatile
    private var verificationJob: Job? = null

    @Volatile
    private var networkDebounceJob: Job? = null

    @Volatile
    private var autoRecoveryResumeJob: Job? = null

    @Volatile
    private var autoRecoveryJob: Job? = null

    private val autoRecoveryBackoff = AutoRecoveryBackoff()

    @Volatile
    private var activeSession: ActiveSession? = null

    @Volatile
    private var registeredNetworkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var sessionGeneration: Long = 0L

    @Volatile
    private var ignoringExpectedDown: Boolean = false

    private val connectivityManager: ConnectivityManager? by lazy {
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }

    private val diagnosticsEngine: DiagnosticsEngine by lazy {
        DiagnosticsEngine(appContext)
    }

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

    private fun stopNetworkMonitoring() {
        verificationJob?.cancel()
        verificationJob = null
        networkDebounceJob?.cancel()
        networkDebounceJob = null
        val cb = registeredNetworkCallback
        registeredNetworkCallback = null
        if (cb != null) {
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
    }

    private fun tearDownTunnelUnlocked() {
        ignoringExpectedDown = true
        try {
            runCatching { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }
            glBoxClient.stopVpnIfConnected()
        } finally {
            ignoringExpectedDown = false
        }
    }

    private fun resetAutoRecoveryBackoffState() {
        autoRecoveryResumeJob?.cancel()
        autoRecoveryResumeJob = null
        autoRecoveryBackoff.reset()
    }

    private fun resetAutoRecoveryBackoff() {
        autoRecoveryJob?.cancel()
        autoRecoveryJob = null
        resetAutoRecoveryBackoffState()
    }

    private fun launchAutoRecovery(
        expectedGeneration: Long,
        reason: String,
        nextConsecutiveRecoveries: Int,
        lastRecoveryMillis: Long,
        replaceExisting: Boolean = false
    ) {
        val existing = autoRecoveryJob
        if (existing?.isActive == true && !replaceExisting) {
            return
        }
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                recoverActiveTunnel(
                    expectedGeneration = expectedGeneration,
                    reason = reason,
                    nextConsecutiveRecoveries = nextConsecutiveRecoveries,
                    lastRecoveryMillis = lastRecoveryMillis,
                    allowFromRecovering = replaceExisting
                )
            } finally {
                if (autoRecoveryJob === coroutineContext[Job]) {
                    autoRecoveryJob = null
                }
            }
        }
        autoRecoveryJob = job
        if (replaceExisting && existing?.isActive == true) {
            existing.cancel()
        }
        job.start()
    }

    private suspend fun handleExternalDown() {
        mutex.withLock {
            val actualState = runCatching { goBackend.getState(tunnel) }.getOrNull()
            if (actualState != Tunnel.State.UP &&
                _vpnStatus.value.state != VpnConnectionState.DISCONNECTED
            ) {
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                stopNetworkMonitoring()
                resetAutoRecoveryBackoff()
                activeSession = null
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats(sessionId = nextGen)
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
                logStore.info("Отключено")
            }
        }
    }

    fun prepareVpnIntent(context: Context): Intent? = VpnService.prepare(context)

    fun enableAutoRecoveryForActiveSession(runVerification: Boolean = true) {
        setAutoRecoveryEnabled(enabled = true, runVerification = runVerification)
    }

    /**
     * Marks the currently connected session as already verified by an external prober
     * (e.g. AutoPortPicker or SettingsTuner), avoiding a redundant re-probe that could leave
     * the UI stuck in CHECKING or tear down a freshly found working tunnel.
     */
    fun markActiveSessionVerified(
        state: TunnelVerificationState = TunnelVerificationState.VERIFIED,
        latencyMs: Long? = null,
        exitIp: String? = null,
        exitCountryCode: String? = null,
        exitColo: String? = null,
        warpState: String? = null
    ) {
        val session = activeSession ?: return
        val gen = sessionGeneration
        val currentState = _vpnStatus.value.state
        if (currentState != VpnConnectionState.CONNECTED &&
            currentState != VpnConnectionState.RECOVERING
        ) {
            return
        }
        verificationJob?.cancel()
        verificationJob = null
        resetAutoRecoveryBackoff()
        val resolvedCountry = DiagnosticsEngine.resolveExitCountryForProvider(
            provider = session.originalConfig.provider,
            loc = exitCountryCode,
            colo = exitColo
        )
        updateVerificationState(
            generation = gen,
            state = state,
            latencyMs = latencyMs?.takeIf { it > 0L },
            exitIp = exitIp,
            exitCountryCode = resolvedCountry,
            exitColo = exitColo,
            warpState = warpState
        )
        val subtitle = when (state) {
            TunnelVerificationState.VERIFIED -> if (latencyMs != null && latencyMs > 0L) {
                "Подключено • $latencyMs мс"
            } else {
                "Подключено"
            }
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> "Интернет есть • Telegram недоступен"
            else -> null
        }
        if (subtitle != null) {
            runCatching {
                GlwarpTunnelService.updateNotificationIfRunning(
                    context = appContext,
                    title = "GLWARP VPN • ${session.displayLabel}",
                    subtitle = subtitle
                )
            }
        }
    }

    /**
     * Turns auto-recovery for the live session on or off without reconnecting.
     * Disabling also stops network-change monitoring so no recovery is triggered anymore.
     */
    fun setAutoRecoveryEnabled(enabled: Boolean, runVerification: Boolean = true) {
        val session = activeSession ?: return
        if (!enabled) {
            session.autoRecoveryEnabled = false
            resetAutoRecoveryBackoff()
            networkDebounceJob?.cancel()
            networkDebounceJob = null
            val cb = registeredNetworkCallback
            registeredNetworkCallback = null
            if (cb != null) {
                runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
            }
            return
        }
        if (session.autoRecoveryEnabled) return
        session.autoRecoveryEnabled = true
        resetAutoRecoveryBackoff()
        val gen = sessionGeneration
        if (_vpnStatus.value.state == VpnConnectionState.CONNECTED) {
            if (registeredNetworkCallback == null) {
                registerUnderlyingNetworkCallback(gen)
            }
            if (runVerification &&
                _vpnStatus.value.verificationState != TunnelVerificationState.VERIFIED
            ) {
                launchTunnelVerification(gen)
            }
        }
    }

    /** Root profile the user originally connected to, even after automatic failover. */
    fun activeRootOriginalConfig(): GeneratedConfig? = activeSession?.rootOriginalConfig

    /** Hides the "switched to fallback" notice while keeping the current tunnel running. */
    fun dismissFallbackNotice() {
        _vpnStatus.update {
            it.copy(
                fallbackFromConfigId = null,
                fallbackFromConfigName = null,
                fallbackReason = null,
                recoveryStepText = null
            )
        }
    }

    suspend fun connect(
        config: GeneratedConfig,
        appSplitMode: AppSplitMode = AppSplitMode.ALL,
        splitAppPackages: Set<String> = emptySet(),
        enableAutoRecovery: Boolean = true,
        fallbackConfigs: List<GeneratedConfig> = emptyList(),
        verifyAfterConnect: Boolean = true,
        persistConnectionState: Boolean = verifyAfterConnect
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            // Manual connect/retry always resets any automatic backoff or pause immediately.
            resetAutoRecoveryBackoff()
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
                val prepared = prepareTunnelConfigText(
                    rawConfig = sanitized.sanitizedConfig,
                    provider = config.provider,
                    label = config.fileName,
                    appSplitMode = appSplitMode,
                    packages = validPackages
                )
                val finalConfigText = prepared.text
                val strippedAwg3Keys = sanitized.strippedAwg3Keys || prepared.strippedAwg3Keys
                AwgConfigValidator.validateOrThrow(finalConfigText)
                val parsedConfig = Config.parse(
                    BufferedReader(StringReader(finalConfigText))
                )
                val endpoint = AwgConfigSanitizer.extractEndpoint(config.content)
                val displayLabel = endpoint.ifBlank { config.fileName }

                val myGeneration = ++sessionGeneration
                stopStatsPolling()
                stopNetworkMonitoring()
                activeSession = null
                tearDownTunnelUnlocked()

                _vpnTrafficStats.value = VpnTrafficStats(sessionId = myGeneration)
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.CONNECTING,
                    activeConfig = config,
                    endpoint = endpoint,
                    strippedAwg3Notice = strippedAwg3Keys
                )

                startTunnelService(
                    title = "GLWARP VPN",
                    subtitle = "Подключение к $displayLabel..."
                )

                applyGeoIpExcludedRoutes()
                goBackend.setState(tunnel, Tunnel.State.UP, parsedConfig)

                val actualState = runCatching { goBackend.getState(tunnel) }.getOrNull()
                if (actualState != Tunnel.State.UP) {
                    throw IllegalStateException("Туннель был остановлен системой во время подключения")
                }

                val connectedAt = System.currentTimeMillis()
                val cappedFallbacks = fallbackConfigs
                    .filter {
                        it.target.supportsBuiltInVpn &&
                            it.id != config.id &&
                            it.provider == config.provider
                    }
                    .take(MAX_FALLBACK_PROFILES)
                val session = ActiveSession(
                    rootOriginalConfig = config,
                    rootOriginalFinalConfigText = finalConfigText,
                    originalConfig = config,
                    originalFinalConfigText = finalConfigText,
                    originalPort = AwgConfigSanitizer.extractEndpointPort(finalConfigText),
                    config = config,
                    finalConfigText = finalConfigText,
                    parsedConfig = parsedConfig,
                    endpoint = endpoint,
                    displayLabel = displayLabel,
                    strippedAwg3Keys = strippedAwg3Keys,
                    connectedSinceMillis = connectedAt,
                    appSplitMode = appSplitMode,
                    validPackages = validPackages,
                    fallbackConfigs = cappedFallbacks,
                    fallbackIndex = 0,
                    serverAttempt = 0,
                    triedEndpoints = setOfNotNull(endpoint.trim().takeIf { it.isNotBlank() }),
                    telegramRecoveryAttempts = 0,
                    autoRecoveryEnabled = enableAutoRecovery
                )
                activeSession = session
                // Arm one short first recovery so a failed manual handshake rotates promptly; the
                // following attempts continue the progressive ladder instead of restarting it.
                autoRecoveryBackoff.armFastFirstRecovery()
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.CONNECTED,
                    activeConfig = config,
                    endpoint = endpoint,
                    connectedSinceMillis = connectedAt,
                    strippedAwg3Notice = strippedAwg3Keys,
                    verificationState = TunnelVerificationState.CHECKING
                )

                GlwarpTunnelService.updateNotificationIfRunning(
                    context = appContext,
                    title = "GLWARP VPN • $displayLabel",
                    subtitle = "Проверка канала..."
                )

                val networkBucket = NetworkBucketResolver.currentBucket(appContext)
                val resolvedSni = config.resolveSniDomain()
                val netLabel = when (networkBucket) {
                    NetworkBucket.MOBILE -> "Мобильная сеть"
                    NetworkBucket.WIFI -> "Wi-Fi"
                    NetworkBucket.OTHER -> "Сеть"
                }
                val providerTag = when (config.provider) {
                    VpnProvider.PROTON_VPN -> "Proton"
                    VpnProvider.SELF_HOSTED -> "VPS"
                    VpnProvider.CLOUDFLARE_WARP -> "WARP"
                }
                val awgTag = if (AwgConfigSanitizer.hasAwg3Parameters(finalConfigText)) "AWG 3.1" else "AWG 2.0"
                logStore.info(
                    title = "Старт $providerTag · $displayLabel",
                    detail = buildString {
                        append("$netLabel · $awgTag")
                        resolvedSni?.takeIf { it.isNotBlank() }?.let { append(" · SNI $it") }
                    }
                )

                if (enableAutoRecovery) {
                    registerUnderlyingNetworkCallback(myGeneration)
                }
                if (verifyAfterConnect) {
                    launchTunnelVerification(myGeneration)
                }
                if (persistConnectionState) {
                    SettingsRepository.setWasVpnConnected(appContext, true)
                }

                startStatsPolling(
                    endpoint = endpoint,
                    resolvedSni = resolvedSni,
                    networkBucket = networkBucket,
                    displayLabel = displayLabel,
                    connectStartedAtMillis = connectedAt,
                    generation = myGeneration,
                    maxRecoveries = maxRecoveriesFor(session),
                    initialConsecutiveRecoveries = 0,
                    initialLastRecoveryMillis = 0L,
                    handshakeStallTimeoutMs = handshakeStallTimeoutMsFor(session),
                    rxStallTimeoutMs = rxStallTimeoutMsFor(session)
                )
                Result.success(Unit)
            } catch (e: CancellationException) {
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                stopNetworkMonitoring()
                activeSession = null
                tearDownTunnelUnlocked()
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats(sessionId = nextGen)
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
                logStore.info("Отключено")
                throw e
            } catch (e: Exception) {
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                stopNetworkMonitoring()
                activeSession = null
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
                logStore.error("Ошибка подключения", "$failedEndpoint: $readableError")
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

    suspend fun disconnect(persistConnectionState: Boolean = true) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                stopNetworkMonitoring()
                resetAutoRecoveryBackoff()
                activeSession = null
                _vpnStatus.update {
                    it.copy(
                        state = VpnConnectionState.DISCONNECTING,
                        errorMessage = null
                    )
                }
                tearDownTunnelUnlocked()
                stopTunnelService()
                if (persistConnectionState) {
                    SettingsRepository.setWasVpnConnected(appContext, false)
                }
                _vpnTrafficStats.value = VpnTrafficStats(sessionId = nextGen)
                _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
                logStore.info("Отключено")
            }
        }
    }

    fun disconnectAsync() {
        scope.launch {
            disconnect()
        }
    }

    private fun resolveHostIpv4(host: String): String? {
        if (host.isBlank() || host.contains(':')) return null
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) return host
        return runCatching {
            val addrs = InetAddress.getAllByName(host)
            addrs.firstOrNull { it is Inet4Address }?.hostAddress
                ?: addrs.firstOrNull()?.hostAddress
        }.getOrNull()
    }

    suspend fun testVlessLatency(
        node: VlessNode,
        cascadeMode: VlessCascadeMode,
        warpConfigContent: String?,
        timeoutMs: Int = 5500
    ): Int = withContext(Dispatchers.IO) {
        val boxService = glBoxClient.getService() ?: return@withContext -1
        val resolvedIp = if (cascadeMode == VlessCascadeMode.DIRECT) resolveHostIpv4(node.host) else null
        val configJson = runCatching {
            VlessSingBoxConfigBuilder.buildVpnConfig(
                node = node,
                cascadeMode = cascadeMode,
                warpConfigContent = warpConfigContent,
                forUrlTest = true,
                resolvedHostIp = resolvedIp
            )
        }.getOrNull() ?: return@withContext -1

        runCatching {
            boxService.urlTest(
                configJson,
                VlessSingBoxConfigBuilder.TAG_VLESS_OUT,
                "http://cp.cloudflare.com/generate_204",
                timeoutMs
            )
        }.getOrDefault(-1)
    }

    suspend fun connectVless(
        node: VlessNode,
        cascadeMode: VlessCascadeMode,
        warpConfigContent: String?,
        appSplitMode: AppSplitMode = AppSplitMode.ALL,
        splitAppPackages: Set<String> = emptySet()
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            resetAutoRecoveryBackoff()
            stopStatsPolling()
            stopNetworkMonitoring()
            activeSession = null
            val myGeneration = ++sessionGeneration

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
                    "Выбранные приложения не установлены на устройстве"
                }
                return@withLock Result.failure(IllegalStateException(reason))
            }

            val cascadeLabel = cascadeMode.shortLabel
            val displayLabel = if (cascadeMode == VlessCascadeMode.VIA_WARP) {
                "WARP → ${node.name}"
            } else {
                node.name
            }

            _vpnStatus.value = VpnStatus(
                state = VpnConnectionState.CONNECTING,
                endpoint = node.endpointLabel,
                activeVlessNodeId = node.id,
                activeVlessTitle = displayLabel,
                activeVlessCascadeLabel = cascadeLabel
            )
            _vpnTrafficStats.value = VpnTrafficStats(sessionId = myGeneration)

            try {
                tearDownTunnelUnlocked()

                val resolvedIp = if (cascadeMode == VlessCascadeMode.DIRECT) resolveHostIpv4(node.host) else null
                val cacheDbPath = java.io.File(appContext.cacheDir, "glbox_cache.db").absolutePath
                val configJson = VlessSingBoxConfigBuilder.buildVpnConfig(
                    node = node,
                    cascadeMode = cascadeMode,
                    warpConfigContent = warpConfigContent,
                    forUrlTest = false,
                    resolvedHostIp = resolvedIp,
                    cacheFilePath = cacheDbPath
                )

                val geoMode = SettingsRepository.readGeoIpBypassMode(appContext)
                val excludedRoutes = if (geoMode != GeoIpBypassMode.OFF && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    geoIpRepo.loadCachedExcludedRoutes(geoMode).map { it.toString() }
                } else {
                    emptyList()
                }

                startTunnelService(
                    title = "GLWARP • $displayLabel",
                    subtitle = "Подключение ($cascadeLabel)..."
                )

                val boxService = glBoxClient.getService()
                    ?: throw IllegalStateException("Не удалось подключиться к VLESS-сервису (:glbox)")

                val boxCallback = object : IGlBoxCallback.Stub() {
                    override fun onLog(level: Int, message: String?) {
                        val trimmed = message?.trim().orEmpty()
                        if (trimmed.isEmpty()) return
                        if (level <= 2) {
                            logStore.error("VLESS", trimmed)
                        } else if (level == 3) {
                            logStore.warning("VLESS", trimmed)
                        }
                    }

                    override fun onRevoked() {
                        scope.launch {
                            disconnect(persistConnectionState = false)
                        }
                    }
                }

                val startErr = boxService.startVpn(
                    configJson,
                    1280,
                    appSplitMode.id,
                    validPackages.toTypedArray(),
                    excludedRoutes.toTypedArray(),
                    boxCallback
                )
                if (startErr != null) {
                    throw IllegalStateException(startErr)
                }

                val connectedAt = System.currentTimeMillis()
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.CONNECTED,
                    endpoint = node.endpointLabel,
                    connectedSinceMillis = connectedAt,
                    verificationState = TunnelVerificationState.CHECKING,
                    activeVlessNodeId = node.id,
                    activeVlessTitle = displayLabel,
                    activeVlessCascadeLabel = cascadeLabel
                )

                GlwarpTunnelService.updateNotificationIfRunning(
                    context = appContext,
                    title = "GLWARP • $displayLabel",
                    subtitle = "$cascadeLabel · ${node.endpointLabel}"
                )

                logStore.info(
                    title = "Старт $cascadeLabel · ${node.name}",
                    detail = "${node.endpointLabel} · ${node.transportSummary}"
                )

                startVlessStatsAndVerification(
                    generation = myGeneration,
                    displayLabel = displayLabel,
                    cascadeLabel = cascadeLabel,
                    endpoint = node.endpointLabel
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
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                logStore.error("Ошибка VLESS", "${node.endpointLabel}: $msg")
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.ERROR,
                    endpoint = node.endpointLabel,
                    errorMessage = msg,
                    activeVlessNodeId = node.id,
                    activeVlessTitle = displayLabel,
                    activeVlessCascadeLabel = cascadeLabel
                )
                Result.failure(e)
            }
        }
    }

    private suspend fun startVlessStatsAndVerification(
        generation: Long,
        displayLabel: String,
        cascadeLabel: String,
        endpoint: String
    ) {
        stopStatsPolling()
        statsJob = scope.launch {
            while (isActive && sessionGeneration == generation) {
                val stats = glBoxClient.getStatsIfConnected()
                if (stats != null && stats.size >= 2) {
                    _vpnTrafficStats.update { prev ->
                        prev.copy(
                            rxBytes = stats[0].coerceAtLeast(0L),
                            txBytes = stats[1].coerceAtLeast(0L),
                            sessionId = generation
                        )
                    }
                }
                delay(1_000L)
            }
        }

        verificationJob?.cancel()
        verificationJob = scope.launch {
            delay(1_500L)
            if (!isActive || sessionGeneration != generation) return@launch
            val probe = runCatching {
                DiagnosticsEngine(appContext).verifyTunnelTrafficDetailed(requireTelegram = false)
            }.getOrNull()
            if (!isActive || sessionGeneration != generation) return@launch
            if (probe != null && probe.httpsOk) {
                _vpnStatus.update { cur ->
                    if (cur.state == VpnConnectionState.CONNECTED && cur.activeVlessNodeId != null) {
                        cur.copy(
                            verificationState = TunnelVerificationState.VERIFIED,
                            exitCountryCode = probe.exitCountryCode,
                            exitColo = probe.exitColo
                        )
                    } else cur
                }
                _vpnTrafficStats.update { prev ->
                    prev.copy(
                        verificationState = TunnelVerificationState.VERIFIED,
                        verifiedLatencyMs = probe.latencyMs
                    )
                }
                val locTag = probe.exitCountryCode?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                val latTag = probe.latencyMs?.let { " · ${it} мс" }.orEmpty()
                GlwarpTunnelService.updateNotificationIfRunning(
                    context = appContext,
                    title = "GLWARP • $displayLabel",
                    subtitle = "$cascadeLabel$locTag$latTag"
                )
            }
        }
    }

    private data class PreparedTunnelConfig(
        val text: String,
        val strippedAwg3Keys: Boolean
    )

    /**
     * Applies only the user's split-tunneling choice. Every AWG/AWG 3.1 parameter, obfuscation
     * key, I1/SNI and MTU stays exactly as generated/imported for both WARP and Proton profiles:
     * Proton's standard WireGuard server ignores junk/timers, while ТСПУ in RU needs them intact.
     */
    private fun prepareTunnelConfigText(
        rawConfig: String,
        provider: VpnProvider,
        label: String,
        appSplitMode: AppSplitMode,
        packages: Set<String>
    ): PreparedTunnelConfig {
        val prepared = AwgConfigSanitizer.prepareTunnelConfigForProvider(
            rawConfig = rawConfig,
            provider = provider,
            appSplitMode = appSplitMode,
            packages = packages
        )
        if (prepared.strippedAwg3Keys) {
            Log.i(TAG, "Profile $label (${AwgConfigSanitizer.extractEndpoint(rawConfig)}): AWG 3.1 keys sanitized")
        }
        return PreparedTunnelConfig(
            text = prepared.sanitizedConfig,
            strippedAwg3Keys = prepared.strippedAwg3Keys
        )
    }

    private fun buildUnderlyingSignature(network: Network, linkProperties: LinkProperties?): String {
        val iface = linkProperties?.interfaceName.orEmpty()
        val addrs = linkProperties?.linkAddresses
            ?.mapNotNull { it.address }
            ?.filter { !it.isLinkLocalAddress && !it.isLoopbackAddress }
            ?.mapNotNull { it.hostAddress }
            ?.sorted()
            ?.joinToString(",")
            .orEmpty()
        return "${network.networkHandle}|$iface|$addrs"
    }

    private fun hasUnderlyingInternetNetwork(): Boolean {
        val cm = connectivityManager ?: return true
        return runCatching {
            cm.allNetworks.any { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@any false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }
        }.getOrDefault(true)
    }

    private fun registerUnderlyingNetworkCallback(generation: Long) {
        stopNetworkMonitoring()
        val cm = connectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        var baselineSignature: String? = null
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handleUnderlyingUpdate(network, runCatching { cm.getLinkProperties(network) }.getOrNull())
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                handleUnderlyingUpdate(network, linkProperties)
            }

            private fun handleUnderlyingUpdate(network: Network, linkProperties: LinkProperties?) {
                if (sessionGeneration != generation) return
                val session = activeSession ?: return
                if (!session.autoRecoveryEnabled) return
                val sig = buildUnderlyingSignature(network, linkProperties)
                if (baselineSignature == null) {
                    baselineSignature = sig
                    return
                }
                if (sig == baselineSignature) return
                baselineSignature = sig
                Log.i(TAG, "Underlying network changed ($sig); scheduling tunnel refresh")
                networkDebounceJob?.cancel()
                networkDebounceJob = scope.launch {
                    delay(NETWORK_CHANGE_DEBOUNCE_MS)
                    if (sessionGeneration == generation && activeSession?.autoRecoveryEnabled == true) {
                        launchAutoRecovery(
                            expectedGeneration = generation,
                            reason = "Смена сети",
                            nextConsecutiveRecoveries = 0,
                            lastRecoveryMillis = System.currentTimeMillis(),
                            replaceExisting = true
                        )
                    }
                }
            }
        }
        runCatching {
            cm.registerNetworkCallback(request, callback)
            registeredNetworkCallback = callback
        }.onFailure { err ->
            Log.w(TAG, "Failed to register underlying network callback: ${err.message}")
        }
    }

    private fun isDeviceThermallyThrottled(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching {
            pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        }.getOrDefault(false)
    }

    private suspend fun recoverActiveTunnel(
        expectedGeneration: Long,
        reason: String,
        nextConsecutiveRecoveries: Int,
        lastRecoveryMillis: Long,
        allowFromRecovering: Boolean = false
    ) {
        fun isAllowedState(state: VpnConnectionState): Boolean =
            state == VpnConnectionState.CONNECTED ||
                (allowFromRecovering && state == VpnConnectionState.RECOVERING && activeSession != null)

        val sessionAtEntry = activeSession ?: return
        if (sessionGeneration != expectedGeneration) return
        if (!sessionAtEntry.autoRecoveryEnabled) return
        if (!isAllowedState(_vpnStatus.value.state)) return

        val isNetworkChange = reason == "Смена сети"
        if (isNetworkChange) {
            resetAutoRecoveryBackoffState()
        }
        val waitDelayMs = if (isNetworkChange) {
            0L
        } else {
            when (val decision = autoRecoveryBackoff.nextDecision()) {
                is AutoRecoveryDecision.Paused -> {
                    if (decision.justStarted) {
                        stopStatsPolling()
                        showAutoRecoveryPaused(
                            pauseUntilMillis = decision.pauseUntilMillis,
                            expectedGeneration = expectedGeneration,
                            session = sessionAtEntry,
                            reason = reason
                        )
                    }
                    return
                }
                is AutoRecoveryDecision.Delay -> decision.delayMs
            }
        }

        // Delay outside the mutex so a manual Connect/Retry can preempt the pending auto-retry
        // immediately (it increments sessionGeneration and resets the backoff ladder).
        if (waitDelayMs > 0L) {
            Log.i(TAG, "Auto-recovery backoff ${waitDelayMs}ms before reconnect ($reason)")
            logStore.warning(
                title = "Повтор через ${waitDelayMs / 1000L}с",
                detail = reason
            )
            _vpnStatus.update { current ->
                if (current.state == VpnConnectionState.CONNECTED &&
                    current.recoveryStepText.isNullOrBlank()
                ) {
                    current.copy(recoveryStepText = "Пауза перед автоповтором (${waitDelayMs / 1000} с)…")
                } else {
                    current
                }
            }
            delay(waitDelayMs)
            if (sessionGeneration != expectedGeneration ||
                activeSession !== sessionAtEntry ||
                !sessionAtEntry.autoRecoveryEnabled ||
                !isAllowedState(_vpnStatus.value.state)
            ) {
                return
            }
        }

        // Thermal protection: defer automatic background reconnects when the device is severely
        // throttled (API 29+). Manual connect() never goes through this method.
        var loggedThermalDefer = false
        while (isDeviceThermallyThrottled()) {
            if (!loggedThermalDefer) {
                loggedThermalDefer = true
                Log.w(TAG, "Auto-recovery deferred due to severe thermal status ($reason)")
                logStore.warning(
                    title = "Автоповтор отложен",
                    detail = "Перегрев устройства ($reason)"
                )
            }
            _vpnStatus.update { current ->
                if (current.state == VpnConnectionState.CONNECTED && sessionGeneration == expectedGeneration) {
                    current.copy(recoveryStepText = "Автоповтор отложен из-за нагрева устройства")
                } else {
                    current
                }
            }
            delay(THERMAL_DEFER_DELAY_MS)
            if (sessionGeneration != expectedGeneration ||
                activeSession !== sessionAtEntry ||
                !sessionAtEntry.autoRecoveryEnabled ||
                !isAllowedState(_vpnStatus.value.state)
            ) {
                return
            }
        }

        mutex.withLock {
            if (sessionGeneration != expectedGeneration) return
            val session = activeSession ?: return
            if (session !== sessionAtEntry) return
            if (!session.autoRecoveryEnabled) return
            if (!isAllowedState(_vpnStatus.value.state)) return

            Log.i(TAG, "Auto-recovering VPN tunnel ($reason, attempt=$nextConsecutiveRecoveries)")
            _vpnStatus.update { current ->
                if (isAllowedState(current.state) && sessionGeneration == expectedGeneration) {
                    current.copy(
                        state = VpnConnectionState.RECOVERING,
                        verificationState = TunnelVerificationState.RECOVERING
                    )
                } else {
                    current
                }
            }
            updateVerificationState(expectedGeneration, TunnelVerificationState.RECOVERING)
            runCatching {
                GlwarpTunnelService.updateNotificationIfRunning(
                    context = appContext,
                    title = "GLWARP VPN • ${session.displayLabel}",
                    subtitle = "Переподключение ($reason)..."
                )
            }

            val myGeneration = ++sessionGeneration
            stopStatsPolling()
            stopNetworkMonitoring()
            // Close the previous tunnel/socket first so the backend binds a fresh local UDP
            // port and the NAT/DPI sees a new 5-tuple before the next attempt.
            tearDownTunnelUnlocked()

            val effectiveSession = if (reason == "Смена сети") {
                session.copy(recoveryStepText = "Переподключение после смены сети")
            } else {
                buildRotatedRecoverySession(session, nextConsecutiveRecoveries, reason)
            }
            activeSession = effectiveSession

            try {
                applyGeoIpExcludedRoutes()
                goBackend.setState(tunnel, Tunnel.State.UP, effectiveSession.parsedConfig)
                val actualState = runCatching { goBackend.getState(tunnel) }.getOrNull()
                if (actualState != Tunnel.State.UP) {
                    throw IllegalStateException("Туннель был остановлен системой при переподключении")
                }

                val refreshedAt = System.currentTimeMillis()
                val fallbackRoot = effectiveSession.rootOriginalConfig
                val isOffRoot = effectiveSession.originalConfig.id != fallbackRoot.id
                _vpnStatus.update { current ->
                    current.copy(
                        state = VpnConnectionState.CONNECTED,
                        activeConfig = effectiveSession.config,
                        endpoint = effectiveSession.endpoint,
                        strippedAwg3Notice = effectiveSession.strippedAwg3Keys,
                        verificationState = TunnelVerificationState.CHECKING,
                        exitIp = null,
                        exitCountryCode = null,
                        exitColo = null,
                        warpState = null,
                        recoveryStepText = effectiveSession.recoveryStepText,
                        fallbackFromConfigId = if (isOffRoot) fallbackRoot.id else current.fallbackFromConfigId,
                        fallbackFromConfigName = if (isOffRoot) fallbackRoot.displayTitle() else current.fallbackFromConfigName,
                        fallbackReason = if (isOffRoot) reason else current.fallbackReason
                    )
                }
                _vpnTrafficStats.value = VpnTrafficStats(
                    sessionId = myGeneration,
                    verificationState = TunnelVerificationState.CHECKING
                )
                runCatching {
                    GlwarpTunnelService.updateNotificationIfRunning(
                        context = appContext,
                        title = "GLWARP VPN • ${effectiveSession.displayLabel}",
                        subtitle = "Проверка канала..."
                    )
                }

                registerUnderlyingNetworkCallback(myGeneration)
                launchTunnelVerification(myGeneration)
                val networkBucket = NetworkBucketResolver.currentBucket(appContext)
                val resolvedSni = effectiveSession.config.resolveSniDomain()

                startStatsPolling(
                    endpoint = effectiveSession.endpoint,
                    resolvedSni = resolvedSni,
                    networkBucket = networkBucket,
                    displayLabel = effectiveSession.displayLabel,
                    connectStartedAtMillis = refreshedAt,
                    generation = myGeneration,
                    maxRecoveries = maxRecoveriesFor(effectiveSession),
                    initialConsecutiveRecoveries = nextConsecutiveRecoveries,
                    initialLastRecoveryMillis = lastRecoveryMillis,
                    handshakeStallTimeoutMs = handshakeStallTimeoutMsFor(effectiveSession),
                    rxStallTimeoutMs = rxStallTimeoutMsFor(effectiveSession)
                )
            } catch (e: CancellationException) {
                val myJob = currentCoroutineContext()[Job]
                val isBeingReplaced = autoRecoveryJob?.isActive == true && autoRecoveryJob !== myJob
                if (!isBeingReplaced &&
                    sessionGeneration == myGeneration &&
                    _vpnStatus.value.state == VpnConnectionState.RECOVERING
                ) {
                    withContext(NonCancellable) {
                        val actualState = runCatching { goBackend.getState(tunnel) }.getOrNull()
                        if (actualState != Tunnel.State.UP) {
                            stopStatsPolling()
                            stopNetworkMonitoring()
                            activeSession = null
                            tearDownTunnelUnlocked()
                            stopTunnelService()
                            _vpnTrafficStats.value = VpnTrafficStats(sessionId = myGeneration)
                            _vpnStatus.value = VpnStatus(state = VpnConnectionState.DISCONNECTED)
                            logStore.info("Отключено")
                        }
                    }
                }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Auto-recovery failed: ${e.message}")
                val nextGen = ++sessionGeneration
                stopStatsPolling()
                stopNetworkMonitoring()
                resetAutoRecoveryBackoffState()
                activeSession = null
                tearDownTunnelUnlocked()
                stopTunnelService()
                _vpnTrafficStats.value = VpnTrafficStats(sessionId = nextGen)
                val readableError = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: e.javaClass.simpleName
                logStore.error("Ошибка переподключения", "${session.endpoint}: $readableError")
                _vpnStatus.value = VpnStatus(
                    state = VpnConnectionState.ERROR,
                    activeConfig = session.config,
                    endpoint = session.endpoint,
                    errorMessage = readableError
                )
            }
        }
    }

    private fun showAutoRecoveryPaused(
        pauseUntilMillis: Long,
        expectedGeneration: Long,
        session: ActiveSession,
        reason: String
    ) {
        Log.w(TAG, "Auto-recovery paused until $pauseUntilMillis ($reason)")
        logStore.error(
            title = "Повторы приостановлены (10 мин)",
            detail = "$reason · попробуйте авиарежим на 10с для смены IP"
        )
        _vpnStatus.update { current ->
            if (current.state == VpnConnectionState.CONNECTED) {
                current.copy(
                    verificationState = TunnelVerificationState.NO_TRAFFIC,
                    recoveryStepText = AutoRecoveryBackoff.PAUSED_MESSAGE
                )
            } else {
                current
            }
        }
        runCatching {
            GlwarpTunnelService.updateNotificationIfRunning(
                context = appContext,
                title = "GLWARP VPN • ${session.displayLabel}",
                subtitle = "Повторы приостановлены — подождите 10–15 мин"
            )
        }
        autoRecoveryResumeJob?.cancel()
        autoRecoveryResumeJob = scope.launch {
            val waitMs = (pauseUntilMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            if (waitMs > 0L) delay(waitMs)
            if (sessionGeneration != expectedGeneration) return@launch
            val currentSession = activeSession ?: return@launch
            if (currentSession !== session || !currentSession.autoRecoveryEnabled) return@launch
            autoRecoveryBackoff.reset()
            autoRecoveryResumeJob = null
            _vpnStatus.update { current ->
                if (current.recoveryStepText == AutoRecoveryBackoff.PAUSED_MESSAGE) {
                    current.copy(recoveryStepText = null)
                } else {
                    current
                }
            }
            launchAutoRecovery(
                expectedGeneration = expectedGeneration,
                reason = "Повтор после паузы",
                nextConsecutiveRecoveries = 1,
                lastRecoveryMillis = System.currentTimeMillis()
            )
        }
    }

    private fun maxRecoveriesFor(session: ActiveSession): Int =
        maxRecoveriesForProvider(
            provider = session.originalConfig.provider,
            fallbackCount = session.fallbackConfigs.size
        )

    private fun currentAttemptFor(session: ActiveSession): Int =
        currentAttemptFor(
            provider = session.originalConfig.provider,
            fallbackIndex = session.fallbackIndex,
            serverAttempt = session.serverAttempt
        )

    /**
     * Proton endpoints are often plain WireGuard servers behind a slow entry IP, so they get a
     * longer first-handshake budget. WARP is owned by Cloudflare and answers quickly.
     */
    private fun handshakeStallTimeoutMsFor(session: ActiveSession?): Long =
        handshakeStallTimeoutMsForProvider(
            session?.originalConfig?.provider ?: VpnProvider.CLOUDFLARE_WARP
        )

    private fun rxStallTimeoutMsFor(session: ActiveSession?): Long =
        rxStallTimeoutMsForProvider(
            session?.originalConfig?.provider ?: VpnProvider.CLOUDFLARE_WARP
        )

    private fun updateVerificationState(
        generation: Long,
        state: TunnelVerificationState,
        latencyMs: Long? = null,
        exitIp: String? = null,
        exitCountryCode: String? = null,
        exitColo: String? = null,
        warpState: String? = null
    ) {
        if (sessionGeneration != generation) return
        val cleanIp = exitIp?.trim()?.takeIf { it.isNotBlank() }
        val cleanCountry = exitCountryCode?.trim()?.takeIf { it.isNotBlank() }
        val cleanColo = exitColo?.trim()?.takeIf { it.isNotBlank() }
        val cleanWarp = warpState?.trim()?.takeIf { it.isNotBlank() }
        _vpnStatus.update { current ->
            if ((current.state != VpnConnectionState.CONNECTED && current.state != VpnConnectionState.RECOVERING) ||
                sessionGeneration != generation
            ) {
                current
            } else if (state == TunnelVerificationState.CHECKING || state == TunnelVerificationState.RECOVERING) {
                current.copy(
                    state = if (state == TunnelVerificationState.RECOVERING) VpnConnectionState.RECOVERING else current.state,
                    verificationState = state,
                    exitIp = null,
                    exitCountryCode = null,
                    exitColo = null,
                    warpState = null
                )
            } else {
                current.copy(
                    state = VpnConnectionState.CONNECTED,
                    verificationState = state,
                    exitIp = cleanIp ?: current.exitIp,
                    exitCountryCode = cleanCountry ?: current.exitCountryCode,
                    exitColo = cleanColo ?: current.exitColo,
                    warpState = cleanWarp ?: current.warpState,
                    recoveryStepText = if (state == TunnelVerificationState.VERIFIED) {
                        null
                    } else {
                        current.recoveryStepText
                    }
                )
            }
        }
        _vpnTrafficStats.update { current ->
            if (current.sessionId != generation) {
                current
            } else {
                current.copy(
                    verificationState = state,
                    verifiedLatencyMs = latencyMs ?: current.verifiedLatencyMs
                )
            }
        }
    }

    private fun buildRotatedRecoverySession(
        session: ActiveSession,
        attempt: Int,
        reason: String? = null
    ): ActiveSession {
        val provider = session.originalConfig.provider
        val isProton = provider == VpnProvider.PROTON_VPN
        val isSelfHosted = provider == VpnProvider.SELF_HOSTED
        val nextServerAttempt = session.serverAttempt + 1
        val maxSameServerAttempts = when (provider) {
            VpnProvider.PROTON_VPN -> PROTON_MAX_SAME_SERVER_RETRIES
            VpnProvider.SELF_HOSTED -> SELF_HOSTED_MAX_SAME_SERVER_RETRIES
            VpnProvider.CLOUDFLARE_WARP -> SAME_SERVER_MAX_ROTATIONS
        }
        val nextTelegramAttempts = if (reason == REASON_TELEGRAM_UNREACHABLE) {
            session.telegramRecoveryAttempts + 1
        } else {
            session.telegramRecoveryAttempts
        }

        if (nextServerAttempt > maxSameServerAttempts && session.fallbackIndex < session.fallbackConfigs.size) {
            val bucket = NetworkBucketResolver.currentBucket(appContext)
            if (session.endpoint.isNotBlank()) {
                endpointStatsRepo.recordFailure(session.endpoint, bucket)
            }
            var idx = session.fallbackIndex
            while (idx < session.fallbackConfigs.size) {
                val fallback = session.fallbackConfigs[idx]
                idx++
                if (fallback.provider != session.originalConfig.provider) continue
                val sanitized = AwgConfigSanitizer.sanitizeForAwg2Backend(fallback.content)
                val prepared = prepareTunnelConfigText(
                    rawConfig = sanitized.sanitizedConfig,
                    provider = fallback.provider,
                    label = fallback.fileName,
                    appSplitMode = session.appSplitMode,
                    packages = session.validPackages
                )
                val finalText = prepared.text
                val parsed = runCatching {
                    AwgConfigValidator.validateOrThrow(finalText)
                    Config.parse(BufferedReader(StringReader(finalText)))
                }.getOrNull() ?: continue
                val newEndpoint = AwgConfigSanitizer.extractEndpoint(fallback.content)
                val newLabel = newEndpoint.ifBlank { fallback.fileName }
                Log.i(TAG, "Failing over from ${session.endpoint} to fallback profile ${fallback.fileName} ($newLabel)")
                logStore.info(
                    title = "Переход на резервный профиль",
                    detail = "${session.endpoint} → $newLabel"
                )
                return session.copy(
                    originalConfig = fallback,
                    originalFinalConfigText = finalText,
                    originalPort = AwgConfigSanitizer.extractEndpointPort(finalText),
                    config = fallback,
                    finalConfigText = finalText,
                    parsedConfig = parsed,
                    endpoint = newEndpoint,
                    displayLabel = newLabel,
                    strippedAwg3Keys = sanitized.strippedAwg3Keys || prepared.strippedAwg3Keys,
                    fallbackIndex = idx,
                    serverAttempt = 0,
                    triedEndpoints = session.triedEndpoints + setOfNotNull(
                        newEndpoint.trim().takeIf { it.isNotBlank() }
                    ),
                    telegramRecoveryAttempts = nextTelegramAttempts,
                    recoveryStepText = "Резервный профиль: $newLabel"
                )
            }
        }
        if (nextServerAttempt > maxSameServerAttempts) {
            return session
        }

        if (isProton) {
            val bucket = NetworkBucketResolver.currentBucket(appContext)
            val currentSni = session.config.resolveSniDomain()
            val memory = runCatching { endpointStatsRepo.snapshot(bucket) }.getOrNull()
            val recentlyFailed = memory?.recentlyFailedSni.orEmpty()
            val preferredSni = memory?.preferredSni
            val currentLocalPort = AwgConfigSanitizer.extractListenPort(session.finalConfigText)
            val currentRemotePort = AwgConfigSanitizer.extractEndpointPort(session.finalConfigText)
                ?: session.originalPort
            val mutation = buildProtonRecoveryMutation(
                baseConfigText = session.originalFinalConfigText,
                currentSni = currentSni,
                attempt = nextServerAttempt,
                currentLocalPort = currentLocalPort,
                currentRemotePort = currentRemotePort,
                recentlyFailedSni = recentlyFailed,
                preferredSni = preferredSni
            )
            val reparsed = runCatching {
                Config.parse(BufferedReader(StringReader(mutation.configText)))
            }.getOrNull() ?: return session
            val updatedConfig = session.originalConfig.copy(
                content = mutation.configText,
                usedSniDomain = mutation.sni
            )
            val newEndpoint = AwgConfigSanitizer.extractEndpoint(mutation.configText)
                .ifBlank { session.endpoint }
            val awgSuffix = if (mutation.downgradedToAwg2) " (AWG 2.0)" else ""
            val portPart = mutation.remotePort?.let { "порт $it, " }.orEmpty()
            val maskLabel = if (mutation.maskProtocol == RecoveryMaskProtocol.QUIC && !mutation.sni.isNullOrBlank()) {
                "SNI ${mutation.sni}"
            } else {
                mutation.maskProtocol.displayLabel
            }
            val stepText = "Попытка $nextServerAttempt/$maxSameServerAttempts: ${portPart}$maskLabel$awgSuffix"
            Log.i(
                TAG,
                "Proton recovery rotates endpoint ${session.endpoint} -> $newEndpoint: " +
                    "mask=${mutation.maskProtocol.name}, SNI=$currentSni -> ${mutation.sni}, " +
                    "localPort=${mutation.localPort}, awg2Fallback=${mutation.downgradedToAwg2} (attempt=$attempt)"
            )
            logStore.info(
                title = "Proton попытка $nextServerAttempt/$maxSameServerAttempts",
                detail = "${session.endpoint} → $newEndpoint · $maskLabel$awgSuffix"
            )
            return session.copy(
                config = updatedConfig,
                finalConfigText = mutation.configText,
                parsedConfig = reparsed,
                endpoint = newEndpoint,
                displayLabel = newEndpoint.ifBlank { session.displayLabel },
                serverAttempt = nextServerAttempt,
                telegramRecoveryAttempts = nextTelegramAttempts,
                recoveryStepText = stepText
            )
        }

        if (isSelfHosted) {
            val bucket = NetworkBucketResolver.currentBucket(appContext)
            val currentSni = session.config.resolveSniDomain()
            val memory = runCatching { endpointStatsRepo.snapshot(bucket) }.getOrNull()
            val recentlyFailed = memory?.recentlyFailedSni.orEmpty()
            val preferredSni = memory?.preferredSni
            val currentLocalPort = AwgConfigSanitizer.extractListenPort(session.finalConfigText)
            val mutation = buildSelfHostedRecoveryMutation(
                baseConfigText = session.originalFinalConfigText,
                currentSni = currentSni,
                attempt = nextServerAttempt,
                currentLocalPort = currentLocalPort,
                recentlyFailedSni = recentlyFailed,
                preferredSni = preferredSni
            )
            val reparsed = runCatching {
                Config.parse(BufferedReader(StringReader(mutation.configText)))
            }.getOrNull() ?: return session
            val updatedConfig = session.originalConfig.copy(
                content = mutation.configText,
                usedSniDomain = if (mutation.rotatedMask) {
                    mutation.sni
                } else {
                    session.originalConfig.usedSniDomain
                }
            )
            val maskLabel = when {
                !mutation.rotatedMask -> "исходная маска"
                mutation.maskProtocol == RecoveryMaskProtocol.QUIC && !mutation.sni.isNullOrBlank() ->
                    "SNI ${mutation.sni}"
                else -> mutation.maskProtocol.displayLabel
            }
            val stepText = "Попытка $nextServerAttempt/$maxSameServerAttempts: порт ${mutation.localPort}, $maskLabel"
            Log.i(
                TAG,
                "Self-hosted recovery keeps endpoint ${session.endpoint}: " +
                    "mask=${mutation.maskProtocol.name}, rotatedMask=${mutation.rotatedMask}, " +
                    "SNI=$currentSni -> ${mutation.sni}, localPort=$currentLocalPort -> ${mutation.localPort} " +
                    "(attempt=$attempt)"
            )
            logStore.info(
                title = "VPS попытка $nextServerAttempt/$maxSameServerAttempts",
                detail = "${session.endpoint} · порт ${mutation.localPort} · $maskLabel"
            )
            return session.copy(
                config = updatedConfig,
                finalConfigText = mutation.configText,
                parsedConfig = reparsed,
                endpoint = session.endpoint,
                displayLabel = session.displayLabel,
                serverAttempt = nextServerAttempt,
                telegramRecoveryAttempts = nextTelegramAttempts,
                recoveryStepText = stepText
            )
        }

        val bucket = NetworkBucketResolver.currentBucket(appContext)
        val memory = runCatching { endpointStatsRepo.snapshot(bucket) }.getOrNull()
        val currentSni = session.config.resolveSniDomain()
        val currentLocalPort = AwgConfigSanitizer.extractListenPort(session.finalConfigText)
        val currentEndpoint = session.endpoint.ifBlank {
            AwgConfigSanitizer.extractEndpoint(session.finalConfigText)
        }
        val fallbackEndpoints = session.fallbackConfigs.mapNotNull {
            AwgConfigSanitizer.extractEndpoint(it.content).trim().takeIf { ep -> ep.isNotBlank() }
        }
        val excludedEndpoints = buildSet {
            addAll(session.triedEndpoints)
            addAll(memory?.recentlyFailedEndpoints.orEmpty())
            addAll(fallbackEndpoints)
            currentEndpoint.trim().takeIf { it.isNotBlank() }?.let(::add)
        }
        val mutation = buildWarpRecoveryMutation(
            baseConfigText = session.originalFinalConfigText,
            currentSni = currentSni,
            currentLocalPort = currentLocalPort,
            attempt = nextServerAttempt,
            currentEndpoint = currentEndpoint,
            excludedEndpoints = excludedEndpoints
        )
        val reparsed = runCatching {
            Config.parse(BufferedReader(StringReader(mutation.configText)))
        }.getOrNull() ?: return session
        val updatedConfig = session.originalConfig.copy(
            content = mutation.configText,
            usedSniDomain = if (mutation.maskProtocol == RecoveryMaskProtocol.QUIC) {
                mutation.sni ?: session.originalConfig.usedSniDomain
            } else {
                null
            }
        )
        val newEndpoint = AwgConfigSanitizer.extractEndpoint(mutation.configText).ifBlank { session.endpoint }
        val isAwg2 = !AwgConfigSanitizer.hasAwg3Parameters(mutation.configText)
        val awgSuffix = if (isAwg2) " (AWG 2.0)" else ""
        val stepText = when {
            mutation.maskProtocol != RecoveryMaskProtocol.QUIC ->
                "Попытка $nextServerAttempt/$maxSameServerAttempts: $newEndpoint, ${mutation.maskProtocol.displayLabel}$awgSuffix"
            mutation.rotatedSni ->
                "Попытка $nextServerAttempt/$maxSameServerAttempts: $newEndpoint, SNI ${mutation.sni}"
            else ->
                "Попытка $nextServerAttempt/$maxSameServerAttempts: $newEndpoint, порт ${mutation.localPort}"
        }
        Log.i(
            TAG,
            "Rotating WARP recovery config: endpoint=$currentEndpoint -> $newEndpoint, " +
                "localPort=$currentLocalPort -> ${mutation.localPort}, " +
                "mask=${mutation.maskProtocol.name}, " +
                "SNI=${if (mutation.maskProtocol == RecoveryMaskProtocol.QUIC) (mutation.sni ?: currentSni) else null} " +
                "(attempt=$attempt, rotatedSni=${mutation.rotatedSni})"
        )
        logStore.info(
            title = "WARP попытка $nextServerAttempt/$maxSameServerAttempts",
            detail = buildString {
                append("$currentEndpoint → $newEndpoint")
                if (mutation.maskProtocol != RecoveryMaskProtocol.QUIC) {
                    append(" · ${mutation.maskProtocol.displayLabel}")
                } else if (mutation.rotatedSni && !mutation.sni.isNullOrBlank()) {
                    append(" · SNI ${mutation.sni}")
                }
                if (isAwg2) {
                    append(" · AWG 2.0")
                }
            }
        )
        return session.copy(
            config = updatedConfig,
            finalConfigText = mutation.configText,
            parsedConfig = reparsed,
            endpoint = newEndpoint,
            displayLabel = newEndpoint.ifBlank { session.displayLabel },
            serverAttempt = nextServerAttempt,
            triedEndpoints = session.triedEndpoints + setOfNotNull(
                newEndpoint.trim().takeIf { it.isNotBlank() }
            ),
            telegramRecoveryAttempts = nextTelegramAttempts,
            recoveryStepText = stepText
        )
    }

    private fun launchTunnelVerification(generation: Long) {
        verificationJob?.cancel()
        verificationJob = scope.launch {
            delay(VERIFICATION_SETTLE_DELAY_MS)
            if (!isActive || sessionGeneration != generation) return@launch
            val sessionAtStart = activeSession
            val provider = sessionAtStart?.originalConfig?.provider ?: VpnProvider.CLOUDFLARE_WARP
            // In INCLUDE split-tunnel mode the app itself is not routed through the VPN, so an
            // in-app HTTPS probe would bypass the tunnel. Trust handshake/RX evidence instead.
            val probeInsideVpn = canProbeTunnelFromApp(
                sessionAtStart?.appSplitMode ?: AppSplitMode.ALL
            )

            // Wait for the handshake instead of firing long HTTPS probes into a tunnel that is
            // still negotiating. A working Proton channel negotiates in ~1s; a blocked SNI/local
            // port fails fast and hands over to automatic SNI/ListenPort recovery.
            var stats = _vpnTrafficStats.value
            val handshakeDeadline = System.currentTimeMillis() + VERIFICATION_HANDSHAKE_WAIT_MS
            while (isActive &&
                sessionGeneration == generation &&
                stats.lastHandshakeMillis <= 0L &&
                System.currentTimeMillis() < handshakeDeadline
            ) {
                delay(HANDSHAKE_POLL_STEP_MS)
                if (!isActive || sessionGeneration != generation) return@launch
                stats = _vpnTrafficStats.value
            }
            if (!isActive || sessionGeneration != generation) return@launch

            val handshakePresent = stats.lastHandshakeMillis > 0L
            val result = if (probeInsideVpn && handshakePresent) {
                runCatching { diagnosticsEngine.verifyTunnelConnectivity(requireTelegram = true) }.getOrNull()
            } else {
                null
            }
            if (!isActive || sessionGeneration != generation) return@launch

            if (probeInsideVpn && handshakePresent && result?.httpsOk != true) {
                val evidenceDeadline = System.currentTimeMillis() + VERIFICATION_TRAFFIC_EVIDENCE_WAIT_MS
                while (isActive &&
                    sessionGeneration == generation &&
                    System.currentTimeMillis() < evidenceDeadline
                ) {
                    stats = _vpnTrafficStats.value
                    if (shouldTrustTunnelTraffic(stats.lastHandshakeMillis, stats.rxBytes)) break
                    delay(HANDSHAKE_POLL_STEP_MS)
                }
            }
            stats = _vpnTrafficStats.value

            val probeHttpsOk = result?.httpsOk == true
            val telegramUnreachable = probeInsideVpn &&
                handshakePresent &&
                probeHttpsOk &&
                result?.telegramOk == false
            val verifiedByProbe = probeHttpsOk && !telegramUnreachable
            val verifiedByTraffic = !telegramUnreachable && (
                shouldTrustTunnelTraffic(stats.lastHandshakeMillis, stats.rxBytes) ||
                    (!probeInsideVpn && stats.lastHandshakeMillis > 0L)
                )
            if (telegramUnreachable) {
                val session = activeSession
                val latencyMs = result?.latencyMs?.takeIf { it > 0L }
                    ?: (System.currentTimeMillis() -
                        (session?.connectedSinceMillis ?: System.currentTimeMillis())).coerceAtLeast(1L)
                updateVerificationState(
                    generation = generation,
                    state = TunnelVerificationState.TELEGRAM_UNREACHABLE,
                    latencyMs = latencyMs,
                    exitIp = result?.exitIp,
                    exitCountryCode = DiagnosticsEngine.resolveExitCountryForProvider(
                        provider = provider,
                        loc = result?.exitCountryCode,
                        colo = result?.exitColo
                    ),
                    exitColo = result?.exitColo,
                    warpState = result?.warpState
                )
                if (session != null) {
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    // Browser HTTPS works through this endpoint, but Telegram DC2/DC4 do not:
                    // never pin it as a verified seed and rotate the remote endpoint instead.
                    if (session.endpoint.isNotBlank()) {
                        endpointStatsRepo.recordFailure(session.endpoint, bucket)
                    }
                    runCatching {
                        GlwarpTunnelService.updateNotificationIfRunning(
                            context = appContext,
                            title = "GLWARP VPN • ${session.displayLabel}",
                            subtitle = "Интернет есть • Telegram недоступен"
                        )
                    }
                    val currentAttempt = currentAttemptFor(session)
                    val maxRecoveries = maxRecoveriesFor(session)
                    val canRotate = session.autoRecoveryEnabled &&
                        hasUnderlyingInternetNetwork() &&
                        currentAttempt < maxRecoveries &&
                        session.telegramRecoveryAttempts < TELEGRAM_UNREACHABLE_MAX_ROTATIONS
                    if (canRotate) {
                        Log.w(
                            TAG,
                            "Tunnel verified HTTPS but Telegram DC is unreachable on ${session.endpoint}; " +
                                "rotating endpoint (telegramAttempt=${session.telegramRecoveryAttempts + 1})"
                        )
                        launchAutoRecovery(
                            expectedGeneration = generation,
                            reason = REASON_TELEGRAM_UNREACHABLE,
                            nextConsecutiveRecoveries = currentAttempt + 1,
                            lastRecoveryMillis = System.currentTimeMillis()
                        )
                    }
                }
                return@launch
            }
            if (verifiedByProbe || verifiedByTraffic) {
                resetAutoRecoveryBackoff()
                val session = activeSession
                if (session != null && session.telegramRecoveryAttempts != 0) {
                    // Give the next Telegram outage a fresh rotation budget.
                    activeSession = session.copy(telegramRecoveryAttempts = 0)
                }
                val latencyMs = result?.latencyMs?.takeIf { it > 0L }
                    ?: (System.currentTimeMillis() -
                        (session?.connectedSinceMillis ?: System.currentTimeMillis())).coerceAtLeast(1L)
                updateVerificationState(
                    generation = generation,
                    state = TunnelVerificationState.VERIFIED,
                    latencyMs = latencyMs,
                    exitIp = result?.exitIp,
                    exitCountryCode = DiagnosticsEngine.resolveExitCountryForProvider(
                        provider = provider,
                        loc = result?.exitCountryCode,
                        colo = result?.exitColo
                    ),
                    exitColo = result?.exitColo,
                    warpState = result?.warpState
                )
                if (session != null && session.endpoint.isNotBlank()) {
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    endpointStatsRepo.recordSuccess(session.endpoint, latencyMs, bucket)
                    session.config.resolveSniDomain()?.takeIf { it.isNotBlank() }?.let { sni ->
                        endpointStatsRepo.recordSuccessfulSni(sni, bucket)
                    }
                    val exitInfo = listOfNotNull(
                        result?.exitIp?.takeIf { it.isNotBlank() },
                        result?.exitColo?.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    logStore.success(
                        title = "Канал работает · ${latencyMs} мс",
                        detail = buildString {
                            append(session.endpoint)
                            if (exitInfo.isNotBlank()) append(" · $exitInfo")
                        }
                    )
                    runCatching {
                        GlwarpTunnelService.updateNotificationIfRunning(
                            context = appContext,
                            title = "GLWARP VPN • ${session.displayLabel}",
                            subtitle = "Подключено • $latencyMs мс"
                        )
                    }
                }
                return@launch
            }

            updateVerificationState(
                generation = generation,
                state = TunnelVerificationState.NO_TRAFFIC,
                latencyMs = result?.latencyMs,
                exitCountryCode = DiagnosticsEngine.resolveExitCountryForProvider(
                    provider = provider,
                    loc = result?.exitCountryCode,
                    colo = result?.exitColo
                ),
                exitColo = result?.exitColo
            )

            val session = activeSession
            val currentAttempt = session?.let { currentAttemptFor(it) } ?: 0
            val maxRecoveries = session?.let { maxRecoveriesFor(it) } ?: 0
            val networkAvailable = hasUnderlyingInternetNetwork()
            val shouldRecover = session != null &&
                shouldTriggerVerificationRecovery(
                    provider = session.originalConfig.provider,
                    verificationSucceeded = false,
                    lastHandshakeMillis = stats.lastHandshakeMillis,
                    rxBytes = stats.rxBytes,
                    autoRecovery = session.autoRecoveryEnabled,
                    networkAvailable = networkAvailable,
                    currentAttempt = currentAttempt,
                    maxRecoveries = maxRecoveries
                )
            val failReason = if (stats.lastHandshakeMillis <= 0L) {
                "Нет Handshake"
            } else {
                "Трафик не проходит (SNI/ТСПУ)"
            }
            if (session != null) {
                val bucket = NetworkBucketResolver.currentBucket(appContext)
                val isCustomOrProton = session.originalConfig.provider != VpnProvider.CLOUDFLARE_WARP
                val failedSni = session.config.resolveSniDomain()?.takeIf { it.isNotBlank() }
                if (isCustomOrProton) {
                    failedSni?.let { sni -> endpointStatsRepo.recordFailedSni(sni, bucket) }
                } else if (stats.lastHandshakeMillis <= 0L) {
                    if (session.endpoint.isNotBlank()) {
                        endpointStatsRepo.recordFailure(session.endpoint, bucket)
                    }
                } else {
                    failedSni?.let { sni -> endpointStatsRepo.recordFailedSni(sni, bucket) }
                }
            }
            if (shouldRecover) {
                val recoverableSession = session ?: return@launch
                Log.w(
                    TAG,
                    "Tunnel verification failed for ${recoverableSession.endpoint} " +
                        "(handshake=${stats.lastHandshakeMillis > 0L}, rx=${stats.rxBytes}); " +
                        "triggering recovery #${currentAttempt + 1}"
                )
                logStore.warning(
                    title = "$failReason · ${recoverableSession.endpoint}",
                    detail = "handshake=${if (stats.lastHandshakeMillis > 0L) "да" else "нет"}, ↓${formatBytes(stats.rxBytes)}, ↑${formatBytes(stats.txBytes)}"
                )
                // Launch outside the verification job: recovery cancels verification as part of
                // its own reconnect cycle, which would otherwise cancel this call mid-flight.
                launchAutoRecovery(
                    expectedGeneration = generation,
                    reason = failReason,
                    nextConsecutiveRecoveries = currentAttempt + 1,
                    lastRecoveryMillis = System.currentTimeMillis()
                )
            } else if (session != null) {
                val whyNoRecovery = when {
                    !session.autoRecoveryEnabled -> "авто-восстановление выключено"
                    !networkAvailable -> "нет базовой сети"
                    currentAttempt >= maxRecoveries -> "лимит попыток ($currentAttempt/$maxRecoveries)"
                    else -> "повтор не запущен"
                }
                Log.w(
                    TAG,
                    "Tunnel verification failed for ${session.endpoint} " +
                        "(handshake=${stats.lastHandshakeMillis > 0L}, rx=${stats.rxBytes}); " +
                        "recovery skipped: $whyNoRecovery"
                )
                logStore.error(
                    title = "$failReason · ${session.endpoint}",
                    detail = "handshake=${if (stats.lastHandshakeMillis > 0L) "да" else "нет"}, ↓${formatBytes(stats.rxBytes)}, ↑${formatBytes(stats.txBytes)} · $whyNoRecovery"
                )
            }
        }
    }

    private fun startStatsPolling(
        endpoint: String,
        resolvedSni: String?,
        networkBucket: NetworkBucket,
        displayLabel: String,
        connectStartedAtMillis: Long,
        generation: Long,
        maxRecoveries: Int = TunnelHealthTracker.DEFAULT_MAX_CONSECUTIVE_RECOVERIES,
        initialConsecutiveRecoveries: Int = 0,
        initialLastRecoveryMillis: Long = 0L,
        handshakeStallTimeoutMs: Long = TunnelHealthTracker.DEFAULT_HANDSHAKE_STALL_TIMEOUT_MS,
        rxStallTimeoutMs: Long = TunnelHealthTracker.DEFAULT_RX_STALL_TIMEOUT_MS
    ) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var lastNotificationUpdateMillis = 0L
            var lastSubtitle = ""
            var handshakeSeen = false
            var trafficVerified = false
            val healthTracker = TunnelHealthTracker(
                connectStartedAtMillis = connectStartedAtMillis,
                handshakeStallTimeoutMs = handshakeStallTimeoutMs,
                rxStallTimeoutMs = rxStallTimeoutMs,
                maxConsecutiveRecoveries = maxRecoveries,
                initialConsecutiveRecoveries = initialConsecutiveRecoveries,
                initialLastRecoveryMillis = initialLastRecoveryMillis
            )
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
                    if (_vpnTrafficStats.value.verificationState == TunnelVerificationState.NO_TRAFFIC &&
                        verificationJob?.isActive != true
                    ) {
                        launchTunnelVerification(generation)
                    }
                }

                if (!trafficVerified && latestHandshake > 0L && rx >= VERIFIED_RX_BYTES_THRESHOLD) {
                    trafficVerified = true
                    if (_vpnTrafficStats.value.verificationState == TunnelVerificationState.NO_TRAFFIC &&
                        verificationJob?.isActive != true
                    ) {
                        launchTunnelVerification(generation)
                    }
                    // Pin the endpoint as a verified seed only after live verification confirms
                    // both neutral HTTPS and Telegram; TELEGRAM_UNREACHABLE must not be cached.
                    if (endpoint.isNotBlank() &&
                        _vpnStatus.value.verificationState == TunnelVerificationState.VERIFIED
                    ) {
                        val latencyMs = (System.currentTimeMillis() - connectStartedAtMillis).coerceAtLeast(1L)
                        endpointStatsRepo.recordSuccess(endpoint, latencyMs, networkBucket)
                    }
                    // SNI is remembered only after verification succeeds (see launchTunnelVerification).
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
                        current.copy(
                            rxBytes = rx,
                            txBytes = tx,
                            lastHandshakeMillis = nextHandshake,
                            sessionId = generation
                        )
                    }
                }

                val now = System.currentTimeMillis()
                if (activeSession?.autoRecoveryEnabled == true) {
                    val decision = healthTracker.onTick(
                        nowMillis = now,
                        rxBytes = rx,
                        txBytes = tx,
                        latestHandshakeMillis = latestHandshake,
                        hasUnderlyingNetwork = hasUnderlyingInternetNetwork()
                    )
                    if (decision != TunnelHealthDecision.HEALTHY) {
                        val reason = when (decision) {
                            TunnelHealthDecision.RECOVER_HANDSHAKE_TIMEOUT -> "Нет Handshake"
                            TunnelHealthDecision.RECOVER_RX_STALL -> "Зависание канала"
                            TunnelHealthDecision.RECOVER_STALE_HANDSHAKE -> "Устаревшее рукопожатие"
                            TunnelHealthDecision.HEALTHY -> ""
                        }
                        val nextAttempt = healthTracker.consecutiveRecoveries
                        launchAutoRecovery(
                            expectedGeneration = generation,
                            reason = reason,
                            nextConsecutiveRecoveries = nextAttempt,
                            lastRecoveryMillis = now
                        )
                        break
                    }
                }

                val subtitle = "↓ ${formatBytes(rx)}  ↑ ${formatBytes(tx)}"
                if (now - lastNotificationUpdateMillis >= NOTIFICATION_UPDATE_INTERVAL_MS &&
                    subtitle != lastSubtitle
                ) {
                    lastNotificationUpdateMillis = now
                    lastSubtitle = subtitle
                    runCatching {
                        val currentLabel = activeSession?.displayLabel ?: displayLabel
                        GlwarpTunnelService.updateNotificationIfRunning(
                            context = appContext,
                            title = "GLWARP VPN • $currentLabel",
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
        private const val TAG = "GlwarpVpnManager"
        private const val HANDSHAKE_POLL_INTERVAL_MS = 1000L
        private const val STATS_POLL_INTERVAL_MS = 2000L
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = 5000L
        internal const val VERIFIED_RX_BYTES_THRESHOLD = 2048L
        private const val NETWORK_CHANGE_DEBOUNCE_MS = 800L
        private const val VERIFICATION_SETTLE_DELAY_MS = 250L
        private const val HANDSHAKE_POLL_STEP_MS = 150L
        private const val VERIFICATION_HANDSHAKE_WAIT_MS = 4_500L
        private const val VERIFICATION_TRAFFIC_EVIDENCE_WAIT_MS = 600L
        private const val PROTON_HANDSHAKE_STALL_TIMEOUT_MS = 8_000L
        private const val PROTON_RX_STALL_TIMEOUT_MS = 30_000L
        private const val SELF_HOSTED_HANDSHAKE_STALL_TIMEOUT_MS = 8_000L
        private const val SELF_HOSTED_RX_STALL_TIMEOUT_MS = 30_000L
        internal const val WARP_MAX_LOCAL_PORT_ATTEMPTS = 2
        internal const val TELEGRAM_UNREACHABLE_MAX_ROTATIONS = 3
        internal const val SAME_SERVER_MAX_ROTATIONS = 5
        internal const val PROTON_MAX_SAME_SERVER_RETRIES = 3
        internal const val SELF_HOSTED_MAX_SAME_SERVER_RETRIES = 4
        internal const val MAX_FALLBACK_PROFILES = 3
        private const val REASON_TELEGRAM_UNREACHABLE = "Telegram не отвечает"
        internal val RECOVERY_SNI_DOMAINS = listOf(
            "ivi.ru",
            "kopilkaurokov.ru",
            "gosuslugi.ru",
            "max.ru",
            "2gis.ru",
            "is74.ru",
            "yandex.ru",
            "vk.com"
        )
        /**
         * Ordered RU/neutral SNI candidates for automatic Proton fallback. The working top RU
         * domains come first (dnevnik.ru was verified on LTE), while historically flaky domains
         * are kept at the tail so first-connect recovery does not pick them ahead of reliable ones.
         */
        internal val PROTON_RECOVERY_SNI_DOMAINS = listOf(
            "dnevnik.ru",
            "ozon.ru",
            "yandex.ru",
            "vk.ru",
            "mail.ru",
            "gosuslugi.ru",
            "mos.ru",
            "rzd.ru",
            "kinopoisk.ru",
            "wildberries.ru",
            "avito.ru",
            "sberbank.ru",
            "dzen.ru",
            "ivi.ru",
            "kopilkaurokov.ru",
            "is74.ru",
            "max.ru",
            "2gis.ru"
        )

        internal data class ProtonRecoveryMutation(
            val configText: String,
            val sni: String?,
            val localPort: Int,
            val remotePort: Int? = null,
            val downgradedToAwg2: Boolean = false,
            val maskProtocol: RecoveryMaskProtocol = RecoveryMaskProtocol.QUIC
        )

        internal fun shouldTrustTunnelTraffic(
            lastHandshakeMillis: Long,
            rxBytes: Long,
            rxThreshold: Long = VERIFIED_RX_BYTES_THRESHOLD
        ): Boolean = lastHandshakeMillis > 0L && rxBytes >= rxThreshold

        /**
         * In INCLUDE split-tunnel mode only explicitly included packages are routed through the
         * VPN, while com.glwarp.app is filtered out of the split list. An in-app probe would
         * therefore leave via the underlying operator network (ТСПУ), so use handshake/RX stats.
         */
        internal fun canProbeTunnelFromApp(appSplitMode: AppSplitMode): Boolean =
            appSplitMode != AppSplitMode.INCLUDE

        @Suppress("UNUSED_PARAMETER")
        internal fun shouldTriggerVerificationRecovery(
            provider: VpnProvider,
            verificationSucceeded: Boolean,
            lastHandshakeMillis: Long,
            rxBytes: Long,
            autoRecovery: Boolean,
            networkAvailable: Boolean,
            currentAttempt: Int,
            maxRecoveries: Int
        ): Boolean {
            if (verificationSucceeded) return false
            if (!autoRecovery || !networkAvailable) return false
            if (currentAttempt >= maxRecoveries) return false
            if (shouldTrustTunnelTraffic(lastHandshakeMillis, rxBytes)) return false
            return true
        }

        internal data class SelfHostedRecoveryMutation(
            val configText: String,
            val sni: String?,
            val localPort: Int,
            val rotatedMask: Boolean,
            val maskProtocol: RecoveryMaskProtocol = RecoveryMaskProtocol.QUIC
        )

        /**
         * Self-hosted VPS recovery mutation:
         * - NEVER changes the remote `Endpoint` (IP or port), AWG 3.1 server-side keys
         *   (`HeaderProtectionKey`, `RandomTrailers`, `DisableCookies`, `S1..S4`, `H1..H4`,
         *   `ContentPaddingAddition`, timers), `MTU`, split-tunneling lines, or `I2..I5`.
         * - ALWAYS rotates the local `ListenPort` to a fresh ephemeral port in `20_000..60_000`.
         * - Attempt 1: local port rotation only, original `I1` untouched.
         * - Attempt 2: rotate `I1` to a fresh QUIC SNI.
         * - Attempt 3: rotate `I1` to STUN.
         * - Attempt 4+: rotate `I1` to DNS.
         */
        internal fun buildSelfHostedRecoveryMutation(
            baseConfigText: String,
            currentSni: String?,
            attempt: Int,
            currentLocalPort: Int?,
            recentlyFailedSni: Set<String> = emptySet(),
            preferredSni: String? = null
        ): SelfHostedRecoveryMutation {
            val normalizedAttempt = attempt.coerceAtLeast(1)
            val localPort = nextProtonLocalPort(currentLocalPort, normalizedAttempt)
            var mutatedText = baseConfigText
            var selectedSni = currentSni?.trim()?.takeIf { it.isNotBlank() }
            var rotatedMask = false
            var maskProtocol = RecoveryMaskProtocol.QUIC

            when {
                normalizedAttempt <= 1 -> {
                    // Only rotate local ListenPort; keep original I1 intact.
                }
                normalizedAttempt == 2 -> {
                    selectedSni = selectProtonRecoverySni(
                        currentSni = currentSni,
                        attempt = normalizedAttempt,
                        recentlyFailedSni = recentlyFailedSni,
                        preferredSni = preferredSni
                    )
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        QuicMaskGenerator.generateI1Line(
                            selectedSni,
                            padTo = QuicMaskGenerator.safePadToForConfig(mutatedText)
                        )
                    )
                    rotatedMask = true
                    maskProtocol = RecoveryMaskProtocol.QUIC
                }
                normalizedAttempt == 3 -> {
                    selectedSni = null
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        ProtocolMaskGenerator.generateStunI1Line()
                    )
                    rotatedMask = true
                    maskProtocol = RecoveryMaskProtocol.STUN
                }
                else -> {
                    selectedSni = null
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        ProtocolMaskGenerator.generateDnsI1Line()
                    )
                    rotatedMask = true
                    maskProtocol = RecoveryMaskProtocol.DNS
                }
            }

            mutatedText = AwgConfigSanitizer.replaceOrAddListenPort(mutatedText, localPort)
            return SelfHostedRecoveryMutation(
                configText = mutatedText,
                sni = selectedSni,
                localPort = localPort,
                rotatedMask = rotatedMask,
                maskProtocol = maskProtocol
            )
        }

        internal fun sameServerMaxForProvider(provider: VpnProvider): Int = when (provider) {
            VpnProvider.CLOUDFLARE_WARP -> SAME_SERVER_MAX_ROTATIONS
            VpnProvider.SELF_HOSTED -> SELF_HOSTED_MAX_SAME_SERVER_RETRIES
            VpnProvider.PROTON_VPN -> PROTON_MAX_SAME_SERVER_RETRIES
        }

        internal fun currentAttemptFor(
            provider: VpnProvider,
            fallbackIndex: Int,
            serverAttempt: Int
        ): Int {
            val sameServerMax = sameServerMaxForProvider(provider)
            return fallbackIndex * (sameServerMax + 1) + serverAttempt
        }

        internal fun maxRecoveriesForProvider(provider: VpnProvider, fallbackCount: Int): Int {
            val sameServerMax = sameServerMaxForProvider(provider)
            return sameServerMax + fallbackCount.coerceAtLeast(0) * (sameServerMax + 1)
        }

        internal data class WarpRecoveryMutation(
            val configText: String,
            val sni: String?,
            val localPort: Int,
            val rotatedSni: Boolean,
            val endpoint: String? = null,
            val maskProtocol: RecoveryMaskProtocol = RecoveryMaskProtocol.QUIC
        )

        /**
         * Picks a fresh WARP endpoint from a different prefix/subnet than [currentEndpoint],
         * avoiding [excludedEndpoints] (already tried / recently failed / configured profiles).
         * Early attempts (`attempt <= 3`) strongly prefer reliable Cloudflare anycast subnets
         * (`188.114.96..99`, `162.159.192..204`) and [ConfigGenerator.resilientLtePorts] so mobile
         * operators like t2/Tele2 do not waste the fast recovery burst on dead `8.x` subnets or
         * exotic ports.
         */
        internal fun nextWarpEndpoint(
            currentEndpoint: String?,
            attempt: Int,
            excludedEndpoints: Set<String> = emptySet()
        ): String? {
            val cleanCurrent = currentEndpoint?.trim().orEmpty()
            val excluded = buildSet {
                addAll(excludedEndpoints.map { it.trim() })
                if (cleanCurrent.isNotBlank()) add(cleanCurrent)
            }
            val currentHost = endpointHost(cleanCurrent)
            val currentPrefix = ConfigGenerator.prefixes.firstOrNull { prefixMatchesHost(it, currentHost) }
            val currentGroup = currentPrefix?.let { endpointPrefixGroup(it) }

            fun filterDifferent(pool: List<String>): List<String> = pool.filter { prefix ->
                val sameHost = prefixMatchesHost(prefix, currentHost)
                val sameGroup = currentGroup != null && endpointPrefixGroup(prefix) == currentGroup
                !sameHost && !sameGroup
            }

            fun pickFrom(prefixPool: List<String>, portPool: List<Int>): String? {
                if (prefixPool.isEmpty() || portPool.isEmpty()) return null
                val seed = kotlin.math.abs((currentHost.hashCode() % 997) + attempt.coerceAtLeast(1) * 7)
                val maxAttempts = maxOf(prefixPool.size * portPool.size, 64)
                for (offset in 0 until maxAttempts) {
                    val prefix = prefixPool[(seed + offset) % prefixPool.size]
                    val host = if (prefix.endsWith(".")) {
                        val octet = 1 + ((seed + offset * 3) % 9)
                        "$prefix$octet"
                    } else {
                        prefix
                    }
                    val port = portPool[(seed * 3 + offset * 5) % portPool.size]
                    val candidate = "$host:$port"
                    if (candidate !in excluded) return candidate
                }
                return null
            }

            val normalizedAttempt = attempt.coerceAtLeast(1)
            if (normalizedAttempt <= 3) {
                val resilientDifferent = filterDifferent(ConfigGenerator.resilientLtePrefixes)
                // If current endpoint is in 162.159.x, prioritize 188.114.x first (and vice versa).
                val crossFamily = if (currentHost.startsWith("162.159.")) {
                    resilientDifferent.filter { it.startsWith("188.114.") }
                } else if (currentHost.startsWith("188.114.")) {
                    resilientDifferent.filter { it.startsWith("162.159.") }
                } else {
                    resilientDifferent.filter { it.startsWith("188.114.") }
                }
                pickFrom(crossFamily, ConfigGenerator.resilientLtePorts)?.let { return it }
                pickFrom(resilientDifferent, ConfigGenerator.resilientLtePorts)?.let { return it }
            }

            val preferredPrefixes = filterDifferent(ConfigGenerator.prefixes).ifEmpty { ConfigGenerator.prefixes }
            val orderedPorts = (ConfigGenerator.resilientLtePorts + ConfigGenerator.ports).distinct()
            return pickFrom(preferredPrefixes, orderedPorts)
        }

        private fun endpointHost(endpoint: String): String {
            val s = endpoint.trim()
            if (s.isBlank()) return ""
            return when {
                s.startsWith("[") && s.contains("]:") -> s.substringBefore("]:") + "]"
                s.startsWith("[") && s.endsWith("]") -> s
                s.count { it == ':' } >= 2 -> s
                s.contains(":") -> s.substringBeforeLast(":")
                else -> s
            }.lowercase(Locale.US)
        }

        private fun prefixMatchesHost(prefix: String, host: String): Boolean {
            if (host.isBlank()) return false
            val clean = prefix.lowercase(Locale.US)
            return if (clean.endsWith(".")) {
                host.startsWith(clean)
            } else {
                host == clean || host.startsWith("$clean.")
            }
        }

        private fun endpointPrefixGroup(prefix: String): String {
            val clean = prefix.lowercase(Locale.US)
            return if (clean.endsWith(".")) clean else clean.substringBeforeLast('.') + "."
        }

        /**
         * WARP recovery mutation: rotates the remote Endpoint to a fresh subnet on every attempt
         * and rotates the local ListenPort (fresh 5-tuple); after [WARP_MAX_LOCAL_PORT_ATTEMPTS]
         * attempts it rotates QUIC SNI, then switches the `I1` mask to STUN and DNS while stepping
         * down Enhanced 3.1 -> Standard 3.1 -> AWG 2.0. MTU and split-tunneling lines are preserved.
         */
        internal fun buildWarpRecoveryMutation(
            baseConfigText: String,
            currentSni: String?,
            currentLocalPort: Int?,
            attempt: Int,
            currentEndpoint: String? = null,
            excludedEndpoints: Set<String> = emptySet()
        ): WarpRecoveryMutation {
            val normalizedAttempt = attempt.coerceAtLeast(1)
            val newPort = AwgConfigSanitizer.randomLocalListenPort(exclude = currentLocalPort)
            var mutatedText = AwgConfigSanitizer.replaceOrAddListenPort(baseConfigText, newPort)
            val previousEndpoint = currentEndpoint?.trim()?.takeIf { it.isNotBlank() }
                ?: AwgConfigSanitizer.extractEndpoint(baseConfigText).trim().takeIf { it.isNotBlank() }
            val newEndpoint = nextWarpEndpoint(
                currentEndpoint = previousEndpoint,
                attempt = normalizedAttempt,
                excludedEndpoints = excludedEndpoints
            )
            if (newEndpoint != null) {
                mutatedText = AwgConfigSanitizer.replaceEndpoint(mutatedText, newEndpoint)
            }
            if (normalizedAttempt <= WARP_MAX_LOCAL_PORT_ATTEMPTS) {
                return WarpRecoveryMutation(
                    configText = mutatedText,
                    sni = currentSni?.trim()?.takeIf { it.isNotBlank() },
                    localPort = newPort,
                    rotatedSni = false,
                    endpoint = newEndpoint,
                    maskProtocol = RecoveryMaskProtocol.QUIC
                )
            }
            // Progressive mask & AWG fallback:
            // - attempt 3 (WARP_MAX_LOCAL_PORT_ATTEMPTS + 1): rotate QUIC SNI; if Enhanced 3.1, downgrade to Standard 3.1.
            // - attempt 4 (WARP_MAX_LOCAL_PORT_ATTEMPTS + 2): switch I1 to STUN (strip I2..I5) + downgrade to AWG 2.0.
            // - attempt 5+ (WARP_MAX_LOCAL_PORT_ATTEMPTS + 3): switch I1 to DNS (strip I2..I5) + downgrade to AWG 2.0.
            return when {
                normalizedAttempt == WARP_MAX_LOCAL_PORT_ATTEMPTS + 1 -> {
                    val sniIndex = (normalizedAttempt - WARP_MAX_LOCAL_PORT_ATTEMPTS - 1)
                        .coerceAtLeast(0) % RECOVERY_SNI_DOMAINS.size
                    val freshSni = RECOVERY_SNI_DOMAINS[sniIndex]
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        QuicMaskGenerator.generateI1Line(
                            freshSni,
                            padTo = QuicMaskGenerator.safePadToForConfig(mutatedText)
                        )
                    )
                    val (downgraded, targetLabel) = AwgConfigSanitizer.downgradeAwg3Preset(mutatedText)
                    if (targetLabel == "Стандарт 3.1") {
                        mutatedText = downgraded
                    }
                    WarpRecoveryMutation(
                        configText = mutatedText,
                        sni = freshSni,
                        localPort = newPort,
                        rotatedSni = true,
                        endpoint = newEndpoint,
                        maskProtocol = RecoveryMaskProtocol.QUIC
                    )
                }
                normalizedAttempt == WARP_MAX_LOCAL_PORT_ATTEMPTS + 2 -> {
                    mutatedText = AwgConfigSanitizer.removeExtraIPackets(mutatedText)
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        ProtocolMaskGenerator.generateStunI1Line()
                    )
                    repeat(2) {
                        val (downgraded, _) = AwgConfigSanitizer.downgradeAwg3Preset(mutatedText)
                        mutatedText = downgraded
                    }
                    WarpRecoveryMutation(
                        configText = mutatedText,
                        sni = null,
                        localPort = newPort,
                        rotatedSni = true,
                        endpoint = newEndpoint,
                        maskProtocol = RecoveryMaskProtocol.STUN
                    )
                }
                else -> {
                    mutatedText = AwgConfigSanitizer.removeExtraIPackets(mutatedText)
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        ProtocolMaskGenerator.generateDnsI1Line()
                    )
                    repeat(2) {
                        val (downgraded, _) = AwgConfigSanitizer.downgradeAwg3Preset(mutatedText)
                        mutatedText = downgraded
                    }
                    WarpRecoveryMutation(
                        configText = mutatedText,
                        sni = null,
                        localPort = newPort,
                        rotatedSni = true,
                        endpoint = newEndpoint,
                        maskProtocol = RecoveryMaskProtocol.DNS
                    )
                }
            }
        }

        internal fun handshakeStallTimeoutMsForProvider(provider: VpnProvider): Long =
            when (provider) {
                VpnProvider.PROTON_VPN -> PROTON_HANDSHAKE_STALL_TIMEOUT_MS
                VpnProvider.SELF_HOSTED -> SELF_HOSTED_HANDSHAKE_STALL_TIMEOUT_MS
                VpnProvider.CLOUDFLARE_WARP -> TunnelHealthTracker.DEFAULT_HANDSHAKE_STALL_TIMEOUT_MS
            }

        internal fun rxStallTimeoutMsForProvider(provider: VpnProvider): Long =
            when (provider) {
                VpnProvider.PROTON_VPN -> PROTON_RX_STALL_TIMEOUT_MS
                VpnProvider.SELF_HOSTED -> SELF_HOSTED_RX_STALL_TIMEOUT_MS
                VpnProvider.CLOUDFLARE_WARP -> TunnelHealthTracker.DEFAULT_RX_STALL_TIMEOUT_MS
            }

        internal fun selectProtonRecoverySni(
            currentSni: String?,
            attempt: Int,
            recentlyFailedSni: Set<String> = emptySet(),
            preferredSni: String? = null
        ): String {
            val current = currentSni?.trim()?.lowercase(Locale.US)
            val failed = recentlyFailedSni
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .toSet()
            val preferred = preferredSni
                ?.trim()
                ?.lowercase(Locale.US)
                ?.takeIf { it.isNotEmpty() && it != current && it !in failed }
            val ranked = buildList {
                if (preferred != null) add(preferred)
                for (domain in PROTON_RECOVERY_SNI_DOMAINS) {
                    if (domain != current && domain !in failed && domain !in this) add(domain)
                }
            }
            val candidates = ranked
                .ifEmpty { PROTON_RECOVERY_SNI_DOMAINS.filter { it != current } }
                .ifEmpty { PROTON_RECOVERY_SNI_DOMAINS }
            // currentSni and recently failed domains are already excluded, so the best remaining
            // ranked candidate is always first; each recovery attempt advances by recording the
            // previous SNI as failed before the next reconnect.
            return candidates.first()
        }

        internal fun nextProtonLocalPort(currentPort: Int?, attempt: Int): Int {
            val normalizedAttempt = attempt.coerceAtLeast(1)
            val base = 20_000 + ((normalizedAttempt * 7919 + (currentPort ?: 0) * 31) % 40_000)
            return if (base == currentPort) {
                20_000 + ((base - 20_000 + 1) % 40_000)
            } else {
                base
            }
        }

        internal fun nextProtonRemotePort(currentPort: Int?, attempt: Int): Int {
            val pool = com.glwarp.app.model.ProtonDefaults.RECOVERY_PORTS
            val candidates = pool.filter { it != currentPort }.ifEmpty { pool }
            val index = (attempt.coerceAtLeast(1) - 1) % candidates.size
            return candidates[index]
        }

        /**
         * Proton retry mutation:
         * - rotates the remote WireGuard UDP port across resilient Proton ports (`443`, `4500`,
         *   `500`, `1224`, `88`, `5060`, `51820`) to escape port-specific DPI blocks (e.g. 51820);
         * - rotates local ListenPort (fresh 5-tuple for ТСПУ);
         * - switches `I1` mask across attempts: 1 -> QUIC SNI, 2 -> STUN (strip `I2..I5`,
         *   step Enhanced 3.1 down to Standard 3.1), 3+ -> DNS (strip `I2..I5`, downgrade AWG 3.1
         *   padding/timers to plain AWG 2.0 as a compatibility fallback).
         */
        internal fun buildProtonRecoveryMutation(
            baseConfigText: String,
            currentSni: String?,
            attempt: Int,
            currentLocalPort: Int?,
            currentRemotePort: Int? = null,
            recentlyFailedSni: Set<String> = emptySet(),
            preferredSni: String? = null
        ): ProtonRecoveryMutation {
            val normalizedAttempt = attempt.coerceAtLeast(1)
            val localPort = nextProtonLocalPort(currentLocalPort, normalizedAttempt)
            val baseRemotePort = currentRemotePort ?: AwgConfigSanitizer.extractEndpointPort(baseConfigText)
            val remotePort = nextProtonRemotePort(baseRemotePort, normalizedAttempt)
            var mutatedText = baseConfigText
            var selectedSni: String? = null
            var maskProtocol = RecoveryMaskProtocol.QUIC
            var downgradedToAwg2 = false

            when {
                normalizedAttempt <= 1 -> {
                    selectedSni = selectProtonRecoverySni(
                        currentSni = currentSni,
                        attempt = normalizedAttempt,
                        recentlyFailedSni = recentlyFailedSni,
                        preferredSni = preferredSni
                    )
                    maskProtocol = RecoveryMaskProtocol.QUIC
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        QuicMaskGenerator.generateI1Line(
                            selectedSni,
                            padTo = QuicMaskGenerator.safePadToForConfig(mutatedText)
                        )
                    )
                }
                normalizedAttempt < PROTON_MAX_SAME_SERVER_RETRIES -> {
                    maskProtocol = RecoveryMaskProtocol.STUN
                    mutatedText = AwgConfigSanitizer.removeExtraIPackets(mutatedText)
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        ProtocolMaskGenerator.generateStunI1Line()
                    )
                    val (downgraded, targetLabel) = AwgConfigSanitizer.downgradeAwg3Preset(mutatedText)
                    if (targetLabel == "Стандарт 3.1") {
                        mutatedText = downgraded
                    }
                }
                else -> {
                    maskProtocol = RecoveryMaskProtocol.DNS
                    mutatedText = AwgConfigSanitizer.removeExtraIPackets(mutatedText)
                    mutatedText = AwgConfigSanitizer.replaceOrAddI1Line(
                        mutatedText,
                        ProtocolMaskGenerator.generateDnsI1Line()
                    )
                    repeat(2) {
                        val (downgraded, label) = AwgConfigSanitizer.downgradeAwg3Preset(mutatedText)
                        if (label != null) {
                            mutatedText = downgraded
                            downgradedToAwg2 = true
                        }
                    }
                }
            }

            mutatedText = AwgConfigSanitizer.replaceOrAddListenPort(mutatedText, localPort)
            mutatedText = AwgConfigSanitizer.replaceEndpointPort(mutatedText, remotePort)
            return ProtonRecoveryMutation(
                configText = mutatedText,
                sni = selectedSni,
                localPort = localPort,
                remotePort = remotePort,
                downgradedToAwg2 = downgradedToAwg2,
                maskProtocol = maskProtocol
            )
        }

        private const val THERMAL_DEFER_DELAY_MS = 60_000L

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

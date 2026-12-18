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
import android.util.Log
import androidx.core.content.ContextCompat
import com.glwarp.app.core.AwgConfigValidator
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.core.NetworkBucketResolver
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.data.EndpointStatsRepository
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.TunnelVerificationState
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
        if (existing?.isActive == true) {
            if (!replaceExisting) return
            existing.cancel()
        }
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                recoverActiveTunnel(
                    expectedGeneration = expectedGeneration,
                    reason = reason,
                    nextConsecutiveRecoveries = nextConsecutiveRecoveries,
                    lastRecoveryMillis = lastRecoveryMillis
                )
            } finally {
                if (autoRecoveryJob === coroutineContext[Job]) {
                    autoRecoveryJob = null
                }
            }
        }
        autoRecoveryJob = job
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
            }
        }
    }

    fun prepareVpnIntent(context: Context): Intent? = VpnService.prepare(context)

    fun enableAutoRecoveryForActiveSession() {
        setAutoRecoveryEnabled(true)
    }

    /**
     * Turns auto-recovery for the live session on or off without reconnecting.
     * Disabling also stops network-change monitoring so no recovery is triggered anymore.
     */
    fun setAutoRecoveryEnabled(enabled: Boolean) {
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
            launchTunnelVerification(gen)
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
        verifyAfterConnect: Boolean = true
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
                    autoRecoveryEnabled = enableAutoRecovery
                )
                activeSession = session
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

                if (enableAutoRecovery) {
                    registerUnderlyingNetworkCallback(myGeneration)
                }
                if (verifyAfterConnect) {
                    launchTunnelVerification(myGeneration)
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

    private suspend fun recoverActiveTunnel(
        expectedGeneration: Long,
        reason: String,
        nextConsecutiveRecoveries: Int,
        lastRecoveryMillis: Long
    ) {
        val sessionAtEntry = activeSession ?: return
        if (sessionGeneration != expectedGeneration) return
        if (!sessionAtEntry.autoRecoveryEnabled) return
        if (_vpnStatus.value.state != VpnConnectionState.CONNECTED) return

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
                _vpnStatus.value.state != VpnConnectionState.CONNECTED
            ) {
                return
            }
        }

        mutex.withLock {
            if (sessionGeneration != expectedGeneration) return
            val session = activeSession ?: return
            if (session !== sessionAtEntry) return
            if (!session.autoRecoveryEnabled) return
            if (_vpnStatus.value.state != VpnConnectionState.CONNECTED) return

            Log.i(TAG, "Auto-recovering VPN tunnel ($reason, attempt=$nextConsecutiveRecoveries)")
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
                buildRotatedRecoverySession(session, nextConsecutiveRecoveries)
            }
            activeSession = effectiveSession

            try {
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
                        activeConfig = effectiveSession.config,
                        endpoint = effectiveSession.endpoint,
                        strippedAwg3Notice = effectiveSession.strippedAwg3Keys,
                        verificationState = TunnelVerificationState.CHECKING,
                        exitCountryCode = null,
                        exitColo = null,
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
        session.fallbackIndex * (SAME_SERVER_MAX_ROTATIONS + 1) + session.serverAttempt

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
        exitCountryCode: String? = null,
        exitColo: String? = null
    ) {
        if (sessionGeneration != generation) return
        val cleanCountry = exitCountryCode?.trim()?.takeIf { it.isNotBlank() }
        val cleanColo = exitColo?.trim()?.takeIf { it.isNotBlank() }
        _vpnStatus.update { current ->
            if (current.state != VpnConnectionState.CONNECTED || sessionGeneration != generation) {
                current
            } else if (state == TunnelVerificationState.CHECKING || state == TunnelVerificationState.RECOVERING) {
                current.copy(
                    verificationState = state,
                    exitCountryCode = null,
                    exitColo = null
                )
            } else {
                current.copy(
                    verificationState = state,
                    exitCountryCode = cleanCountry ?: current.exitCountryCode,
                    exitColo = cleanColo ?: current.exitColo,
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
        attempt: Int
    ): ActiveSession {
        val isProton = session.originalConfig.provider == VpnProvider.PROTON_VPN
        val nextServerAttempt = session.serverAttempt + 1
        val maxSameServerAttempts = if (isProton) PROTON_MAX_SAME_SERVER_RETRIES else SAME_SERVER_MAX_ROTATIONS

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
            val mutation = buildProtonRecoveryMutation(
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
                usedSniDomain = mutation.sni
            )
            val newEndpoint = AwgConfigSanitizer.extractEndpoint(mutation.configText)
                .ifBlank { session.endpoint }
            val stepText = "Попытка $nextServerAttempt/$maxSameServerAttempts: SNI ${mutation.sni}"
            Log.i(
                TAG,
                "Proton recovery keeps endpoint ${session.endpoint}: SNI=$currentSni -> ${mutation.sni}, " +
                    "localPort=${mutation.localPort} (attempt=$attempt)"
            )
            return session.copy(
                config = updatedConfig,
                finalConfigText = mutation.configText,
                parsedConfig = reparsed,
                endpoint = newEndpoint,
                displayLabel = newEndpoint.ifBlank { session.displayLabel },
                serverAttempt = nextServerAttempt,
                recoveryStepText = stepText
            )
        }

        val currentSni = session.config.resolveSniDomain()
        val currentLocalPort = AwgConfigSanitizer.extractListenPort(session.finalConfigText)
        val mutation = buildWarpRecoveryMutation(
            baseConfigText = session.originalFinalConfigText,
            currentSni = currentSni,
            currentLocalPort = currentLocalPort,
            attempt = nextServerAttempt
        )
        val reparsed = runCatching {
            Config.parse(BufferedReader(StringReader(mutation.configText)))
        }.getOrNull() ?: return session
        val updatedConfig = session.originalConfig.copy(
            content = mutation.configText,
            usedSniDomain = mutation.sni ?: session.originalConfig.usedSniDomain
        )
        val newEndpoint = AwgConfigSanitizer.extractEndpoint(mutation.configText).ifBlank { session.endpoint }
        val stepText = if (mutation.rotatedSni) {
            "Попытка $nextServerAttempt/$maxSameServerAttempts: SNI ${mutation.sni}, порт ${mutation.localPort}"
        } else {
            "Попытка $nextServerAttempt/$maxSameServerAttempts: локальный порт ${mutation.localPort}"
        }
        Log.i(
            TAG,
            "Rotating WARP recovery config: localPort=$currentLocalPort -> ${mutation.localPort}, " +
                "SNI=${mutation.sni ?: currentSni} (attempt=$attempt, rotatedSni=${mutation.rotatedSni})"
        )
        return session.copy(
            config = updatedConfig,
            finalConfigText = mutation.configText,
            parsedConfig = reparsed,
            endpoint = newEndpoint,
            displayLabel = newEndpoint.ifBlank { session.displayLabel },
            serverAttempt = nextServerAttempt,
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
            var result = if (probeInsideVpn && handshakePresent) {
                runCatching { diagnosticsEngine.verifyTunnelConnectivity() }.getOrNull()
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

            val verifiedByProbe = result?.httpsOk == true
            val verifiedByTraffic = shouldTrustTunnelTraffic(stats.lastHandshakeMillis, stats.rxBytes) ||
                (!probeInsideVpn && stats.lastHandshakeMillis > 0L)
            val preferColo = provider == VpnProvider.CLOUDFLARE_WARP
            if (verifiedByProbe || verifiedByTraffic) {
                resetAutoRecoveryBackoff()
                val session = activeSession
                val latencyMs = result?.latencyMs?.takeIf { it > 0L }
                    ?: (System.currentTimeMillis() -
                        (session?.connectedSinceMillis ?: System.currentTimeMillis())).coerceAtLeast(1L)
                updateVerificationState(
                    generation = generation,
                    state = TunnelVerificationState.VERIFIED,
                    latencyMs = latencyMs,
                    exitCountryCode = DiagnosticsEngine.resolveExitCountry(
                        loc = result?.exitCountryCode,
                        colo = result?.exitColo,
                        preferColo = preferColo
                    ),
                    exitColo = result?.exitColo
                )
                if (session != null && session.endpoint.isNotBlank()) {
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    endpointStatsRepo.recordSuccess(session.endpoint, latencyMs, bucket)
                    session.config.resolveSniDomain()?.takeIf { it.isNotBlank() }?.let { sni ->
                        endpointStatsRepo.recordSuccessfulSni(sni, bucket)
                    }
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
                exitCountryCode = DiagnosticsEngine.resolveExitCountry(
                    loc = result?.exitCountryCode,
                    colo = result?.exitColo,
                    preferColo = preferColo
                ),
                exitColo = result?.exitColo
            )

            val session = activeSession
            val currentAttempt = session?.let { currentAttemptFor(it) } ?: 0
            val maxRecoveries = session?.let { maxRecoveriesFor(it) } ?: 0
            val shouldRecover = session != null &&
                shouldTriggerVerificationRecovery(
                    provider = session.originalConfig.provider,
                    verificationSucceeded = false,
                    lastHandshakeMillis = stats.lastHandshakeMillis,
                    rxBytes = stats.rxBytes,
                    autoRecovery = session.autoRecoveryEnabled,
                    networkAvailable = hasUnderlyingInternetNetwork(),
                    currentAttempt = currentAttempt,
                    maxRecoveries = maxRecoveries
                )
            if (session != null) {
                val bucket = NetworkBucketResolver.currentBucket(appContext)
                val isProton = session.originalConfig.provider == VpnProvider.PROTON_VPN
                val failedSni = session.config.resolveSniDomain()?.takeIf { it.isNotBlank() }
                if (isProton) {
                    // Proton keeps the remote endpoint fixed: a failed attempt is attributed to
                    // the current SNI/local port, never to the server address.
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
                val reason = if (stats.lastHandshakeMillis <= 0L) {
                    "Нет Handshake"
                } else {
                    "Трафик не проходит (SNI/ТСПУ)"
                }
                Log.w(
                    TAG,
                    "Tunnel verification failed for ${recoverableSession.endpoint} " +
                        "(handshake=${stats.lastHandshakeMillis > 0L}, rx=${stats.rxBytes}); " +
                        "triggering recovery #${currentAttempt + 1}"
                )
                // Launch outside the verification job: recovery cancels verification as part of
                // its own reconnect cycle, which would otherwise cancel this call mid-flight.
                launchAutoRecovery(
                    expectedGeneration = generation,
                    reason = reason,
                    nextConsecutiveRecoveries = currentAttempt + 1,
                    lastRecoveryMillis = System.currentTimeMillis()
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
                    val latencyMs = (System.currentTimeMillis() - connectStartedAtMillis).coerceAtLeast(1L)
                    if (endpoint.isNotBlank()) {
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
        internal const val WARP_MAX_LOCAL_PORT_ATTEMPTS = 3
        internal const val SAME_SERVER_MAX_ROTATIONS = 5
        internal const val PROTON_MAX_SAME_SERVER_RETRIES = 2
        internal const val MAX_FALLBACK_PROFILES = 3
        private const val MIN_AUTO_RECOVERY_CAP = 5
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
            val sni: String,
            val localPort: Int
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

        internal fun maxRecoveriesForProvider(provider: VpnProvider, fallbackCount: Int): Int {
            val rotationCap = when (provider) {
                VpnProvider.PROTON_VPN -> PROTON_MAX_SAME_SERVER_RETRIES + fallbackCount
                VpnProvider.CLOUDFLARE_WARP -> SAME_SERVER_MAX_ROTATIONS + fallbackCount
            }
            // Allow the whole 15/30/60/120s ladder plus the pause trigger to be reached.
            return maxOf(rotationCap, MIN_AUTO_RECOVERY_CAP)
        }

        internal data class WarpRecoveryMutation(
            val configText: String,
            val sni: String?,
            val localPort: Int,
            val rotatedSni: Boolean
        )

        /**
         * WARP recovery mutation: first rotates only the local ListenPort (fresh 5-tuple) for
         * [WARP_MAX_LOCAL_PORT_ATTEMPTS] attempts, then rotates I1/SNI as well. The remote
         * Endpoint is never modified here.
         */
        internal fun buildWarpRecoveryMutation(
            baseConfigText: String,
            currentSni: String?,
            currentLocalPort: Int?,
            attempt: Int
        ): WarpRecoveryMutation {
            val normalizedAttempt = attempt.coerceAtLeast(1)
            val newPort = AwgConfigSanitizer.randomLocalListenPort(exclude = currentLocalPort)
            var mutatedText = AwgConfigSanitizer.replaceOrAddListenPort(baseConfigText, newPort)
            if (normalizedAttempt <= WARP_MAX_LOCAL_PORT_ATTEMPTS) {
                return WarpRecoveryMutation(
                    configText = mutatedText,
                    sni = currentSni?.trim()?.takeIf { it.isNotBlank() },
                    localPort = newPort,
                    rotatedSni = false
                )
            }
            val sniIndex = (normalizedAttempt - WARP_MAX_LOCAL_PORT_ATTEMPTS - 1)
                .coerceAtLeast(0) % RECOVERY_SNI_DOMAINS.size
            val freshSni = RECOVERY_SNI_DOMAINS[sniIndex]
            mutatedText = AwgConfigSanitizer.replaceI1Line(
                mutatedText,
                QuicMaskGenerator.generateI1Line(freshSni)
            )
            return WarpRecoveryMutation(
                configText = mutatedText,
                sni = freshSni,
                localPort = newPort,
                rotatedSni = true
            )
        }

        internal fun handshakeStallTimeoutMsForProvider(provider: VpnProvider): Long =
            if (provider == VpnProvider.PROTON_VPN) {
                PROTON_HANDSHAKE_STALL_TIMEOUT_MS
            } else {
                TunnelHealthTracker.DEFAULT_HANDSHAKE_STALL_TIMEOUT_MS
            }

        internal fun rxStallTimeoutMsForProvider(provider: VpnProvider): Long =
            if (provider == VpnProvider.PROTON_VPN) {
                PROTON_RX_STALL_TIMEOUT_MS
            } else {
                TunnelHealthTracker.DEFAULT_RX_STALL_TIMEOUT_MS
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

        /**
         * Proton retry mutation: keeps the configured remote Endpoint and all AWG 3.1/junk keys,
         * rotates only I1/SNI and the local ListenPort (new 5-tuple for ТСПУ).
         */
        internal fun buildProtonRecoveryMutation(
            baseConfigText: String,
            currentSni: String?,
            attempt: Int,
            currentLocalPort: Int?,
            recentlyFailedSni: Set<String> = emptySet(),
            preferredSni: String? = null
        ): ProtonRecoveryMutation {
            val sni = selectProtonRecoverySni(currentSni, attempt, recentlyFailedSni, preferredSni)
            val localPort = nextProtonLocalPort(currentLocalPort, attempt)
            var mutatedText = AwgConfigSanitizer.replaceI1Line(
                baseConfigText,
                QuicMaskGenerator.generateI1Line(sni)
            )
            mutatedText = AwgConfigSanitizer.replaceOrAddListenPort(mutatedText, localPort)
            return ProtonRecoveryMutation(
                configText = mutatedText,
                sni = sni,
                localPort = localPort
            )
        }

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

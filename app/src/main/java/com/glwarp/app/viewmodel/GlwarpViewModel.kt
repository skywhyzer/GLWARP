package com.glwarp.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glwarp.app.core.AssetSplitTunnelRepository
import com.glwarp.app.core.AwgConfigValidator
import com.glwarp.app.core.ConfigGenerator
import com.glwarp.app.core.ConfigImporter
import com.glwarp.app.BuildConfig
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.core.GitHubUpdateClient
import com.glwarp.app.core.NetworkBucketResolver
import com.glwarp.app.core.ProtonApiClient
import com.glwarp.app.core.ProtonSessionExpiredException
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.core.RussianAppsCatalog
import com.glwarp.app.core.ServerApiClient
import com.glwarp.app.core.ServerApiException
import com.glwarp.app.core.SettingsTunerEngine
import com.glwarp.app.core.UpdateApkInstaller
import com.glwarp.app.core.UpdateCheckResult
import com.glwarp.app.core.VlessSubscriptionFetcher
import com.glwarp.app.core.VlessUriParser
import com.glwarp.app.core.VpsDeployEngine
import com.glwarp.app.core.WarpApiClient
import com.glwarp.app.core.WarpEndpointScanner
import com.glwarp.app.core.WireGuardHandshakeBuilder
import com.glwarp.app.data.EndpointStatsRepository
import com.glwarp.app.data.HistoryRepository
import com.glwarp.app.data.ProtonSessionRepository
import com.glwarp.app.data.RoscomGeoIpRepository
import com.glwarp.app.data.SelfHostedServerRepository
import com.glwarp.app.data.SettingsRepository
import com.glwarp.app.data.VlessRepository
import com.glwarp.app.model.AppBackStack
import com.glwarp.app.model.AppRoute
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.AutoPortPickerState
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.ConfigHealthCheckProgress
import com.glwarp.app.model.ConfigHealthState
import com.glwarp.app.model.ConfigHealthStatus
import com.glwarp.app.model.DiagnosticReport
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeoIpBypassMode
import com.glwarp.app.model.GeoIpUiState
import com.glwarp.app.model.GitHubRelease
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.InstalledAppInfo
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.ProtonStoredCredentials
import com.glwarp.app.model.SavedNetworkRecipe
import com.glwarp.app.model.DEFAULT_AI_PROXY_COUNTRY
import com.glwarp.app.model.SelfHostedServerConfig
import com.glwarp.app.model.SelfHostedServerStore
import com.glwarp.app.model.SelfHostedServerTab
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.ServerApiUpdatePhase
import com.glwarp.app.model.ServerApiUpdateRequest
import com.glwarp.app.model.ServerApiUpdateUiState
import com.glwarp.app.model.ServerCreateClientRequest
import com.glwarp.app.model.ServerCreatedClientResult
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.ServerStatusSnapshot
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.TunerGoal
import com.glwarp.app.model.TunerMode
import com.glwarp.app.model.TunerPhase
import com.glwarp.app.model.TunerUiState
import com.glwarp.app.model.TunerWinner
import com.glwarp.app.model.WarpScanMode
import com.glwarp.app.model.WarpScanPhase
import com.glwarp.app.model.WarpScanResult
import com.glwarp.app.model.WarpScannerUiState
import com.glwarp.app.model.TunnelVerificationState
import com.glwarp.app.model.UpdateCheckState
import com.glwarp.app.model.UpdateInstallState
import com.glwarp.app.model.VlessCascadeMode
import com.glwarp.app.model.VlessNode
import com.glwarp.app.model.VlessSubscription
import com.glwarp.app.model.VlessUiState
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.VpsDeployRequest
import com.glwarp.app.model.VpsDeployUiState
import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.model.WarpKeySource
import com.glwarp.app.model.activeTunnelHealthStatus
import com.glwarp.app.model.displayTitle
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.resolveSniDomain
import com.glwarp.app.vpn.AwgConfigSanitizer
import com.glwarp.app.vpn.GlwarpVpnManager
import com.glwarp.app.vpn.VpnLogStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Locale

data class GlwarpUiState(
    val settings: GeneratorSettings = GeneratorSettings(),
    val history: List<GeneratedConfig> = emptyList(),
    val vpnStatus: VpnStatus = VpnStatus(),
    val loadingTarget: GeneratorTarget? = null,
    val generationStatusText: String = "",
    val activeResult: GeneratedConfig? = null,
    val customI1Preview: String = "",
    val customI1PreviewDomain: String = "",
    val hasCachedKeys: Boolean = false,
    val cachedKeySource: WarpKeySource? = null,
    val backStack: List<AppRoute> = AppBackStack.INITIAL,
    val selectedSettingsSection: SettingsSection = SettingsSection.AWG,
    val protonSessionActive: Boolean = false,
    val protonSessionExpiresAtMillis: Long = 0L,
    val protonServers: List<ProtonServer> = emptyList(),
    val protonSelectedServerId: String? = null,
    val protonSelectedCountry: String? = null,
    val protonLoading: Boolean = false,
    val protonStatusText: String = ""
) {
    val currentRoute: AppRoute
        get() = backStack.lastOrNull() ?: AppRoute.CONNECT

    val canNavigateBack: Boolean
        get() = backStack.size > 1

    val activeBottomTab: AppRoute
        get() = when (currentRoute) {
            AppRoute.CONNECT, AppRoute.DIAGNOSTICS, AppRoute.SETTINGS_TUNER, AppRoute.WARP_SCANNER, AppRoute.VLESS -> AppRoute.CONNECT
            AppRoute.MY_SERVER -> AppRoute.MY_SERVER
            AppRoute.VPS_DEPLOY -> if (AppRoute.MY_SERVER in backStack) AppRoute.MY_SERVER else AppRoute.CONFIGS
            AppRoute.CONFIGS, AppRoute.GENERATOR -> AppRoute.CONFIGS
            AppRoute.SETTINGS, AppRoute.APP_SPLIT_TUNNEL -> AppRoute.SETTINGS
        }

    val selectedAwgConfig: GeneratedConfig?
        get() = vpnStatus.activeConfig
            ?: history.firstOrNull { it.id == settings.selectedConfigId && it.target.supportsBuiltInVpn }
            ?: history.firstOrNull { it.target.supportsBuiltInVpn }
}

sealed interface UiEvent {
    data class ShowSnackbar(val message: String, val isError: Boolean = false) : UiEvent
    data class RequestVpnPermission(val intent: Intent) : UiEvent
    data class RequestInstallPermission(val intent: Intent) : UiEvent
}

/**
 * Coordinates settings persistence, WARP credential fetching, config generation,
 * history, and built-in AmneziaWG VPN connection state.
 */
class GlwarpViewModel(
    private val appContext: Context,
    private val settingsRepo: SettingsRepository,
    private val historyRepo: HistoryRepository,
    private val endpointStatsRepo: EndpointStatsRepository,
    private val apiClient: WarpApiClient,
    private val configGenerator: ConfigGenerator,
    private val vpnManager: GlwarpVpnManager,
    private val protonApiClient: ProtonApiClient,
    private val githubUpdateClient: GitHubUpdateClient = GitHubUpdateClient(
        currentVersionName = BuildConfig.VERSION_NAME
    ),
    private val selfHostedServerStore: SelfHostedServerStore = SelfHostedServerRepository(appContext),
    private val serverApiClient: ServerApiClient = ServerApiClient()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        run {
            val protonCreds = protonApiClient.cachedCredentials()
            GlwarpUiState(
                settings = settingsRepo.settings.value,
                history = historyRepo.history.value,
                vpnStatus = vpnManager.vpnStatus.value,
                hasCachedKeys = apiClient.hasCachedKeys(),
                cachedKeySource = apiClient.cachedKeySource(),
                protonSessionActive = protonCreds.hasActiveSession(System.currentTimeMillis()),
                protonSessionExpiresAtMillis = protonCreds.sessionExpiresAtMillis
            )
        }
    )
    val uiState: StateFlow<GlwarpUiState> = _uiState.asStateFlow()

    val vpnTrafficStats: StateFlow<VpnTrafficStats> = vpnManager.vpnTrafficStats

    val vpnLogs: StateFlow<List<com.glwarp.app.vpn.VpnLogEntry>> = vpnManager.vpnLogs

    @Volatile
    private var forceFreshWarpKeysOnNextGeneration: Boolean = false

    fun onClearVpnLogs() = vpnManager.clearLogs()

    fun formatVpnLogsForExport(): String {
        val provider = (_uiState.value.selectedAwgConfig?.provider ?: _uiState.value.settings.provider).label
        return vpnManager.formatLogsForExport(providerLabel = provider)
    }

    val themeSettings: StateFlow<Pair<AppThemeMode, Boolean>> = settingsRepo.settings
        .map { it.themeMode to it.dynamicColor }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = settingsRepo.settings.value.let { it.themeMode to it.dynamicColor }
        )

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private val diagnosticsEngine = DiagnosticsEngine(appContext)
    private val settingsTunerEngine = SettingsTunerEngine(configGenerator)
    private val warpEndpointScanner = WarpEndpointScanner()
    private val vpsDeployEngine = VpsDeployEngine(appContext)
    val vpsDeployState: StateFlow<VpsDeployUiState> = vpsDeployEngine.state
    private val _selfHostedServerState = MutableStateFlow(
        buildSelfHostedUiState(
            cfg = selfHostedServerStore.currentConfig(),
            status = selfHostedServerStore.currentCachedStatus()
        )
    )
    val selfHostedServerState: StateFlow<SelfHostedServerUiState> = _selfHostedServerState.asStateFlow()
    private val geoIpRepo = RoscomGeoIpRepository.getInstance(appContext)
    val geoIpState: StateFlow<GeoIpUiState> = geoIpRepo.state
    private val vlessRepo = VlessRepository(appContext)
    private val _vlessState = MutableStateFlow(VlessUiState())
    val vlessState: StateFlow<VlessUiState> = _vlessState.asStateFlow()
    private val _diagnosticReport = MutableStateFlow(DiagnosticReport())
    val diagnosticReport: StateFlow<DiagnosticReport> = _diagnosticReport.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _autoPortPickerState = MutableStateFlow(AutoPortPickerState())
    val autoPortPickerState: StateFlow<AutoPortPickerState> = _autoPortPickerState.asStateFlow()

    private val _tunerState = MutableStateFlow(TunerUiState())
    val tunerState: StateFlow<TunerUiState> = _tunerState.asStateFlow()

    private val _warpScannerState = MutableStateFlow(WarpScannerUiState())
    val warpScannerState: StateFlow<WarpScannerUiState> = _warpScannerState.asStateFlow()

    private val _configHealth = MutableStateFlow<Map<String, ConfigHealthStatus>>(emptyMap())
    val configHealth: StateFlow<Map<String, ConfigHealthStatus>> = _configHealth.asStateFlow()

    private val _configHealthProgress = MutableStateFlow(ConfigHealthCheckProgress())
    val configHealthProgress: StateFlow<ConfigHealthCheckProgress> = _configHealthProgress.asStateFlow()

    private val _updateCheckState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateCheckState: StateFlow<UpdateCheckState> = _updateCheckState.asStateFlow()

    private val _updateInstallState = MutableStateFlow<UpdateInstallState>(UpdateInstallState.Idle)
    val updateInstallState: StateFlow<UpdateInstallState> = _updateInstallState.asStateFlow()

    private data class HealthRestoreState(
        val checkedConfigId: String,
        val wasConnected: Boolean,
        val previousConfig: GeneratedConfig?,
        val fallbackConfigs: List<GeneratedConfig>
    )

    private var i1PreviewJob: Job? = null
    private var vpnActionJob: Job? = null
    private var autoPortPickerJob: Job? = null
    private var cancellingPickerJob: Job? = null
    private var tunerJob: Job? = null
    private var cancellingTunerJob: Job? = null
    private var warpScannerJob: Job? = null
    private var diagnosticsJob: Job? = null
    private var loadAppsJob: Job? = null
    private var protonJob: Job? = null
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var pendingInstallApkFile: File? = null
    private var pendingInstallVersion: String? = null
    private var configHealthJob: Job? = null
    private val configHealthQueue = ArrayDeque<GeneratedConfig>()
    private var configHealthRestore: HealthRestoreState? = null
    private val configHealthStatusBeforeCheck = mutableMapOf<String, ConfigHealthStatus>()
    private var pendingQuickConnect: Boolean = false
    private var pendingForceGenerateNew: Boolean = false
    private var pendingQuickConnectSuccessMessage: String? = null
    private var pendingConnectConfig: GeneratedConfig? = null
    private var pendingAutoPortPicker: Boolean = false
    private var pendingGenerateWarpAndAutoPickTarget: GeneratorTarget? = null
    private var pendingStartTuner: Boolean = false
    private var pendingTunerIgnoreWhitelist: Boolean = false
    private var pendingConnectSavedRecipe: Boolean = false
    private var pendingConnectVlessNodeId: String? = null
    private var vlessTestJob: Job? = null
    private var lastPersistedVerifiedConfigKey: String? = null
    private var lastWarpConfigId: String? = null
    private var lastProtonConfigId: String? = null
    private var lastSelfHostedConfigId: String? = null
    private var vpsDeployJob: Job? = null
    private var selfHostedRefreshJob: Job? = null
    private var selfHostedMutationJob: Job? = null
    private var aiProxyCheckJob: Job? = null
    private var aiProxyMutationJob: Job? = null
    private var serverApiUpdateJob: Job? = null
    @Volatile
    private var autoCheckedAiProxyApiUrl: String? = null
    @Volatile
    private var lastSelfHostedRefreshAttemptMillis: Long = 0L
    private var geoIpLoadJob: Job? = null
    private var lastVpnStateForPoolEviction: VpnConnectionState? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val loadedVless = vlessRepo.load()
            _vlessState.value = loadedVless
        }
        viewModelScope.launch {
            settingsRepo.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            historyRepo.history.collect { history ->
                _uiState.update { it.copy(history = history) }
                refreshCurrentDevicePeerHints()
            }
        }
        (selfHostedServerStore as? SelfHostedServerRepository)?.let { repo ->
            viewModelScope.launch {
                repo.configFlow.collect { cfg ->
                    val status = repo.currentCachedStatus()
                    _selfHostedServerState.update { state ->
                        buildSelfHostedUiState(
                            cfg = cfg,
                            status = state.status ?: status,
                            isLoading = state.isLoading,
                            isMutating = state.isMutating,
                            errorMessage = state.errorMessage,
                            lastCreatedClient = state.lastCreatedClient,
                            previous = state
                        )
                    }
                    refreshCurrentDevicePeerHints()
                }
            }
            viewModelScope.launch {
                repo.cachedStatusFlow.collect { cached ->
                    if (cached != null) {
                        _selfHostedServerState.update { state ->
                            if (state.status == null && state.isConfigured) {
                                state.copy(status = cached)
                            } else {
                                state
                            }
                        }
                        refreshCurrentDevicePeerHints()
                    }
                }
            }
        }
        viewModelScope.launch {
            vpnManager.vpnStatus.collect { status ->
                val prevState = lastVpnStateForPoolEviction
                lastVpnStateForPoolEviction = status.state
                if (prevState != null && prevState != status.state &&
                    (status.state == VpnConnectionState.CONNECTED || status.state == VpnConnectionState.DISCONNECTED)
                ) {
                    serverApiClient.evictConnectionPools()
                    if (selfHostedServerStore.currentConfig().isConfigured) {
                        val ui = _uiState.value
                        val effectiveProvider = ui.selectedAwgConfig?.provider ?: settingsRepo.settings.value.provider
                        val isRelevantRoute = ui.currentRoute == AppRoute.MY_SERVER ||
                            (ui.currentRoute == AppRoute.CONNECT && effectiveProvider == VpnProvider.SELF_HOSTED)
                        if (isRelevantRoute) {
                            val shState = _selfHostedServerState.value
                            val statusSnapshot = shState.status
                            val needsRefresh = shState.errorMessage != null ||
                                statusSnapshot == null ||
                                (System.currentTimeMillis() - statusSnapshot.fetchedAtMillis) > SELF_HOSTED_CACHE_FRESH_MS
                            if (needsRefresh) {
                                onRefreshSelfHostedStatus(force = true)
                            }
                        }
                    }
                }
                _uiState.update { it.copy(vpnStatus = status) }
                val active = status.activeConfig
                if (active != null) {
                    val existing = _configHealth.value[active.id]
                    val tunnelHealth = activeTunnelHealthStatus(
                        vpnStatus = status,
                        existing = existing,
                        latencyMs = vpnManager.vpnTrafficStats.value.verifiedLatencyMs,
                        nowMillis = System.currentTimeMillis()
                    )
                    if (tunnelHealth != null && tunnelHealth != existing) {
                        updateConfigHealth(tunnelHealth)
                    }
                }
                val detectedSelfHostedCountry = if (
                    status.state == VpnConnectionState.CONNECTED &&
                    active != null &&
                    active.provider == VpnProvider.SELF_HOSTED
                ) {
                    val resolved = DiagnosticsEngine.resolveExitCountryForProvider(
                        provider = VpnProvider.SELF_HOSTED,
                        loc = status.exitCountryCode,
                        colo = status.exitColo
                    )
                    com.glwarp.app.model.CountryCatalog.normalizeCode(resolved)
                } else {
                    null
                }
                val isVerifiedConnect = status.state == VpnConnectionState.CONNECTED &&
                    status.verificationState == TunnelVerificationState.VERIFIED &&
                    active != null
                val contentKey = if (active != null) {
                    "${active.id}:${active.usedSniDomain}:${active.content}:${detectedSelfHostedCountry.orEmpty()}"
                } else {
                    null
                }
                if (active != null && contentKey != null &&
                    (isVerifiedConnect || (detectedSelfHostedCountry != null && active.countryCode != detectedSelfHostedCountry)) &&
                    contentKey != lastPersistedVerifiedConfigKey
                ) {
                    lastPersistedVerifiedConfigKey = contentKey
                    val activeSnapshot = active
                    viewModelScope.launch(Dispatchers.IO) {
                        historyRepo.awaitLoaded()
                        val stored = historyRepo.history.value.firstOrNull { it.id == activeSnapshot.id }
                        if (stored != null) {
                            val cleanActive = if (isVerifiedConnect) {
                                cleanVerifiedConfigForPersistence(activeSnapshot)
                            } else {
                                stored
                            }
                            val mergedCountry = detectedSelfHostedCountry ?: stored.countryCode
                            val merged = cleanActive.copy(
                                customTitle = stored.customTitle,
                                countryCode = mergedCountry
                            )
                            if (stored.content != merged.content || stored.countryCode != merged.countryCode) {
                                historyRepo.update(merged)
                                if (detectedSelfHostedCountry != null &&
                                    activeSnapshot.countryCode != detectedSelfHostedCountry
                                ) {
                                    vpnManager.updateActiveConfigMetadata(merged)
                                }
                            }
                            if (isVerifiedConnect &&
                                settingsRepo.settings.value.selectedConfigId != activeSnapshot.id &&
                                historyRepo.history.value.any { it.id == activeSnapshot.id }
                            ) {
                                settingsRepo.update { it.copy(selectedConfigId = activeSnapshot.id) }
                            }
                        }
                    }
                }
                if (active != null && active.provider == VpnProvider.SELF_HOSTED) {
                    refreshCurrentDevicePeerHints()
                }
            }
        }
        val initialSettings = settingsRepo.settings.value
        if (initialSettings.customI1Enabled && initialSettings.customI1Domain.isNotBlank()) {
            refreshCustomI1Preview(enabled = true, domain = initialSettings.customI1Domain)
        }
    }

    fun notifyMessage(message: String, isError: Boolean = false) {
        _events.tryEmit(UiEvent.ShowSnackbar(message = message, isError = isError))
    }

    fun onSelectBottomTab(tab: AppRoute) {
        _uiState.update { current ->
            current.copy(backStack = AppBackStack.selectBottomTab(current.backStack, tab))
        }
    }

    fun navigateTo(route: AppRoute) {
        _uiState.update { current ->
            current.copy(backStack = AppBackStack.navigateTo(current.backStack, route))
        }
    }

    fun onNavigateBack() {
        _uiState.update { current ->
            current.copy(backStack = AppBackStack.popBack(current.backStack))
        }
    }

    fun onOpenWarpScanner() {
        val bucket = NetworkBucketResolver.currentBucket(appContext)
        _warpScannerState.update { it.copy(networkLabel = bucket.label) }
        navigateTo(AppRoute.WARP_SCANNER)
    }

    fun onWarpScanModeSelected(mode: WarpScanMode) {
        if (_warpScannerState.value.isRunning) return
        _warpScannerState.update { it.copy(mode = mode) }
    }

    fun onWarpScanAwgMaskToggled(enabled: Boolean) {
        if (_warpScannerState.value.isRunning) return
        _warpScannerState.update { it.copy(useAwgMask = enabled) }
    }

    fun onStartWarpScan() {
        if (_warpScannerState.value.isRunning) return
        warpScannerJob?.cancel()
        val currentState = _warpScannerState.value
        val mode = currentState.mode
        val useAwgMask = currentState.useAwgMask
        val bucket = NetworkBucketResolver.currentBucket(appContext)
        val settingsSnapshot = settingsRepo.settings.value

        _warpScannerState.value = currentState.copy(
            phase = WarpScanPhase.PREPARING,
            statusMessage = "Подготовка ключей WARP…",
            errorMessage = null,
            scannedCount = 0,
            totalCandidates = mode.candidateCount,
            foundCount = 0,
            elapsedMs = 0L,
            results = emptyList(),
            savedTopToMemory = false,
            appliedEndpoint = null,
            networkLabel = bucket.label
        )

        warpScannerJob = viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                endpointStatsRepo.awaitLoaded()
                val memory = endpointStatsRepo.snapshot(bucket)
                val (privKey, peerPub) = resolveWarpKeysForScanner()

                val sniDomain = if (useAwgMask) {
                    val customSni = if (settingsSnapshot.customI1Enabled) {
                        settingsSnapshot.customI1Domain.trim().takeIf { it.isNotBlank() }
                    } else null
                    customSni
                        ?: memory.preferredSni?.takeIf { it.isNotBlank() }
                        ?: ConfigGenerator.priorityCloudflareDomains.first()
                } else null

                val i1Bytes = if (useAwgMask && sniDomain != null) {
                    withContext(Dispatchers.Default) {
                        WarpEndpointScanner.hexToBytes(QuicMaskGenerator.generateRawHex(sniDomain))
                    }
                } else null

                val (jc, jmin, jmax) = resolveScanJunkParams(settingsSnapshot)

                val seedEndpoints = buildList {
                    val activeWarp = vpnManager.vpnStatus.value.activeConfig
                        ?.takeIf { it.provider == VpnProvider.CLOUDFLARE_WARP }
                        ?: _uiState.value.selectedAwgConfig?.takeIf { it.provider == VpnProvider.CLOUDFLARE_WARP }
                    activeWarp?.extractEndpoint()?.let { add(it) }
                    addAll(memory.verifiedEndpoints)
                }.distinct()

                val candidates = warpEndpointScanner.buildCandidates(
                    mode = mode,
                    seedEndpoints = seedEndpoints
                )

                val probeConfig = WarpEndpointScanner.ProbeConfig(
                    staticPrivateKeyBase64 = privKey,
                    peerPublicKeyBase64 = peerPub,
                    probesPerEndpoint = mode.probesPerEndpoint,
                    useAwgMask = useAwgMask,
                    i1PacketBytes = i1Bytes,
                    junkCount = if (useAwgMask) jc else 0,
                    junkMinSize = jmin,
                    junkMaxSize = jmax
                )

                _warpScannerState.update {
                    it.copy(
                        phase = WarpScanPhase.SCANNING,
                        totalCandidates = candidates.size,
                        usedSniDomain = sniDomain,
                        statusMessage = if (useAwgMask) {
                            "Сканирование ${candidates.size} адресов с AWG-маской ($sniDomain)…"
                        } else {
                            "Сканирование ${candidates.size} адресов (чистый WireGuard)…"
                        }
                    )
                }

                val results = warpEndpointScanner.scan(
                    candidates = candidates,
                    config = probeConfig,
                    onProgress = { progress ->
                        _warpScannerState.update { state ->
                            state.copy(
                                scannedCount = progress.scannedCount,
                                totalCandidates = progress.totalCount,
                                foundCount = progress.results.size,
                                elapsedMs = System.currentTimeMillis() - startedAt,
                                results = progress.results
                            )
                        }
                    }
                )

                val elapsed = System.currentTimeMillis() - startedAt
                val summaryMsg = if (results.isEmpty()) {
                    "Отвечающих WARP-адресов не найдено. Попробуйте переключить AWG-маску или режим «Глубокий»."
                } else {
                    val best = results.first()
                    "Найдено ${results.size} из ${candidates.size} • лучший: ${best.endpoint} (${best.avgRttMs} мс)"
                }

                _warpScannerState.update {
                    it.copy(
                        phase = WarpScanPhase.COMPLETED,
                        scannedCount = candidates.size,
                        totalCandidates = candidates.size,
                        foundCount = results.size,
                        elapsedMs = elapsed,
                        results = results,
                        statusMessage = summaryMsg
                    )
                }
            } catch (_: CancellationException) {
                _warpScannerState.update {
                    it.copy(
                        phase = WarpScanPhase.CANCELLED,
                        elapsedMs = System.currentTimeMillis() - startedAt,
                        statusMessage = "Сканирование остановлено (проверено ${it.scannedCount} из ${it.totalCandidates})"
                    )
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Не удалось выполнить сканирование"
                _warpScannerState.update {
                    it.copy(
                        phase = WarpScanPhase.ERROR,
                        elapsedMs = System.currentTimeMillis() - startedAt,
                        errorMessage = msg,
                        statusMessage = "Ошибка сканирования"
                    )
                }
            } finally {
                warpScannerJob = null
            }
        }
    }

    fun onCancelWarpScan() {
        warpScannerJob?.cancel()
        warpScannerJob = null
    }

    fun onApplyScannedEndpoint(result: WarpScanResult, connectNow: Boolean = true) {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)

        val bucket = NetworkBucketResolver.currentBucket(appContext)
        endpointStatsRepo.recordSuccess(
            endpoint = result.endpoint,
            handshakeLatencyMs = result.avgRttMs,
            bucket = bucket
        )

        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig
            ?.takeIf { it.provider == VpnProvider.CLOUDFLARE_WARP && it.target.supportsBuiltInVpn }
            ?: _uiState.value.selectedAwgConfig
                ?.takeIf { it.provider == VpnProvider.CLOUDFLARE_WARP && it.target.supportsBuiltInVpn }
            ?: historyRepo.history.value
                .firstOrNull { it.provider == VpnProvider.CLOUDFLARE_WARP && it.target.supportsBuiltInVpn }

        if (targetConfig == null) {
            settingsRepo.update { it.copy(customEndpoint = result.endpoint) }
            _warpScannerState.update { it.copy(appliedEndpoint = result.endpoint) }
            notifyMessage("Endpoint сохранён для новых профилей: ${result.endpoint}")
            return
        }

        val updatedConfig = configGenerator.replaceEndpoint(targetConfig, result.endpoint)
        historyRepo.update(updatedConfig)
        settingsRepo.update { it.copy(selectedConfigId = updatedConfig.id) }
        _warpScannerState.update { it.copy(appliedEndpoint = result.endpoint) }

        val shouldConnect = connectNow ||
            statusSnapshot.state == VpnConnectionState.CONNECTED ||
            statusSnapshot.state == VpnConnectionState.CONNECTING ||
            statusSnapshot.state == VpnConnectionState.RECOVERING

        if (shouldConnect) {
            if (!checkSplitTunnelReady()) return
            val permIntent = vpnManager.prepareVpnIntent(appContext)
            if (permIntent != null) {
                pendingConnectConfig = updatedConfig
                pendingQuickConnect = false
                pendingForceGenerateNew = false
                pendingQuickConnectSuccessMessage = null
                pendingAutoPortPicker = false
                _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
                return
            }
            connectConfigInternal(
                config = updatedConfig,
                dismissActiveResult = false,
                addToHistory = false,
                customSuccessMessage = "Endpoint применён: ${result.endpoint} (${result.avgRttMs} мс)",
                applyProtonPreflight = false
            )
        } else {
            notifyMessage("Endpoint обновлён в профиле: ${result.endpoint}")
        }
    }

    fun onSaveScannedEndpointsToMemory() {
        val results = _warpScannerState.value.results
        if (results.isEmpty()) return
        val bucket = NetworkBucketResolver.currentBucket(appContext)
        val topToSave = results.take(8)
        topToSave.forEach { item ->
            endpointStatsRepo.recordSuccess(
                endpoint = item.endpoint,
                handshakeLatencyMs = item.avgRttMs,
                bucket = bucket
            )
        }
        _warpScannerState.update { it.copy(savedTopToMemory = true) }
        notifyMessage("Сохранено в базу (${bucket.label}): ${topToSave.size} адресов")
    }

    private suspend fun resolveWarpKeysForScanner(): Pair<String, String> {
        val candidateConfigs = buildList {
            vpnManager.vpnStatus.value.activeConfig?.let { add(it) }
            _uiState.value.selectedAwgConfig?.let { add(it) }
            addAll(historyRepo.history.value)
        }.filter { it.provider == VpnProvider.CLOUDFLARE_WARP && it.target.supportsBuiltInVpn }

        for (cfg in candidateConfigs) {
            val priv = extractConfigValue(cfg.content, "PrivateKey")
            val peerPub = extractConfigValue(cfg.content, "PublicKey")
            if (!priv.isNullOrBlank() &&
                peerPub == WireGuardHandshakeBuilder.CLOUDFLARE_WARP_PUBLIC_KEY
            ) {
                return priv to peerPub
            }
        }

        val creds = apiClient.fetchWarpConfig(forceRefresh = false)
        return creds.privKey to creds.peerPub.ifBlank {
            WireGuardHandshakeBuilder.CLOUDFLARE_WARP_PUBLIC_KEY
        }
    }

    private fun extractConfigValue(rawConfig: String, keyName: String): String? {
        for (line in rawConfig.lineSequence()) {
            val trimmed = line.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0 && trimmed.substring(0, eqIdx).trim().equals(keyName, ignoreCase = true)) {
                return trimmed.substring(eqIdx + 1).trim().takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun resolveScanJunkParams(settings: GeneratorSettings): Triple<Int, Int, Int> {
        val preset = settings.junkPreset
        return if (preset == JunkPreset.CUSTOM) {
            val jc = (settings.customJc.toIntOrNull() ?: 6).coerceIn(0, WarpEndpointScanner.MAX_SCAN_JUNK_PACKETS)
            val jmin = (settings.customJmin.toIntOrNull() ?: 10).coerceIn(8, 200)
            val jmax = (settings.customJmax.toIntOrNull() ?: 50).coerceIn(jmin, 240)
            Triple(jc, jmin, jmax)
        } else {
            val jc = preset.jc.coerceIn(0, WarpEndpointScanner.MAX_SCAN_JUNK_PACKETS)
            val jmin = preset.jmin.coerceIn(8, 200)
            val jmax = preset.jmax.coerceIn(jmin, 240)
            Triple(jc, jmin, jmax)
        }
    }

    fun onSelectSettingsSection(section: SettingsSection) {
        _uiState.update { it.copy(selectedSettingsSection = section) }
    }

    fun onOpenSettingsFor(section: SettingsSection) {
        _uiState.update {
            it.copy(
                backStack = AppBackStack.navigateTo(it.backStack, AppRoute.SETTINGS),
                selectedSettingsSection = section
            )
        }
    }

    fun onSelectConfig(config: GeneratedConfig) {
        when (config.provider) {
            VpnProvider.PROTON_VPN -> lastProtonConfigId = config.id
            VpnProvider.SELF_HOSTED -> lastSelfHostedConfigId = config.id
            VpnProvider.CLOUDFLARE_WARP -> lastWarpConfigId = config.id
        }
        settingsRepo.update {
            it.copy(
                selectedConfigId = config.id,
                provider = config.provider
            )
        }
        notifyMessage("Выбран профиль: ${config.displayTitle()}")
    }

    fun onQuickConnectVariantSelected(variant: Int) {
        settingsRepo.update { it.copy(quickConnectVariant = variant.coerceIn(1, 6)) }
    }

    fun onToggleQuickConnect() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val currentState = _uiState.value.vpnStatus.state
        if (currentState == VpnConnectionState.CONNECTED ||
            currentState == VpnConnectionState.CONNECTING ||
            currentState == VpnConnectionState.RECOVERING
        ) {
            onDisconnectVpn()
            return
        }
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = true
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingConnectConfig = null
            pendingAutoPortPicker = false
            pendingStartTuner = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        executeQuickConnect(customSuccessMessage = null, forceGenerateNew = false)
    }

    /** Creates a fresh WARP profile with a new endpoint/subnet and connects immediately. */
    fun onQuickConnectWithNewConfig() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = true
            pendingForceGenerateNew = true
            pendingQuickConnectSuccessMessage = "Создан новый конфиг WARP"
            pendingConnectConfig = null
            pendingAutoPortPicker = false
            pendingStartTuner = false
            pendingTunerIgnoreWhitelist = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        executeQuickConnect(customSuccessMessage = "Создан новый конфиг WARP", forceGenerateNew = true)
    }

    fun onConnectConfig(config: GeneratedConfig) {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        if (!config.target.supportsBuiltInVpn) {
            notifyMessage("Встроенный VPN поддерживает профили AmneziaWG. Для этого формата используйте «Поделиться».")
            return
        }
        val status = _uiState.value.vpnStatus
        if (status.activeConfig?.id == config.id && status.state == VpnConnectionState.CONNECTED) {
            onDisconnectVpn()
            return
        }
        if (!checkSplitTunnelReady()) return
        val isOurVpnActive = status.state == VpnConnectionState.CONNECTED ||
            status.state == VpnConnectionState.CONNECTING ||
            status.state == VpnConnectionState.RECOVERING
        val permIntent = if (isOurVpnActive) null else vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = config
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingAutoPortPicker = false
            pendingStartTuner = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        val existing = historyRepo.history.value.firstOrNull { it.id == config.id }
        if (existing != null && existing != config) {
            historyRepo.update(config)
        }
        settingsRepo.update { it.copy(selectedConfigId = config.id) }
        connectConfigInternal(config, dismissActiveResult = true, customSuccessMessage = null)
    }

    fun onVpnPermissionResult(granted: Boolean) {
        val shouldQuickConnect = pendingQuickConnect
        val forceGenerateNew = pendingForceGenerateNew
        val quickConnectSuccessMessage = pendingQuickConnectSuccessMessage
        val configToConnect = pendingConnectConfig
        val shouldAutoPickPort = pendingAutoPortPicker
        val warpAutoPickTarget = pendingGenerateWarpAndAutoPickTarget
        val shouldStartTuner = pendingStartTuner
        val tunerIgnoreWhitelist = pendingTunerIgnoreWhitelist
        val shouldConnectSavedRecipe = pendingConnectSavedRecipe
        val vlessNodeToConnect = pendingConnectVlessNodeId
        pendingQuickConnect = false
        pendingForceGenerateNew = false
        pendingQuickConnectSuccessMessage = null
        pendingConnectConfig = null
        pendingAutoPortPicker = false
        pendingGenerateWarpAndAutoPickTarget = null
        pendingStartTuner = false
        pendingTunerIgnoreWhitelist = false
        pendingConnectSavedRecipe = false
        pendingConnectVlessNodeId = null

        if (!granted) {
            notifyMessage("Разрешение на VPN не предоставлено", isError = true)
            return
        }
        when {
            vlessNodeToConnect != null -> onConnectVless(vlessNodeToConnect)
            shouldStartTuner -> onStartSettingsTuner(ignoreWhitelist = tunerIgnoreWhitelist)
            shouldConnectSavedRecipe -> onConnectSavedNetworkRecipe()
            warpAutoPickTarget != null -> startGenerateWarpAndAutoPick(warpAutoPickTarget)
            shouldAutoPickPort -> onStartAutoPortPicker()
            shouldQuickConnect -> executeQuickConnect(
                customSuccessMessage = quickConnectSuccessMessage,
                forceGenerateNew = forceGenerateNew
            )
            configToConnect != null -> onConnectConfig(configToConnect)
        }
    }

    fun onDisconnectVpn() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancelling = cancellingPickerJob
        val prevTuner = tunerJob ?: cancellingTunerJob
        val prevCancellingTuner = cancellingTunerJob
        val prevAction = vpnActionJob
        autoPortPickerJob = null
        cancellingPickerJob = null
        tunerJob = null
        cancellingTunerJob = null
        prevPicker?.cancel()
        prevCancelling?.cancel()
        prevTuner?.cancel()
        prevCancellingTuner?.cancel()
        prevAction?.cancel()
        vpnActionJob = viewModelScope.launch {
            prevPicker?.cancelAndJoin()
            if (prevCancelling !== prevPicker) {
                prevCancelling?.cancelAndJoin()
            }
            prevTuner?.cancelAndJoin()
            if (prevCancellingTuner !== prevTuner) {
                prevCancellingTuner?.cancelAndJoin()
            }
            prevAction?.cancelAndJoin()
            withContext(Dispatchers.IO) {
                vpnManager.disconnect()
            }
            notifyMessage("VPN отключён")
        }
    }

    fun onRerollEndpointAndReconnect() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig ?: _uiState.value.selectedAwgConfig
        if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
            onToggleQuickConnect()
            return
        }
        if (!checkSplitTunnelReady()) return
        val bucket = NetworkBucketResolver.currentBucket(appContext)
        val isProton = targetConfig.provider == VpnProvider.PROTON_VPN
        val isSelfHosted = targetConfig.provider == VpnProvider.SELF_HOSTED
        val isFixedEndpoint = isProton || isSelfHosted
        val statsSnapshot = vpnManager.vpnTrafficStats.value
        if (statusSnapshot.state != VpnConnectionState.DISCONNECTED &&
            (statsSnapshot.lastHandshakeMillis == 0L || statsSnapshot.rxBytes < VERIFIED_RX_BYTES_THRESHOLD)
        ) {
            if (isProton) {
                targetConfig.resolveSniDomain()?.takeIf { it.isNotBlank() }?.let { sni ->
                    endpointStatsRepo.recordFailedSni(sni, bucket)
                }
            } else if (!isSelfHosted) {
                val failedEndpoint = statusSnapshot.endpoint.ifBlank {
                    targetConfig.extractEndpoint().orEmpty()
                }
                if (failedEndpoint.isNotBlank()) {
                    endpointStatsRepo.recordFailure(failedEndpoint, bucket)
                }
            }
        }
        val settingsSnapshot = settingsRepo.settings.value
        val rerolled = if (isFixedEndpoint) {
            // Proton / Self-hosted: never replace the server IP/port with WARP candidates.
            // Rotate the local UDP socket (ListenPort) and I1/SNI while keeping server keys intact.
            rerollProtonSocketAndSni(
                config = targetConfig,
                endpointMemory = endpointStatsRepo.snapshot(bucket)
            )
        } else {
            runCatching {
                val memory = endpointStatsRepo.snapshot(bucket)
                configGenerator.rerollEndpoint(
                    config = targetConfig,
                    settings = settingsSnapshot,
                    endpointMemory = memory,
                    excludeEndpoints = collectKnownWarpEndpoints(historyRepo.history.value, memory),
                    preferFreshEndpoint = true
                )
            }.getOrElse { err ->
                notifyMessage(err.localizedMessage ?: "Некорректный формат Endpoint", isError = true)
                return
            }
        }
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = rerolled
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        historyRepo.update(rerolled)
        settingsRepo.update { it.copy(selectedConfigId = rerolled.id) }
        val endpoint = rerolled.extractEndpoint()
        val successMsg = if (isSelfHosted) {
            val sniLabel = rerolled.usedSniDomain?.takeIf { it.isNotBlank() }
            val localPort = AwgConfigSanitizer.extractListenPort(rerolled.content)
            if (sniLabel != null) {
                "Локальный порт обновлён: $localPort • SNI $sniLabel"
            } else {
                "Локальный порт обновлён: $localPort"
            }
        } else if (isProton) {
            val sniLabel = rerolled.usedSniDomain ?: endpoint.orEmpty()
            val localPort = AwgConfigSanitizer.extractListenPort(rerolled.content)
            "SNI обновлён: $sniLabel • локальный порт $localPort"
        } else if (endpoint != null) {
            "Порт обновлён: $endpoint"
        } else {
            "Новый порт: ${rerolled.displayTitle()}"
        }
        connectConfigInternal(
            config = rerolled,
            dismissActiveResult = false,
            addToHistory = false,
            customSuccessMessage = successMsg,
            applyProtonPreflight = false
        )
    }

    fun onRerollSniAndReconnect() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig ?: _uiState.value.selectedAwgConfig
        if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
            onToggleQuickConnect()
            return
        }
        if (!checkSplitTunnelReady()) return
        val bucket = NetworkBucketResolver.currentBucket(appContext)
        val currentSni = targetConfig.resolveSniDomain()
        if (!currentSni.isNullOrBlank()) {
            endpointStatsRepo.recordFailedSni(currentSni, bucket)
        }
        val rerolled = if (targetConfig.provider != VpnProvider.CLOUDFLARE_WARP) {
            rerollProtonSocketAndSni(
                config = targetConfig,
                endpointMemory = endpointStatsRepo.snapshot(bucket)
            )
        } else {
            configGenerator.rerollSni(
                config = targetConfig,
                endpointMemory = endpointStatsRepo.snapshot(bucket),
                excludeSni = setOfNotNull(currentSni)
            )
        }
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = rerolled
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        historyRepo.update(rerolled)
        settingsRepo.update { it.copy(selectedConfigId = rerolled.id) }
        val sniLabel = rerolled.usedSniDomain
        val successMsg = if (!sniLabel.isNullOrBlank()) {
            "SNI обновлён: $sniLabel"
        } else {
            "SNI обновлён: ${rerolled.displayTitle()}"
        }
        connectConfigInternal(
            config = rerolled,
            dismissActiveResult = false,
            addToHistory = false,
            customSuccessMessage = successMsg,
            applyProtonPreflight = false
        )
    }

    fun onCycleJunkAndReconnect() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig ?: _uiState.value.selectedAwgConfig
        if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
            onToggleQuickConnect()
            return
        }
        if (!checkSplitTunnelReady()) return
        val currentPreset = currentJunkPresetFor(targetConfig)
        val currentIndex = JUNK_CYCLE_ORDER.indexOf(currentPreset)
        val nextPreset = JUNK_CYCLE_ORDER[(currentIndex + 1) % JUNK_CYCLE_ORDER.size]
        val updatedContent = AwgConfigSanitizer.applyJunkParameters(
            rawConfig = targetConfig.content,
            jc = nextPreset.jc,
            jmin = nextPreset.jmin,
            jmax = nextPreset.jmax
        )
        val updatedConfig = targetConfig.copy(content = updatedContent)
        runCatching {
            AwgConfigValidator.validateOrThrow(updatedContent)
        }.getOrElse { err ->
            notifyMessage(
                err.localizedMessage ?: "Профиль мусора несовместим с текущим конфигом",
                isError = true
            )
            return
        }
        settingsRepo.update { it.copy(junkPreset = nextPreset) }

        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = updatedConfig
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingAutoPortPicker = false
            pendingStartTuner = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        historyRepo.update(updatedConfig)
        settingsRepo.update { it.copy(selectedConfigId = updatedConfig.id) }
        connectConfigInternal(
            config = updatedConfig,
            dismissActiveResult = false,
            addToHistory = false,
            customSuccessMessage = "Профиль мусора: ${nextPreset.label}",
            applyProtonPreflight = false
        )
    }

    fun onApplyQuickJunk(
        preset: JunkPreset,
        customJc: String,
        customJmin: String,
        customJmax: String
    ) {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val cleanJc = customJc.filter(Char::isDigit).take(3)
        val cleanJmin = customJmin.filter(Char::isDigit).take(4)
        val cleanJmax = customJmax.filter(Char::isDigit).take(4)
        val previewSettings = settingsRepo.settings.value.copy(
            junkPreset = preset,
            customJc = cleanJc,
            customJmin = cleanJmin,
            customJmax = cleanJmax
        )
        val jc = previewSettings.effectiveJc
        val jmin = previewSettings.effectiveJmin
        val jmax = previewSettings.effectiveJmax
        val label = if (preset == JunkPreset.CUSTOM) {
            "Свой ($jc/$jmin/$jmax)"
        } else {
            preset.label
        }

        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig ?: _uiState.value.selectedAwgConfig
        if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
            settingsRepo.update {
                it.copy(
                    junkPreset = preset,
                    customJc = cleanJc,
                    customJmin = cleanJmin,
                    customJmax = cleanJmax
                )
            }
            notifyMessage("Мусор для новых профилей: $label")
            return
        }

        val updatedContent = AwgConfigSanitizer.applyJunkParameters(
            rawConfig = targetConfig.content,
            jc = jc,
            jmin = jmin,
            jmax = jmax
        )
        runCatching {
            AwgConfigValidator.validateOrThrow(updatedContent)
        }.getOrElse { err ->
            notifyMessage(
                err.localizedMessage ?: "Параметры мусора несовместимы с текущим MTU",
                isError = true
            )
            return
        }
        val updatedConfig = targetConfig.copy(content = updatedContent)
        settingsRepo.update {
            it.copy(
                junkPreset = preset,
                customJc = cleanJc,
                customJmin = cleanJmin,
                customJmax = cleanJmax,
                selectedConfigId = updatedConfig.id
            )
        }
        historyRepo.update(updatedConfig)

        val isActive = statusSnapshot.state == VpnConnectionState.CONNECTED ||
            statusSnapshot.state == VpnConnectionState.CONNECTING ||
            statusSnapshot.state == VpnConnectionState.RECOVERING
        if (isActive) {
            if (!checkSplitTunnelReady()) return
            connectConfigInternal(
                config = updatedConfig,
                dismissActiveResult = false,
                addToHistory = false,
                customSuccessMessage = "Мусор обновлён: $label",
                applyProtonPreflight = false
            )
        } else {
            notifyMessage("Мусор обновлён: $label")
        }
    }

    fun onApplyQuickPort(portOrEndpointInput: String) {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val clean = portOrEndpointInput.trim()
        if (clean.isBlank()) {
            notifyMessage("Введите порт или адрес IP:порт", isError = true)
            return
        }
        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig ?: _uiState.value.selectedAwgConfig
        val isProton = targetConfig?.provider == VpnProvider.PROTON_VPN ||
            (targetConfig == null && settingsRepo.settings.value.provider == VpnProvider.PROTON_VPN)
        val isSelfHosted = targetConfig?.provider == VpnProvider.SELF_HOSTED ||
            (targetConfig == null && settingsRepo.settings.value.provider == VpnProvider.SELF_HOSTED)

        if (isSelfHosted) {
            if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
                notifyMessage("Сначала разверните или импортируйте свой VPS-профиль", isError = true)
                return
            }
            val portOnly = clean.toIntOrNull()
            val resolvedEndpoint = if (portOnly != null) {
                if (portOnly !in 1..65535) {
                    notifyMessage("Укажите корректный порт (1–65535)", isError = true)
                    return
                }
                val currentHost = targetConfig.extractEndpoint()
                    ?.substringBeforeLast(':')
                    ?.trim()
                    .orEmpty()
                if (currentHost.isBlank()) {
                    notifyMessage("Не удалось определить адрес VPS", isError = true)
                    return
                }
                "$currentHost:$portOnly"
            } else {
                val portPart = clean.substringAfterLast(':', "").toIntOrNull()
                val hostPart = clean.substringBeforeLast(':', "").trim()
                if (hostPart.isBlank() || portPart == null || portPart !in 1..65535) {
                    notifyMessage("Некорректный формат. Пример: 443 или 203.0.113.10:443", isError = true)
                    return
                }
                "$hostPart:$portPart"
            }
            val withEndpoint = configGenerator.replaceEndpoint(targetConfig, resolvedEndpoint)
            val localPort = AwgConfigSanitizer.randomLocalListenPort(
                exclude = AwgConfigSanitizer.extractListenPort(withEndpoint.content)
            )
            val updatedConfig = withEndpoint.copy(
                content = AwgConfigSanitizer.replaceOrAddListenPort(withEndpoint.content, localPort)
            )
            historyRepo.update(updatedConfig)
            settingsRepo.update { it.copy(selectedConfigId = updatedConfig.id) }
            val isActive = statusSnapshot.state == VpnConnectionState.CONNECTED ||
                statusSnapshot.state == VpnConnectionState.CONNECTING ||
                statusSnapshot.state == VpnConnectionState.RECOVERING
            if (isActive) {
                if (!checkSplitTunnelReady()) return
                connectConfigInternal(
                    config = updatedConfig,
                    dismissActiveResult = false,
                    addToHistory = false,
                    customSuccessMessage = "Порт VPS обновлён: $resolvedEndpoint",
                    applyProtonPreflight = false
                )
            } else {
                notifyMessage("Порт VPS обновлён: $resolvedEndpoint")
            }
            return
        }

        if (isProton) {
            val port = clean.toIntOrNull()
            if (port == null || port !in 1..65535) {
                notifyMessage("Укажите корректный порт (1–65535)", isError = true)
                return
            }
            if (port in ProtonDefaults.PORTS) {
                settingsRepo.update { it.copy(protonPort = port) }
            }
            if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
                notifyMessage("Порт Proton: $port")
                return
            }
            val currentEndpoint = targetConfig.extractEndpoint().orEmpty()
            val host = currentEndpoint.substringBeforeLast(':').trim()
            if (host.isBlank()) {
                notifyMessage("Не удалось определить адрес сервера Proton", isError = true)
                return
            }
            val newEndpoint = "$host:$port"
            val withEndpoint = configGenerator.replaceEndpoint(targetConfig, newEndpoint)
            val localPort = AwgConfigSanitizer.randomLocalListenPort(
                exclude = AwgConfigSanitizer.extractListenPort(withEndpoint.content)
            )
            val updatedConfig = withEndpoint.copy(
                content = AwgConfigSanitizer.replaceOrAddListenPort(withEndpoint.content, localPort)
            )
            historyRepo.update(updatedConfig)
            settingsRepo.update { it.copy(selectedConfigId = updatedConfig.id) }
            val isActive = statusSnapshot.state == VpnConnectionState.CONNECTED ||
                statusSnapshot.state == VpnConnectionState.CONNECTING ||
                statusSnapshot.state == VpnConnectionState.RECOVERING
            if (isActive) {
                if (!checkSplitTunnelReady()) return
                connectConfigInternal(
                    config = updatedConfig,
                    dismissActiveResult = false,
                    addToHistory = false,
                    customSuccessMessage = "Порт Proton обновлён: $port",
                    applyProtonPreflight = false
                )
            } else {
                notifyMessage("Порт Proton обновлён: $port")
            }
            return
        }

        // Cloudflare WARP: accept either a bare port (keeps current host) or full host:port
        val portOnly = clean.toIntOrNull()
        val resolvedEndpoint = if (portOnly != null) {
            if (portOnly !in 1..65535) {
                notifyMessage("Укажите корректный порт (1–65535)", isError = true)
                return
            }
            val currentHost = targetConfig?.extractEndpoint()
                ?.substringBeforeLast(':')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: "162.159.192.1"
            "$currentHost:$portOnly"
        } else {
            val portPart = clean.substringAfterLast(':', "").toIntOrNull()
            val hostPart = clean.substringBeforeLast(':', "").trim()
            if (hostPart.isBlank() || portPart == null || portPart !in 1..65535) {
                notifyMessage("Некорректный формат. Пример: 2408 или 162.159.192.1:2408", isError = true)
                return
            }
            "$hostPart:$portPart"
        }

        if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
            settingsRepo.update { it.copy(customEndpoint = resolvedEndpoint) }
            notifyMessage("Эндпоинт для новых профилей: $resolvedEndpoint")
            return
        }

        val updatedConfig = configGenerator.replaceEndpoint(targetConfig, resolvedEndpoint)
        historyRepo.update(updatedConfig)
        settingsRepo.update { it.copy(selectedConfigId = updatedConfig.id) }
        val isActive = statusSnapshot.state == VpnConnectionState.CONNECTED ||
            statusSnapshot.state == VpnConnectionState.CONNECTING ||
            statusSnapshot.state == VpnConnectionState.RECOVERING
        if (isActive) {
            if (!checkSplitTunnelReady()) return
            connectConfigInternal(
                config = updatedConfig,
                dismissActiveResult = false,
                addToHistory = false,
                customSuccessMessage = "Порт обновлён: $resolvedEndpoint",
                applyProtonPreflight = false
            )
        } else {
            notifyMessage("Порт обновлён: $resolvedEndpoint")
        }
    }

    fun onApplyQuickSni(domainInput: String) {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val cleanDomain = domainInput.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .substringBefore(':')
            .trim()
            .lowercase(Locale.US)
        if (cleanDomain.isBlank() || !cleanDomain.contains('.') || cleanDomain.any { it.isWhitespace() }) {
            notifyMessage("Укажите корректный домен SNI (например, dnevnik.ru)", isError = true)
            return
        }

        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig ?: _uiState.value.selectedAwgConfig
        if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
            settingsRepo.update {
                it.copy(
                    customI1Enabled = true,
                    customI1Domain = cleanDomain
                )
            }
            refreshCustomI1Preview(enabled = true, domain = cleanDomain)
            notifyMessage("SNI для новых профилей: $cleanDomain")
            return
        }

        val bucket = NetworkBucketResolver.currentBucket(appContext)
        val memory = endpointStatsRepo.snapshot(bucket)
        val updatedConfig = if (targetConfig.provider != VpnProvider.CLOUDFLARE_WARP) {
            rerollProtonSocketAndSni(
                config = targetConfig,
                endpointMemory = memory,
                explicitDomain = cleanDomain
            )
        } else {
            configGenerator.rerollSni(
                config = targetConfig,
                endpointMemory = memory,
                explicitDomain = cleanDomain
            )
        }
        historyRepo.update(updatedConfig)
        settingsRepo.update { it.copy(selectedConfigId = updatedConfig.id) }
        val isActive = statusSnapshot.state == VpnConnectionState.CONNECTED ||
            statusSnapshot.state == VpnConnectionState.CONNECTING ||
            statusSnapshot.state == VpnConnectionState.RECOVERING
        if (isActive) {
            if (!checkSplitTunnelReady()) return
            connectConfigInternal(
                config = updatedConfig,
                dismissActiveResult = false,
                addToHistory = false,
                customSuccessMessage = "SNI обновлён: $cleanDomain",
                applyProtonPreflight = false
            )
        } else {
            notifyMessage("SNI обновлён: $cleanDomain")
        }
    }

    private fun currentJunkPresetFor(config: GeneratedConfig): JunkPreset {
        val jc = config.content.lineSequence()
            .map { it.trim() }
            .firstOrNull { line ->
                line.startsWith("Jc", ignoreCase = true) && line.contains('=')
            }
            ?.substringAfter('=')
            ?.trim()
            ?.toIntOrNull()
        return JunkPreset.entries.firstOrNull { it != JunkPreset.CUSTOM && it.jc == jc }
            ?: settingsRepo.settings.value.junkPreset
    }

    fun onStartAutoPortPicker() {
        startAutoPortPickerInternal(explicitBaseConfig = null)
    }

    private fun startAutoPortPickerInternal(explicitBaseConfig: GeneratedConfig?) {
        if (_autoPortPickerState.value.isRunning) return
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingAutoPortPicker = true
            pendingGenerateWarpAndAutoPickTarget = null
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingConnectConfig = null
            pendingStartTuner = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }

        val settingsSnapshot = settingsRepo.settings.value
        val customI1Override = buildCustomI1Override(settingsSnapshot)
        val prevAction = vpnActionJob
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancelling = cancellingPickerJob
        val prevTuner = tunerJob ?: cancellingTunerJob
        val prevCancellingTuner = cancellingTunerJob
        vpnActionJob = null
        cancellingPickerJob = null
        tunerJob = null
        cancellingTunerJob = null
        prevAction?.cancel()
        prevPicker?.cancel()
        prevCancelling?.cancel()
        prevTuner?.cancel()
        prevCancellingTuner?.cancel()
        autoPortPickerJob = viewModelScope.launch {
            try {
                prevAction?.cancelAndJoin()
                prevPicker?.cancelAndJoin()
                if (prevCancelling !== prevPicker) {
                    prevCancelling?.cancelAndJoin()
                }
                prevTuner?.cancelAndJoin()
                if (prevCancellingTuner !== prevTuner) {
                    prevCancellingTuner?.cancelAndJoin()
                }
                _autoPortPickerState.value = AutoPortPickerState(
                    isRunning = true,
                    currentStep = 0,
                    totalSteps = AUTO_PICK_CANDIDATE_COUNT,
                    statusText = "Подготовка списка портов и подсетей…"
                )

                val bucket = withContext(Dispatchers.IO) {
                    NetworkBucketResolver.currentBucket(appContext)
                }

                val (baseConfig, candidatePairs) = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
                    val endpointMemory = endpointStatsRepo.snapshot(bucket)
                    val existing = explicitBaseConfig
                        ?: vpnManager.vpnStatus.value.activeConfig
                        ?: _uiState.value.selectedAwgConfig
                        ?: historyRepo.history.value.firstOrNull { it.target.supportsBuiltInVpn }

                    val resolvedBase = if (existing != null) {
                        syncProtonPrivateKey(existing)
                    } else {
                        val creds = apiClient.fetchWarpConfig()
                        _uiState.update {
                            it.copy(
                                hasCachedKeys = apiClient.hasCachedKeys(),
                                cachedKeySource = apiClient.cachedKeySource()
                            )
                        }
                        val generated = configGenerator.generateAmneziaWg(
                            variant = settingsSnapshot.quickConnectVariant,
                            settings = settingsSnapshot,
                            creds = creds,
                            customI1Override = customI1Override,
                            endpointMemory = endpointMemory,
                            preferFreshSni = true,
                            excludeEndpoints = collectKnownWarpEndpoints(
                                historyRepo.history.value,
                                endpointMemory
                            ),
                            preferFreshEndpoint = true
                        )
                        historyRepo.add(generated)
                        settingsRepo.update { it.copy(selectedConfigId = generated.id) }
                        generated
                    }

                    val isProton = resolvedBase.provider == VpnProvider.PROTON_VPN
                    val isFixedEndpoint = resolvedBase.provider != VpnProvider.CLOUDFLARE_WARP
                    val currentEndpoint = resolvedBase.extractEndpoint()
                    val endpoints = if (isFixedEndpoint) {
                        listOfNotNull(currentEndpoint)
                    } else {
                        configGenerator.generateCandidateEndpoints(
                            settings = settingsSnapshot,
                            count = AUTO_PICK_CANDIDATE_COUNT,
                            currentEndpoint = currentEndpoint,
                            endpointMemory = endpointMemory,
                            excludeEndpoints = collectKnownWarpEndpoints(
                                historyRepo.history.value,
                                endpointMemory
                            )
                        )
                    }
                    val supportsQuicSni = isFixedEndpoint ||
                        resolvedBase.target == GeneratorTarget.AWG_V2 ||
                        resolvedBase.target == GeneratorTarget.AWG_V4 ||
                        resolvedBase.target == GeneratorTarget.AWG_V6 ||
                        resolvedBase.resolveSniDomain() != null
                    val sniMemory = if (isProton) {
                        val rememberedRuSni = endpointMemory.preferredSni
                            ?.trim()
                            ?.lowercase(Locale.US)
                            ?.takeIf { it in ConfigGenerator.neutralRuDomains }
                        endpointMemory.copy(preferredSni = rememberedRuSni)
                    } else {
                        endpointMemory
                    }
                    val snis = if (supportsQuicSni) {
                        configGenerator.generateCandidateSniDomains(
                            currentSni = resolvedBase.resolveSniDomain(),
                            endpointMemory = sniMemory,
                            count = AUTO_PICK_CANDIDATE_COUNT
                        )
                    } else {
                        emptyList()
                    }

                    val pairs = if (isFixedEndpoint) {
                        if (currentEndpoint == null) {
                            emptyList()
                        } else if (snis.isNotEmpty()) {
                            snis.take(AUTO_PICK_CANDIDATE_COUNT).map { sni -> currentEndpoint to sni }
                        } else {
                            listOf(currentEndpoint to null)
                        }
                    } else {
                        buildList<Pair<String, String?>> {
                            if (supportsQuicSni && currentEndpoint != null && snis.isNotEmpty()) {
                                add(currentEndpoint to snis.first())
                            }
                            for ((idx, ep) in endpoints.withIndex()) {
                                if (size >= AUTO_PICK_CANDIDATE_COUNT) break
                                val sni = if (snis.isNotEmpty()) snis[idx % snis.size] else null
                                add(ep to sni)
                            }
                        }
                    }
                    resolvedBase to pairs
                }
                val isProtonPicker = baseConfig.provider == VpnProvider.PROTON_VPN
                val isFixedEndpointPicker = baseConfig.provider != VpnProvider.CLOUDFLARE_WARP

                if (candidatePairs.isEmpty()) {
                    _autoPortPickerState.value = AutoPortPickerState()
                    notifyMessage("Не удалось сформировать список кандидатов для автоподбора", isError = true)
                    return@launch
                }

                var partialFallbackConfig: GeneratedConfig? = null
                var lastTriedConfig: GeneratedConfig? = null

                for ((index, pair) in candidatePairs.withIndex()) {
                    val (candidateEndpoint, candidateSni) = pair
                    val label = if (!candidateSni.isNullOrBlank()) {
                        "$candidateEndpoint • SNI $candidateSni"
                    } else {
                        candidateEndpoint
                    }
                    _autoPortPickerState.value = AutoPortPickerState(
                        isRunning = true,
                        currentStep = index + 1,
                        totalSteps = candidatePairs.size,
                        currentEndpoint = candidateEndpoint,
                        statusText = if (isFixedEndpointPicker) "Проверка SNI $label…" else "Проверка UDP $label…"
                    )

                    val udpReady = withContext(Dispatchers.IO) { probeUdpReachability(candidateEndpoint) }
                    if (!udpReady) {
                        if (!isFixedEndpointPicker) {
                            endpointStatsRepo.recordFailure(candidateEndpoint, bucket)
                        }
                        continue
                    }

                    val candidateConfig = if (isFixedEndpointPicker) {
                        var fixedCandidate = baseConfig
                        if (!candidateSni.isNullOrBlank()) {
                            fixedCandidate = configGenerator.rerollSni(
                                config = fixedCandidate,
                                endpointMemory = endpointStatsRepo.snapshot(bucket),
                                explicitDomain = candidateSni
                            )
                        }
                        val localPort = AwgConfigSanitizer.randomLocalListenPort(
                            exclude = AwgConfigSanitizer.extractListenPort(fixedCandidate.content)
                        )
                        val rotated = fixedCandidate.copy(
                            content = AwgConfigSanitizer.replaceOrAddListenPort(
                                fixedCandidate.content,
                                localPort
                            )
                        )
                        if (isProtonPicker) syncProtonPrivateKey(rotated) else rotated
                    } else {
                        var warpCandidate = configGenerator.replaceEndpoint(baseConfig, candidateEndpoint)
                        if (!candidateSni.isNullOrBlank()) {
                            warpCandidate = configGenerator.rerollSni(
                                config = warpCandidate,
                                endpointMemory = endpointStatsRepo.snapshot(bucket),
                                explicitDomain = candidateSni
                            )
                        }
                        syncProtonPrivateKey(warpCandidate)
                    }
                    lastTriedConfig = candidateConfig

                    _autoPortPickerState.value = AutoPortPickerState(
                        isRunning = true,
                        currentStep = index + 1,
                        totalSteps = candidatePairs.size,
                        currentEndpoint = candidateEndpoint,
                        statusText = "Подключение к $label, ожидание Handshake…"
                    )

                    val probeSplitMode = if (settingsSnapshot.appSplitMode == AppSplitMode.INCLUDE) {
                        AppSplitMode.ALL
                    } else {
                        settingsSnapshot.appSplitMode
                    }
                    val probeSplitPackages = if (settingsSnapshot.appSplitMode == AppSplitMode.INCLUDE) {
                        emptySet()
                    } else {
                        settingsSnapshot.splitAppPackages
                    }

                    val preSessionId = vpnManager.vpnTrafficStats.value.sessionId
                    val connectResult = withContext(Dispatchers.IO) {
                        vpnManager.connect(
                            config = candidateConfig,
                            appSplitMode = probeSplitMode,
                            splitAppPackages = probeSplitPackages,
                            enableAutoRecovery = false,
                            verifyAfterConnect = false
                        )
                    }
                    if (connectResult.isFailure) {
                        continue
                    }

                    val handshakeTimeoutMs = if (isProtonPicker) {
                        AUTO_PICK_PROTON_HANDSHAKE_TIMEOUT_MS
                    } else {
                        AUTO_PICK_HANDSHAKE_TIMEOUT_MS
                    }
                    val handshakeStats = withTimeoutOrNull(handshakeTimeoutMs) {
                        vpnManager.vpnTrafficStats.first {
                            it.sessionId > preSessionId && it.lastHandshakeMillis > 0L
                        }
                    }
                    if (handshakeStats == null) {
                        if (!isFixedEndpointPicker) {
                            endpointStatsRepo.recordFailure(candidateEndpoint, bucket)
                        }
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordFailedSni(candidateSni, bucket)
                        }
                        continue
                    }

                    _autoPortPickerState.value = AutoPortPickerState(
                        isRunning = true,
                        currentStep = index + 1,
                        totalSteps = candidatePairs.size,
                        currentEndpoint = candidateEndpoint,
                        statusText = if (isFixedEndpointPicker) {
                            "Handshake есть — проверка нейтрального HTTPS…"
                        } else {
                            "Handshake есть — проверка интернета и Telegram…"
                        }
                    )

                    val traffic = if (isFixedEndpointPicker) {
                        diagnosticsEngine.verifyTunnelConnectivity()
                    } else {
                        diagnosticsEngine.verifyTunnelTraffic()
                    }
                    val liveStats = vpnManager.vpnTrafficStats.value
                    val pickerSuccess = if (isFixedEndpointPicker) {
                        traffic.httpsOk || GlwarpVpnManager.shouldTrustTunnelTraffic(
                            liveStats.lastHandshakeMillis,
                            liveStats.rxBytes
                        )
                    } else {
                        traffic.isFullyWorking
                    }
                    if (pickerSuccess) {
                        endpointStatsRepo.recordSuccess(
                            candidateEndpoint,
                            traffic.latencyMs.takeIf { it > 0L },
                            bucket
                        )
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordSuccessfulSni(candidateSni, bucket)
                        }
                        if (settingsSnapshot.appSplitMode == AppSplitMode.INCLUDE) {
                            withContext(Dispatchers.IO) {
                                vpnManager.connect(
                                    config = candidateConfig,
                                    appSplitMode = settingsSnapshot.appSplitMode,
                                    splitAppPackages = settingsSnapshot.splitAppPackages,
                                    enableAutoRecovery = false,
                                    verifyAfterConnect = false
                                )
                            }
                        }
                        vpnManager.markActiveSessionVerified(
                            state = TunnelVerificationState.VERIFIED,
                            latencyMs = traffic.latencyMs.takeIf { it > 0L },
                            exitIp = traffic.exitIp,
                            exitCountryCode = traffic.exitCountryCode,
                            exitColo = traffic.exitColo,
                            warpState = traffic.warpState
                        )
                        if (settingsSnapshot.autoFailoverEnabled) {
                            vpnManager.enableAutoRecoveryForActiveSession(runVerification = false)
                        }
                        _diagnosticReport.update { prev ->
                            prev.copy(
                                isRunning = false,
                                exitIp = traffic.exitIp ?: prev.exitIp,
                                exitCountryCode = traffic.exitCountryCode ?: prev.exitCountryCode,
                                exitColo = traffic.exitColo ?: prev.exitColo,
                                warpState = traffic.warpState ?: prev.warpState,
                                summaryTitle = "Рабочая связка найдена",
                                summaryAdvice = "Подключено через $label."
                            )
                        }
                        withContext(Dispatchers.IO) {
                            historyRepo.update(candidateConfig)
                        }
                        settingsRepo.update { it.copy(selectedConfigId = candidateConfig.id) }
                        SettingsRepository.setWasVpnConnected(appContext, true)
                        _autoPortPickerState.value = AutoPortPickerState(foundEndpoint = candidateEndpoint)
                        notifyMessage("Рабочая связка: $label")
                        return@launch
                    } else if (!isFixedEndpointPicker && traffic.httpsOk) {
                        if (partialFallbackConfig == null) {
                            partialFallbackConfig = candidateConfig
                        }
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordFailedSni(candidateSni, bucket)
                        }
                    } else {
                        if (!isFixedEndpointPicker) {
                            endpointStatsRepo.recordFailure(candidateEndpoint, bucket)
                        }
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordFailedSni(candidateSni, bucket)
                        }
                    }
                }

                if (partialFallbackConfig != null) {
                    if (settingsSnapshot.appSplitMode == AppSplitMode.INCLUDE ||
                        lastTriedConfig?.id != partialFallbackConfig.id ||
                        lastTriedConfig?.content != partialFallbackConfig.content
                    ) {
                        withContext(Dispatchers.IO) {
                            vpnManager.connect(
                                config = syncProtonPrivateKey(partialFallbackConfig),
                                appSplitMode = settingsSnapshot.appSplitMode,
                                splitAppPackages = settingsSnapshot.splitAppPackages,
                                enableAutoRecovery = false,
                                verifyAfterConnect = false
                            )
                        }
                    }
                    vpnManager.markActiveSessionVerified(
                        state = TunnelVerificationState.TELEGRAM_UNREACHABLE
                    )
                    if (settingsSnapshot.autoFailoverEnabled) {
                        vpnManager.enableAutoRecoveryForActiveSession(runVerification = false)
                    }
                    withContext(Dispatchers.IO) {
                        historyRepo.update(partialFallbackConfig)
                    }
                    settingsRepo.update { it.copy(selectedConfigId = partialFallbackConfig.id) }
                    _autoPortPickerState.value = AutoPortPickerState()
                    notifyMessage(
                        "Интернет есть, но Telegram не ответил — попробуйте «Сменить SNI» или «Сменить мусор»",
                        isError = true
                    )
                } else {
                    withContext(Dispatchers.IO) {
                        vpnManager.disconnect(persistConnectionState = false)
                    }
                    _autoPortPickerState.value = AutoPortPickerState()
                    notifyMessage(
                        "Не удалось подобрать рабочую связку из ${candidatePairs.size} попыток. Попробуйте «Сменить мусор» или диагностику.",
                        isError = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _autoPortPickerState.value = AutoPortPickerState()
                notifyMessage(
                    "Ошибка автоподбора порта: ${e.localizedMessage ?: "проверьте подключение"}",
                    isError = true
                )
            }
        }
    }

    fun onCancelAutoPortPicker() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = true)
        notifyMessage("Автоподбор порта отменён")
    }

    private fun cancelAutoPortPickerInternal(disconnectIfNoHandshake: Boolean) {
        val prevPicker = autoPortPickerJob
        val wasRunning = prevPicker?.isActive == true || _autoPortPickerState.value.isRunning
        autoPortPickerJob = null
        if (prevPicker != null) {
            prevPicker.cancel()
            cancellingPickerJob = prevPicker
        }
        if (wasRunning) {
            _autoPortPickerState.value = AutoPortPickerState()
            if (disconnectIfNoHandshake) {
                val prevAction = vpnActionJob
                prevAction?.cancel()
                vpnActionJob = viewModelScope.launch {
                    prevPicker?.cancelAndJoin()
                    prevAction?.cancelAndJoin()
                    if (cancellingPickerJob === prevPicker) {
                        cancellingPickerJob = null
                    }
                    if (vpnManager.vpnTrafficStats.value.lastHandshakeMillis == 0L) {
                        withContext(Dispatchers.IO) {
                            vpnManager.disconnect(persistConnectionState = false)
                        }
                    }
                }
            }
        }
    }

    fun onRefreshTunerNetwork() {
        viewModelScope.launch {
            val (identity, savedRecipe) = withContext(Dispatchers.IO) {
                endpointStatsRepo.awaitLoaded()
                val id = NetworkBucketResolver.resolveIdentity(appContext)
                id to endpointStatsRepo.getNetworkRecipe(id.profileKey)
            }
            _tunerState.update { current ->
                current.copy(
                    networkIdentity = identity,
                    savedRecipeForNetwork = savedRecipe
                )
            }
        }
    }

    fun onTunerGoalSelected(goal: TunerGoal) {
        if (_tunerState.value.isRunning) return
        _tunerState.update { it.copy(selectedGoal = goal) }
    }

    fun onTunerModeSelected(mode: TunerMode) {
        if (_tunerState.value.isRunning) return
        _tunerState.update { it.copy(selectedMode = mode) }
    }

    fun onStartDeepSearchFromCurrent() {
        if (_tunerState.value.isRunning) return
        _tunerState.update { it.copy(selectedMode = TunerMode.DEEP) }
        onStartSettingsTuner(ignoreWhitelist = true)
    }

    fun onSelectTunerCandidate(candidate: TunerWinner) {
        if (_tunerState.value.isRunning) return
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingAutoPortPicker = false
            pendingGenerateWarpAndAutoPickTarget = null
            pendingStartTuner = false
            pendingTunerIgnoreWhitelist = false
            pendingConnectSavedRecipe = false
            pendingConnectConfig = candidate.config
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        val settingsSnapshot = settingsRepo.settings.value
        val identity = _tunerState.value.networkIdentity
        _tunerState.update { current ->
            current.copy(
                winner = candidate,
                currentProfileAlreadyWorking = candidate.isCurrentProfile,
                statusMessage = "Выбрана связка: ${candidate.recipe.name}"
            )
        }
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancellingPicker = cancellingPickerJob
        val prevAction = vpnActionJob
        autoPortPickerJob = null
        cancellingPickerJob = null
        prevPicker?.cancel()
        prevCancellingPicker?.cancel()
        prevAction?.cancel()
        vpnActionJob = viewModelScope.launch {
            try {
                prevPicker?.cancelAndJoin()
                if (prevCancellingPicker !== prevPicker) prevCancellingPicker?.cancelAndJoin()
                prevAction?.cancelAndJoin()

                withContext(Dispatchers.IO) {
                    if (!candidate.isCurrentProfile) {
                        historyRepo.add(candidate.config)
                        endpointStatsRepo.saveNetworkRecipe(
                            SavedNetworkRecipe(
                                profileKey = identity.profileKey,
                                networkLabel = identity.displayLabel,
                                recipeName = candidate.recipe.name,
                                variant = candidate.recipe.variant,
                                junkPresetId = candidate.recipe.junkPreset.id,
                                awg3ModeId = candidate.recipe.awg3Mode.id,
                                mtu = candidate.recipe.mtu,
                                ipv6Enabled = candidate.recipe.ipv6Enabled,
                                keepaliveEnabled = candidate.recipe.keepaliveEnabled,
                                keepaliveSeconds = candidate.recipe.keepaliveSeconds,
                                serverId = candidate.recipe.server.id,
                                dnsId = (candidate.recipe.dns ?: settingsSnapshot.dns).id,
                                endpoint = candidate.endpoint,
                                sni = candidate.sni,
                                latencyMs = candidate.latencyMs,
                                savedAtMillis = System.currentTimeMillis()
                            )
                        )
                    }
                    settingsRepo.update { it.copy(selectedConfigId = candidate.config.id) }
                }
                val result = withContext(Dispatchers.IO) {
                    vpnManager.connect(
                        config = syncProtonPrivateKey(candidate.config),
                        appSplitMode = settingsSnapshot.appSplitMode,
                        splitAppPackages = settingsSnapshot.splitAppPackages,
                        enableAutoRecovery = settingsSnapshot.autoFailoverEnabled
                    )
                }
                result.onSuccess {
                    notifyMessage("Подключено: ${candidate.recipe.name}")
                }.onFailure { err ->
                    notifyMessage(
                        "Ошибка подключения VPN: ${err.localizedMessage ?: "неизвестная ошибка"}",
                        isError = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun onStartSettingsTuner(ignoreWhitelist: Boolean = false) {
        if (_tunerState.value.isRunning) return
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingStartTuner = true
            pendingTunerIgnoreWhitelist = ignoreWhitelist
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingConnectConfig = null
            pendingAutoPortPicker = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }

        val currentUi = _tunerState.value
        val goal = currentUi.selectedGoal
        val mode = currentUi.selectedMode
        val settingsSnapshot = settingsRepo.settings.value

        val prevAction = vpnActionJob
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancellingPicker = cancellingPickerJob
        val prevTuner = tunerJob ?: cancellingTunerJob
        val prevCancellingTuner = cancellingTunerJob
        vpnActionJob = null
        cancellingPickerJob = null
        cancellingTunerJob = null
        prevAction?.cancel()
        prevPicker?.cancel()
        prevCancellingPicker?.cancel()
        prevTuner?.cancel()
        prevCancellingTuner?.cancel()

        tunerJob = viewModelScope.launch {
            try {
                prevAction?.cancelAndJoin()
                prevPicker?.cancelAndJoin()
                if (prevCancellingPicker !== prevPicker) {
                    prevCancellingPicker?.cancelAndJoin()
                }
                prevTuner?.cancelAndJoin()
                if (prevCancellingTuner !== prevTuner) {
                    prevCancellingTuner?.cancelAndJoin()
                }

                val (identity, savedRecipe, existingCreds, currentConfigSnapshot) = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
                    val id = NetworkBucketResolver.resolveIdentity(appContext)
                    val saved = endpointStatsRepo.getNetworkRecipe(id.profileKey)
                    val currentCfg = vpnManager.vpnStatus.value.activeConfig
                        ?: _uiState.value.selectedAwgConfig
                        ?: historyRepo.history.value.firstOrNull { it.target.supportsBuiltInVpn }
                    val creds = resolveExistingCredentialsOrNull()
                    TunerStartContext(id, saved, creds, currentCfg)
                }

                val env = object : SettingsTunerEngine.Environment {
                    override suspend fun runWhitelistPreflight(): DiagnosticsEngine.WhitelistProbeResult =
                        diagnosticsEngine.runWhitelistPreflight()

                    override suspend fun fetchCredentials(): WarpCredentials {
                        val creds = apiClient.fetchWarpConfig()
                        _uiState.update {
                            it.copy(
                                hasCachedKeys = apiClient.hasCachedKeys(),
                                cachedKeySource = apiClient.cachedKeySource()
                            )
                        }
                        return creds
                    }

                    override fun getEndpointMemory(bucket: NetworkBucket): EndpointMemorySnapshot =
                        endpointStatsRepo.snapshot(bucket)

                    override fun recordEndpointSuccess(endpoint: String, latencyMs: Long?, bucket: NetworkBucket) {
                        endpointStatsRepo.recordSuccess(endpoint, latencyMs, bucket)
                    }

                    override fun recordEndpointFailure(endpoint: String, bucket: NetworkBucket) {
                        endpointStatsRepo.recordFailure(endpoint, bucket)
                    }

                    override fun recordSniSuccess(sni: String, bucket: NetworkBucket) {
                        endpointStatsRepo.recordSuccessfulSni(sni, bucket)
                    }

                    override fun recordSniFailure(sni: String, bucket: NetworkBucket) {
                        endpointStatsRepo.recordFailedSni(sni, bucket)
                    }

                    override suspend fun disconnectVpn() {
                        withContext(Dispatchers.IO) {
                            vpnManager.disconnect(persistConnectionState = false)
                        }
                    }

                    override suspend fun connectVpn(
                        config: GeneratedConfig,
                        splitMode: AppSplitMode,
                        splitPackages: Set<String>
                    ): Result<Unit> = withContext(Dispatchers.IO) {
                        vpnManager.connect(
                            config = syncProtonPrivateKey(config),
                            appSplitMode = splitMode,
                            splitAppPackages = splitPackages,
                            enableAutoRecovery = false,
                            verifyAfterConnect = false
                        )
                    }

                    override suspend fun awaitHandshake(timeoutMs: Long): Boolean {
                        val sessionId = vpnManager.vpnTrafficStats.value.sessionId
                        val stats = withTimeoutOrNull(timeoutMs) {
                            vpnManager.vpnTrafficStats.first {
                                it.sessionId == sessionId && it.lastHandshakeMillis > 0L
                            }
                        }
                        return stats != null
                    }

                    override suspend fun verifyTunnelTraffic(
                        requireTelegram: Boolean
                    ): DiagnosticsEngine.TunnelTrafficCheckResult =
                        diagnosticsEngine.verifyTunnelTrafficDetailed(requireTelegram = requireTelegram)

                    override suspend fun saveConfigToHistory(config: GeneratedConfig) {
                        withContext(Dispatchers.IO) {
                            historyRepo.add(config)
                        }
                    }

                    override fun selectConfigId(configId: String) {
                        settingsRepo.update { it.copy(selectedConfigId = configId) }
                    }

                    override fun saveNetworkRecipe(recipe: SavedNetworkRecipe) {
                        endpointStatsRepo.saveNetworkRecipe(recipe)
                        _tunerState.update { it.copy(savedRecipeForNetwork = recipe) }
                    }

                    override val supportsEndpointPreflightScan: Boolean = true

                    override suspend fun runEndpointPreflightScan(
                        credentials: WarpCredentials,
                        baseSettings: GeneratorSettings,
                        bucket: NetworkBucket
                    ): List<WarpScanResult> {
                        val memory = endpointStatsRepo.snapshot(bucket)
                        val sniDomain = if (baseSettings.customI1Enabled) {
                            baseSettings.customI1Domain.trim().takeIf { it.isNotBlank() }
                        } else {
                            null
                        } ?: memory.preferredSni?.takeIf { it.isNotBlank() }
                            ?: ConfigGenerator.priorityCloudflareDomains.first()

                        val i1Bytes = withContext(Dispatchers.Default) {
                            WarpEndpointScanner.hexToBytes(QuicMaskGenerator.generateRawHex(sniDomain))
                        }
                        val (jc, jmin, jmax) = resolveScanJunkParams(baseSettings)
                        val candidates = warpEndpointScanner.buildCandidates(
                            mode = WarpScanMode.QUICK,
                            seedEndpoints = memory.verifiedEndpoints
                        ).take(28)

                        val probeConfig = WarpEndpointScanner.ProbeConfig(
                            staticPrivateKeyBase64 = credentials.privKey,
                            peerPublicKeyBase64 = credentials.peerPub.ifBlank {
                                WireGuardHandshakeBuilder.CLOUDFLARE_WARP_PUBLIC_KEY
                            },
                            probesPerEndpoint = 1,
                            timeoutMs = 950,
                            useAwgMask = true,
                            i1PacketBytes = i1Bytes,
                            junkCount = jc.coerceAtMost(6),
                            junkMinSize = jmin,
                            junkMaxSize = jmax
                        )

                        return kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                            warpEndpointScanner.scan(
                                candidates = candidates,
                                config = probeConfig,
                                concurrency = 20
                            )
                        }.orEmpty().take(5)
                    }
                }

                val finalState = settingsTunerEngine.run(
                    env = env,
                    identity = identity,
                    baseSettings = settingsSnapshot,
                    goal = goal,
                    mode = mode,
                    savedRecipe = savedRecipe,
                    existingCredentials = existingCreds,
                    ignoreWhitelist = ignoreWhitelist,
                    currentConfig = currentConfigSnapshot,
                    onState = { updated -> _tunerState.value = updated }
                )

                when {
                    finalState.phase == TunerPhase.WHITELIST_BLOCKED ->
                        notifyMessage("Обнаружен режим белых списков (БС)", isError = true)
                    finalState.currentProfileAlreadyWorking && finalState.workingCandidates.size <= 1 -> {
                        val winner = finalState.winner
                        vpnManager.markActiveSessionVerified(
                            state = TunnelVerificationState.VERIFIED,
                            latencyMs = winner?.latencyMs,
                            exitColo = winner?.exitColo
                        )
                        if (settingsSnapshot.autoFailoverEnabled) {
                            vpnManager.enableAutoRecoveryForActiveSession(runVerification = false)
                        }
                        notifyMessage("Текущий профиль уже работает — замена не требуется")
                    }
                    finalState.winner != null -> {
                        val winner = finalState.winner
                        vpnManager.markActiveSessionVerified(
                            state = TunnelVerificationState.VERIFIED,
                            latencyMs = winner.latencyMs,
                            exitColo = winner.exitColo
                        )
                        if (settingsSnapshot.autoFailoverEnabled) {
                            vpnManager.enableAutoRecoveryForActiveSession(runVerification = false)
                        }
                        notifyMessage("Найдена рабочая связка: ${winner.recipe.name}")
                    }
                    finalState.partialFallback != null -> {
                        val partial = finalState.partialFallback
                        vpnManager.markActiveSessionVerified(
                            state = TunnelVerificationState.TELEGRAM_UNREACHABLE,
                            latencyMs = partial.latencyMs,
                            exitColo = partial.exitColo
                        )
                        if (settingsSnapshot.autoFailoverEnabled) {
                            vpnManager.enableAutoRecoveryForActiveSession(runVerification = false)
                        }
                        notifyMessage("Интернет работает, но Telegram не подтвердился", isError = true)
                    }
                    finalState.phase == TunerPhase.FAILED ->
                        notifyMessage("Не удалось подобрать рабочую связку", isError = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tunerState.update {
                    it.copy(
                        phase = TunerPhase.FAILED,
                        statusMessage = "Ошибка подбора",
                        errorMessage = e.localizedMessage ?: "Проверьте подключение к сети"
                    )
                }
                notifyMessage(
                    "Ошибка подбора настроек: ${e.localizedMessage ?: "неизвестная ошибка"}",
                    isError = true
                )
            }
        }
    }

    fun onCancelSettingsTuner() {
        cancelSettingsTunerInternal(disconnectIfNoHandshake = true)
        notifyMessage("Подбор настроек остановлен")
    }

    private fun cancelSettingsTunerInternal(disconnectIfNoHandshake: Boolean) {
        val prevTuner = tunerJob
        val wasRunning = prevTuner?.isActive == true || _tunerState.value.isRunning
        tunerJob = null
        if (prevTuner != null) {
            prevTuner.cancel()
            cancellingTunerJob = prevTuner
        }
        if (wasRunning) {
            _tunerState.update { current ->
                current.copy(
                    phase = TunerPhase.CANCELLED,
                    statusMessage = "Подбор остановлен пользователем"
                )
            }
            if (disconnectIfNoHandshake) {
                val prevAction = vpnActionJob
                prevAction?.cancel()
                vpnActionJob = viewModelScope.launch {
                    prevTuner?.cancelAndJoin()
                    prevAction?.cancelAndJoin()
                    if (cancellingTunerJob === prevTuner) {
                        cancellingTunerJob = null
                    }
                    if (vpnManager.vpnTrafficStats.value.lastHandshakeMillis == 0L) {
                        withContext(Dispatchers.IO) {
                            vpnManager.disconnect(persistConnectionState = false)
                        }
                    }
                }
            }
        }
    }

    fun onApplyTunerWinnerToDefaults() {
        val winner = _tunerState.value.winner ?: _tunerState.value.partialFallback ?: return
        if (winner.isCurrentProfile) return
        settingsRepo.update { current ->
            winner.recipe.toGeneratorSettings(current).copy(
                selectedConfigId = winner.config.id
            )
        }
        _tunerState.update { current ->
            current.copy(
                winner = current.winner?.copy(appliedToDefaults = true),
                partialFallback = current.partialFallback?.copy(appliedToDefaults = true)
            )
        }
        notifyMessage("Параметры применены как настройки по умолчанию")
    }

    fun onConnectSavedNetworkRecipe() {
        val saved = _tunerState.value.savedRecipeForNetwork ?: return
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingConnectConfig = null
            pendingAutoPortPicker = false
            pendingStartTuner = false
            pendingConnectSavedRecipe = true
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }

        val settingsSnapshot = settingsRepo.settings.value
        val recipe = saved.toTunerRecipe()
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancellingPicker = cancellingPickerJob
        val prevTuner = tunerJob ?: cancellingTunerJob
        val prevCancellingTuner = cancellingTunerJob
        val prevAction = vpnActionJob
        autoPortPickerJob = null
        cancellingPickerJob = null
        tunerJob = null
        cancellingTunerJob = null
        prevPicker?.cancel()
        prevCancellingPicker?.cancel()
        prevTuner?.cancel()
        prevCancellingTuner?.cancel()
        prevAction?.cancel()

        vpnActionJob = viewModelScope.launch {
            try {
                prevPicker?.cancelAndJoin()
                if (prevCancellingPicker !== prevPicker) prevCancellingPicker?.cancelAndJoin()
                prevTuner?.cancelAndJoin()
                if (prevCancellingTuner !== prevTuner) prevCancellingTuner?.cancelAndJoin()
                prevAction?.cancelAndJoin()

                val (config, fallbacks) = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
                    val creds = resolveExistingCredentialsOrNull() ?: apiClient.fetchWarpConfig()
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    val memory = endpointStatsRepo.snapshot(bucket)
                    val generated = syncProtonPrivateKey(settingsTunerEngine.buildCandidateConfig(
                        recipe = recipe,
                        baseSettings = settingsSnapshot,
                        creds = creds,
                        memory = memory,
                        triedEndpoints = emptySet(),
                        failedSnis = emptySet(),
                        allowPinnedEndpoint = true
                    ))
                    historyRepo.add(generated)
                    settingsRepo.update { it.copy(selectedConfigId = generated.id) }
                    val rankedFallbacks = buildFallbackConfigs(
                        primary = generated,
                        history = historyRepo.history.value,
                        memory = memory
                    ).map(::syncProtonPrivateKey)
                    generated to rankedFallbacks
                }
                _uiState.update {
                    it.copy(
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        cachedKeySource = apiClient.cachedKeySource()
                    )
                }

                val result = withContext(Dispatchers.IO) {
                    vpnManager.connect(
                        config = config,
                        appSplitMode = settingsSnapshot.appSplitMode,
                        splitAppPackages = settingsSnapshot.splitAppPackages,
                        enableAutoRecovery = settingsSnapshot.autoFailoverEnabled,
                        fallbackConfigs = fallbacks
                    )
                }
                result.onSuccess {
                    notifyMessage("Подключено по рецепту: ${saved.recipeName}")
                }.onFailure { err ->
                    notifyMessage(
                        "Ошибка подключения VPN: ${err.localizedMessage ?: "неизвестная ошибка"}",
                        isError = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notifyMessage(
                    "Ошибка запуска рецепта: ${e.localizedMessage ?: "проверьте подключение"}",
                    isError = true
                )
            }
        }
    }

    private data class TunerStartContext(
        val identity: com.glwarp.app.model.NetworkIdentity,
        val savedRecipe: SavedNetworkRecipe?,
        val existingCreds: WarpCredentials?,
        val currentConfig: GeneratedConfig?
    )

    private suspend fun resolveExistingCredentialsOrNull(): WarpCredentials? {
        if (apiClient.hasCachedKeys()) {
            return runCatching { apiClient.fetchWarpConfig() }.getOrNull()
        }
        return findLocalWarpCredentials(
            history = historyRepo.history.value,
            selectedConfigId = settingsRepo.settings.value.selectedConfigId,
            activeConfig = vpnManager.vpnStatus.value.activeConfig,
            extractCredentials = configGenerator::extractWarpCredentials
        )
    }

    private fun checkSplitTunnelReady(): Boolean {
        val settings = settingsRepo.settings.value
        if (settings.appSplitMode == AppSplitMode.INCLUDE && settings.splitAppPackages.isEmpty()) {
            notifyMessage(
                "В режиме «Только выбранные» выберите хотя бы одно приложение (Настройки → Приложения для VPN)",
                isError = true
            )
            return false
        }
        return true
    }

    private fun probeUdpReachability(endpoint: String): Boolean {
        val trimmed = endpoint.trim()
        val (host, port) = when {
            trimmed.startsWith("[") && trimmed.contains("]:") -> {
                trimmed.substring(1, trimmed.indexOf("]:")) to
                    trimmed.substringAfter("]:").toIntOrNull()
            }
            !trimmed.startsWith("[") && trimmed.count { it == ':' } >= 2 -> return false
            trimmed.contains(":") -> {
                trimmed.substringBeforeLast(":") to
                    trimmed.substringAfterLast(":").toIntOrNull()
            }
            else -> return false
        }
        if (host.isBlank() || port == null || port !in 1..65535) return false
        return runCatching {
            val address = InetAddress.getByName(host)
            DatagramSocket().use { socket ->
                socket.soTimeout = 1000
                socket.connect(InetSocketAddress(address, port))
            }
            true
        }.getOrDefault(false)
    }

    private data class QuickConnectPreparation(
        val targetConfig: GeneratedConfig,
        val fallbacks: List<GeneratedConfig>,
        val freshConfigFallbackError: String?
    )

    private fun executeQuickConnect(
        customSuccessMessage: String?,
        forceGenerateNew: Boolean = false
    ) {
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancelling = cancellingPickerJob
        val prevTuner = tunerJob ?: cancellingTunerJob
        val prevCancellingTuner = cancellingTunerJob
        val prevAction = vpnActionJob
        autoPortPickerJob = null
        cancellingPickerJob = null
        tunerJob = null
        cancellingTunerJob = null
        prevPicker?.cancel()
        prevCancelling?.cancel()
        prevTuner?.cancel()
        prevCancellingTuner?.cancel()
        prevAction?.cancel()
        vpnActionJob = viewModelScope.launch {
            try {
                prevPicker?.cancelAndJoin()
                if (prevCancelling !== prevPicker) {
                    prevCancelling?.cancelAndJoin()
                }
                prevTuner?.cancelAndJoin()
                if (prevCancellingTuner !== prevTuner) {
                    prevCancellingTuner?.cancelAndJoin()
                }
                prevAction?.cancelAndJoin()
                val preparation = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
                    // Re-read after loading so a concurrent settings/selection change wins.
                    val settings = settingsRepo.settings.value
                    val customI1Override = buildCustomI1Override(settings)
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    val memory = endpointStatsRepo.snapshot(bucket)
                    val currentHistory = historyRepo.history.value
                    val selectedExisting = currentHistory.firstOrNull {
                        it.id == settings.selectedConfigId && it.target.supportsBuiltInVpn
                    } ?: currentHistory.firstOrNull { it.target.supportsBuiltInVpn }
                    val existing = if (!forceGenerateNew) selectedExisting else null
                    val existingNeedsFreshWarp = needsFreshWarpConfig(
                        existing = existing,
                        forceGenerateNew = forceGenerateNew,
                        memory = memory
                    )

                    var freshConfigFallbackError: String? = null
                    val chosen = if (existing != null && !existingNeedsFreshWarp) {
                        currentCoroutineContext().ensureActive()
                        if (settings.selectedConfigId != existing.id) {
                            settingsRepo.update { it.copy(selectedConfigId = existing.id) }
                        }
                        syncProtonPrivateKey(existing)
                    } else {
                        try {
                            // Saved WARP profiles already carry PrivateKey/Address/PublicKey, so
                            // mobile data without a VPN does not have to wait for the API and
                            // its mirrors to time out before a config can be built.
                            val creds = findLocalWarpCredentials(
                                history = currentHistory,
                                selectedConfigId = settings.selectedConfigId,
                                activeConfig = vpnManager.vpnStatus.value.activeConfig,
                                extractCredentials = configGenerator::extractWarpCredentials
                            ) ?: apiClient.fetchWarpConfig()
                            currentCoroutineContext().ensureActive()
                            val config = configGenerator.generateAmneziaWg(
                                variant = settings.quickConnectVariant,
                                settings = settings,
                                creds = creds,
                                customI1Override = customI1Override,
                                endpointMemory = memory,
                                preferFreshSni = true,
                                excludeEndpoints = collectKnownWarpEndpoints(currentHistory, memory),
                                preferFreshEndpoint = true
                            )
                            currentCoroutineContext().ensureActive()
                            historyRepo.add(config)
                            settingsRepo.update { it.copy(selectedConfigId = config.id) }
                            config
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            // An explicit "new config" action must either create a fresh
                            // profile or surface the error, never silently reuse an old one.
                            if (forceGenerateNew) throw e
                            // Cloudflare WARP API and its mirrors can be unreachable on mobile
                            // data while the VPN is down. Fall back to a saved profile and
                            // let the tunnel's auto-recovery rotate its endpoint instead.
                            val fallback = selectedExisting ?: throw e
                            Log.w(
                                "GlwarpViewModel",
                                "Fresh WARP config failed, using saved profile ${fallback.id}",
                                e
                            )
                            freshConfigFallbackError = e.localizedMessage ?: e.javaClass.simpleName
                            if (settings.selectedConfigId != fallback.id) {
                                settingsRepo.update { it.copy(selectedConfigId = fallback.id) }
                            }
                            syncProtonPrivateKey(fallback)
                        }
                    }
                    val preparedChosen = prepareProtonConfigForConnect(
                        config = chosen,
                        memory = memory,
                        settings = settings
                    )
                    val rankedFallbacks = buildFallbackConfigs(
                        primary = preparedChosen,
                        history = historyRepo.history.value,
                        memory = memory
                    ).map(::syncProtonPrivateKey)
                    QuickConnectPreparation(
                        targetConfig = preparedChosen,
                        fallbacks = rankedFallbacks,
                        freshConfigFallbackError = freshConfigFallbackError
                    )
                }
                _uiState.update {
                    it.copy(
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        cachedKeySource = apiClient.cachedKeySource()
                    )
                }

                // Read again right before connecting so a concurrent settings change is applied.
                val connectSettings = settingsRepo.settings.value
                val result = withContext(Dispatchers.IO) {
                    vpnManager.connect(
                        config = preparation.targetConfig,
                        appSplitMode = connectSettings.appSplitMode,
                        splitAppPackages = connectSettings.splitAppPackages,
                        enableAutoRecovery = connectSettings.autoFailoverEnabled,
                        fallbackConfigs = preparation.fallbacks
                    )
                }
                result.onSuccess {
                    if (preparation.freshConfigFallbackError != null) {
                        notifyMessage(
                            "Не удалось создать новый конфиг WARP — подключено с сохранённым профилем"
                        )
                    } else if (!customSuccessMessage.isNullOrBlank()) {
                        notifyMessage(customSuccessMessage)
                    }
                }.onFailure { err ->
                    notifyMessage(
                        "Ошибка подключения VPN: ${err.localizedMessage ?: "неизвестная ошибка"}",
                        isError = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        cachedKeySource = apiClient.cachedKeySource()
                    )
                }
                notifyMessage(
                    "Ошибка получения конфигурации: ${e.localizedMessage ?: "проверьте подключение"}",
                    isError = true
                )
            }
        }
    }

    private fun connectConfigInternal(
        config: GeneratedConfig,
        dismissActiveResult: Boolean,
        addToHistory: Boolean = false,
        customSuccessMessage: String?,
        applyProtonPreflight: Boolean = true
    ) {
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancelling = cancellingPickerJob
        val prevTuner = tunerJob ?: cancellingTunerJob
        val prevCancellingTuner = cancellingTunerJob
        val prevAction = vpnActionJob
        autoPortPickerJob = null
        cancellingPickerJob = null
        tunerJob = null
        cancellingTunerJob = null
        prevPicker?.cancel()
        prevCancelling?.cancel()
        prevTuner?.cancel()
        prevCancellingTuner?.cancel()
        prevAction?.cancel()
        if (dismissActiveResult) {
            _uiState.update {
                it.copy(
                    activeResult = null,
                    backStack = AppBackStack.INITIAL
                )
            }
        }
        val settingsSnapshot = settingsRepo.settings.value
        vpnActionJob = viewModelScope.launch {
            try {
                prevPicker?.cancelAndJoin()
                if (prevCancelling !== prevPicker) {
                    prevCancelling?.cancelAndJoin()
                }
                prevTuner?.cancelAndJoin()
                if (prevCancellingTuner !== prevTuner) {
                    prevCancellingTuner?.cancelAndJoin()
                }
                prevAction?.cancelAndJoin()
                val result = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
                    if (addToHistory) {
                        historyRepo.add(config)
                    }
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    val memory = endpointStatsRepo.snapshot(bucket)
                    val syncedConfig = syncProtonPrivateKey(config)
                    val effectiveConfig = if (applyProtonPreflight) {
                        prepareProtonConfigForConnect(syncedConfig, memory, settingsSnapshot)
                    } else {
                        syncedConfig
                    }
                    val fallbacks = buildFallbackConfigs(
                        primary = effectiveConfig,
                        history = historyRepo.history.value,
                        memory = memory
                    ).map(::syncProtonPrivateKey)
                    vpnManager.connect(
                        config = effectiveConfig,
                        appSplitMode = settingsSnapshot.appSplitMode,
                        splitAppPackages = settingsSnapshot.splitAppPackages,
                        enableAutoRecovery = settingsSnapshot.autoFailoverEnabled,
                        fallbackConfigs = fallbacks
                    )
                }
                result.onSuccess {
                    if (!customSuccessMessage.isNullOrBlank()) {
                        notifyMessage(customSuccessMessage)
                    }
                }.onFailure { err ->
                    notifyMessage(
                        "Ошибка подключения VPN: ${err.localizedMessage ?: "неизвестная ошибка"}",
                        isError = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notifyMessage(
                    "Ошибка подключения VPN: ${e.localizedMessage ?: "неизвестная ошибка"}",
                    isError = true
                )
            }
        }
    }

    private fun syncProtonPrivateKey(config: GeneratedConfig): GeneratedConfig =
        applyProtonPrivateKey(config, protonApiClient.cachedCredentials())

    private fun rerollProtonSocketAndSni(
        config: GeneratedConfig,
        endpointMemory: EndpointMemorySnapshot,
        explicitDomain: String? = null
    ): GeneratedConfig {
        val currentSni = config.resolveSniDomain()
        val rerolled = configGenerator.rerollSni(
            config = config,
            endpointMemory = endpointMemory,
            excludeSni = setOfNotNull(currentSni, explicitDomain),
            explicitDomain = explicitDomain
        )
        val currentLocalPort = AwgConfigSanitizer.extractListenPort(rerolled.content)
        val localPort = AwgConfigSanitizer.randomLocalListenPort(exclude = currentLocalPort)
        return rerolled.copy(
            content = AwgConfigSanitizer.replaceOrAddListenPort(rerolled.content, localPort)
        )
    }

    fun onGenerateClick(target: GeneratorTarget) {
        if (_uiState.value.loadingTarget != null) return
        runGeneration(target)
    }

    fun onDismissResult() {
        _uiState.update { it.copy(activeResult = null) }
    }

    fun onOpenHistoryItem(config: GeneratedConfig) {
        _uiState.update { it.copy(activeResult = config) }
    }

    fun onRefreshKeys() {
        apiClient.clearCache()
        forceFreshWarpKeysOnNextGeneration = true
        _uiState.update { it.copy(hasCachedKeys = false, cachedKeySource = null) }
        notifyMessage("Ключи WARP обновлены — при следующей генерации будут получены новые")
    }

    fun onProviderSelected(provider: VpnProvider) {
        settingsRepo.update { it.copy(provider = provider) }
        if (provider == VpnProvider.PROTON_VPN &&
            _uiState.value.protonServers.isEmpty() &&
            !_uiState.value.protonLoading
        ) {
            onProtonLoadServers()
        }
    }

    fun onSelectWarpProvider() {
        val history = _uiState.value.history
        val warpConfig = history.firstOrNull {
            it.id == lastWarpConfigId && it.provider == VpnProvider.CLOUDFLARE_WARP && it.target.supportsBuiltInVpn
        } ?: history.firstOrNull {
            it.id == settingsRepo.settings.value.selectedConfigId &&
                it.provider == VpnProvider.CLOUDFLARE_WARP &&
                it.target.supportsBuiltInVpn
        } ?: history.firstOrNull {
            it.provider == VpnProvider.CLOUDFLARE_WARP && it.target.supportsBuiltInVpn
        }
        if (warpConfig != null) {
            lastWarpConfigId = warpConfig.id
        }
        settingsRepo.update { current ->
            current.copy(
                provider = VpnProvider.CLOUDFLARE_WARP,
                selectedConfigId = warpConfig?.id ?: current.selectedConfigId
            )
        }
        val status = _uiState.value.vpnStatus
        if (status.state == VpnConnectionState.CONNECTED &&
            status.activeConfig?.provider != VpnProvider.CLOUDFLARE_WARP
        ) {
            if (warpConfig != null) {
                onConnectConfig(warpConfig)
            } else {
                onQuickConnectWithNewConfig()
            }
        }
    }

    fun onSelectProtonProvider() {
        val history = _uiState.value.history
        val protonConfig = history.firstOrNull {
            it.id == lastProtonConfigId && it.provider == VpnProvider.PROTON_VPN && it.target.supportsBuiltInVpn
        } ?: history.firstOrNull {
            it.id == settingsRepo.settings.value.selectedConfigId &&
                it.provider == VpnProvider.PROTON_VPN &&
                it.target.supportsBuiltInVpn
        } ?: history.firstOrNull {
            it.provider == VpnProvider.PROTON_VPN && it.target.supportsBuiltInVpn
        }

        if (protonConfig == null) {
            onOpenProtonLocations()
            return
        }

        lastProtonConfigId = protonConfig.id
        settingsRepo.update { current ->
            current.copy(
                provider = VpnProvider.PROTON_VPN,
                selectedConfigId = protonConfig.id
            )
        }
        val status = _uiState.value.vpnStatus
        if (status.state == VpnConnectionState.CONNECTED &&
            status.activeConfig?.provider != VpnProvider.PROTON_VPN
        ) {
            onConnectConfig(protonConfig)
        }
    }

    fun onOpenProtonLocations() {
        onProviderSelected(VpnProvider.PROTON_VPN)
        onSelectBottomTab(AppRoute.CONFIGS)
    }

    fun onOpenVpsDeploy() {
        navigateTo(AppRoute.VPS_DEPLOY)
    }

    fun onOpenMyServer(tab: SelfHostedServerTab? = null) {
        if (tab != null) {
            _selfHostedServerState.update { it.copy(selectedTab = tab) }
        }
        onSelectBottomTab(AppRoute.MY_SERVER)
    }

    fun onSelectSelfHostedTab(tab: SelfHostedServerTab) {
        _selfHostedServerState.update { it.copy(selectedTab = tab) }
    }

    fun onDismissSelfHostedAiProxyError() {
        _selfHostedServerState.update { it.copy(aiProxyErrorMessage = null) }
    }

    private fun extractApiHostForMatch(url: String): String {
        val clean = url.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
        return if (clean.startsWith("[")) {
            clean.substringAfter("[").substringBefore("]")
        } else {
            clean.substringBefore(':')
        }
    }

    private fun extractEndpointHostForMatch(content: String): String {
        val ep = AwgConfigSanitizer.extractEndpoint(content)?.trim().orEmpty()
        return if (ep.startsWith("[")) {
            ep.substringAfter("[").substringBefore("]")
        } else if (ep.count { it == ':' } > 1) {
            ep
        } else {
            ep.substringBefore(':')
        }
    }

    private fun refreshCurrentDevicePeerHints() {
        val state = _selfHostedServerState.value
        val serverIp = state.status?.server?.externalIp?.takeIf { it.isNotBlank() }
            ?: extractApiHostForMatch(state.apiBaseUrl)
        val candidates = historyRepo.history.value.filter { it.provider == VpnProvider.SELF_HOSTED }
        val active = vpnManager.vpnStatus.value.activeConfig?.takeIf { it.provider == VpnProvider.SELF_HOSTED }
        val matched = listOfNotNull(active)
            .plus(candidates)
            .firstOrNull { cfg ->
                serverIp.isNotBlank() && extractEndpointHostForMatch(cfg.content).equals(serverIp, ignoreCase = true)
            } ?: active ?: candidates.firstOrNull { it.id == settingsRepo.settings.value.selectedConfigId }
        val pubPrefix = matched?.let { AwgConfigSanitizer.derivePublicKeyPrefix(it.content, 8) }
        val addrIp = matched?.let { AwgConfigSanitizer.extractInterfaceAddressIp(it.content) }
        if (pubPrefix != state.currentDevicePublicKeyPrefix || addrIp != state.currentDeviceAddressIp) {
            _selfHostedServerState.update {
                it.copy(
                    currentDevicePublicKeyPrefix = pubPrefix,
                    currentDeviceAddressIp = addrIp
                )
            }
        }
    }

    private fun cancelAllSelfHostedJobs() {
        selfHostedRefreshJob?.cancel()
        selfHostedRefreshJob = null
        selfHostedMutationJob?.cancel()
        selfHostedMutationJob = null
        aiProxyCheckJob?.cancel()
        aiProxyCheckJob = null
        aiProxyMutationJob?.cancel()
        aiProxyMutationJob = null
        serverApiUpdateJob?.cancel()
        serverApiUpdateJob = null
    }

    fun onSelectSelfHostedProvider() {
        val history = _uiState.value.history
        val selfHostedConfig = history.firstOrNull {
            it.id == lastSelfHostedConfigId &&
                it.provider == VpnProvider.SELF_HOSTED &&
                it.target.supportsBuiltInVpn
        } ?: history.firstOrNull {
            it.id == settingsRepo.settings.value.selectedConfigId &&
                it.provider == VpnProvider.SELF_HOSTED &&
                it.target.supportsBuiltInVpn
        } ?: history.firstOrNull {
            it.provider == VpnProvider.SELF_HOSTED && it.target.supportsBuiltInVpn
        }

        if (selfHostedConfig == null) {
            navigateTo(AppRoute.VPS_DEPLOY)
            return
        }

        lastSelfHostedConfigId = selfHostedConfig.id
        settingsRepo.update { current ->
            current.copy(
                provider = VpnProvider.SELF_HOSTED,
                selectedConfigId = selfHostedConfig.id
            )
        }
        val status = _uiState.value.vpnStatus
        if (status.state == VpnConnectionState.CONNECTED &&
            status.activeConfig?.provider != VpnProvider.SELF_HOSTED
        ) {
            onConnectConfig(selfHostedConfig)
        }
    }

    private fun buildSelfHostedUiState(
        cfg: SelfHostedServerConfig,
        status: ServerStatusSnapshot?,
        isLoading: Boolean = false,
        isMutating: Boolean = false,
        errorMessage: String? = null,
        lastCreatedClient: ServerCreatedClientResult? = null,
        previous: SelfHostedServerUiState? = null
    ): SelfHostedServerUiState = SelfHostedServerUiState(
        isConfigured = cfg.isConfigured,
        apiBaseUrl = cfg.apiBaseUrl,
        hasToken = cfg.apiToken.isNotBlank(),
        certSha256Pin = cfg.certSha256Pin,
        monthlyLimitGb = cfg.monthlyLimitGb,
        status = status,
        isLoading = isLoading,
        isMutating = isMutating,
        errorMessage = errorMessage,
        lastCreatedClient = lastCreatedClient,
        aiProxyCheck = previous?.aiProxyCheck,
        isCheckingAiProxy = previous?.isCheckingAiProxy ?: false,
        isAiProxyMutating = previous?.isAiProxyMutating ?: false,
        aiProxyErrorMessage = previous?.aiProxyErrorMessage,
        apiUpdateState = previous?.apiUpdateState ?: ServerApiUpdateUiState(),
        selectedTab = previous?.selectedTab ?: SelfHostedServerTab.OVERVIEW,
        currentDevicePublicKeyPrefix = previous?.currentDevicePublicKeyPrefix,
        currentDeviceAddressIp = previous?.currentDeviceAddressIp
    )

    fun onRefreshSelfHostedStatus(force: Boolean = false) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            selfHostedRefreshJob?.cancel()
            selfHostedRefreshJob = null
            _selfHostedServerState.update { current ->
                buildSelfHostedUiState(
                    cfg = cfg,
                    status = null,
                    isLoading = false,
                    isMutating = current.isMutating,
                    errorMessage = null,
                    lastCreatedClient = current.lastCreatedClient,
                    previous = current
                )
            }
            return
        }

        val now = System.currentTimeMillis()
        val current = _selfHostedServerState.value
        if (!force) {
            if (selfHostedRefreshJob?.isActive == true) return
            val hasErrorOrNoStatus = current.errorMessage != null || current.status == null
            if (!hasErrorOrNoStatus &&
                lastSelfHostedRefreshAttemptMillis > 0L &&
                now - lastSelfHostedRefreshAttemptMillis < SELF_HOSTED_REFRESH_DEBOUNCE_MS
            ) {
                return
            }
            val cached = current.status
            if (cached != null &&
                cached.fetchedAtMillis > 0L &&
                now - cached.fetchedAtMillis < SELF_HOSTED_CACHE_FRESH_MS &&
                current.errorMessage == null
            ) {
                return
            }
        }

        lastSelfHostedRefreshAttemptMillis = now
        selfHostedRefreshJob?.cancel()
        _selfHostedServerState.update { state ->
            buildSelfHostedUiState(
                cfg = cfg,
                status = state.status,
                isLoading = true,
                isMutating = state.isMutating,
                errorMessage = state.errorMessage,
                lastCreatedClient = state.lastCreatedClient,
                previous = state
            )
        }

        val job = viewModelScope.launch {
            try {
                serverApiClient.fetchStatus(cfg, nowMillis = System.currentTimeMillis())
                    .onSuccess { snapshot ->
                        selfHostedServerStore.saveCachedStatus(snapshot)
                        val latestCfg = selfHostedServerStore.currentConfig()
                        _selfHostedServerState.update { state ->
                            buildSelfHostedUiState(
                                cfg = latestCfg,
                                status = snapshot,
                                isLoading = false,
                                isMutating = state.isMutating,
                                errorMessage = null,
                                lastCreatedClient = state.lastCreatedClient,
                                previous = state.copy(aiProxyErrorMessage = null)
                            )
                        }
                        refreshCurrentDevicePeerHints()
                        if (snapshot.supportsAiProxy &&
                            latestCfg.apiBaseUrl.isNotBlank() &&
                            autoCheckedAiProxyApiUrl != latestCfg.apiBaseUrl
                        ) {
                            onCheckServerAiProxy(silent = true)
                        }
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val latestCfg = selfHostedServerStore.currentConfig()
                        _selfHostedServerState.update { state ->
                            buildSelfHostedUiState(
                                cfg = latestCfg,
                                status = state.status,
                                isLoading = false,
                                isMutating = state.isMutating,
                                errorMessage = err.message ?: "Не удалось получить статус сервера.",
                                lastCreatedClient = state.lastCreatedClient,
                                previous = state
                            )
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (selfHostedRefreshJob === coroutineContext[Job]) {
                    selfHostedRefreshJob = null
                }
            }
        }
        selfHostedRefreshJob = job
    }

    fun onSaveSelfHostedApiConfig(
        apiBaseUrl: String,
        apiToken: String,
        certSha256Pin: String
    ) {
        val normalizedUrl = try {
            ServerApiClient.normalizeApiBaseUrl(apiBaseUrl)
        } catch (e: ServerApiException) {
            notifyMessage(e.message ?: "Некорректный адрес API сервера.", isError = true)
            return
        }

        val existing = selfHostedServerStore.currentConfig()
        val existingHost = extractApiHostForMatch(existing.apiBaseUrl)
        val newHost = extractApiHostForMatch(normalizedUrl)
        val hostChanged = existingHost.isNotBlank() && !newHost.equals(existingHost, ignoreCase = true)
        val urlChanged = existing.apiBaseUrl.isNotBlank() && !normalizedUrl.equals(existing.apiBaseUrl, ignoreCase = true)

        if (hostChanged && apiToken.trim().isBlank()) {
            notifyMessage("Для нового сервера укажите токен API.", isError = true)
            return
        }
        val effectiveToken = apiToken.trim().ifBlank { existing.apiToken }
        if (effectiveToken.isBlank()) {
            notifyMessage("Введите токен API.", isError = true)
            return
        }

        val normalizedPin = ServerApiClient.normalizeCertSha256(certSha256Pin)
        if (normalizedPin.isNotEmpty() && !SELF_HOSTED_HEX_64_REGEX.matches(normalizedPin)) {
            notifyMessage(
                "Некорректный отпечаток TLS-сертификата (нужно 64 hex-символа).",
                isError = true
            )
            return
        }

        if (urlChanged) {
            cancelAllSelfHostedJobs()
            selfHostedServerStore.saveCachedStatus(null)
            autoCheckedAiProxyApiUrl = null
            lastSelfHostedRefreshAttemptMillis = 0L
        }

        selfHostedServerStore.updateConfig { current ->
            current.copy(
                apiBaseUrl = normalizedUrl,
                apiToken = effectiveToken,
                certSha256Pin = normalizedPin
            )
        }
        val savedCfg = selfHostedServerStore.currentConfig()
        _selfHostedServerState.update { state ->
            buildSelfHostedUiState(
                cfg = savedCfg,
                status = if (urlChanged) null else state.status,
                isLoading = false,
                isMutating = false,
                errorMessage = null,
                lastCreatedClient = if (urlChanged) null else state.lastCreatedClient,
                previous = if (urlChanged) {
                    SelfHostedServerUiState(selectedTab = state.selectedTab)
                } else {
                    state.copy(aiProxyErrorMessage = null)
                }
            )
        }
        refreshCurrentDevicePeerHints()
        notifyMessage("Настройки API сервера сохранены")
        onRefreshSelfHostedStatus(force = true)
    }

    fun onClearSelfHostedApiConfig() {
        cancelAllSelfHostedJobs()
        autoCheckedAiProxyApiUrl = null
        lastSelfHostedRefreshAttemptMillis = 0L
        selfHostedServerStore.updateConfig { SelfHostedServerConfig() }
        selfHostedServerStore.saveCachedStatus(null)
        _selfHostedServerState.value = buildSelfHostedUiState(
            cfg = selfHostedServerStore.currentConfig(),
            status = null
        )
        notifyMessage("Настройки API сервера очищены")
    }

    fun onSetSelfHostedMonthlyLimit(limitGb: Int?) {
        val normalized = limitGb?.takeIf { it > 0 }
        selfHostedServerStore.updateConfig { it.copy(monthlyLimitGb = normalized) }
        _selfHostedServerState.update { it.copy(monthlyLimitGb = normalized) }
    }

    fun onCreateSelfHostedClient(request: ServerCreateClientRequest) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (selfHostedMutationJob?.isActive == true) return
        _selfHostedServerState.update { it.copy(isMutating = true, errorMessage = null) }
        val job = viewModelScope.launch {
            try {
                serverApiClient.createClient(cfg, request)
                    .onSuccess { result ->
                        _selfHostedServerState.update {
                            it.copy(
                                isMutating = false,
                                lastCreatedClient = result
                            )
                        }
                        notifyMessage("Устройство «${result.name}» создано")
                        onRefreshSelfHostedStatus(force = true)
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось создать устройство."
                        _selfHostedServerState.update { it.copy(isMutating = false) }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (selfHostedMutationJob === coroutineContext[Job]) {
                    selfHostedMutationJob = null
                }
            }
        }
        selfHostedMutationJob = job
    }

    fun onClearLastCreatedSelfHostedClient() {
        _selfHostedServerState.update { it.copy(lastCreatedClient = null) }
    }

    fun onImportCreatedSelfHostedClient(result: ServerCreatedClientResult) {
        val safeName = result.name.trim().ifBlank { "client" }
        onImportConfig(
            rawInput = result.conf,
            preferredFileName = "$safeName.conf",
            providerOverride = VpnProvider.SELF_HOSTED
        )
    }

    fun onRenameSelfHostedPeer(peerId: String, newName: String) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (selfHostedMutationJob?.isActive == true) return
        _selfHostedServerState.update { it.copy(isMutating = true, errorMessage = null) }
        val job = viewModelScope.launch {
            try {
                serverApiClient.renameClient(cfg, peerId, newName)
                    .onSuccess {
                        _selfHostedServerState.update { it.copy(isMutating = false) }
                        notifyMessage("Устройство переименовано")
                        onRefreshSelfHostedStatus(force = true)
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось переименовать устройство."
                        _selfHostedServerState.update { it.copy(isMutating = false) }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (selfHostedMutationJob === coroutineContext[Job]) {
                    selfHostedMutationJob = null
                }
            }
        }
        selfHostedMutationJob = job
    }

    fun onDeleteSelfHostedPeer(peerId: String) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (selfHostedMutationJob?.isActive == true) return
        _selfHostedServerState.update { it.copy(isMutating = true, errorMessage = null) }
        val job = viewModelScope.launch {
            try {
                serverApiClient.deleteClient(cfg, peerId)
                    .onSuccess {
                        _selfHostedServerState.update { it.copy(isMutating = false) }
                        notifyMessage("Устройство удалено")
                        onRefreshSelfHostedStatus(force = true)
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось удалить устройство."
                        _selfHostedServerState.update { it.copy(isMutating = false) }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (selfHostedMutationJob === coroutineContext[Job]) {
                    selfHostedMutationJob = null
                }
            }
        }
        selfHostedMutationJob = job
    }

    fun onRotateSelfHostedPort(port: Int?, hoppingRange: String?, random: Boolean) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (selfHostedMutationJob?.isActive == true) return
        _selfHostedServerState.update { it.copy(isMutating = true, errorMessage = null) }
        val job = viewModelScope.launch {
            try {
                serverApiClient.rotatePort(
                    config = cfg,
                    port = port,
                    hoppingRange = hoppingRange,
                    random = random
                )
                    .onSuccess { rotateResult ->
                        _selfHostedServerState.update { it.copy(isMutating = false) }
                        val serverHost = _selfHostedServerState.value.status?.server?.externalIp
                            ?.takeIf { it.isNotBlank() }
                            ?: extractApiHostForMatch(cfg.apiBaseUrl)
                        val syncPort = if (rotateResult.hoppingRange.isNotBlank()) {
                            rotateResult.hoppingRange.substringBefore('-').trim().toIntOrNull()
                                ?: rotateResult.listenPort
                        } else {
                            rotateResult.listenPort
                        }
                        var syncedCount = 0
                        var updatedActiveConfig: GeneratedConfig? = null
                        if (serverHost.isNotBlank() && syncPort in 1..65535) {
                            val activeId = vpnManager.vpnStatus.value.activeConfig?.id
                            val matching = historyRepo.history.value.filter {
                                it.provider == VpnProvider.SELF_HOSTED &&
                                    extractEndpointHostForMatch(it.content).equals(serverHost, ignoreCase = true)
                            }
                            matching.forEach { profile ->
                                val newContent = AwgConfigSanitizer.replaceEndpointPort(profile.content, syncPort)
                                if (newContent != profile.content) {
                                    val updated = profile.copy(content = newContent)
                                    historyRepo.update(updated)
                                    syncedCount++
                                    if (profile.id == activeId) {
                                        updatedActiveConfig = updated
                                    }
                                }
                            }
                        }
                        val portSummary = if (rotateResult.hoppingRange.isNotBlank()) {
                            "${rotateResult.listenPort} (hop ${rotateResult.hoppingRange})"
                        } else {
                            "${rotateResult.listenPort}"
                        }
                        val msg = if (syncedCount > 0) {
                            "Порт сервера обновлён ($portSummary), локальный профиль синхронизирован"
                        } else {
                            rotateResult.message.ifBlank { "Порт сервера обновлён: $portSummary" }
                        }
                        notifyMessage(msg)
                        updatedActiveConfig?.let { cfgToReconnect ->
                            if (vpnManager.vpnStatus.value.state == VpnConnectionState.CONNECTED) {
                                onConnectConfig(cfgToReconnect)
                            }
                        }
                        onRefreshSelfHostedStatus(force = true)
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось сменить порт сервера."
                        _selfHostedServerState.update { it.copy(isMutating = false) }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (selfHostedMutationJob === coroutineContext[Job]) {
                    selfHostedMutationJob = null
                }
            }
        }
        selfHostedMutationJob = job
    }

    fun onCheckServerAiProxy(silent: Boolean = false) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            if (!silent) notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (aiProxyCheckJob?.isActive == true) return
        _selfHostedServerState.update {
            it.copy(isCheckingAiProxy = true, aiProxyErrorMessage = null)
        }
        val job = viewModelScope.launch {
            try {
                serverApiClient.checkAiProxy(cfg, nowMillis = System.currentTimeMillis())
                    .onSuccess { checkResult ->
                        autoCheckedAiProxyApiUrl = cfg.apiBaseUrl
                        var snapshotToPersist: ServerStatusSnapshot? = null
                        _selfHostedServerState.update { state ->
                            val updatedSnapshot = if (checkResult.aiProxy != null && state.status != null) {
                                state.status.copy(aiProxy = checkResult.aiProxy)
                            } else {
                                state.status
                            }
                            snapshotToPersist = updatedSnapshot
                            state.copy(
                                status = updatedSnapshot,
                                aiProxyCheck = checkResult,
                                isCheckingAiProxy = false,
                                aiProxyErrorMessage = null,
                                errorMessage = null
                            )
                        }
                        snapshotToPersist?.let { selfHostedServerStore.saveCachedStatus(it) }
                        if (!silent) {
                            val verdict = com.glwarp.app.model.resolveAiProxyVerdict(
                                aiProxy = checkResult.aiProxy ?: _selfHostedServerState.value.status?.aiProxy,
                                check = checkResult
                            )
                            notifyMessage(verdict.title)
                        }
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось проверить доступность ИИ на сервере."
                        _selfHostedServerState.update {
                            it.copy(isCheckingAiProxy = false, aiProxyErrorMessage = msg)
                        }
                        if (!silent) notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (aiProxyCheckJob === coroutineContext[Job]) {
                    aiProxyCheckJob = null
                }
            }
        }
        aiProxyCheckJob = job
    }

    fun onInstallServerAiProxy(
        country: String = DEFAULT_AI_PROXY_COUNTRY,
        presets: List<String> = listOf("google_ai"),
        customDomains: List<String> = emptyList()
    ) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (aiProxyMutationJob?.isActive == true) return
        _selfHostedServerState.update {
            it.copy(isAiProxyMutating = true, aiProxyErrorMessage = null)
        }
        val job = viewModelScope.launch {
            try {
                serverApiClient.installAiProxy(cfg, country, presets, customDomains)
                    .onSuccess { aiStatus ->
                        var snapshotToPersist: ServerStatusSnapshot? = null
                        _selfHostedServerState.update { state ->
                            val updatedSnapshot = state.status?.copy(aiProxy = aiStatus)
                            snapshotToPersist = updatedSnapshot
                            state.copy(
                                status = updatedSnapshot,
                                isAiProxyMutating = false,
                                aiProxyErrorMessage = null,
                                errorMessage = null
                            )
                        }
                        snapshotToPersist?.let { selfHostedServerStore.saveCachedStatus(it) }
                        if (snapshotToPersist == null) {
                            onRefreshSelfHostedStatus(force = true)
                        }
                        notifyMessage("AI-прокси (${aiStatus.country}) установлен и включён")
                        onCheckServerAiProxy(silent = true)
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось установить AI-прокси."
                        _selfHostedServerState.update {
                            it.copy(isAiProxyMutating = false, aiProxyErrorMessage = msg)
                        }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (aiProxyMutationJob === coroutineContext[Job]) {
                    aiProxyMutationJob = null
                }
            }
        }
        aiProxyMutationJob = job
    }

    fun onToggleServerAiProxy(enabled: Boolean) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (aiProxyMutationJob?.isActive == true) return
        _selfHostedServerState.update {
            it.copy(isAiProxyMutating = true, aiProxyErrorMessage = null)
        }
        val job = viewModelScope.launch {
            try {
                serverApiClient.toggleAiProxy(cfg, enabled)
                    .onSuccess { aiStatus ->
                        var snapshotToPersist: ServerStatusSnapshot? = null
                        _selfHostedServerState.update { state ->
                            val updatedSnapshot = state.status?.copy(aiProxy = aiStatus)
                            snapshotToPersist = updatedSnapshot
                            state.copy(
                                status = updatedSnapshot,
                                isAiProxyMutating = false,
                                aiProxyErrorMessage = null,
                                errorMessage = null
                            )
                        }
                        snapshotToPersist?.let { selfHostedServerStore.saveCachedStatus(it) }
                        if (snapshotToPersist == null) {
                            onRefreshSelfHostedStatus(force = true)
                        }
                        notifyMessage(if (enabled) "AI-прокси включён" else "AI-прокси выключен")
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось переключить AI-прокси."
                        _selfHostedServerState.update {
                            it.copy(isAiProxyMutating = false, aiProxyErrorMessage = msg)
                        }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (aiProxyMutationJob === coroutineContext[Job]) {
                    aiProxyMutationJob = null
                }
            }
        }
        aiProxyMutationJob = job
    }

    fun onUpdateServerAiProxyConfig(
        country: String,
        presets: List<String>,
        customDomains: List<String>
    ) {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (aiProxyMutationJob?.isActive == true) return
        _selfHostedServerState.update {
            it.copy(isAiProxyMutating = true, aiProxyErrorMessage = null)
        }
        val job = viewModelScope.launch {
            try {
                serverApiClient.updateAiProxyConfig(cfg, country, presets, customDomains)
                    .onSuccess { aiStatus ->
                        var snapshotToPersist: ServerStatusSnapshot? = null
                        _selfHostedServerState.update { state ->
                            val updatedSnapshot = state.status?.copy(aiProxy = aiStatus)
                            snapshotToPersist = updatedSnapshot
                            state.copy(
                                status = updatedSnapshot,
                                isAiProxyMutating = false,
                                aiProxyErrorMessage = null,
                                errorMessage = null
                            )
                        }
                        snapshotToPersist?.let { selfHostedServerStore.saveCachedStatus(it) }
                        if (snapshotToPersist == null) {
                            onRefreshSelfHostedStatus(force = true)
                        }
                        notifyMessage("Настройки AI-прокси применены (${aiStatus.country})")
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось сохранить настройки AI-прокси."
                        _selfHostedServerState.update {
                            it.copy(isAiProxyMutating = false, aiProxyErrorMessage = msg)
                        }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (aiProxyMutationJob === coroutineContext[Job]) {
                    aiProxyMutationJob = null
                }
            }
        }
        aiProxyMutationJob = job
    }

    fun onRotateServerAiProxyIp() {
        val cfg = selfHostedServerStore.currentConfig()
        if (!cfg.isConfigured) {
            notifyMessage("Сначала настройте API своего сервера.", isError = true)
            return
        }
        if (aiProxyMutationJob?.isActive == true) return
        _selfHostedServerState.update {
            it.copy(isAiProxyMutating = true, aiProxyErrorMessage = null)
        }
        val job = viewModelScope.launch {
            try {
                serverApiClient.rotateAiProxyIp(cfg)
                    .onSuccess { aiStatus ->
                        var snapshotToPersist: ServerStatusSnapshot? = null
                        _selfHostedServerState.update { state ->
                            val updatedSnapshot = state.status?.copy(aiProxy = aiStatus)
                            snapshotToPersist = updatedSnapshot
                            state.copy(
                                status = updatedSnapshot,
                                isAiProxyMutating = false,
                                aiProxyErrorMessage = null,
                                errorMessage = null
                            )
                        }
                        snapshotToPersist?.let { selfHostedServerStore.saveCachedStatus(it) }
                        if (snapshotToPersist == null) {
                            onRefreshSelfHostedStatus(force = true)
                        }
                        val detail = if (aiStatus.exitIp.isNotBlank()) {
                            "Новый выход Psiphon: ${aiStatus.exitIp} (${aiStatus.exitCountry.ifBlank { aiStatus.country }})"
                        } else {
                            "Psiphon перезапущен для смены IP"
                        }
                        notifyMessage(detail)
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось сменить выходной IP Psiphon."
                        _selfHostedServerState.update {
                            it.copy(isAiProxyMutating = false, aiProxyErrorMessage = msg)
                        }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (aiProxyMutationJob === coroutineContext[Job]) {
                    aiProxyMutationJob = null
                }
            }
        }
        aiProxyMutationJob = job
    }

    fun onStartServerApiUpdate(request: ServerApiUpdateRequest) {
        if (serverApiUpdateJob?.isActive == true) return
        _selfHostedServerState.update {
            it.copy(
                apiUpdateState = ServerApiUpdateUiState(
                    phase = ServerApiUpdatePhase.RUNNING,
                    statusText = "Подключение по SSH…",
                    logs = emptyList(),
                    errorMessage = null
                )
            )
        }
        serverApiUpdateJob = viewModelScope.launch {
            try {
                vpsDeployEngine.updateApiOnly(
                    request = request,
                    onStatus = { statusText ->
                        _selfHostedServerState.update { state ->
                            state.copy(
                                apiUpdateState = state.apiUpdateState.copy(statusText = statusText)
                            )
                        }
                    },
                    onLog = { line ->
                        val clean = line.trimEnd('\r', '\n')
                        if (clean.isNotEmpty()) {
                            _selfHostedServerState.update { state ->
                                val prevLogs = state.apiUpdateState.logs
                                val nextLogs = if (prevLogs.size >= 150) {
                                    prevLogs.drop(prevLogs.size - 149) + clean
                                } else {
                                    prevLogs + clean
                                }
                                state.copy(
                                    apiUpdateState = state.apiUpdateState.copy(logs = nextLogs)
                                )
                            }
                        }
                    }
                )
                    .onSuccess {
                        autoCheckedAiProxyApiUrl = null
                        _selfHostedServerState.update { state ->
                            state.copy(
                                apiUpdateState = state.apiUpdateState.copy(
                                    phase = ServerApiUpdatePhase.SUCCESS,
                                    statusText = "API сервера успешно обновлён!",
                                    errorMessage = null
                                )
                            )
                        }
                        notifyMessage("API сервера обновлён без сброса VPN")
                        onRefreshSelfHostedStatus(force = true)
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        val msg = err.message ?: "Не удалось обновить API сервера."
                        _selfHostedServerState.update { state ->
                            state.copy(
                                apiUpdateState = state.apiUpdateState.copy(
                                    phase = ServerApiUpdatePhase.ERROR,
                                    statusText = msg,
                                    errorMessage = msg
                                )
                            )
                        }
                        notifyMessage(msg, isError = true)
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (serverApiUpdateJob === coroutineContext[Job]) {
                    serverApiUpdateJob = null
                }
            }
        }
    }

    fun onCancelServerApiUpdate() {
        serverApiUpdateJob?.cancel()
        serverApiUpdateJob = null
        _selfHostedServerState.update {
            it.copy(apiUpdateState = ServerApiUpdateUiState())
        }
    }

    fun onResetServerApiUpdate() {
        if (serverApiUpdateJob?.isActive == true) return
        _selfHostedServerState.update {
            it.copy(apiUpdateState = ServerApiUpdateUiState())
        }
    }

    fun onStartVpsDeploy(request: VpsDeployRequest) {
        if (vpsDeployJob?.isActive == true || vpsDeployEngine.state.value.isRunning) return
        val job = viewModelScope.launch {
            try {
                vpsDeployEngine.deploy(
                    request = request,
                    onApiCredentialsExtracted = { apiConfig ->
                        viewModelScope.launch {
                            cancelAllSelfHostedJobs()
                            selfHostedServerStore.saveCachedStatus(null)
                            selfHostedServerStore.updateConfig { existing ->
                                apiConfig.copy(
                                    monthlyLimitGb = apiConfig.monthlyLimitGb ?: existing.monthlyLimitGb
                                )
                            }
                            val savedCfg = selfHostedServerStore.currentConfig()
                            autoCheckedAiProxyApiUrl = null
                            lastSelfHostedRefreshAttemptMillis = 0L
                            _selfHostedServerState.update { current ->
                                buildSelfHostedUiState(
                                    cfg = savedCfg,
                                    status = null,
                                    isLoading = false,
                                    isMutating = false,
                                    errorMessage = null,
                                    lastCreatedClient = null,
                                    previous = SelfHostedServerUiState(selectedTab = current.selectedTab)
                                )
                            }
                            onRefreshSelfHostedStatus(force = true)
                        }
                    }
                )
                    .onSuccess { config ->
                        historyRepo.add(config)
                        lastSelfHostedConfigId = config.id
                        settingsRepo.update {
                            it.copy(
                                selectedConfigId = config.id,
                                provider = VpnProvider.SELF_HOSTED
                            )
                        }
                        refreshCurrentDevicePeerHints()
                        notifyMessage("Сервер AWG 3.1 развёрнут и сохранён!")
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        notifyMessage(
                            err.localizedMessage ?: "Ошибка развёртывания VPS",
                            isError = true
                        )
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (vpsDeployJob === coroutineContext[Job]) {
                    vpsDeployJob = null
                }
            }
        }
        vpsDeployJob = job
    }

    fun onCancelVpsDeploy() {
        vpsDeployJob?.cancel()
        vpsDeployJob = null
        vpsDeployEngine.reset()
        notifyMessage("Установка отменена")
    }

    fun onResetVpsDeploy() {
        vpsDeployEngine.reset()
    }

    fun onConnectDeployedVps(config: GeneratedConfig) {
        lastSelfHostedConfigId = config.id
        settingsRepo.update {
            it.copy(
                selectedConfigId = config.id,
                provider = VpnProvider.SELF_HOSTED
            )
        }
        onSelectBottomTab(AppRoute.CONNECT)
        onConnectConfig(config)
    }

    override fun onCleared() {
        vpsDeployJob?.cancel()
        selfHostedRefreshJob?.cancel()
        selfHostedMutationJob?.cancel()
        aiProxyCheckJob?.cancel()
        aiProxyMutationJob?.cancel()
        serverApiUpdateJob?.cancel()
        super.onCleared()
    }

    fun onGenerateWarpWithPreset(preset: Awg3Mode, autoPickAndVerify: Boolean = false) {
        settingsRepo.update { it.copy(provider = VpnProvider.CLOUDFLARE_WARP, awg3Mode = preset) }
        val variant = settingsRepo.settings.value.quickConnectVariant.coerceIn(1, 6)
        val target = when (variant) {
            1 -> GeneratorTarget.AWG_V1
            2 -> GeneratorTarget.AWG_V2
            3 -> GeneratorTarget.AWG_V3
            4 -> GeneratorTarget.AWG_V4
            5 -> GeneratorTarget.AWG_V5
            else -> GeneratorTarget.AWG_V6
        }
        if (autoPickAndVerify) {
            startGenerateWarpAndAutoPick(target)
        } else {
            onGenerateClick(target)
        }
    }

    private fun startGenerateWarpAndAutoPick(target: GeneratorTarget) {
        if (_uiState.value.loadingTarget != null || _autoPortPickerState.value.isRunning) return
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingGenerateWarpAndAutoPickTarget = target
            pendingAutoPortPicker = false
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingConnectConfig = null
            pendingStartTuner = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        runGeneration(target, autoPickAfterGenerate = true)
    }

    private fun bestProtonServer(servers: List<ProtonServer>): ProtonServer? =
        servers.minWithOrNull(PROTON_SERVER_COMPARATOR)

    private fun filterProtonServers(servers: List<ProtonServer>, country: String?): List<ProtonServer> {
        val normalized = country?.trim()?.takeIf { it.isNotBlank() }
        return if (normalized == null) {
            servers.sortedWith(PROTON_SERVER_COMPARATOR)
        } else {
            servers.filter { it.exitCountry.trim() == normalized }.sortedWith(PROTON_SERVER_COMPARATOR)
        }
    }

    private fun clearProtonSessionState() {
        _uiState.update {
            it.copy(
                protonServers = emptyList(),
                protonSelectedServerId = null,
                protonSelectedCountry = null,
                protonLoading = false,
                protonStatusText = "",
                protonSessionActive = false,
                protonSessionExpiresAtMillis = 0L
            )
        }
    }

    private fun refreshProtonState(update: (GlwarpUiState) -> GlwarpUiState = { it }) {
        val creds = protonApiClient.cachedCredentials()
        val now = System.currentTimeMillis()
        _uiState.update { current ->
            update(current).copy(
                protonSessionActive = creds.hasActiveSession(now),
                protonSessionExpiresAtMillis = creds.sessionExpiresAtMillis
            )
        }
    }

    fun onProtonLoadServers() {
        if (_uiState.value.protonLoading) return
        protonJob?.cancel()
        _uiState.update {
            it.copy(
                protonLoading = true,
                protonStatusText = "Подключение к Proton VPN…"
            )
        }
        protonJob = viewModelScope.launch {
            try {
                val servers = withContext(Dispatchers.IO) {
                    protonApiClient.fetchServers(forceNewSession = false) { progress ->
                        _uiState.update { it.copy(protonStatusText = progress) }
                    }
                }
                refreshProtonState { current ->
                    val countries = servers.map { it.exitCountry.trim() }
                        .filter { it.isNotBlank() }
                        .toSet()
                    val country = current.protonSelectedCountry?.takeIf { it in countries }
                    val filtered = filterProtonServers(servers, country)
                    val selected = filtered.firstOrNull { it.id == current.protonSelectedServerId }
                        ?: bestProtonServer(filtered)
                    current.copy(
                        protonServers = servers,
                        protonSelectedCountry = country,
                        protonSelectedServerId = selected?.id,
                        protonLoading = false,
                        protonStatusText = ""
                    )
                }
                notifyMessage("Серверы Proton VPN загружены: ${servers.size}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProtonSessionExpiredException) {
                clearProtonSessionState()
                notifyMessage(
                    e.message ?: "Сессия устарела, подключитесь заново",
                    isError = true
                )
            } catch (e: Exception) {
                val errDetail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "проверьте подключение"
                refreshProtonState {
                    it.copy(
                        protonLoading = false,
                        protonStatusText = "Ошибка: $errDetail"
                    )
                }
                notifyMessage(
                    "Не удалось загрузить серверы Proton VPN: $errDetail",
                    isError = true
                )
            }
        }
    }

    fun onProtonResetAndRefresh() {
        if (_uiState.value.protonLoading) return
        protonJob?.cancel()
        _uiState.update {
            it.copy(
                protonLoading = true,
                protonStatusText = "Сброс сессии и получение серверов…"
            )
        }
        protonJob = viewModelScope.launch {
            try {
                val servers = withContext(Dispatchers.IO) {
                    protonApiClient.resetSession()
                    protonApiClient.fetchServers(forceNewSession = true) { progress ->
                        _uiState.update { it.copy(protonStatusText = progress) }
                    }
                }
                refreshProtonState { current ->
                    val countries = servers.map { it.exitCountry.trim() }
                        .filter { it.isNotBlank() }
                        .toSet()
                    val country = current.protonSelectedCountry?.takeIf { it in countries }
                    val filtered = filterProtonServers(servers, country)
                    val selected = filtered.firstOrNull { it.id == current.protonSelectedServerId }
                        ?: bestProtonServer(filtered)
                    current.copy(
                        protonServers = servers,
                        protonSelectedCountry = country,
                        protonSelectedServerId = selected?.id,
                        protonLoading = false,
                        protonStatusText = ""
                    )
                }
                notifyMessage("Сессия Proton VPN обновлена, серверов: ${servers.size}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProtonSessionExpiredException) {
                clearProtonSessionState()
                notifyMessage(
                    e.message ?: "Сессия устарела, подключитесь заново",
                    isError = true
                )
            } catch (e: Exception) {
                val errDetail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "проверьте подключение"
                refreshProtonState {
                    it.copy(
                        protonLoading = false,
                        protonStatusText = "Ошибка: $errDetail"
                    )
                }
                notifyMessage(
                    "Не удалось обновить сессию Proton VPN: $errDetail",
                    isError = true
                )
            }
        }
    }

    fun onProtonCountrySelected(country: String?) {
        _uiState.update { current ->
            val normalized = country?.trim()?.takeIf { it.isNotBlank() }
            val filtered = filterProtonServers(current.protonServers, normalized)
            val selectedId = filtered.firstOrNull { it.id == current.protonSelectedServerId }?.id
                ?: bestProtonServer(filtered)?.id
            current.copy(
                protonSelectedCountry = normalized,
                protonSelectedServerId = selectedId
            )
        }
    }

    fun onProtonServerSelected(serverId: String) {
        _uiState.update { current ->
            if (current.protonServers.any { it.id == serverId }) {
                current.copy(protonSelectedServerId = serverId)
            } else {
                current
            }
        }
    }

    fun onProtonPortSelected(port: Int) {
        if (port in ProtonDefaults.PORTS) {
            settingsRepo.update { it.copy(protonPort = port) }
        }
    }

    fun onProtonVariantSelected(variant: Int) {
        settingsRepo.update { it.copy(protonVariant = variant.coerceIn(1, 6)) }
    }

    fun onGenerateAndConnectProton() {
        onGenerateProtonClick(autoConnect = true)
    }

    fun onGenerateProtonClick(autoConnect: Boolean = false) {
        val currentState = _uiState.value
        if (currentState.loadingTarget != null) return
        val settingsSnapshot = settingsRepo.settings.value
        val server = currentState.protonSelectedServerId?.let { id ->
            currentState.protonServers.firstOrNull { it.id == id }
        } ?: bestProtonServer(currentState.protonServers)
        if (server == null) {
            notifyMessage("Сначала получите список серверов Proton VPN", isError = true)
            return
        }
        val variant = settingsSnapshot.protonVariant.coerceIn(1, 6)
        val target = when (variant) {
            1 -> GeneratorTarget.AWG_V1
            2 -> GeneratorTarget.AWG_V2
            3 -> GeneratorTarget.AWG_V3
            4 -> GeneratorTarget.AWG_V4
            5 -> GeneratorTarget.AWG_V5
            else -> GeneratorTarget.AWG_V6
        }
        val customI1Override = buildCustomI1Override(settingsSnapshot)
        _uiState.update {
            it.copy(
                loadingTarget = target,
                generationStatusText = "Регистрация ключа Proton VPN…"
            )
        }
        viewModelScope.launch {
            try {
                val generated = withContext(Dispatchers.IO) {
                    endpointStatsRepo.awaitLoaded()
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    val rawMemory = endpointStatsRepo.snapshot(bucket)
                    val rememberedRuSni = rawMemory.preferredSni
                        ?.trim()
                        ?.lowercase(Locale.US)
                        ?.takeIf { it in ConfigGenerator.neutralRuDomains }
                    val endpointMemory = rawMemory.copy(preferredSni = rememberedRuSni)
                    val wgKey = protonApiClient.ensureClientKeyAndCertificate { progress ->
                        _uiState.update { it.copy(generationStatusText = progress) }
                    }
                    _uiState.update { it.copy(generationStatusText = "Сборка конфига Proton VPN…") }
                    val config = configGenerator.generateProton(
                        variant = variant,
                        settings = settingsSnapshot,
                        wgPrivateKeyBase64 = wgKey,
                        server = server,
                        port = settingsSnapshot.protonPort,
                        customI1Override = customI1Override,
                        endpointMemory = endpointMemory,
                        preferFreshSni = false
                    )
                    historyRepo.add(config)
                    settingsRepo.update { it.copy(selectedConfigId = config.id) }
                    config
                }
                refreshProtonState {
                    it.copy(
                        activeResult = if (autoConnect) null else generated,
                        loadingTarget = null,
                        generationStatusText = ""
                    )
                }
                if (autoConnect) {
                    onSelectBottomTab(AppRoute.CONNECT)
                    onConnectConfig(generated)
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        loadingTarget = null,
                        generationStatusText = ""
                    )
                }
                throw e
            } catch (e: ProtonSessionExpiredException) {
                clearProtonSessionState()
                _uiState.update {
                    it.copy(
                        loadingTarget = null,
                        generationStatusText = ""
                    )
                }
                notifyMessage(
                    e.message ?: "Сессия устарела, подключитесь заново",
                    isError = true
                )
            } catch (e: Exception) {
                refreshProtonState {
                    it.copy(
                        loadingTarget = null,
                        generationStatusText = ""
                    )
                }
                notifyMessage(
                    "Ошибка генерации Proton VPN: ${e.localizedMessage ?: "проверьте подключение"}",
                    isError = true
                )
            }
        }
    }

    private fun runGeneration(target: GeneratorTarget, autoPickAfterGenerate: Boolean = false) {
        val settingsSnapshot = settingsRepo.settings.value
        val customI1Override = buildCustomI1Override(settingsSnapshot)
        val forceFreshKeys = forceFreshWarpKeysOnNextGeneration
        val hasLocalWarp = !forceFreshKeys && findLocalWarpCredentials(
            history = historyRepo.history.value,
            selectedConfigId = settingsSnapshot.selectedConfigId,
            activeConfig = vpnManager.vpnStatus.value.activeConfig,
            extractCredentials = configGenerator::extractWarpCredentials
        ) != null
        val initialStatus = when {
            apiClient.hasCachedKeys() && !forceFreshKeys -> "Сборка профиля из кэша ключей…"
            hasLocalWarp -> "Сборка профиля из сохранённых ключей…"
            else -> "Генерация ключей X25519…"
        }
        _uiState.update {
            it.copy(
                loadingTarget = target,
                generationStatusText = initialStatus
            )
        }

        viewModelScope.launch {
            try {
                val (config, usedOfflineFallbackAfterApiFailure) = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    val endpointMemory = endpointStatsRepo.snapshot(bucket)
                    val variantNumber = when (target) {
                        GeneratorTarget.AWG_V1 -> 1
                        GeneratorTarget.AWG_V2 -> 2
                        GeneratorTarget.AWG_V3 -> 3
                        GeneratorTarget.AWG_V4 -> 4
                        GeneratorTarget.AWG_V5 -> 5
                        GeneratorTarget.AWG_V6 -> 6
                        GeneratorTarget.IMPORTED ->
                            throw IllegalStateException("Импортированные конфиги не генерируются")
                    }
                    val currentHistory = historyRepo.history.value
                    val resolvedCreds = resolveWarpCredentialsForGeneration(
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        forceFreshKeys = forceFreshKeys,
                        localCredentials = {
                            findLocalWarpCredentials(
                                history = currentHistory,
                                selectedConfigId = settingsSnapshot.selectedConfigId,
                                activeConfig = vpnManager.vpnStatus.value.activeConfig,
                                extractCredentials = configGenerator::extractWarpCredentials
                            )
                        },
                        fetchRemote = { forceRefresh ->
                            apiClient.fetchWarpConfig(forceRefresh = forceRefresh) { progress ->
                                _uiState.update { it.copy(generationStatusText = progress) }
                            }
                        }
                    )
                    if (forceFreshKeys && !resolvedCreds.usedOfflineFallbackAfterApiFailure) {
                        forceFreshWarpKeysOnNextGeneration = false
                    }
                    _uiState.update { it.copy(generationStatusText = "Сборка конфига AmneziaWG…") }
                    val generated = configGenerator.generateAmneziaWg(
                        variant = variantNumber,
                        settings = settingsSnapshot,
                        creds = resolvedCreds.credentials,
                        customI1Override = customI1Override,
                        endpointMemory = endpointMemory,
                        preferFreshSni = true,
                        excludeEndpoints = collectKnownWarpEndpoints(
                            currentHistory,
                            endpointMemory
                        ),
                        preferFreshEndpoint = true
                    )

                    historyRepo.add(generated)
                    if (autoPickAfterGenerate) {
                        settingsRepo.update { it.copy(selectedConfigId = generated.id) }
                    }
                    generated to resolvedCreds.usedOfflineFallbackAfterApiFailure
                }

                _uiState.update {
                    it.copy(
                        activeResult = if (autoPickAfterGenerate) null else config,
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        cachedKeySource = apiClient.cachedKeySource(),
                        loadingTarget = null,
                        generationStatusText = ""
                    )
                }
                if (usedOfflineFallbackAfterApiFailure) {
                    notifyMessage("API WARP недоступен — конфиг собран на сохранённых ключах")
                }
                if (autoPickAfterGenerate) {
                    startAutoPortPickerInternal(explicitBaseConfig = config)
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        loadingTarget = null,
                        generationStatusText = ""
                    )
                }
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        cachedKeySource = apiClient.cachedKeySource(),
                        loadingTarget = null,
                        generationStatusText = ""
                    )
                }
                notifyMessage(
                    "Ошибка получения конфигурации: ${e.localizedMessage ?: "проверьте подключение"}",
                    isError = true
                )
            }
        }
    }

    private fun buildCustomI1Override(settings: GeneratorSettings): String? {
        if (!settings.customI1Enabled || settings.customI1Domain.isBlank()) return null
        val domain = settings.customI1Domain.trim()
        val state = _uiState.value
        return if (state.customI1PreviewDomain.equals(domain, ignoreCase = true)) {
            state.customI1Preview.takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    fun onDnsSelected(dns: DnsOption) {
        settingsRepo.update { current ->
            if (dns.isBlocking) {
                current.copy(
                    dns = dns,
                    server = ServerOption.DEFAULT,
                    selectedSites = emptySet()
                )
            } else {
                current.copy(dns = dns)
            }
        }
    }

    fun onCustomDnsChanged(input: String) {
        settingsRepo.update { it.copy(customDns = input.take(120)) }
    }

    fun onApplyDnsToCurrentProfile() {
        val currentSettings = settingsRepo.settings.value
        if (currentSettings.dns == DnsOption.CUSTOM) {
            val valid = GeneratorSettings.sanitizeCustomDns(
                currentSettings.customDns,
                currentSettings.ipv6Enabled
            )
            if (valid.isNullOrBlank()) {
                notifyMessage("Укажите корректные IP-адреса DNS (например: 94.140.14.14)", isError = true)
                return
            }
        }
        val effectiveDns = configGenerator.resolveEffectiveDns(currentSettings)
        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig ?: _uiState.value.selectedAwgConfig
        if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
            notifyMessage("DNS ($effectiveDns) будет применён к новым профилям")
            return
        }

        val updatedContent = AwgConfigSanitizer.replaceDns(targetConfig.content, effectiveDns)
        val updatedConfig = targetConfig.copy(content = updatedContent)
        historyRepo.update(updatedConfig)
        settingsRepo.update { it.copy(selectedConfigId = updatedConfig.id) }

        val isActive = statusSnapshot.state == VpnConnectionState.CONNECTED ||
            statusSnapshot.state == VpnConnectionState.CONNECTING ||
            statusSnapshot.state == VpnConnectionState.RECOVERING
        if (isActive) {
            if (!checkSplitTunnelReady()) return
            connectConfigInternal(
                config = updatedConfig,
                dismissActiveResult = false,
                addToHistory = false,
                customSuccessMessage = "DNS обновлён: $effectiveDns",
                applyProtonPreflight = false
            )
        } else {
            notifyMessage("DNS применён к профилю: $effectiveDns")
        }
    }

    fun onRenameConfig(configId: String, newTitle: String) {
        val trimmed = newTitle.trim().take(64).ifBlank { null }
        val existing = historyRepo.history.value.firstOrNull { it.id == configId } ?: return
        val renamed = existing.copy(customTitle = trimmed)
        historyRepo.update(renamed)
        vpnManager.updateActiveConfigMetadata(renamed)
        _uiState.update { current ->
            if (current.activeResult?.id == configId) {
                current.copy(activeResult = renamed)
            } else {
                current
            }
        }
        if (trimmed != null) {
            notifyMessage("Профиль переименован: $trimmed")
        } else {
            notifyMessage("Название профиля сброшено")
        }
    }

    fun onAutoStartOnBootToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(autoStartOnBoot = enabled) }
    }

    fun onExcludeLanToggled(enabled: Boolean) {
        settingsRepo.update { current ->
            if (current.selectedSites.isNotEmpty()) current else current.copy(excludeLan = enabled)
        }
    }

    fun onSiteToggled(site: SplitTunnelSite) {
        settingsRepo.update { current ->
            if (current.dns.isBlocking) {
                current
            } else {
                val updatedSites = if (site in current.selectedSites) {
                    current.selectedSites - site
                } else {
                    current.selectedSites + site
                }
                current.copy(
                    selectedSites = updatedSites,
                    excludeLan = if (updatedSites.isNotEmpty()) false else current.excludeLan
                )
            }
        }
    }

    fun onMtuChanged(value: String) {
        val digits = value.filter { it.isDigit() }.take(MAX_MTU_LENGTH)
        settingsRepo.update { it.copy(mtu = digits) }
    }

    fun onIpv6Toggled(enabled: Boolean) {
        settingsRepo.update { it.copy(ipv6Enabled = enabled) }
    }

    fun onKeepaliveToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(keepaliveEnabled = enabled) }
    }

    fun onKeepaliveSecondsChanged(value: String) {
        val sanitized = sanitizeRangeInput(value, MAX_KEEPALIVE_LENGTH)
        settingsRepo.update { it.copy(keepaliveSeconds = sanitized) }
    }

    fun onCustomI1Toggled(enabled: Boolean) {
        settingsRepo.update { it.copy(customI1Enabled = enabled) }
        refreshCustomI1Preview(enabled = enabled, domain = settingsRepo.settings.value.customI1Domain)
    }

    fun onCustomI1DomainChanged(domain: String) {
        settingsRepo.update { it.copy(customI1Domain = domain) }
        refreshCustomI1Preview(enabled = settingsRepo.settings.value.customI1Enabled, domain = domain)
    }

    private fun refreshCustomI1Preview(enabled: Boolean, domain: String) {
        i1PreviewJob?.cancel()
        val trimmed = domain.trim()
        if (!enabled || trimmed.isBlank()) {
            _uiState.update { it.copy(customI1Preview = "", customI1PreviewDomain = "") }
            return
        }
        i1PreviewJob = viewModelScope.launch {
            val preview = withContext(Dispatchers.Default) {
                QuicMaskGenerator.generateI1Line(trimmed)
            }
            _uiState.update {
                it.copy(
                    customI1Preview = preview,
                    customI1PreviewDomain = trimmed
                )
            }
        }
    }

    fun onJunkPresetSelected(preset: JunkPreset) {
        settingsRepo.update { it.copy(junkPreset = preset) }
    }

    fun onCustomJunkChanged(jc: String, jmin: String, jmax: String) {
        val filteredJc = jc.filter { it.isDigit() }.take(MAX_JUNK_LENGTH)
        val filteredJmin = jmin.filter { it.isDigit() }.take(MAX_JUNK_LENGTH)
        val filteredJmax = jmax.filter { it.isDigit() }.take(MAX_JUNK_LENGTH)
        settingsRepo.update {
            it.copy(
                customJc = filteredJc,
                customJmin = filteredJmin,
                customJmax = filteredJmax
            )
        }
    }

    fun onAwg3ModeSelected(mode: Awg3Mode) {
        settingsRepo.update { it.copy(awg3Mode = mode) }
    }

    fun onCustomAwg3Changed(contentPadding: String, rekeyAfterTime: String) {
        val filteredPadding = sanitizeRangeInput(contentPadding, MAX_AWG3_RANGE_LENGTH)
        val filteredRekey = sanitizeRangeInput(rekeyAfterTime, MAX_AWG3_RANGE_LENGTH)
        settingsRepo.update {
            it.copy(
                customContentPadding = filteredPadding,
                customRekeyAfterTime = filteredRekey
            )
        }
    }

    fun onCustomDisableCookiesToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(customDisableCookies = enabled) }
    }

    private fun sanitizeRangeInput(raw: String, maxLen: Int): String {
        var sawDash = false
        val sb = StringBuilder()
        for (ch in raw) {
            when {
                ch.isDigit() -> sb.append(ch)
                ch == '-' && !sawDash && sb.isNotEmpty() -> {
                    sawDash = true
                    sb.append(ch)
                }
            }
            if (sb.length >= maxLen) break
        }
        return sb.toString()
    }

    fun onCustomEndpointChanged(endpoint: String) {
        settingsRepo.update { it.copy(customEndpoint = endpoint) }
    }

    fun onThemeModeChanged(mode: AppThemeMode) {
        settingsRepo.update { it.copy(themeMode = mode) }
    }

    fun onDynamicColorToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(dynamicColor = enabled) }
    }

    fun onResetSettings() {
        i1PreviewJob?.cancel()
        settingsRepo.resetToDefaults()
        _uiState.update { it.copy(customI1Preview = "", customI1PreviewDomain = "") }
        notifyMessage("Настройки сброшены к значениям по умолчанию")
    }

    fun onCheckForUpdates() {
        if (_updateCheckState.value is UpdateCheckState.Checking) return
        updateCheckJob?.cancel()
        _updateCheckState.value = UpdateCheckState.Checking
        updateCheckJob = viewModelScope.launch {
            try {
                val result = githubUpdateClient.checkForUpdates()
                _updateCheckState.value = when (result) {
                    is UpdateCheckResult.UpdateAvailable -> UpdateCheckState.UpdateAvailable(
                        release = result.release,
                        currentVersion = result.currentVersion
                    )
                    is UpdateCheckResult.UpToDate -> UpdateCheckState.UpToDate(
                        currentVersion = result.currentVersion,
                        latestVersion = result.latestVersion,
                        releaseUrl = result.releaseUrl
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _updateCheckState.value = UpdateCheckState.Error(
                    e.localizedMessage ?: "Не удалось проверить обновления"
                )
            }
        }
    }

    fun onDownloadAndInstallUpdate(release: GitHubRelease) {
        val apkAsset = release.assets.firstOrNull {
            it.name.endsWith(".apk", ignoreCase = true)
        }
        if (apkAsset == null) {
            notifyMessage(
                "В релизе нет APK-файла. Откройте страницу релиза на GitHub.",
                isError = true
            )
            return
        }
        updateDownloadJob?.cancel()
        pendingInstallApkFile = null
        pendingInstallVersion = null
        val version = release.version.ifBlank { release.tagName }
        _updateInstallState.value = UpdateInstallState.Downloading(
            version = version,
            downloadedBytes = 0L,
            totalBytes = apkAsset.sizeBytes
        )
        updateDownloadJob = viewModelScope.launch {
            val updatesDir = File(appContext.cacheDir, UPDATES_CACHE_DIR)
            val safeVersion = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val targetFile = File(updatesDir, "GLWARP-update-$safeVersion.apk")
            try {
                updatesDir.mkdirs()
                updatesDir.listFiles()
                    ?.filter { it.name != targetFile.name }
                    ?.forEach { it.delete() }
                val downloaded = githubUpdateClient.downloadApk(
                    asset = apkAsset,
                    targetFile = targetFile,
                    onProgress = { downloadedBytes, totalBytes ->
                        _updateInstallState.value = UpdateInstallState.Downloading(
                            version = version,
                            downloadedBytes = downloadedBytes,
                            totalBytes = totalBytes
                        )
                    }
                )
                val validation = UpdateApkInstaller.validateApk(appContext, downloaded)
                if (validation.isFailure) {
                    downloaded.delete()
                    _updateInstallState.value = UpdateInstallState.Error(
                        validation.exceptionOrNull()?.message
                            ?: "APK обновления не прошёл проверку"
                    )
                    return@launch
                }
                pendingInstallApkFile = downloaded
                pendingInstallVersion = version
                startInstallerOrRequestPermission()
            } catch (e: CancellationException) {
                targetFile.delete()
                _updateInstallState.value = UpdateInstallState.Idle
                throw e
            } catch (e: Exception) {
                targetFile.delete()
                _updateInstallState.value = UpdateInstallState.Error(
                    e.localizedMessage ?: "Не удалось скачать обновление"
                )
            }
        }
    }

    fun onCancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        pendingInstallApkFile = null
        pendingInstallVersion = null
        _updateInstallState.value = UpdateInstallState.Idle
    }

    fun onInstallDownloadedUpdate() {
        if (pendingInstallApkFile == null) {
            _updateInstallState.value = UpdateInstallState.Idle
            return
        }
        startInstallerOrRequestPermission()
    }

    fun onInstallPermissionResult() {
        val apkFile = pendingInstallApkFile ?: return
        if (!apkFile.isFile) {
            pendingInstallApkFile = null
            _updateInstallState.value = UpdateInstallState.Idle
            return
        }
        if (UpdateApkInstaller.canRequestPackageInstalls(appContext)) {
            startInstallerOrRequestPermission()
        } else {
            _updateInstallState.value = UpdateInstallState.Error(
                "Без разрешения «Установка неизвестных приложений» обновление установить нельзя."
            )
        }
    }

    private fun startInstallerOrRequestPermission() {
        val apkFile = pendingInstallApkFile ?: return
        val version = pendingInstallVersion.orEmpty()
        if (!UpdateApkInstaller.canRequestPackageInstalls(appContext)) {
            _updateInstallState.value = UpdateInstallState.WaitingForPermission(version)
            _events.tryEmit(
                UiEvent.RequestInstallPermission(
                    UpdateApkInstaller.unknownSourcesSettingsIntent(appContext)
                )
            )
            return
        }
        UpdateApkInstaller.launchInstaller(appContext, apkFile)
            .onSuccess {
                _updateInstallState.value = UpdateInstallState.ReadyToInstall(version)
            }
            .onFailure { error ->
                _updateInstallState.value = UpdateInstallState.Error(
                    error.localizedMessage ?: "Не удалось открыть установщик"
                )
            }
    }

    fun onDeleteHistoryItem(id: String) {
        historyRepo.remove(id)
    }

    fun onClearHistory() {
        historyRepo.clearAll()
    }

    fun onRunDiagnostics() {
        diagnosticsJob?.cancel()
        diagnosticsJob = viewModelScope.launch {
            val status = _uiState.value.vpnStatus
            val stats = vpnManager.vpnTrafficStats.value
            val config = status.activeConfig ?: _uiState.value.selectedAwgConfig
            diagnosticsEngine.runFullDiagnostics(
                vpnStatus = status,
                trafficStats = stats,
                activeConfig = config,
                onProgress = { progress -> _diagnosticReport.value = progress }
            )
        }
    }

    fun buildDiagnosticReportText(): String {
        val raw = buildString {
            append(diagnosticsEngine.formatReportText(_diagnosticReport.value))
            appendLine()
            appendLine()
            append(formatVpnLogsForExport())
        }
        return VpnLogStore.sanitizeSecrets(raw)
    }

    fun loadInstalledApps(forceRefresh: Boolean = false) {
        if (!forceRefresh && (_installedApps.value.isNotEmpty() || _isLoadingApps.value)) return
        loadAppsJob?.cancel()
        loadAppsJob = viewModelScope.launch {
            _isLoadingApps.value = true
            try {
                val apps = RussianAppsCatalog.loadInstalledApps(appContext)
                _installedApps.value = apps
            } finally {
                _isLoadingApps.value = false
            }
        }
    }

    fun onAppSplitModeChanged(mode: AppSplitMode) {
        settingsRepo.update { it.copy(appSplitMode = mode) }
    }

    fun onGeoIpBypassModeChanged(mode: GeoIpBypassMode) {
        if (mode != GeoIpBypassMode.OFF && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
            settingsRepo.update { it.copy(geoIpBypassMode = GeoIpBypassMode.OFF) }
            geoIpLoadJob?.cancel()
            geoIpLoadJob = null
            _events.tryEmit(
                UiEvent.ShowSnackbar(
                    message = "Обход РФ по GeoIP доступен только на Android 13 и выше",
                    isError = true
                )
            )
            return
        }
        geoIpLoadJob?.cancel()
        geoIpLoadJob = null
        settingsRepo.update { it.copy(geoIpBypassMode = mode) }
        if (mode == GeoIpBypassMode.OFF) {
            if (_uiState.value.vpnStatus.state == VpnConnectionState.CONNECTED) {
                _events.tryEmit(UiEvent.ShowSnackbar("GeoIP-обход выключен. Переподключите VPN для применения."))
            }
            return
        }
        geoIpLoadJob = viewModelScope.launch {
            val result = geoIpRepo.ensureLoaded(mode)
            result.onSuccess { meta ->
                val suffix = if (_uiState.value.vpnStatus.state == VpnConnectionState.CONNECTED) {
                    " • переподключите VPN для применения"
                } else {
                    ""
                }
                _events.tryEmit(
                    UiEvent.ShowSnackbar("roscomvpn-geoip (${mode.shortLabel}): ${meta.activeRouteCount} подсетей$suffix")
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _events.tryEmit(
                    UiEvent.ShowSnackbar(
                        message = err.message ?: "Не удалось загрузить базу roscomvpn-geoip",
                        isError = true
                    )
                )
            }
        }
    }

    fun onRefreshGeoIpDatabase() {
        val targetMode = _uiState.value.settings.geoIpBypassMode
            .takeIf { it != GeoIpBypassMode.OFF }
            ?: GeoIpBypassMode.RU_BY_DIRECT
        viewModelScope.launch {
            val result = geoIpRepo.refresh(targetMode)
            result.onSuccess { meta ->
                _events.tryEmit(
                    UiEvent.ShowSnackbar(
                        "База roscomvpn-geoip обновлена: ${meta.activeRouteCount} подсетей (~${meta.coveragePercent}% IP)"
                    )
                )
            }.onFailure { err ->
                _events.tryEmit(
                    UiEvent.ShowSnackbar(
                        message = err.message ?: "Не удалось обновить базу roscomvpn-geoip",
                        isError = true
                    )
                )
            }
        }
    }

    fun onToggleSplitApp(packageName: String) {
        settingsRepo.update { current ->
            val updated = if (packageName in current.splitAppPackages) {
                current.splitAppPackages - packageName
            } else {
                current.splitAppPackages + packageName
            }
            val nextMode = if (current.appSplitMode == AppSplitMode.ALL && updated.isNotEmpty()) {
                AppSplitMode.EXCLUDE
            } else {
                current.appSplitMode
            }
            current.copy(
                appSplitMode = nextMode,
                splitAppPackages = updated
            )
        }
    }

    fun onExcludeRussianApps() {
        viewModelScope.launch {
            val apps = if (_installedApps.value.isNotEmpty()) {
                _installedApps.value
            } else {
                _isLoadingApps.value = true
                try {
                    RussianAppsCatalog.loadInstalledApps(appContext).also { _installedApps.value = it }
                } finally {
                    _isLoadingApps.value = false
                }
            }
            val russianPackages = apps.asSequence()
                .filter { it.isRussian }
                .map { it.packageName }
                .toSet()

            if (russianPackages.isEmpty()) {
                notifyMessage("Известные РФ-приложения на устройстве не найдены")
                return@launch
            }

            settingsRepo.update { current ->
                current.copy(
                    appSplitMode = AppSplitMode.EXCLUDE,
                    splitAppPackages = current.splitAppPackages + russianPackages
                )
            }
            val suffix = if (_uiState.value.vpnStatus.state == VpnConnectionState.CONNECTED) {
                " (переподключите VPN, чтобы применить)"
            } else {
                ""
            }
            notifyMessage("Исключено РФ-приложений: ${russianPackages.size}$suffix")
        }
    }

    fun onApplyPopularAppsPreset() {
        viewModelScope.launch {
            val apps = if (_installedApps.value.isNotEmpty()) {
                _installedApps.value
            } else {
                _isLoadingApps.value = true
                try {
                    RussianAppsCatalog.loadInstalledApps(appContext).also { _installedApps.value = it }
                } finally {
                    _isLoadingApps.value = false
                }
            }
            val popularCandidates = setOf(
                "org.telegram.messenger",
                "org.telegram.messenger.web",
                "org.thunderdog.challegram",
                "tw.nekomimi.nekogram",
                "com.google.android.youtube",
                "app.revanced.android.youtube",
                "com.discord"
            )
            val found = apps.asSequence()
                .map { it.packageName }
                .filter { it in popularCandidates }
                .toSet()

            if (found.isEmpty()) {
                notifyMessage("Telegram, YouTube или Discord на устройстве не найдены")
                return@launch
            }

            settingsRepo.update { current ->
                current.copy(
                    appSplitMode = AppSplitMode.INCLUDE,
                    splitAppPackages = found
                )
            }
            val suffix = if (_uiState.value.vpnStatus.state == VpnConnectionState.CONNECTED) {
                " (переподключите VPN, чтобы применить)"
            } else {
                ""
            }
            notifyMessage("Выбран пресет: ${found.size} прил.$suffix")
        }
    }

    fun onClearSplitApps() {
        settingsRepo.update {
            it.copy(
                appSplitMode = AppSplitMode.ALL,
                splitAppPackages = emptySet()
            )
        }
        notifyMessage("Список приложений для раздельного туннелирования очищен")
    }

    fun onReconnectActiveVpn() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val active = _uiState.value.vpnStatus.activeConfig ?: _uiState.value.selectedAwgConfig ?: return
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = active
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        connectConfigInternal(
            config = active,
            dismissActiveResult = false,
            addToHistory = false,
            customSuccessMessage = "Настройки применены: ${active.displayTitle()}"
        )
    }

    // ---- Config health checks -------------------------------------------------------------

    fun onCheckConfigHealth(config: GeneratedConfig) {
        if (!config.target.supportsBuiltInVpn) {
            notifyMessage("Проверка доступна только для встроенных AWG-профилей", isError = true)
            return
        }
        if (configHealthQueue.any { it.id == config.id }) return
        configHealthQueue.addLast(config)
        _configHealthProgress.update { it.copy(total = it.total + 1) }
        ensureConfigHealthJob()
    }

    fun onCheckAllConfigsHealth() {
        viewModelScope.launch {
            historyRepo.awaitLoaded()
            val bucket = withContext(Dispatchers.IO) {
                NetworkBucketResolver.currentBucket(appContext)
            }
            val now = System.currentTimeMillis()
            val candidates = historyRepo.history.value
                .filter { it.target.supportsBuiltInVpn }
                .filter { config ->
                    val status = _configHealth.value[config.id]
                    !(status?.state == ConfigHealthState.WORKING &&
                        status.isFreshFor(bucket, CONFIG_HEALTH_FRESH_MS, now))
                }
                .filter { config -> configHealthQueue.none { it.id == config.id } }
            if (candidates.isEmpty()) {
                notifyMessage("Все конфиги уже проверены для текущей сети")
                return@launch
            }
            candidates.forEach { configHealthQueue.addLast(it) }
            _configHealthProgress.update { it.copy(total = it.total + candidates.size) }
            ensureConfigHealthJob()
        }
    }

    fun onCancelConfigHealthChecks() {
        configHealthQueue.clear()
        configHealthJob?.cancel()
        val before = configHealthStatusBeforeCheck
        _configHealth.update { statuses ->
            statuses.mapValues { (id, status) ->
                if (status.state == ConfigHealthState.CHECKING) {
                    before[id] ?: status.copy(state = ConfigHealthState.UNKNOWN)
                } else {
                    status
                }
            }
        }
        _configHealthProgress.value = ConfigHealthCheckProgress()
        notifyMessage("Проверка конфигов остановлена")
    }

    private fun ensureConfigHealthJob() {
        val previous = configHealthJob
        if (previous?.isActive == true) return
        configHealthJob = viewModelScope.launch {
            // A cancelled run may still be restoring the previous VPN connection.
            previous?.join()
            try {
                while (isActive && configHealthQueue.isNotEmpty()) {
                    val config = configHealthQueue.removeFirst()
                    _configHealthProgress.update {
                        it.copy(running = true, currentConfigName = config.displayTitle())
                    }
                    checkSingleConfigHealth(config)
                    _configHealthProgress.update { it.copy(checked = it.checked + 1) }
                }
            } finally {
                _configHealthProgress.value = ConfigHealthCheckProgress()
            }
        }
    }

    private suspend fun checkSingleConfigHealth(config: GeneratedConfig) {
        val bucket = withContext(Dispatchers.IO) {
            NetworkBucketResolver.currentBucket(appContext)
        }
        configHealthStatusBeforeCheck[config.id] =
            _configHealth.value[config.id] ?: ConfigHealthStatus(configId = config.id)
        updateConfigHealth(
            ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.CHECKING,
                bucket = bucket,
                checkedAtMillis = System.currentTimeMillis()
            )
        )

        val currentStatus = vpnManager.vpnStatus.value
        val isActiveAndConnected = currentStatus.state == VpnConnectionState.CONNECTED &&
            currentStatus.activeConfig?.id == config.id

        val result = try {
            if (isActiveAndConnected) {
                verifyActiveConfigHealth(config)
            } else {
                connectAndVerifyConfigHealth(config)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.FAILED,
                message = shortHealthError(e)
            )
        } finally {
            configHealthStatusBeforeCheck.remove(config.id)
        }

        updateConfigHealth(
            result.copy(
                bucket = bucket,
                checkedAtMillis = System.currentTimeMillis()
            )
        )
    }

    private suspend fun verifyActiveConfigHealth(config: GeneratedConfig): ConfigHealthStatus {
        val terminal = setOf(
            TunnelVerificationState.VERIFIED,
            TunnelVerificationState.TELEGRAM_UNREACHABLE,
            TunnelVerificationState.NO_TRAFFIC
        )
        val settled = withTimeoutOrNull(CONFIG_HEALTH_TIMEOUT_MS) {
            vpnManager.vpnStatus.first {
                it.activeConfig?.id == config.id && it.verificationState in terminal
            }
        }
        if (settled != null) return vpnStatusToHealth(config, settled)

        // Live verification is still running: probe the active tunnel directly, no reconnect.
        val probe = diagnosticsEngine.verifyTunnelTrafficDetailed(requireTelegram = true)
        return trafficToHealth(config, probe)
    }

    private fun vpnStatusToHealth(config: GeneratedConfig, status: VpnStatus): ConfigHealthStatus {
        val stats = vpnManager.vpnTrafficStats.value
        return when (status.verificationState) {
            TunnelVerificationState.VERIFIED -> ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.WORKING,
                latencyMs = stats.verifiedLatencyMs,
                countryCode = status.exitCountryCode,
                colo = status.exitColo,
                message = "Работает"
            )
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.PARTIAL,
                latencyMs = stats.verifiedLatencyMs,
                countryCode = status.exitCountryCode,
                colo = status.exitColo,
                message = "Telegram не отвечает"
            )
            TunnelVerificationState.NO_TRAFFIC -> ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.NO_TRAFFIC,
                countryCode = status.exitCountryCode,
                colo = status.exitColo,
                message = "Нет трафика"
            )
            else -> ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.FAILED,
                countryCode = status.exitCountryCode,
                colo = status.exitColo,
                message = "Нет Handshake или трафика"
            )
        }
    }

    private suspend fun connectAndVerifyConfigHealth(config: GeneratedConfig): ConfigHealthStatus {
        if (!checkSplitTunnelReady()) {
            return ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.FAILED,
                message = "Не выбраны приложения для раздельного туннелирования"
            )
        }
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.FAILED,
                message = "Требуется разрешение VPN"
            )
        }
        val settingsSnapshot = settingsRepo.settings.value
        val verificationSplitMode = if (settingsSnapshot.appSplitMode == AppSplitMode.INCLUDE) {
            AppSplitMode.ALL
        } else {
            settingsSnapshot.appSplitMode
        }
        val verificationSplitPackages = if (settingsSnapshot.appSplitMode == AppSplitMode.INCLUDE) {
            emptySet()
        } else {
            settingsSnapshot.splitAppPackages
        }
        val before = vpnManager.vpnStatus.value
        val previousSessionId = vpnManager.vpnTrafficStats.value.sessionId
        val fallbacks = withContext(Dispatchers.IO) {
            val bucket = NetworkBucketResolver.currentBucket(appContext)
            before.activeConfig?.let { active ->
                buildFallbackConfigs(
                    primary = active,
                    history = historyRepo.history.value,
                    memory = endpointStatsRepo.snapshot(bucket)
                ).map(::syncProtonPrivateKey)
            }.orEmpty()
        }
        configHealthRestore = HealthRestoreState(
            checkedConfigId = config.id,
            wasConnected = before.state == VpnConnectionState.CONNECTED,
            previousConfig = before.activeConfig,
            fallbackConfigs = fallbacks
        )
        try {
            val connectResult = withContext(Dispatchers.IO) {
                vpnManager.connect(
                    config = syncProtonPrivateKey(config),
                    appSplitMode = verificationSplitMode,
                    splitAppPackages = verificationSplitPackages,
                    enableAutoRecovery = false,
                    fallbackConfigs = emptyList(),
                    verifyAfterConnect = false
                )
            }
            if (connectResult.isFailure) {
                return ConfigHealthStatus(
                    configId = config.id,
                    state = ConfigHealthState.FAILED,
                    message = shortHealthError(connectResult.exceptionOrNull())
                )
            }

            val probe = withTimeoutOrNull(CONFIG_HEALTH_TIMEOUT_MS) {
                vpnManager.vpnTrafficStats.first {
                    it.sessionId > previousSessionId && it.lastHandshakeMillis > 0L
                }
                diagnosticsEngine.verifyTunnelTrafficDetailed(requireTelegram = true)
            } ?: return ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.FAILED,
                message = "Не удалось подключиться за ${CONFIG_HEALTH_TIMEOUT_MS / 1000} с"
            )
            return trafficToHealth(config, probe)
        } finally {
            restoreConnectionAfterHealthCheck()
        }
    }

    private suspend fun restoreConnectionAfterHealthCheck() {
        val restore = configHealthRestore ?: return
        configHealthRestore = null
        // Skip restore only if the user connected a different config while the check was running.
        // activeConfig == null or checkedConfigId means our own connect/disconnect/cancellation took effect.
        val currentActive = vpnManager.vpnStatus.value.activeConfig
        if (currentActive != null && currentActive.id != restore.checkedConfigId) return
        val settingsSnapshot = settingsRepo.settings.value
        withContext(NonCancellable + Dispatchers.IO) {
            if (restore.wasConnected && restore.previousConfig != null) {
                vpnManager.connect(
                    config = syncProtonPrivateKey(restore.previousConfig),
                    appSplitMode = settingsSnapshot.appSplitMode,
                    splitAppPackages = settingsSnapshot.splitAppPackages,
                    enableAutoRecovery = settingsSnapshot.autoFailoverEnabled,
                    fallbackConfigs = restore.fallbackConfigs.map(::syncProtonPrivateKey)
                )
            } else {
                vpnManager.disconnect()
            }
        }
    }

    private fun trafficToHealth(
        config: GeneratedConfig,
        result: DiagnosticsEngine.TunnelTrafficCheckResult
    ): ConfigHealthStatus {
        val country = DiagnosticsEngine.resolveExitCountry(
            loc = result.exitCountryCode,
            colo = result.exitColo,
            preferColo = config.provider == VpnProvider.CLOUDFLARE_WARP
        )
        return when {
            result.isFullyWorking -> ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.WORKING,
                latencyMs = result.latencyMs.takeIf { it > 0L },
                countryCode = country,
                colo = result.exitColo,
                message = "Работает"
            )
            result.httpsOk -> ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.PARTIAL,
                latencyMs = result.latencyMs.takeIf { it > 0L },
                countryCode = country,
                colo = result.exitColo,
                message = "Telegram не отвечает"
            )
            else -> ConfigHealthStatus(
                configId = config.id,
                state = ConfigHealthState.FAILED,
                latencyMs = result.latencyMs.takeIf { it > 0L },
                countryCode = country,
                colo = result.exitColo,
                message = "Нет Handshake или трафика"
            )
        }
    }

    private fun updateConfigHealth(status: ConfigHealthStatus) {
        _configHealth.update { it + (status.configId to status) }
    }

    private fun shortHealthError(error: Throwable?): String = when (error) {
        null -> "Неизвестная ошибка"
        is java.net.SocketTimeoutException -> "Таймаут подключения"
        is java.net.UnknownHostException -> "Ошибка DNS"
        else -> error.localizedMessage?.takeIf { it.isNotBlank() }?.take(120)
            ?: error.javaClass.simpleName
    }

    // ---- Transparent failover -------------------------------------------------------------

    fun onRetryOriginalConfig() {
        val status = vpnManager.vpnStatus.value
        val root = vpnManager.activeRootOriginalConfig()
            ?: status.fallbackFromConfigId?.let { id ->
                _uiState.value.history.firstOrNull { it.id == id }
            }
        if (root == null) {
            notifyMessage("Исходный профиль не найден", isError = true)
            return
        }
        vpnManager.dismissFallbackNotice()
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = root
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingQuickConnectSuccessMessage = null
            pendingAutoPortPicker = false
            pendingStartTuner = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        connectConfigInternal(
            config = root,
            dismissActiveResult = false,
            addToHistory = false,
            customSuccessMessage = "Повторное подключение: ${root.displayTitle()}"
        )
    }

    fun onDismissFallbackNotice() {
        vpnManager.dismissFallbackNotice()
    }

    fun onActiveProfileCollapsedChanged(collapsed: Boolean) {
        settingsRepo.update { it.copy(activeProfileCollapsed = collapsed) }
    }

    fun onAutoFailoverToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(autoFailoverEnabled = enabled) }
        if (enabled) {
            vpnManager.enableAutoRecoveryForActiveSession()
        } else {
            vpnManager.setAutoRecoveryEnabled(false)
        }
        notifyMessage(if (enabled) "Автопереключение включено" else "Автопереключение отключено")
    }

    fun onPortSelectedAndReconnect(port: Int) {
        if (port !in 1..65535) return
        val status = vpnManager.vpnStatus.value
        val target = status.activeConfig ?: _uiState.value.selectedAwgConfig
        if (target == null || !target.target.supportsBuiltInVpn) {
            notifyMessage("Сначала выберите или подключите AWG-профиль", isError = true)
            return
        }
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = target.copy(
                content = AwgConfigSanitizer.replaceEndpointPort(target.content, port)
            )
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        val currentPort = AwgConfigSanitizer.extractEndpointPort(target.content)
            ?: status.endpoint.substringAfterLast(':', "").toIntOrNull()
        if (currentPort == port) {
            notifyMessage("Порт $port уже выбран")
            return
        }
        val updatedFileName = if (target.provider == VpnProvider.PROTON_VPN && currentPort != null) {
            val oldSuffix = "_${currentPort}.conf"
            if (target.fileName.endsWith(oldSuffix)) {
                target.fileName.removeSuffix(oldSuffix) + "_${port}.conf"
            } else {
                target.fileName
            }
        } else {
            target.fileName
        }
        if (target.provider == VpnProvider.PROTON_VPN) {
            settingsRepo.update { it.copy(protonPort = port) }
        }
        connectConfigInternal(
            config = target.copy(
                fileName = updatedFileName,
                content = AwgConfigSanitizer.replaceEndpointPort(target.content, port)
            ),
            dismissActiveResult = false,
            addToHistory = false,
            customSuccessMessage = "Порт изменён на $port",
            applyProtonPreflight = false
        )
    }

    fun onRotatePortAndReconnect() {
        val status = vpnManager.vpnStatus.value
        val target = status.activeConfig ?: _uiState.value.selectedAwgConfig
        if (target == null || !target.target.supportsBuiltInVpn) {
            notifyMessage("Сначала выберите или подключите AWG-профиль", isError = true)
            return
        }
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = target
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        if (target.provider != VpnProvider.CLOUDFLARE_WARP) {
            val bucket = NetworkBucketResolver.currentBucket(appContext)
            val rerolled = rerollProtonSocketAndSni(
                config = target,
                endpointMemory = endpointStatsRepo.snapshot(bucket)
            )
            val sniLabel = rerolled.usedSniDomain ?: ""
            val localPort = AwgConfigSanitizer.extractListenPort(rerolled.content)
            if (historyRepo.history.value.any { it.id == rerolled.id }) {
                historyRepo.update(rerolled)
            }
            connectConfigInternal(
                config = rerolled,
                dismissActiveResult = false,
                addToHistory = false,
                customSuccessMessage = if (sniLabel.isNotBlank()) {
                    "Локальный порт изменён на $localPort, SNI $sniLabel"
                } else {
                    "Локальный порт изменён на $localPort"
                },
                applyProtonPreflight = false
            )
            return
        }
        val candidates = WARP_ROTATION_PORTS
        val currentPort = AwgConfigSanitizer.extractEndpointPort(target.content)
            ?: status.endpoint.substringAfterLast(':', "").toIntOrNull()
        val nextPort = if (currentPort != null && currentPort in candidates) {
            candidates[(candidates.indexOf(currentPort) + 1) % candidates.size]
        } else {
            candidates.first()
        }
        val rotated = target.copy(
            content = AwgConfigSanitizer.replaceEndpointPort(target.content, nextPort)
        )
        if (historyRepo.history.value.any { it.id == rotated.id }) {
            historyRepo.update(rotated)
        }
        connectConfigInternal(
            config = rotated,
            dismissActiveResult = false,
            addToHistory = false,
            customSuccessMessage = "Порт изменён на $nextPort"
        )
    }

    fun onImportConfig(
        rawInput: String,
        preferredFileName: String? = null,
        notifyError: Boolean = true,
        providerOverride: VpnProvider? = null
    ): String? {
        val result = ConfigImporter.importFromRaw(rawInput, preferredFileName, providerOverride)
        return result.fold(
            onSuccess = { config ->
                historyRepo.add(config)
                when (config.provider) {
                    VpnProvider.SELF_HOSTED -> lastSelfHostedConfigId = config.id
                    VpnProvider.PROTON_VPN -> lastProtonConfigId = config.id
                    VpnProvider.CLOUDFLARE_WARP -> lastWarpConfigId = config.id
                }
                settingsRepo.update {
                    it.copy(
                        selectedConfigId = config.id,
                        provider = config.provider
                    )
                }
                _uiState.update { it.copy(activeResult = config) }
                notifyMessage("Конфиг импортирован: ${config.displayTitle()}")
                null
            },
            onFailure = { error ->
                val message = error.message ?: "Не удалось импортировать конфиг"
                if (notifyError) {
                    notifyMessage(message, isError = true)
                }
                message
            }
        )
    }

    fun buildWgUri(config: GeneratedConfig): String? = configGenerator.toWgUri(config)

    // --- VLESS & WARP -> VLESS cascade ---

    fun onOpenVless() {
        navigateTo(AppRoute.VLESS)
    }

    fun onAddVlessSubscriptionOrLinks(input: String, customName: String = "") {
        val clean = input.trim()
        if (clean.isEmpty()) return

        if (VlessUriParser.isHttpSubscriptionUrl(clean)) {
            viewModelScope.launch {
                _vlessState.update { it.copy(isLoadingSubscription = true, lastError = null) }
                val existing = _vlessState.value.subscriptions.firstOrNull { it.url == clean }
                val res = VlessSubscriptionFetcher.fetchSubscription(
                    context = appContext,
                    url = clean,
                    existingId = existing?.id,
                    customName = customName.ifBlank { null }
                )
                res.fold(
                    onSuccess = { sub ->
                        _vlessState.update { cur ->
                            val updatedList = cur.subscriptions.filterNot { it.id == sub.id } + sub
                            val nextSelected = cur.selectedNodeId
                                ?.takeIf { id -> updatedList.any { s -> s.nodes.any { n -> n.id == id } } }
                                ?: sub.nodes.firstOrNull()?.id
                            cur.copy(
                                subscriptions = updatedList,
                                selectedNodeId = nextSelected,
                                isLoadingSubscription = false,
                                lastError = null
                            )
                        }
                        vlessRepo.saveAsync(_vlessState.value)
                        notifyMessage("Подписка «${sub.name}»: ${sub.nodes.size} серв.")
                    },
                    onFailure = { err ->
                        val msg = err.message ?: "Не удалось загрузить подписку"
                        _vlessState.update { it.copy(isLoadingSubscription = false, lastError = msg) }
                        notifyMessage(msg, isError = true)
                    }
                )
            }
        } else {
            val manualId = "manual-links"
            val parsed = VlessUriParser.parseSubscriptionPayload(clean, manualId)
            if (parsed.isEmpty()) {
                val msg = "Не найдено валидных ссылок vless://"
                _vlessState.update { it.copy(lastError = msg) }
                notifyMessage(msg, isError = true)
                return
            }
            _vlessState.update { cur ->
                val existingManual = cur.subscriptions.firstOrNull { it.id == manualId }
                val mergedNodes = ((existingManual?.nodes ?: emptyList()) + parsed).distinctBy { it.id }
                val updatedManual = VlessSubscription(
                    id = manualId,
                    name = customName.ifBlank { existingManual?.name ?: "Ручные ссылки" },
                    url = "",
                    updatedAtMillis = System.currentTimeMillis(),
                    nodes = mergedNodes
                )
                val updatedList = cur.subscriptions.filterNot { it.id == manualId } + updatedManual
                cur.copy(
                    subscriptions = updatedList,
                    selectedNodeId = cur.selectedNodeId ?: parsed.first().id,
                    lastError = null
                )
            }
            vlessRepo.saveAsync(_vlessState.value)
            notifyMessage("Добавлено серверов VLESS: ${parsed.size}")
        }
    }

    fun onRefreshVlessSubscription(subscriptionId: String) {
        val sub = _vlessState.value.subscriptions.firstOrNull { it.id == subscriptionId } ?: return
        if (sub.url.isBlank()) return
        onAddVlessSubscriptionOrLinks(sub.url, sub.name)
    }

    fun onDeleteVlessSubscription(subscriptionId: String) {
        _vlessState.update { cur ->
            val updated = cur.subscriptions.filterNot { it.id == subscriptionId }
            val nextSelected = cur.selectedNodeId
                ?.takeIf { id -> updated.any { s -> s.nodes.any { n -> n.id == id } } }
                ?: updated.firstOrNull()?.nodes?.firstOrNull()?.id
            cur.copy(subscriptions = updated, selectedNodeId = nextSelected)
        }
        vlessRepo.saveAsync(_vlessState.value)
        notifyMessage("Подписка удалена")
    }

    fun onSelectVlessNode(nodeId: String) {
        _vlessState.update { it.copy(selectedNodeId = nodeId, lastError = null) }
        vlessRepo.saveAsync(_vlessState.value)
    }

    fun onSetVlessCascadeMode(mode: VlessCascadeMode) {
        _vlessState.update { it.copy(cascadeMode = mode, lastError = null) }
        vlessRepo.saveAsync(_vlessState.value)
    }

    fun onSetVlessWarpBridgeConfig(configId: String?) {
        _vlessState.update { it.copy(warpBridgeConfigId = configId, lastError = null) }
        vlessRepo.saveAsync(_vlessState.value)
    }

    private fun resolveWarpBridgeConfig(): GeneratedConfig? {
        val history = _uiState.value.history
        val warpConfigs = history.filter { it.provider == VpnProvider.CLOUDFLARE_WARP }
        val explicitId = _vlessState.value.warpBridgeConfigId
        return warpConfigs.firstOrNull { it.id == explicitId }
            ?: _uiState.value.selectedAwgConfig?.takeIf { it.provider == VpnProvider.CLOUDFLARE_WARP }
            ?: warpConfigs.firstOrNull()
    }

    private suspend fun ensureWarpBridgeConfigText(): String? {
        resolveWarpBridgeConfig()?.let { return it.content }
        // Auto-generate a fresh WARP profile so WARP -> VLESS works out of the box
        val creds = runCatching { apiClient.fetchWarpConfig(forceRefresh = false) }.getOrNull() ?: return null
        val generated = configGenerator.generateAmneziaWg(
            variant = 2,
            settings = _uiState.value.settings.copy(provider = VpnProvider.CLOUDFLARE_WARP),
            creds = creds
        )
        historyRepo.add(generated)
        _vlessState.update { it.copy(warpBridgeConfigId = generated.id) }
        vlessRepo.saveAsync(_vlessState.value)
        return generated.content
    }

    fun onTestVlessNode(nodeId: String) {
        val node = _vlessState.value.allNodes.firstOrNull { it.id == nodeId } ?: return
        viewModelScope.launch {
            _vlessState.update { it.copy(testingNodeIds = it.testingNodeIds + nodeId) }
            val mode = _vlessState.value.cascadeMode
            val warpConf = if (mode == VlessCascadeMode.VIA_WARP) resolveWarpBridgeConfig()?.content else null
            val delayMs = if (mode == VlessCascadeMode.VIA_WARP && warpConf == null) {
                -1
            } else {
                vpnManager.testVlessLatency(node, mode, warpConf)
            }
            updateVlessNodePing(nodeId, delayMs)
            _vlessState.update { it.copy(testingNodeIds = it.testingNodeIds - nodeId) }
        }
    }

    fun onTestAllVlessNodes() {
        val nodes = _vlessState.value.allNodes
        if (nodes.isEmpty()) return
        vlessTestJob?.cancel()
        vlessTestJob = viewModelScope.launch {
            _vlessState.update { it.copy(isTestingAll = true) }
            val mode = _vlessState.value.cascadeMode
            val warpConf = if (mode == VlessCascadeMode.VIA_WARP) ensureWarpBridgeConfigText() else null
            // In VIA_WARP mode all probes share one WireGuard PrivateKey, so run sequentially
            // to prevent Cloudflare WARP from kicking parallel sessions with the same key.
            val concurrency = if (mode == VlessCascadeMode.VIA_WARP) 1 else 8
            val probeTimeoutMs = if (mode == VlessCascadeMode.VIA_WARP) 5000 else 3500
            val semaphore = Semaphore(concurrency)
            try {
                coroutineScope {
                    nodes.map { node ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                ensureActive()
                                _vlessState.update { it.copy(testingNodeIds = it.testingNodeIds + node.id) }
                                val delayMs = if (mode == VlessCascadeMode.VIA_WARP && warpConf == null) {
                                    -1
                                } else {
                                    vpnManager.testVlessLatency(node, mode, warpConf, timeoutMs = probeTimeoutMs)
                                }
                                updateVlessNodePing(node.id, delayMs)
                                _vlessState.update { it.copy(testingNodeIds = it.testingNodeIds - node.id) }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                _vlessState.update { it.copy(isTestingAll = false, testingNodeIds = emptySet()) }
                vlessRepo.saveAsync(_vlessState.value)
            }
        }
    }

    private fun updateVlessNodePing(nodeId: String, delayMs: Int) {
        _vlessState.update { cur ->
            val updatedSubs = cur.subscriptions.map { sub ->
                if (sub.nodes.none { it.id == nodeId }) sub
                else sub.copy(nodes = sub.nodes.map { n -> if (n.id == nodeId) n.copy(pingMs = delayMs) else n })
            }
            cur.copy(subscriptions = updatedSubs)
        }
    }

    fun onConnectVless(nodeId: String? = null) {
        val state = _vlessState.value
        val node = (nodeId?.let { id -> state.allNodes.firstOrNull { it.id == id } } ?: state.selectedNode)
        if (node == null) {
            notifyMessage("Сначала добавьте VLESS-подписку или ссылку", isError = true)
            return
        }
        val prepareIntent = vpnManager.prepareVpnIntent(appContext)
        if (prepareIntent != null) {
            pendingConnectVlessNodeId = node.id
            _events.tryEmit(UiEvent.RequestVpnPermission(prepareIntent))
            return
        }

        _vlessState.update { it.copy(selectedNodeId = node.id, lastError = null) }
        vlessRepo.saveAsync(_vlessState.value)

        vpnActionJob?.cancel()
        vpnActionJob = viewModelScope.launch {
            val mode = _vlessState.value.cascadeMode
            val warpConf = if (mode == VlessCascadeMode.VIA_WARP) {
                val conf = ensureWarpBridgeConfigText()
                if (conf == null) {
                    val msg = "Не удалось получить WARP-профиль для каскада WARP → VLESS"
                    _vlessState.update { it.copy(lastError = msg) }
                    notifyMessage(msg, isError = true)
                    return@launch
                }
                conf
            } else {
                null
            }

            val settings = _uiState.value.settings
            val res = vpnManager.connectVless(
                node = node,
                cascadeMode = mode,
                warpConfigContent = warpConf,
                appSplitMode = settings.appSplitMode,
                splitAppPackages = settings.splitAppPackages
            )
            res.fold(
                onSuccess = {
                    notifyMessage(
                        if (mode == VlessCascadeMode.VIA_WARP) {
                            "Подключено: WARP → ${node.name}"
                        } else {
                            "Подключено: ${node.name}"
                        }
                    )
                },
                onFailure = { err ->
                    val msg = err.message ?: "Ошибка подключения VLESS"
                    _vlessState.update { it.copy(lastError = msg) }
                    notifyMessage(msg, isError = true)
                }
            )
        }
    }

    companion object {
        private const val UPDATES_CACHE_DIR = "updates"
        private const val MAX_MTU_LENGTH = 4
        private const val MAX_KEEPALIVE_LENGTH = 7
        private const val MAX_JUNK_LENGTH = 4
        private const val MAX_AWG3_RANGE_LENGTH = 9
        private const val AUTO_PICK_CANDIDATE_COUNT = 6
        private const val AUTO_PICK_HANDSHAKE_TIMEOUT_MS = 5500L
        private const val AUTO_PICK_PROTON_HANDSHAKE_TIMEOUT_MS = 9000L
        private const val VERIFIED_RX_BYTES_THRESHOLD = 2048L
        private const val CONFIG_HEALTH_TIMEOUT_MS = 35_000L
        private const val CONFIG_HEALTH_FRESH_MS = 10 * 60 * 1000L
        private const val SELF_HOSTED_REFRESH_DEBOUNCE_MS = 15_000L
        private const val SELF_HOSTED_CACHE_FRESH_MS = 30_000L
        private val SELF_HOSTED_HEX_64_REGEX = Regex("^[0-9a-f]{64}$")
        internal val WARP_ROTATION_PORTS = listOf(500, 4500, 443, 2408, 1701, 51820)
        private val JUNK_CYCLE_ORDER = listOf(
            JunkPreset.STANDARD,
            JunkPreset.BALANCED,
            JunkPreset.HEAVY,
            JunkPreset.LIGHT,
            JunkPreset.MINIMAL
        )
        internal val PROTON_PREFERRED_EU_COUNTRIES: Set<String> = setOf(
            "NL", "FI", "SE", "NO", "PL", "RO", "DE", "CH", "CZ", "AT",
            "LT", "LV", "EE", "FR", "GB", "BE", "DK", "HU", "BG", "SK"
        )
        private const val PROTON_EU_MAX_PREFERRED_LOAD = 85

        internal fun protonServerRegionTier(server: ProtonServer): Int {
            val country = server.exitCountry.trim().uppercase()
            return if (country in PROTON_PREFERRED_EU_COUNTRIES && server.load < PROTON_EU_MAX_PREFERRED_LOAD) {
                0
            } else {
                1
            }
        }

        internal val PROTON_SERVER_COMPARATOR: Comparator<ProtonServer> =
            compareBy<ProtonServer> { protonServerRegionTier(it) }
                .thenBy { it.load }
                .thenBy { it.name }

        private fun extractEndpointHost(endpoint: String): String {
            val trimmed = endpoint.trim()
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("[") && trimmed.contains("]")) {
                trimmed.substring(1, trimmed.indexOf(']')).lowercase()
            } else {
                trimmed.substringBeforeLast(':').trim().lowercase()
            }
        }

        /**
         * Quick-connect reuses a healthy selected profile, but automatically creates a fresh
         * WARP config when forced, when none exists, or when the selected endpoint is blank or
         * recently failed (including Telegram-unreachable partial failures).
         */
        internal fun needsFreshWarpConfig(
            existing: GeneratedConfig?,
            forceGenerateNew: Boolean,
            memory: EndpointMemorySnapshot
        ): Boolean {
            if (forceGenerateNew || existing == null) return true
            if (existing.provider != VpnProvider.CLOUDFLARE_WARP) return false
            val endpoint = existing.extractEndpoint()?.trim().orEmpty()
            return endpoint.isBlank() || endpoint in memory.recentlyFailedEndpoints
        }

        /**
         * Endpoints already present in saved WARP profiles plus verified/recently failed memory.
         * New configs exclude them so every fresh profile lands on a different endpoint/subnet.
         */
        internal fun collectKnownWarpEndpoints(
            history: List<GeneratedConfig>,
            memory: EndpointMemorySnapshot
        ): Set<String> = buildSet {
            history.asSequence()
                .filter { it.provider == VpnProvider.CLOUDFLARE_WARP }
                .mapNotNull { it.extractEndpoint()?.trim()?.takeIf { ep -> ep.isNotBlank() } }
                .forEach { add(it) }
            memory.verifiedEndpoints
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { add(it) }
            memory.recentlyFailedEndpoints
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { add(it) }
        }

        internal data class ResolvedWarpCredentials(
            val credentials: WarpCredentials,
            val usedOfflineFallbackAfterApiFailure: Boolean = false
        )

        /**
         * Resolves WARP credentials for config generation with an offline-first fallback to saved
         * WARP profiles in history so new configs (endpoints, QUIC/STUN/DNS/SIP masks, presets)
         * can be built locally without hitting Cloudflare or mirrors whenever local keys exist.
         * When [forceFreshKeys] is true (explicit key refresh), fetches from the network first and
         * falls back to saved local keys if the API is unreachable.
         */
        internal suspend fun resolveWarpCredentialsForGeneration(
            hasCachedKeys: Boolean,
            forceFreshKeys: Boolean,
            localCredentials: () -> WarpCredentials?,
            fetchRemote: suspend (forceRefresh: Boolean) -> WarpCredentials
        ): ResolvedWarpCredentials {
            if (hasCachedKeys && !forceFreshKeys) {
                return ResolvedWarpCredentials(fetchRemote(false))
            }
            if (!forceFreshKeys) {
                localCredentials()?.let { local ->
                    return ResolvedWarpCredentials(local)
                }
            }
            return try {
                ResolvedWarpCredentials(fetchRemote(forceFreshKeys))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val fallback = localCredentials() ?: throw e
                ResolvedWarpCredentials(
                    credentials = fallback,
                    usedOfflineFallbackAfterApiFailure = true
                )
            }
        }

        /**
         * Extracts WARP credentials from saved WARP profiles without any network call.
         * Preference order: the selected WARP profile, the active tunnel profile, then the
         * remaining WARP history. Proton/other provider profiles are never used.
         */
        internal fun findLocalWarpCredentials(
            history: List<GeneratedConfig>,
            selectedConfigId: String?,
            activeConfig: GeneratedConfig?,
            extractCredentials: (String) -> WarpCredentials?
        ): WarpCredentials? {
            val warpProfiles = history.filter {
                it.provider == VpnProvider.CLOUDFLARE_WARP && it.target.supportsBuiltInVpn
            }
            val ordered = buildList {
                warpProfiles.firstOrNull { it.id == selectedConfigId }?.let { add(it) }
                val activeWarp = activeConfig?.takeIf {
                    it.provider == VpnProvider.CLOUDFLARE_WARP && it.target.supportsBuiltInVpn
                }
                if (activeWarp != null && none { it.id == activeWarp.id }) add(activeWarp)
                warpProfiles.forEach { profile ->
                    if (none { it.id == profile.id }) add(profile)
                }
            }
            return ordered.firstNotNullOfOrNull { extractCredentials(it.content) }
        }

        /**
         * Strips app split-tunneling lines before a verified profile is persisted, so history
         * and exports do not keep stale `IncludedApplications`/`ExcludedApplications` values.
         * Endpoint, SNI, WG/AWG keys and line endings are preserved by the sanitizer.
         */
        internal fun cleanVerifiedConfigForPersistence(config: GeneratedConfig): GeneratedConfig =
            config.copy(
                content = AwgConfigSanitizer.applyAppSplitTunneling(
                    rawConfig = config.content,
                    mode = AppSplitMode.ALL,
                    packages = emptySet()
                )
            )

        internal fun buildFallbackConfigs(
            primary: GeneratedConfig,
            history: List<GeneratedConfig>,
            memory: EndpointMemorySnapshot,
            maxFallbacks: Int = GlwarpVpnManager.MAX_FALLBACK_PROFILES
        ): List<GeneratedConfig> {
            val primaryEndpoint = primary.extractEndpoint().orEmpty()
            val primaryHost = extractEndpointHost(primaryEndpoint)
            val primarySubnet24 = ipv4Subnet24(primaryHost)
            val verifiedOrder = memory.verifiedEndpoints
                .mapIndexed { idx, ep -> ep to idx }
                .toMap()

            val uniqueByHost = LinkedHashMap<String, GeneratedConfig>()
            val ranked = history
                .asSequence()
                .filter { it.target.supportsBuiltInVpn && it.id != primary.id }
                .filter { it.provider == primary.provider }
                .filter { candidate ->
                    val host = extractEndpointHost(candidate.extractEndpoint().orEmpty())
                    host.isNotBlank() && host != primaryHost
                }
                .sortedWith(
                    compareBy<GeneratedConfig>(
                        { candidate ->
                            val ep = candidate.extractEndpoint().orEmpty()
                            if (ep in memory.recentlyFailedEndpoints) 1 else 0
                        },
                        { candidate ->
                            val ep = candidate.extractEndpoint().orEmpty()
                            verifiedOrder[ep] ?: Int.MAX_VALUE
                        },
                        { candidate ->
                            val host = extractEndpointHost(candidate.extractEndpoint().orEmpty())
                            val matchedVerifiedHost = memory.verifiedEndpoints.indexOfFirst {
                                extractEndpointHost(it) == host
                            }
                            if (matchedVerifiedHost >= 0) matchedVerifiedHost else Int.MAX_VALUE
                        },
                        { candidate ->
                            val host = extractEndpointHost(candidate.extractEndpoint().orEmpty())
                            val sub = ipv4Subnet24(host)
                            if (primarySubnet24 != null && sub == primarySubnet24) 1 else 0
                        },
                        { candidate -> -candidate.createdAtMillis }
                    )
                )

            for (candidate in ranked) {
                val host = extractEndpointHost(candidate.extractEndpoint().orEmpty())
                if (host !in uniqueByHost) {
                    uniqueByHost[host] = candidate
                    if (uniqueByHost.size >= maxFallbacks) break
                }
            }
            return uniqueByHost.values.toList()
        }

        private fun ipv4Subnet24(host: String): String? {
            val parts = host.trim().split('.')
            if (parts.size != 4) return null
            if (parts.any { it.toIntOrNull() !in 0..255 }) return null
            return "${parts[0]}.${parts[1]}.${parts[2]}"
        }

        /**
         * Prepares a saved Proton profile for a fresh connect without touching the remote
         * endpoint/port, WireGuard keys, AWG 3.1 parameters, junk or MTU:
         * - if the current network remembers a verified RU SNI, applies it to QUIC masks;
         * - rotates an already persisted local ListenPort so a stale/blocked 5-tuple is not reused.
         */
        internal fun prepareProtonConfigForConnect(
            config: GeneratedConfig,
            memory: EndpointMemorySnapshot,
            settings: GeneratorSettings
        ): GeneratedConfig {
            if (config.provider != VpnProvider.PROTON_VPN) return config
            val neutralLower = ConfigGenerator.neutralRuDomains
                .map { it.trim().lowercase(Locale.US) }
                .toSet()
            val failedLower = memory.recentlyFailedSni
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .toSet()
            val currentSni = config.resolveSniDomain()?.trim()?.lowercase(Locale.US)
            val preferred = memory.preferredSni
                ?.trim()
                ?.lowercase(Locale.US)
                ?.takeIf { it.isNotEmpty() && it in neutralLower && it !in failedLower }
            val customI1Active = settings.customI1Enabled && settings.customI1Domain.isNotBlank()
            val canSwapSni = !customI1Active &&
                currentSni != null &&
                currentSni in neutralLower &&
                preferred != null &&
                preferred != currentSni

            var content = config.content
            var usedSni = config.usedSniDomain
            if (canSwapSni) {
                content = AwgConfigSanitizer.replaceI1Line(
                    content,
                    QuicMaskGenerator.generateI1Line(
                        preferred!!,
                        padTo = QuicMaskGenerator.safePadToForConfig(content)
                    )
                )
                usedSni = preferred
            }
            val existingLocalPort = AwgConfigSanitizer.extractListenPort(content)
            if (existingLocalPort != null) {
                val freshPort = AwgConfigSanitizer.randomLocalListenPort(exclude = existingLocalPort)
                content = AwgConfigSanitizer.replaceOrAddListenPort(content, freshPort)
            }
            return if (content == config.content && usedSni == config.usedSniDomain) {
                config
            } else {
                config.copy(content = content, usedSniDomain = usedSni)
            }
        }

        /**
         * Applies the latest registered persistent Proton key to a saved profile without any
         * network call. The persistent certificate/key stays valid across companion API session
         * recreation, so it is reused even when the 24h API session TTL has elapsed (offline-first).
         */
        internal fun applyProtonPrivateKey(
            config: GeneratedConfig,
            creds: ProtonStoredCredentials
        ): GeneratedConfig {
            if (config.provider != VpnProvider.PROTON_VPN) return config
            if (!creds.certificateRegistered || creds.wgPrivateKeyBase64.isBlank()) return config
            val updatedContent = AwgConfigSanitizer.replacePrivateKey(
                rawConfig = config.content,
                newPrivateKey = creds.wgPrivateKeyBase64
            )
            return if (updatedContent == config.content) {
                config
            } else {
                config.copy(content = updatedContent)
            }
        }

        fun Factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(GlwarpViewModel::class.java)) {
                        val settingsRepo = SettingsRepository(application)
                        val historyRepo = HistoryRepository(application)
                        val endpointStatsRepo = EndpointStatsRepository.getInstance(application)
                        val vpnManager = GlwarpVpnManager.getInstance(application)
                        val apiClient = WarpApiClient(
                            onLog = { title, detail -> vpnManager.logWarning(title, detail) }
                        )
                        val splitTunnelRepo = AssetSplitTunnelRepository(application)
                        val configGenerator = ConfigGenerator(splitTunnelRepo)
                        val protonSessionRepo = ProtonSessionRepository(application)
                        val protonApiClient = ProtonApiClient(sessionStore = protonSessionRepo)
                        val githubUpdateClient = GitHubUpdateClient(
                            currentVersionName = BuildConfig.VERSION_NAME
                        )
                        val selfHostedServerRepo = SelfHostedServerRepository(application)
                        val serverApiClient = ServerApiClient(
                            onDiagnosticLog = { title, detail, isError ->
                                if (isError) {
                                    vpnManager.logWarning(title, detail)
                                }
                            }
                        )
                        return GlwarpViewModel(
                            appContext = application.applicationContext,
                            settingsRepo = settingsRepo,
                            historyRepo = historyRepo,
                            endpointStatsRepo = endpointStatsRepo,
                            apiClient = apiClient,
                            configGenerator = configGenerator,
                            vpnManager = vpnManager,
                            protonApiClient = protonApiClient,
                            githubUpdateClient = githubUpdateClient,
                            selfHostedServerStore = selfHostedServerRepo,
                            serverApiClient = serverApiClient
                        ) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}

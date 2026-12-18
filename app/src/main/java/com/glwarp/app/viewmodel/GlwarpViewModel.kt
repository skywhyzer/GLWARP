package com.glwarp.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glwarp.app.core.AssetSplitTunnelRepository
import com.glwarp.app.core.ConfigGenerator
import com.glwarp.app.core.ConfigImporter
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.core.NetworkBucketResolver
import com.glwarp.app.core.ProtonApiClient
import com.glwarp.app.core.ProtonSessionExpiredException
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.core.RussianAppsCatalog
import com.glwarp.app.core.SettingsTunerEngine
import com.glwarp.app.core.WarpApiClient
import com.glwarp.app.data.EndpointStatsRepository
import com.glwarp.app.data.HistoryRepository
import com.glwarp.app.data.ProtonSessionRepository
import com.glwarp.app.data.SettingsRepository
import com.glwarp.app.model.AppBackStack
import com.glwarp.app.model.AppRoute
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.AutoPortPickerState
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.DiagnosticReport
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.InstalledAppInfo
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.SavedNetworkRecipe
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.TunerGoal
import com.glwarp.app.model.TunerMode
import com.glwarp.app.model.TunerPhase
import com.glwarp.app.model.TunerUiState
import com.glwarp.app.model.TunerWinner
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.model.WarpKeySource
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.resolveSniDomain
import com.glwarp.app.vpn.GlwarpVpnManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

data class GlwarpUiState(
    val settings: GeneratorSettings = GeneratorSettings(),
    val history: List<GeneratedConfig> = emptyList(),
    val vpnStatus: VpnStatus = VpnStatus(),
    val loadingTarget: GeneratorTarget? = null,
    val generationStatusText: String = "",
    val activeResult: GeneratedConfig? = null,
    val pendingWarningTarget: GeneratorTarget? = null,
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
            AppRoute.CONNECT, AppRoute.DIAGNOSTICS, AppRoute.SETTINGS_TUNER -> AppRoute.CONNECT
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
    private val protonApiClient: ProtonApiClient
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

    private var i1PreviewJob: Job? = null
    private var vpnActionJob: Job? = null
    private var autoPortPickerJob: Job? = null
    private var cancellingPickerJob: Job? = null
    private var tunerJob: Job? = null
    private var cancellingTunerJob: Job? = null
    private var diagnosticsJob: Job? = null
    private var loadAppsJob: Job? = null
    private var protonJob: Job? = null
    private var pendingQuickConnect: Boolean = false
    private var pendingForceGenerateNew: Boolean = false
    private var pendingConnectConfig: GeneratedConfig? = null
    private var pendingAutoPortPicker: Boolean = false
    private var pendingStartTuner: Boolean = false
    private var pendingTunerIgnoreWhitelist: Boolean = false
    private var pendingConnectSavedRecipe: Boolean = false

    init {
        viewModelScope.launch {
            settingsRepo.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            historyRepo.history.collect { history ->
                _uiState.update { it.copy(history = history) }
            }
        }
        viewModelScope.launch {
            vpnManager.vpnStatus.collect { status ->
                _uiState.update { it.copy(vpnStatus = status) }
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
        settingsRepo.update { it.copy(selectedConfigId = config.id) }
        notifyMessage("Выбран профиль: ${config.fileName}")
    }

    fun onQuickConnectVariantSelected(variant: Int) {
        settingsRepo.update { it.copy(quickConnectVariant = variant.coerceIn(1, 4)) }
    }

    fun onToggleQuickConnect() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        val currentState = _uiState.value.vpnStatus.state
        if (currentState == VpnConnectionState.CONNECTED || currentState == VpnConnectionState.CONNECTING) {
            onDisconnectVpn()
            return
        }
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = true
            pendingForceGenerateNew = false
            pendingConnectConfig = null
            pendingAutoPortPicker = false
            pendingStartTuner = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        executeQuickConnect(customSuccessMessage = null, forceGenerateNew = false)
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
            status.state == VpnConnectionState.CONNECTING
        val permIntent = if (isOurVpnActive) null else vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = config
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingAutoPortPicker = false
            pendingStartTuner = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        settingsRepo.update { it.copy(selectedConfigId = config.id) }
        connectConfigInternal(config, dismissActiveResult = true, customSuccessMessage = null)
    }

    fun onVpnPermissionResult(granted: Boolean) {
        val shouldQuickConnect = pendingQuickConnect
        val forceGenerateNew = pendingForceGenerateNew
        val configToConnect = pendingConnectConfig
        val shouldAutoPickPort = pendingAutoPortPicker
        val shouldStartTuner = pendingStartTuner
        val tunerIgnoreWhitelist = pendingTunerIgnoreWhitelist
        val shouldConnectSavedRecipe = pendingConnectSavedRecipe
        pendingQuickConnect = false
        pendingForceGenerateNew = false
        pendingConnectConfig = null
        pendingAutoPortPicker = false
        pendingStartTuner = false
        pendingTunerIgnoreWhitelist = false
        pendingConnectSavedRecipe = false

        if (!granted) {
            notifyMessage("Разрешение на VPN не предоставлено", isError = true)
            return
        }
        when {
            shouldStartTuner -> onStartSettingsTuner(ignoreWhitelist = tunerIgnoreWhitelist)
            shouldConnectSavedRecipe -> onConnectSavedNetworkRecipe()
            shouldAutoPickPort -> onStartAutoPortPicker()
            shouldQuickConnect -> executeQuickConnect(
                customSuccessMessage = null,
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
        val statsSnapshot = vpnManager.vpnTrafficStats.value
        if (statusSnapshot.state != VpnConnectionState.DISCONNECTED &&
            (statsSnapshot.lastHandshakeMillis == 0L || statsSnapshot.rxBytes < VERIFIED_RX_BYTES_THRESHOLD)
        ) {
            val failedEndpoint = statusSnapshot.endpoint.ifBlank {
                targetConfig.extractEndpoint().orEmpty()
            }
            if (failedEndpoint.isNotBlank()) {
                endpointStatsRepo.recordFailure(failedEndpoint, bucket)
            }
        }
        val settingsSnapshot = settingsRepo.settings.value
        val rerolled = runCatching {
            configGenerator.rerollEndpoint(
                config = targetConfig,
                settings = settingsSnapshot,
                endpointMemory = endpointStatsRepo.snapshot(bucket)
            )
        }.getOrElse { err ->
            notifyMessage(err.localizedMessage ?: "Некорректный формат Endpoint", isError = true)
            return
        }
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = rerolled
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        settingsRepo.update { it.copy(selectedConfigId = rerolled.id) }
        val endpoint = rerolled.extractEndpoint()
        val successMsg = if (endpoint != null) {
            "Порт обновлён: $endpoint"
        } else {
            "Новый порт: ${rerolled.fileName}"
        }
        connectConfigInternal(
            config = rerolled,
            dismissActiveResult = false,
            addToHistory = true,
            customSuccessMessage = successMsg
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
        val rerolled = configGenerator.rerollSni(
            config = targetConfig,
            endpointMemory = endpointStatsRepo.snapshot(bucket),
            excludeSni = setOfNotNull(currentSni)
        )
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = rerolled
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        settingsRepo.update { it.copy(selectedConfigId = rerolled.id) }
        val sniLabel = rerolled.usedSniDomain
        val successMsg = if (!sniLabel.isNullOrBlank()) {
            "SNI обновлён: $sniLabel"
        } else {
            "SNI обновлён: ${rerolled.fileName}"
        }
        connectConfigInternal(
            config = rerolled,
            dismissActiveResult = false,
            addToHistory = true,
            customSuccessMessage = successMsg
        )
    }

    fun onCycleJunkAndReconnect() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        if (!checkSplitTunnelReady()) return
        val currentPreset = settingsRepo.settings.value.junkPreset
        val currentIndex = JUNK_CYCLE_ORDER.indexOf(currentPreset)
        val nextPreset = JUNK_CYCLE_ORDER[(currentIndex + 1) % JUNK_CYCLE_ORDER.size]
        settingsRepo.update { it.copy(junkPreset = nextPreset) }

        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = true
            pendingForceGenerateNew = true
            pendingConnectConfig = null
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        executeQuickConnect(
            customSuccessMessage = "Профиль мусора: ${nextPreset.label}",
            forceGenerateNew = true
        )
    }

    fun onStartAutoPortPicker() {
        if (_autoPortPickerState.value.isRunning) return
        cancelSettingsTunerInternal(disconnectIfNoHandshake = false)
        if (!checkSplitTunnelReady()) return
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingAutoPortPicker = true
            pendingQuickConnect = false
            pendingForceGenerateNew = false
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
                    val existing = vpnManager.vpnStatus.value.activeConfig
                        ?: _uiState.value.selectedAwgConfig
                        ?: historyRepo.history.value.firstOrNull { it.target.supportsBuiltInVpn }

                    val resolvedBase = if (existing != null) {
                        existing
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
                            preferFreshSni = true
                        )
                        historyRepo.add(generated)
                        settingsRepo.update { it.copy(selectedConfigId = generated.id) }
                        generated
                    }

                    val currentEndpoint = resolvedBase.extractEndpoint()
                    val endpoints = configGenerator.generateCandidateEndpoints(
                        settings = settingsSnapshot,
                        count = AUTO_PICK_CANDIDATE_COUNT,
                        currentEndpoint = currentEndpoint,
                        endpointMemory = endpointMemory
                    )
                    val supportsQuicSni = resolvedBase.target == GeneratorTarget.AWG_V2 ||
                        resolvedBase.target == GeneratorTarget.AWG_V4 ||
                        resolvedBase.resolveSniDomain() != null
                    val snis = if (supportsQuicSni) {
                        configGenerator.generateCandidateSniDomains(
                            currentSni = resolvedBase.resolveSniDomain(),
                            endpointMemory = endpointMemory,
                            count = AUTO_PICK_CANDIDATE_COUNT
                        )
                    } else {
                        emptyList()
                    }

                    val pairs = buildList<Pair<String, String?>> {
                        if (supportsQuicSni && currentEndpoint != null && snis.isNotEmpty()) {
                            add(currentEndpoint to snis.first())
                        }
                        for ((idx, ep) in endpoints.withIndex()) {
                            if (size >= AUTO_PICK_CANDIDATE_COUNT) break
                            val sni = if (snis.isNotEmpty()) snis[idx % snis.size] else null
                            add(ep to sni)
                        }
                    }
                    resolvedBase to pairs
                }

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
                        statusText = "Проверка UDP $label…"
                    )

                    val udpReady = withContext(Dispatchers.IO) { probeUdpReachability(candidateEndpoint) }
                    if (!udpReady) {
                        endpointStatsRepo.recordFailure(candidateEndpoint, bucket)
                        continue
                    }

                    var candidateConfig = configGenerator.replaceEndpoint(baseConfig, candidateEndpoint)
                    if (!candidateSni.isNullOrBlank()) {
                        candidateConfig = configGenerator.rerollSni(
                            config = candidateConfig,
                            endpointMemory = endpointStatsRepo.snapshot(bucket),
                            explicitDomain = candidateSni
                        )
                    }
                    lastTriedConfig = candidateConfig

                    _autoPortPickerState.value = AutoPortPickerState(
                        isRunning = true,
                        currentStep = index + 1,
                        totalSteps = candidatePairs.size,
                        currentEndpoint = candidateEndpoint,
                        statusText = "Подключение к $label, ожидание Handshake…"
                    )

                    val preSessionId = vpnManager.vpnTrafficStats.value.sessionId
                    val connectResult = withContext(Dispatchers.IO) {
                        vpnManager.connect(
                            config = candidateConfig,
                            appSplitMode = settingsSnapshot.appSplitMode,
                            splitAppPackages = settingsSnapshot.splitAppPackages
                        )
                    }
                    if (connectResult.isFailure) {
                        continue
                    }

                    val handshakeStats = withTimeoutOrNull(AUTO_PICK_HANDSHAKE_TIMEOUT_MS) {
                        vpnManager.vpnTrafficStats.first {
                            it.sessionId > preSessionId && it.lastHandshakeMillis > 0L
                        }
                    }
                    if (handshakeStats == null) {
                        endpointStatsRepo.recordFailure(candidateEndpoint, bucket)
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
                        statusText = "Handshake есть — проверка интернета и Telegram…"
                    )

                    val traffic = diagnosticsEngine.verifyTunnelTraffic()
                    if (traffic.isFullyWorking) {
                        endpointStatsRepo.recordSuccess(candidateEndpoint, null, bucket)
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordSuccessfulSni(candidateSni, bucket)
                        }
                        withContext(Dispatchers.IO) {
                            historyRepo.add(candidateConfig)
                        }
                        settingsRepo.update { it.copy(selectedConfigId = candidateConfig.id) }
                        _autoPortPickerState.value = AutoPortPickerState(foundEndpoint = candidateEndpoint)
                        notifyMessage("Рабочая связка: $label")
                        return@launch
                    } else if (traffic.httpsOk) {
                        if (partialFallbackConfig == null) {
                            partialFallbackConfig = candidateConfig
                        }
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordFailedSni(candidateSni, bucket)
                        }
                    } else {
                        endpointStatsRepo.recordFailure(candidateEndpoint, bucket)
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordFailedSni(candidateSni, bucket)
                        }
                    }
                }

                if (partialFallbackConfig != null) {
                    if (lastTriedConfig?.id != partialFallbackConfig.id) {
                        withContext(Dispatchers.IO) {
                            vpnManager.connect(
                                config = partialFallbackConfig,
                                appSplitMode = settingsSnapshot.appSplitMode,
                                splitAppPackages = settingsSnapshot.splitAppPackages
                            )
                        }
                    }
                    withContext(Dispatchers.IO) {
                        historyRepo.add(partialFallbackConfig)
                    }
                    settingsRepo.update { it.copy(selectedConfigId = partialFallbackConfig.id) }
                    _autoPortPickerState.value = AutoPortPickerState()
                    notifyMessage(
                        "Интернет есть, но Telegram не ответил — попробуйте «Сменить SNI» или «Сменить мусор»",
                        isError = true
                    )
                } else {
                    withContext(Dispatchers.IO) {
                        vpnManager.disconnect()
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
                            vpnManager.disconnect()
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

    fun onTunerAllowLteRelaysChanged(allow: Boolean) {
        if (_tunerState.value.isRunning) return
        _tunerState.update { it.copy(allowLteRelays = allow) }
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
                        config = candidate.config,
                        appSplitMode = settingsSnapshot.appSplitMode,
                        splitAppPackages = settingsSnapshot.splitAppPackages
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
            pendingConnectConfig = null
            pendingAutoPortPicker = false
            pendingConnectSavedRecipe = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }

        val currentUi = _tunerState.value
        val goal = currentUi.selectedGoal
        val mode = currentUi.selectedMode
        val allowLteRelays = currentUi.allowLteRelays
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
                            vpnManager.disconnect()
                        }
                    }

                    override suspend fun connectVpn(
                        config: GeneratedConfig,
                        splitMode: AppSplitMode,
                        splitPackages: Set<String>
                    ): Result<Unit> = withContext(Dispatchers.IO) {
                        vpnManager.connect(
                            config = config,
                            appSplitMode = splitMode,
                            splitAppPackages = splitPackages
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
                    allowLteRelays = allowLteRelays,
                    onState = { updated -> _tunerState.value = updated }
                )

                when {
                    finalState.phase == TunerPhase.WHITELIST_BLOCKED ->
                        notifyMessage("Обнаружен режим белых списков (БС)", isError = true)
                    finalState.currentProfileAlreadyWorking && finalState.workingCandidates.size <= 1 ->
                        notifyMessage("Текущий профиль уже работает — замена не требуется")
                    finalState.winner != null ->
                        notifyMessage("Найдена рабочая связка: ${finalState.winner.recipe.name}")
                    finalState.partialFallback != null ->
                        notifyMessage("Интернет работает, но Telegram не подтвердился", isError = true)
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
                            vpnManager.disconnect()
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

                val config = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
                    val creds = resolveExistingCredentialsOrNull() ?: apiClient.fetchWarpConfig()
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    val memory = endpointStatsRepo.snapshot(bucket)
                    val generated = settingsTunerEngine.buildCandidateConfig(
                        recipe = recipe,
                        baseSettings = settingsSnapshot,
                        creds = creds,
                        memory = memory,
                        triedEndpoints = emptySet(),
                        failedSnis = emptySet(),
                        allowPinnedEndpoint = true
                    )
                    historyRepo.add(generated)
                    settingsRepo.update { it.copy(selectedConfigId = generated.id) }
                    generated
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
                        splitAppPackages = settingsSnapshot.splitAppPackages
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
        val activeOrSelected = vpnManager.vpnStatus.value.activeConfig
            ?: _uiState.value.selectedAwgConfig
            ?: historyRepo.history.value.firstOrNull { it.target.supportsBuiltInVpn }
        return activeOrSelected?.let { configGenerator.extractWarpCredentials(it.content) }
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

    private fun executeQuickConnect(
        customSuccessMessage: String?,
        forceGenerateNew: Boolean = false
    ) {
        val settingsSnapshot = settingsRepo.settings.value
        val customI1Override = buildCustomI1Override(settingsSnapshot)
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancelling = cancellingPickerJob
        val prevAction = vpnActionJob
        autoPortPickerJob = null
        cancellingPickerJob = null
        prevPicker?.cancel()
        prevCancelling?.cancel()
        prevAction?.cancel()
        vpnActionJob = viewModelScope.launch {
            try {
                prevPicker?.cancelAndJoin()
                if (prevCancelling !== prevPicker) {
                    prevCancelling?.cancelAndJoin()
                }
                prevAction?.cancelAndJoin()
                val targetConfig = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    val currentHistory = historyRepo.history.value
                    val existing = if (!forceGenerateNew) {
                        val selectedId = settingsSnapshot.selectedConfigId
                        currentHistory.firstOrNull {
                            it.id == selectedId && it.target.supportsBuiltInVpn
                        } ?: currentHistory.firstOrNull { it.target.supportsBuiltInVpn }
                    } else {
                        null
                    }

                    if (existing != null) {
                        if (settingsSnapshot.selectedConfigId != existing.id) {
                            settingsRepo.update { it.copy(selectedConfigId = existing.id) }
                        }
                        existing
                    } else {
                        val creds = apiClient.fetchWarpConfig()
                        endpointStatsRepo.awaitLoaded()
                        val bucket = NetworkBucketResolver.currentBucket(appContext)
                        val config = configGenerator.generateAmneziaWg(
                            variant = settingsSnapshot.quickConnectVariant,
                            settings = settingsSnapshot,
                            creds = creds,
                            customI1Override = customI1Override,
                            endpointMemory = endpointStatsRepo.snapshot(bucket),
                            preferFreshSni = true
                        )
                        historyRepo.add(config)
                        settingsRepo.update { it.copy(selectedConfigId = config.id) }
                        config
                    }
                }
                _uiState.update {
                    it.copy(
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        cachedKeySource = apiClient.cachedKeySource()
                    )
                }

                val result = withContext(Dispatchers.IO) {
                    vpnManager.connect(
                        config = targetConfig,
                        appSplitMode = settingsSnapshot.appSplitMode,
                        splitAppPackages = settingsSnapshot.splitAppPackages
                    )
                }
                result.onSuccess {
                    notifyMessage(customSuccessMessage ?: "Подключено: ${targetConfig.fileName}")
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
        customSuccessMessage: String?
    ) {
        val prevPicker = autoPortPickerJob ?: cancellingPickerJob
        val prevCancelling = cancellingPickerJob
        val prevAction = vpnActionJob
        autoPortPickerJob = null
        cancellingPickerJob = null
        prevPicker?.cancel()
        prevCancelling?.cancel()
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
                prevAction?.cancelAndJoin()
                val result = withContext(Dispatchers.IO) {
                    if (addToHistory) {
                        historyRepo.add(config)
                    }
                    vpnManager.connect(
                        config = config,
                        appSplitMode = settingsSnapshot.appSplitMode,
                        splitAppPackages = settingsSnapshot.splitAppPackages
                    )
                }
                result.onSuccess {
                    notifyMessage(customSuccessMessage ?: "Подключено: ${config.fileName}")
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

    fun onGenerateClick(target: GeneratorTarget) {
        if (_uiState.value.loadingTarget != null) return
        val currentSettings = settingsRepo.settings.value
        if (target in SERVER_WARNING_TARGETS && currentSettings.server != ServerOption.DEFAULT) {
            _uiState.update { it.copy(pendingWarningTarget = target) }
        } else {
            runGeneration(target)
        }
    }

    fun onConfirmServerWarning() {
        val target = _uiState.value.pendingWarningTarget ?: return
        _uiState.update { it.copy(pendingWarningTarget = null) }
        if (_uiState.value.loadingTarget == null) {
            runGeneration(target)
        }
    }

    fun onDismissServerWarning() {
        _uiState.update { it.copy(pendingWarningTarget = null) }
    }

    fun onDismissResult() {
        _uiState.update { it.copy(activeResult = null) }
    }

    fun onOpenHistoryItem(config: GeneratedConfig) {
        _uiState.update { it.copy(activeResult = config) }
    }

    fun onRefreshKeys() {
        apiClient.clearCache()
        _uiState.update { it.copy(hasCachedKeys = false, cachedKeySource = null) }
        notifyMessage("Ключи WARP обновлены — при следующей генерации будут получены новые")
    }

    fun onProviderSelected(provider: VpnProvider) {
        settingsRepo.update { it.copy(provider = provider) }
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
                refreshProtonState {
                    it.copy(
                        protonLoading = false,
                        protonStatusText = ""
                    )
                }
                notifyMessage(
                    "Не удалось загрузить серверы Proton VPN: ${e.localizedMessage ?: "проверьте подключение"}",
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
                refreshProtonState {
                    it.copy(
                        protonLoading = false,
                        protonStatusText = ""
                    )
                }
                notifyMessage(
                    "Не удалось обновить сессию Proton VPN: ${e.localizedMessage ?: "проверьте подключение"}",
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
        settingsRepo.update { it.copy(protonVariant = variant.coerceIn(1, 4)) }
    }

    fun onGenerateProtonClick() {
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
        val variant = settingsSnapshot.protonVariant.coerceIn(1, 4)
        val target = when (variant) {
            1 -> GeneratorTarget.AWG_V1
            2 -> GeneratorTarget.AWG_V2
            3 -> GeneratorTarget.AWG_V3
            else -> GeneratorTarget.AWG_V4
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
                        endpointMemory = EndpointMemorySnapshot(),
                        preferFreshSni = true
                    )
                    historyRepo.add(config)
                    settingsRepo.update { it.copy(selectedConfigId = config.id) }
                    config
                }
                refreshProtonState {
                    it.copy(
                        activeResult = generated,
                        loadingTarget = null,
                        generationStatusText = ""
                    )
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

    private fun runGeneration(target: GeneratorTarget) {
        val settingsSnapshot = settingsRepo.settings.value
        val customI1Override = buildCustomI1Override(settingsSnapshot)
        val initialStatus = if (apiClient.hasCachedKeys()) {
            "Сборка профиля из кэша ключей…"
        } else {
            "Генерация ключей X25519…"
        }
        _uiState.update {
            it.copy(
                loadingTarget = target,
                generationStatusText = initialStatus
            )
        }

        viewModelScope.launch {
            try {
                val config = withContext(Dispatchers.IO) {
                    endpointStatsRepo.awaitLoaded()
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    val endpointMemory = endpointStatsRepo.snapshot(bucket)
                    val variantNumber = when (target) {
                        GeneratorTarget.AWG_V1 -> 1
                        GeneratorTarget.AWG_V2 -> 2
                        GeneratorTarget.AWG_V3 -> 3
                        GeneratorTarget.AWG_V4 -> 4
                        GeneratorTarget.IMPORTED ->
                            throw IllegalStateException("Импортированные конфиги не генерируются")
                    }
                    val creds = apiClient.fetchWarpConfig { progress ->
                        _uiState.update { it.copy(generationStatusText = progress) }
                    }
                    _uiState.update { it.copy(generationStatusText = "Сборка конфига AmneziaWG…") }
                    val generated = configGenerator.generateAmneziaWg(
                        variant = variantNumber,
                        settings = settingsSnapshot,
                        creds = creds,
                        customI1Override = customI1Override,
                        endpointMemory = endpointMemory,
                        preferFreshSni = true
                    )

                    historyRepo.add(generated)
                    generated
                }

                _uiState.update {
                    it.copy(
                        activeResult = config,
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        cachedKeySource = apiClient.cachedKeySource(),
                        loadingTarget = null,
                        generationStatusText = ""
                    )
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

    fun onServerSelected(server: ServerOption) {
        settingsRepo.update { current ->
            if (current.dns.isBlocking) current else current.copy(server = server)
        }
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

    fun buildDiagnosticReportText(): String =
        diagnosticsEngine.formatReportText(_diagnosticReport.value)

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
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        connectConfigInternal(
            config = active,
            dismissActiveResult = false,
            addToHistory = false,
            customSuccessMessage = "Настройки применены: ${active.fileName}"
        )
    }

    fun onImportConfig(
        rawInput: String,
        preferredFileName: String? = null,
        notifyError: Boolean = true
    ): String? {
        val result = ConfigImporter.importFromRaw(rawInput, preferredFileName)
        return result.fold(
            onSuccess = { config ->
                historyRepo.add(config)
                settingsRepo.update { it.copy(selectedConfigId = config.id) }
                _uiState.update { it.copy(activeResult = config) }
                notifyMessage("Конфиг импортирован: ${config.fileName}")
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

    companion object {
        private const val MAX_MTU_LENGTH = 4
        private const val MAX_KEEPALIVE_LENGTH = 7
        private const val MAX_JUNK_LENGTH = 4
        private const val MAX_AWG3_RANGE_LENGTH = 9
        private const val AUTO_PICK_CANDIDATE_COUNT = 6
        private const val AUTO_PICK_HANDSHAKE_TIMEOUT_MS = 5500L
        private const val VERIFIED_RX_BYTES_THRESHOLD = 2048L
        private val SERVER_WARNING_TARGETS = setOf(
            GeneratorTarget.AWG_V1,
            GeneratorTarget.AWG_V2,
            GeneratorTarget.AWG_V3,
            GeneratorTarget.AWG_V4
        )
        private val JUNK_CYCLE_ORDER = listOf(
            JunkPreset.STANDARD,
            JunkPreset.BALANCED,
            JunkPreset.HEAVY,
            JunkPreset.LIGHT,
            JunkPreset.MINIMAL
        )
        private val PROTON_SERVER_COMPARATOR: Comparator<ProtonServer> =
            compareBy<ProtonServer> { it.load }.thenBy { it.name }

        fun Factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(GlwarpViewModel::class.java)) {
                        val settingsRepo = SettingsRepository(application)
                        val historyRepo = HistoryRepository(application)
                        val endpointStatsRepo = EndpointStatsRepository.getInstance(application)
                        val apiClient = WarpApiClient()
                        val splitTunnelRepo = AssetSplitTunnelRepository(application)
                        val configGenerator = ConfigGenerator(splitTunnelRepo)
                        val vpnManager = GlwarpVpnManager.getInstance(application)
                        val protonSessionRepo = ProtonSessionRepository(application)
                        val protonApiClient = ProtonApiClient(sessionStore = protonSessionRepo)
                        return GlwarpViewModel(
                            appContext = application.applicationContext,
                            settingsRepo = settingsRepo,
                            historyRepo = historyRepo,
                            endpointStatsRepo = endpointStatsRepo,
                            apiClient = apiClient,
                            configGenerator = configGenerator,
                            vpnManager = vpnManager,
                            protonApiClient = protonApiClient
                        ) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}

package com.glwarp.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glwarp.app.core.AssetSplitTunnelRepository
import com.glwarp.app.core.AwgConfigValidator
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
import com.glwarp.app.model.ConfigHealthCheckProgress
import com.glwarp.app.model.ConfigHealthState
import com.glwarp.app.model.ConfigHealthStatus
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
import com.glwarp.app.model.ProtonStoredCredentials
import com.glwarp.app.model.SavedNetworkRecipe
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.TunerGoal
import com.glwarp.app.model.TunerMode
import com.glwarp.app.model.TunerPhase
import com.glwarp.app.model.TunerUiState
import com.glwarp.app.model.TunerWinner
import com.glwarp.app.model.TunnelVerificationState
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.model.WarpKeySource
import com.glwarp.app.model.activeTunnelHealthStatus
import com.glwarp.app.model.displayTitle
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.resolveSniDomain
import com.glwarp.app.vpn.AwgConfigSanitizer
import com.glwarp.app.vpn.GlwarpVpnManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

    private val _configHealth = MutableStateFlow<Map<String, ConfigHealthStatus>>(emptyMap())
    val configHealth: StateFlow<Map<String, ConfigHealthStatus>> = _configHealth.asStateFlow()

    private val _configHealthProgress = MutableStateFlow(ConfigHealthCheckProgress())
    val configHealthProgress: StateFlow<ConfigHealthCheckProgress> = _configHealthProgress.asStateFlow()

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
    private var diagnosticsJob: Job? = null
    private var loadAppsJob: Job? = null
    private var protonJob: Job? = null
    private var configHealthJob: Job? = null
    private val configHealthQueue = ArrayDeque<GeneratedConfig>()
    private var configHealthRestore: HealthRestoreState? = null
    private val configHealthStatusBeforeCheck = mutableMapOf<String, ConfigHealthStatus>()
    private var pendingQuickConnect: Boolean = false
    private var pendingForceGenerateNew: Boolean = false
    private var pendingConnectConfig: GeneratedConfig? = null
    private var pendingAutoPortPicker: Boolean = false
    private var pendingStartTuner: Boolean = false
    private var pendingTunerIgnoreWhitelist: Boolean = false
    private var pendingConnectSavedRecipe: Boolean = false
    private var lastPersistedProtonKey: String? = null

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
                if (status.state == VpnConnectionState.CONNECTED &&
                    status.verificationState == TunnelVerificationState.VERIFIED &&
                    active != null &&
                    active.provider == VpnProvider.PROTON_VPN
                ) {
                    val key = "${active.id}:${active.usedSniDomain}:${active.content.hashCode()}"
                    if (key != lastPersistedProtonKey) {
                        lastPersistedProtonKey = key
                        viewModelScope.launch(Dispatchers.IO) {
                            historyRepo.awaitLoaded()
                            val stored = historyRepo.history.value.firstOrNull { it.id == active.id }
                            if (stored != null && stored.content != active.content) {
                                historyRepo.add(active)
                            }
                        }
                    }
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
        notifyMessage("Выбран профиль: ${config.displayTitle()}")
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
        val isProton = targetConfig.provider == VpnProvider.PROTON_VPN
        val statsSnapshot = vpnManager.vpnTrafficStats.value
        if (statusSnapshot.state != VpnConnectionState.DISCONNECTED &&
            (statsSnapshot.lastHandshakeMillis == 0L || statsSnapshot.rxBytes < VERIFIED_RX_BYTES_THRESHOLD)
        ) {
            if (isProton) {
                targetConfig.resolveSniDomain()?.takeIf { it.isNotBlank() }?.let { sni ->
                    endpointStatsRepo.recordFailedSni(sni, bucket)
                }
            } else {
                val failedEndpoint = statusSnapshot.endpoint.ifBlank {
                    targetConfig.extractEndpoint().orEmpty()
                }
                if (failedEndpoint.isNotBlank()) {
                    endpointStatsRepo.recordFailure(failedEndpoint, bucket)
                }
            }
        }
        val settingsSnapshot = settingsRepo.settings.value
        val rerolled = if (isProton) {
            // Proton: never replace the Proton entry IP/port with WARP candidates. Rotate the
            // local UDP socket (ListenPort) and I1/SNI while keeping the remote endpoint intact.
            rerollProtonSocketAndSni(
                config = targetConfig,
                endpointMemory = endpointStatsRepo.snapshot(bucket)
            )
        } else {
            runCatching {
                configGenerator.rerollEndpoint(
                    config = targetConfig,
                    settings = settingsSnapshot,
                    endpointMemory = endpointStatsRepo.snapshot(bucket)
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
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        historyRepo.update(rerolled)
        settingsRepo.update { it.copy(selectedConfigId = rerolled.id) }
        val endpoint = rerolled.extractEndpoint()
        val successMsg = if (isProton) {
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
        val rerolled = if (targetConfig.provider == VpnProvider.PROTON_VPN) {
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
                            preferFreshSni = true
                        )
                        historyRepo.add(generated)
                        settingsRepo.update { it.copy(selectedConfigId = generated.id) }
                        generated
                    }

                    val isProton = resolvedBase.provider == VpnProvider.PROTON_VPN
                    val currentEndpoint = resolvedBase.extractEndpoint()
                    val endpoints = if (isProton) {
                        listOfNotNull(currentEndpoint)
                    } else {
                        configGenerator.generateCandidateEndpoints(
                            settings = settingsSnapshot,
                            count = AUTO_PICK_CANDIDATE_COUNT,
                            currentEndpoint = currentEndpoint,
                            endpointMemory = endpointMemory
                        )
                    }
                    val supportsQuicSni = isProton ||
                        resolvedBase.target == GeneratorTarget.AWG_V2 ||
                        resolvedBase.target == GeneratorTarget.AWG_V4 ||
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

                    val pairs = if (isProton) {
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
                        statusText = if (isProtonPicker) "Проверка SNI $label…" else "Проверка UDP $label…"
                    )

                    val udpReady = withContext(Dispatchers.IO) { probeUdpReachability(candidateEndpoint) }
                    if (!udpReady) {
                        if (!isProtonPicker) {
                            endpointStatsRepo.recordFailure(candidateEndpoint, bucket)
                        }
                        continue
                    }

                    val candidateConfig = if (isProtonPicker) {
                        var protonCandidate = baseConfig
                        if (!candidateSni.isNullOrBlank()) {
                            protonCandidate = configGenerator.rerollSni(
                                config = protonCandidate,
                                endpointMemory = endpointStatsRepo.snapshot(bucket),
                                explicitDomain = candidateSni
                            )
                        }
                        val localPort = AwgConfigSanitizer.randomLocalListenPort(
                            exclude = AwgConfigSanitizer.extractListenPort(protonCandidate.content)
                        )
                        syncProtonPrivateKey(
                            protonCandidate.copy(
                                content = AwgConfigSanitizer.replaceOrAddListenPort(
                                    protonCandidate.content,
                                    localPort
                                )
                            )
                        )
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

                    val preSessionId = vpnManager.vpnTrafficStats.value.sessionId
                    val connectResult = withContext(Dispatchers.IO) {
                        vpnManager.connect(
                            config = candidateConfig,
                            appSplitMode = settingsSnapshot.appSplitMode,
                            splitAppPackages = settingsSnapshot.splitAppPackages,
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
                        if (!isProtonPicker) {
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
                        statusText = if (isProtonPicker) {
                            "Handshake есть — проверка нейтрального HTTPS…"
                        } else {
                            "Handshake есть — проверка интернета и Telegram…"
                        }
                    )

                    val traffic = if (isProtonPicker) {
                        diagnosticsEngine.verifyTunnelConnectivity()
                    } else {
                        diagnosticsEngine.verifyTunnelTraffic()
                    }
                    val liveStats = vpnManager.vpnTrafficStats.value
                    val pickerSuccess = if (isProtonPicker) {
                        traffic.httpsOk || GlwarpVpnManager.shouldTrustTunnelTraffic(
                            liveStats.lastHandshakeMillis,
                            liveStats.rxBytes
                        )
                    } else {
                        traffic.isFullyWorking
                    }
                    if (pickerSuccess) {
                        endpointStatsRepo.recordSuccess(candidateEndpoint, null, bucket)
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordSuccessfulSni(candidateSni, bucket)
                        }
                        withContext(Dispatchers.IO) {
                            historyRepo.add(candidateConfig)
                        }
                        if (settingsSnapshot.autoFailoverEnabled) {
                            vpnManager.enableAutoRecoveryForActiveSession()
                        }
                        settingsRepo.update { it.copy(selectedConfigId = candidateConfig.id) }
                        _autoPortPickerState.value = AutoPortPickerState(foundEndpoint = candidateEndpoint)
                        notifyMessage("Рабочая связка: $label")
                        return@launch
                    } else if (!isProtonPicker && traffic.httpsOk) {
                        if (partialFallbackConfig == null) {
                            partialFallbackConfig = candidateConfig
                        }
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordFailedSni(candidateSni, bucket)
                        }
                    } else {
                        if (!isProtonPicker) {
                            endpointStatsRepo.recordFailure(candidateEndpoint, bucket)
                        }
                        if (!candidateSni.isNullOrBlank()) {
                            endpointStatsRepo.recordFailedSni(candidateSni, bucket)
                        }
                    }
                }

                if (partialFallbackConfig != null) {
                    if (lastTriedConfig?.id != partialFallbackConfig.id ||
                        lastTriedConfig?.content != partialFallbackConfig.content
                    ) {
                        withContext(Dispatchers.IO) {
                            vpnManager.connect(
                                config = syncProtonPrivateKey(partialFallbackConfig),
                                appSplitMode = settingsSnapshot.appSplitMode,
                                splitAppPackages = settingsSnapshot.splitAppPackages,
                                enableAutoRecovery = settingsSnapshot.autoFailoverEnabled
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
                    finalState.currentProfileAlreadyWorking && finalState.workingCandidates.size <= 1 -> {
                        if (settingsSnapshot.autoFailoverEnabled) {
                            vpnManager.enableAutoRecoveryForActiveSession()
                        }
                        notifyMessage("Текущий профиль уже работает — замена не требуется")
                    }
                    finalState.winner != null -> {
                        if (settingsSnapshot.autoFailoverEnabled) {
                            vpnManager.enableAutoRecoveryForActiveSession()
                        }
                        notifyMessage("Найдена рабочая связка: ${finalState.winner.recipe.name}")
                    }
                    finalState.partialFallback != null -> {
                        if (settingsSnapshot.autoFailoverEnabled) {
                            vpnManager.enableAutoRecoveryForActiveSession()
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
                val (targetConfig, fallbacks) = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
                    val bucket = NetworkBucketResolver.currentBucket(appContext)
                    val memory = endpointStatsRepo.snapshot(bucket)
                    val currentHistory = historyRepo.history.value
                    val existing = if (!forceGenerateNew) {
                        val selectedId = settingsSnapshot.selectedConfigId
                        currentHistory.firstOrNull {
                            it.id == selectedId && it.target.supportsBuiltInVpn
                        } ?: currentHistory.firstOrNull { it.target.supportsBuiltInVpn }
                    } else {
                        null
                    }

                    val chosen = if (existing != null) {
                        if (settingsSnapshot.selectedConfigId != existing.id) {
                            settingsRepo.update { it.copy(selectedConfigId = existing.id) }
                        }
                        syncProtonPrivateKey(existing)
                    } else {
                        val creds = apiClient.fetchWarpConfig()
                        val config = configGenerator.generateAmneziaWg(
                            variant = settingsSnapshot.quickConnectVariant,
                            settings = settingsSnapshot,
                            creds = creds,
                            customI1Override = customI1Override,
                            endpointMemory = memory,
                            preferFreshSni = true
                        )
                        historyRepo.add(config)
                        settingsRepo.update { it.copy(selectedConfigId = config.id) }
                        config
                    }
                    val preparedChosen = prepareProtonConfigForConnect(
                        config = chosen,
                        memory = memory,
                        settings = settingsSnapshot
                    )
                    val rankedFallbacks = buildFallbackConfigs(
                        primary = preparedChosen,
                        history = historyRepo.history.value,
                        memory = memory
                    ).map(::syncProtonPrivateKey)
                    preparedChosen to rankedFallbacks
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
        val settingsSnapshot = settingsRepo.settings.value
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
                    appSplitMode = settingsSnapshot.appSplitMode,
                    splitAppPackages = settingsSnapshot.splitAppPackages,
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
            addToHistory = true,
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
        if (target.provider == VpnProvider.PROTON_VPN) {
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
                customSuccessMessage = "Локальный порт изменён на $localPort, SNI $sniLabel",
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
        notifyError: Boolean = true
    ): String? {
        val result = ConfigImporter.importFromRaw(rawInput, preferredFileName)
        return result.fold(
            onSuccess = { config ->
                historyRepo.add(config)
                settingsRepo.update { it.copy(selectedConfigId = config.id) }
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

    companion object {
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
        internal val WARP_ROTATION_PORTS = listOf(500, 4500, 443, 2408, 1701, 51820)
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

        internal fun buildFallbackConfigs(
            primary: GeneratedConfig,
            history: List<GeneratedConfig>,
            memory: EndpointMemorySnapshot,
            maxFallbacks: Int = GlwarpVpnManager.MAX_FALLBACK_PROFILES
        ): List<GeneratedConfig> {
            val primaryEndpoint = primary.extractEndpoint().orEmpty()
            val primaryHost = extractEndpointHost(primaryEndpoint)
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
                    QuicMaskGenerator.generateI1Line(preferred!!)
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

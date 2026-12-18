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
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.core.RussianAppsCatalog
import com.glwarp.app.core.WarpApiClient
import com.glwarp.app.data.EndpointStatsRepository
import com.glwarp.app.data.HistoryRepository
import com.glwarp.app.data.SettingsRepository
import com.glwarp.app.model.AppBackStack
import com.glwarp.app.model.AppRoute
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.AutoPortPickerState
import com.glwarp.app.model.DiagnosticReport
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.InstalledAppInfo
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.WarpKeySource
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.vpn.GlwarpVpnManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    val hasCachedKeys: Boolean = false,
    val cachedKeySource: WarpKeySource? = null,
    val backStack: List<AppRoute> = AppBackStack.INITIAL,
    val selectedSettingsSection: SettingsSection = SettingsSection.AWG
) {
    val currentRoute: AppRoute
        get() = backStack.lastOrNull() ?: AppRoute.CONNECT

    val canNavigateBack: Boolean
        get() = backStack.size > 1

    val activeBottomTab: AppRoute
        get() = when (currentRoute) {
            AppRoute.CONNECT, AppRoute.DIAGNOSTICS -> AppRoute.CONNECT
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
    private val vpnManager: GlwarpVpnManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        GlwarpUiState(
            settings = settingsRepo.settings.value,
            history = historyRepo.history.value,
            vpnStatus = vpnManager.vpnStatus.value,
            hasCachedKeys = apiClient.hasCachedKeys(),
            cachedKeySource = apiClient.cachedKeySource()
        )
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
    private val _diagnosticReport = MutableStateFlow(DiagnosticReport())
    val diagnosticReport: StateFlow<DiagnosticReport> = _diagnosticReport.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _autoPortPickerState = MutableStateFlow(AutoPortPickerState())
    val autoPortPickerState: StateFlow<AutoPortPickerState> = _autoPortPickerState.asStateFlow()

    private var i1PreviewJob: Job? = null
    private var vpnActionJob: Job? = null
    private var autoPortPickerJob: Job? = null
    private var diagnosticsJob: Job? = null
    private var loadAppsJob: Job? = null
    private var pendingQuickConnect: Boolean = false
    private var pendingForceGenerateNew: Boolean = false
    private var pendingConnectConfig: GeneratedConfig? = null
    private var pendingAutoPortPicker: Boolean = false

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
        val currentState = _uiState.value.vpnStatus.state
        if (currentState == VpnConnectionState.CONNECTED || currentState == VpnConnectionState.CONNECTING) {
            onDisconnectVpn()
            return
        }
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = true
            pendingForceGenerateNew = false
            pendingConnectConfig = null
            pendingAutoPortPicker = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        executeQuickConnect(customSuccessMessage = null, forceGenerateNew = false)
    }

    fun onConnectConfig(config: GeneratedConfig) {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        if (!config.target.supportsBuiltInVpn) {
            notifyMessage("Встроенный VPN поддерживает профили AmneziaWG. Для этого формата используйте «Поделиться».")
            return
        }
        val status = _uiState.value.vpnStatus
        if (status.activeConfig?.id == config.id && status.state == VpnConnectionState.CONNECTED) {
            onDisconnectVpn()
            return
        }
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = config
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingAutoPortPicker = false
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
        pendingQuickConnect = false
        pendingForceGenerateNew = false
        pendingConnectConfig = null
        pendingAutoPortPicker = false

        if (!granted) {
            notifyMessage("Разрешение на VPN не предоставлено", isError = true)
            return
        }
        when {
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
        vpnActionJob?.cancel()
        vpnActionJob = viewModelScope.launch {
            withContext(Dispatchers.IO) {
                vpnManager.disconnect()
            }
            notifyMessage("VPN отключён")
        }
    }

    fun onRerollEndpointAndReconnect() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
        val statusSnapshot = vpnManager.vpnStatus.value
        val targetConfig = statusSnapshot.activeConfig ?: _uiState.value.selectedAwgConfig
        if (targetConfig == null || !targetConfig.target.supportsBuiltInVpn) {
            onToggleQuickConnect()
            return
        }
        if (statusSnapshot.state != VpnConnectionState.DISCONNECTED &&
            vpnManager.vpnTrafficStats.value.lastHandshakeMillis == 0L
        ) {
            val failedEndpoint = statusSnapshot.endpoint.ifBlank {
                targetConfig.extractEndpoint().orEmpty()
            }
            if (failedEndpoint.isNotBlank()) {
                endpointStatsRepo.recordFailure(failedEndpoint)
            }
        }
        val settingsSnapshot = settingsRepo.settings.value
        val rerolled = configGenerator.rerollEndpoint(
            config = targetConfig,
            settings = settingsSnapshot,
            endpointMemory = endpointStatsRepo.snapshot()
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

    fun onCycleJunkAndReconnect() {
        cancelAutoPortPickerInternal(disconnectIfNoHandshake = false)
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
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingAutoPortPicker = true
            pendingQuickConnect = false
            pendingForceGenerateNew = false
            pendingConnectConfig = null
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }

        val settingsSnapshot = settingsRepo.settings.value
        val customI1Override = buildCustomI1Override(settingsSnapshot)
        vpnActionJob?.cancel()
        autoPortPickerJob?.cancel()
        autoPortPickerJob = viewModelScope.launch {
            try {
                _autoPortPickerState.value = AutoPortPickerState(
                    isRunning = true,
                    currentStep = 0,
                    totalSteps = AUTO_PICK_CANDIDATE_COUNT,
                    statusText = "Подготовка списка портов и подсетей…"
                )

                val (baseConfig, candidates) = withContext(Dispatchers.IO) {
                    historyRepo.awaitLoaded()
                    endpointStatsRepo.awaitLoaded()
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
                            endpointMemory = endpointStatsRepo.snapshot()
                        )
                        historyRepo.add(generated)
                        settingsRepo.update { it.copy(selectedConfigId = generated.id) }
                        generated
                    }

                    val endpointMemory = endpointStatsRepo.snapshot()
                    val list = configGenerator.generateCandidateEndpoints(
                        settings = settingsSnapshot,
                        count = AUTO_PICK_CANDIDATE_COUNT,
                        currentEndpoint = resolvedBase.extractEndpoint(),
                        endpointMemory = endpointMemory
                    )
                    resolvedBase to list
                }

                if (candidates.isEmpty()) {
                    _autoPortPickerState.value = AutoPortPickerState()
                    notifyMessage("Не удалось сформировать список кандидатов для автоподбора", isError = true)
                    return@launch
                }

                for ((index, candidate) in candidates.withIndex()) {
                    _autoPortPickerState.value = AutoPortPickerState(
                        isRunning = true,
                        currentStep = index + 1,
                        totalSteps = candidates.size,
                        currentEndpoint = candidate,
                        statusText = "Проверка UDP $candidate…"
                    )

                    val udpReady = withContext(Dispatchers.IO) { probeUdpReachability(candidate) }
                    if (!udpReady) {
                        endpointStatsRepo.recordFailure(candidate)
                        continue
                    }

                    val candidateConfig = configGenerator.replaceEndpoint(baseConfig, candidate)
                    _autoPortPickerState.value = AutoPortPickerState(
                        isRunning = true,
                        currentStep = index + 1,
                        totalSteps = candidates.size,
                        currentEndpoint = candidate,
                        statusText = "Подключение к $candidate, ожидание Handshake…"
                    )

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
                        vpnManager.vpnTrafficStats.first { it.lastHandshakeMillis > 0L }
                    }
                    if (handshakeStats != null) {
                        withContext(Dispatchers.IO) {
                            historyRepo.add(candidateConfig)
                        }
                        settingsRepo.update { it.copy(selectedConfigId = candidateConfig.id) }
                        _autoPortPickerState.value = AutoPortPickerState(foundEndpoint = candidate)
                        notifyMessage("Найден рабочий порт: $candidate")
                        return@launch
                    } else {
                        endpointStatsRepo.recordFailure(candidate)
                    }
                }

                withContext(Dispatchers.IO) {
                    vpnManager.disconnect()
                }
                _autoPortPickerState.value = AutoPortPickerState()
                notifyMessage(
                    "Не удалось подобрать рабочий порт из ${candidates.size} попыток. Попробуйте «Сменить мусор» или диагностику.",
                    isError = true
                )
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
        val wasRunning = autoPortPickerJob?.isActive == true || _autoPortPickerState.value.isRunning
        autoPortPickerJob?.cancel()
        autoPortPickerJob = null
        if (wasRunning) {
            _autoPortPickerState.value = AutoPortPickerState()
            if (disconnectIfNoHandshake && vpnManager.vpnTrafficStats.value.lastHandshakeMillis == 0L) {
                viewModelScope.launch {
                    withContext(Dispatchers.IO) {
                        vpnManager.disconnect()
                    }
                }
            }
        }
    }

    private fun probeUdpReachability(endpoint: String): Boolean {
        val trimmed = endpoint.trim()
        val (host, port) = when {
            trimmed.startsWith("[") && trimmed.contains("]:") -> {
                trimmed.substring(1, trimmed.indexOf("]:")) to
                    trimmed.substringAfter("]:").toIntOrNull()
            }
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
        vpnActionJob?.cancel()
        vpnActionJob = viewModelScope.launch {
            try {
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
                        val config = configGenerator.generateAmneziaWg(
                            variant = settingsSnapshot.quickConnectVariant,
                            settings = settingsSnapshot,
                            creds = creds,
                            customI1Override = customI1Override,
                            endpointMemory = endpointStatsRepo.snapshot()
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
        vpnActionJob?.cancel()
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
                    val endpointMemory = endpointStatsRepo.snapshot()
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
                        endpointMemory = endpointMemory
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

    private fun buildCustomI1Override(settings: GeneratorSettings): String? =
        if (settings.customI1Enabled && settings.customI1Domain.isNotBlank()) {
            _uiState.value.customI1Preview.takeIf { it.isNotBlank() }
        } else {
            null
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
        val digits = value.filter { it.isDigit() }.take(MAX_KEEPALIVE_LENGTH)
        settingsRepo.update { it.copy(keepaliveSeconds = digits) }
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
            _uiState.update { it.copy(customI1Preview = "") }
            return
        }
        i1PreviewJob = viewModelScope.launch {
            val preview = withContext(Dispatchers.Default) {
                QuicMaskGenerator.generateI1Line(trimmed)
            }
            _uiState.update { it.copy(customI1Preview = preview) }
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
        _uiState.update { it.copy(customI1Preview = "") }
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
        val active = _uiState.value.vpnStatus.activeConfig ?: _uiState.value.selectedAwgConfig ?: return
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

    fun onImportConfig(rawInput: String, preferredFileName: String? = null): Boolean {
        val result = ConfigImporter.importFromRaw(rawInput, preferredFileName)
        return result.fold(
            onSuccess = { config ->
                historyRepo.add(config)
                settingsRepo.update { it.copy(selectedConfigId = config.id) }
                _uiState.update { it.copy(activeResult = config) }
                notifyMessage("Конфиг импортирован: ${config.fileName}")
                true
            },
            onFailure = { error ->
                notifyMessage(error.message ?: "Не удалось импортировать конфиг", isError = true)
                false
            }
        )
    }

    fun buildWgUri(config: GeneratedConfig): String? = configGenerator.toWgUri(config)

    companion object {
        private const val MAX_MTU_LENGTH = 4
        private const val MAX_KEEPALIVE_LENGTH = 3
        private const val MAX_JUNK_LENGTH = 4
        private const val AUTO_PICK_CANDIDATE_COUNT = 6
        private const val AUTO_PICK_HANDSHAKE_TIMEOUT_MS = 6500L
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
                        return GlwarpViewModel(
                            appContext = application.applicationContext,
                            settingsRepo = settingsRepo,
                            historyRepo = historyRepo,
                            endpointStatsRepo = endpointStatsRepo,
                            apiClient = apiClient,
                            configGenerator = configGenerator,
                            vpnManager = vpnManager
                        ) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}

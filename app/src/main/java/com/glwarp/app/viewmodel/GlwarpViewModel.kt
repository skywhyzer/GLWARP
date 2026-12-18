package com.glwarp.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glwarp.app.core.AssetSplitTunnelRepository
import com.glwarp.app.core.ConfigGenerator
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.core.WarpApiClient
import com.glwarp.app.data.HistoryRepository
import com.glwarp.app.data.SettingsRepository
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.Awg3Params
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.vpn.GlwarpVpnManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GlwarpUiState(
    val settings: GeneratorSettings = GeneratorSettings(),
    val history: List<GeneratedConfig> = emptyList(),
    val vpnStatus: VpnStatus = VpnStatus(),
    val loadingTarget: GeneratorTarget? = null,
    val activeResult: GeneratedConfig? = null,
    val pendingWarningTarget: GeneratorTarget? = null,
    val customI1Preview: String = "",
    val hasCachedKeys: Boolean = false,
    val selectedTab: Int = 0,
    val selectedSettingsSection: SettingsSection = SettingsSection.AWG
)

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
    private val apiClient: WarpApiClient,
    private val configGenerator: ConfigGenerator,
    private val vpnManager: GlwarpVpnManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        GlwarpUiState(
            settings = settingsRepo.settings.value,
            history = historyRepo.history.value,
            vpnStatus = vpnManager.vpnStatus.value,
            hasCachedKeys = apiClient.hasCachedKeys()
        )
    )
    val uiState: StateFlow<GlwarpUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var i1PreviewJob: Job? = null
    private var vpnActionJob: Job? = null
    private var pendingQuickConnect: Boolean = false
    private var pendingConnectConfig: GeneratedConfig? = null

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

    fun onSelectTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index) }
    }

    fun onSelectSettingsSection(section: SettingsSection) {
        _uiState.update { it.copy(selectedSettingsSection = section) }
    }

    fun onOpenSettingsFor(section: SettingsSection) {
        _uiState.update {
            it.copy(
                selectedTab = 1,
                selectedSettingsSection = section
            )
        }
    }

    fun onQuickConnectVariantSelected(variant: Int) {
        settingsRepo.update { it.copy(quickConnectVariant = variant.coerceIn(1, 3)) }
    }

    fun onToggleQuickConnect() {
        val currentState = _uiState.value.vpnStatus.state
        if (currentState == VpnConnectionState.CONNECTED || currentState == VpnConnectionState.CONNECTING) {
            onDisconnectVpn()
            return
        }
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = true
            pendingConnectConfig = null
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        executeQuickConnect(customSuccessMessage = null)
    }

    fun onConnectConfig(config: GeneratedConfig) {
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
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        connectConfigInternal(config, dismissActiveResult = true, customSuccessMessage = null)
    }

    fun onVpnPermissionResult(granted: Boolean) {
        val shouldQuickConnect = pendingQuickConnect
        val configToConnect = pendingConnectConfig
        pendingQuickConnect = false
        pendingConnectConfig = null

        if (!granted) {
            notifyMessage("Разрешение на VPN не предоставлено", isError = true)
            return
        }
        when {
            shouldQuickConnect -> executeQuickConnect(customSuccessMessage = null)
            configToConnect != null -> onConnectConfig(configToConnect)
        }
    }

    fun onDisconnectVpn() {
        vpnActionJob?.cancel()
        vpnActionJob = viewModelScope.launch {
            withContext(Dispatchers.IO) {
                vpnManager.disconnect()
            }
            notifyMessage("VPN отключён")
        }
    }

    fun onRerollEndpointAndReconnect() {
        val active = vpnManager.vpnStatus.value.activeConfig
        if (active == null || !active.target.supportsBuiltInVpn) {
            onToggleQuickConnect()
            return
        }
        val settingsSnapshot = settingsRepo.settings.value
        val rerolled = configGenerator.rerollEndpoint(active, settingsSnapshot)
        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingConnectConfig = rerolled
            pendingQuickConnect = false
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        val endpoint = extractEndpointFromConfig(rerolled.content)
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
        val currentPreset = settingsRepo.settings.value.junkPreset
        val currentIndex = JUNK_CYCLE_ORDER.indexOf(currentPreset)
        val nextPreset = JUNK_CYCLE_ORDER[(currentIndex + 1) % JUNK_CYCLE_ORDER.size]
        settingsRepo.update { it.copy(junkPreset = nextPreset) }

        val permIntent = vpnManager.prepareVpnIntent(appContext)
        if (permIntent != null) {
            pendingQuickConnect = true
            pendingConnectConfig = null
            _events.tryEmit(UiEvent.RequestVpnPermission(permIntent))
            return
        }
        executeQuickConnect(customSuccessMessage = "Профиль мусора: ${nextPreset.label}")
    }

    private fun executeQuickConnect(customSuccessMessage: String?) {
        val settingsSnapshot = settingsRepo.settings.value
        val customI1Override = buildCustomI1Override(settingsSnapshot)
        vpnActionJob?.cancel()
        vpnActionJob = viewModelScope.launch {
            try {
                val generated = withContext(Dispatchers.IO) {
                    val creds = apiClient.fetchWarpConfig()
                    val config = configGenerator.generateAmneziaWg(
                        variant = settingsSnapshot.quickConnectVariant,
                        settings = settingsSnapshot,
                        creds = creds,
                        customI1Override = customI1Override
                    )
                    historyRepo.add(config)
                    config
                }
                _uiState.update { it.copy(hasCachedKeys = apiClient.hasCachedKeys()) }

                val result = withContext(Dispatchers.IO) {
                    vpnManager.connect(generated)
                }
                result.onSuccess {
                    notifyMessage(customSuccessMessage ?: "Подключено: ${generated.fileName}")
                }.onFailure { err ->
                    notifyMessage(
                        "Ошибка подключения VPN: ${err.localizedMessage ?: "неизвестная ошибка"}",
                        isError = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(hasCachedKeys = apiClient.hasCachedKeys()) }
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
        vpnActionJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (addToHistory) {
                        historyRepo.add(config)
                    }
                    vpnManager.connect(config)
                }
                result.onSuccess {
                    if (dismissActiveResult) {
                        _uiState.update { it.copy(activeResult = null) }
                    }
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
        _uiState.update { it.copy(hasCachedKeys = false) }
        notifyMessage("Ключи WARP обновлены — при следующей генерации будут получены новые")
    }

    private fun runGeneration(target: GeneratorTarget) {
        val settingsSnapshot = settingsRepo.settings.value
        val customI1Override = buildCustomI1Override(settingsSnapshot)
        _uiState.update { it.copy(loadingTarget = target) }

        viewModelScope.launch {
            try {
                val config = withContext(Dispatchers.IO) {
                    val generated = when (target) {
                        GeneratorTarget.AWG_V1 -> {
                            val creds = apiClient.fetchWarpConfig()
                            configGenerator.generateAmneziaWg(1, settingsSnapshot, creds, customI1Override)
                        }
                        GeneratorTarget.AWG_V2 -> {
                            val creds = apiClient.fetchWarpConfig()
                            configGenerator.generateAmneziaWg(2, settingsSnapshot, creds, customI1Override)
                        }
                        GeneratorTarget.AWG_V3 -> {
                            val creds = apiClient.fetchWarpConfig()
                            configGenerator.generateAmneziaWg(3, settingsSnapshot, creds, customI1Override)
                        }
                        GeneratorTarget.CLASH_AWG -> {
                            val warpCreds = apiClient.fetchWarpConfig()
                            val masqueCreds = if (settingsSnapshot.clashCombineMasque) {
                                apiClient.fetchMasqueConfig()
                            } else {
                                null
                            }
                            configGenerator.generateClashAwg(settingsSnapshot, warpCreds, masqueCreds)
                        }
                        GeneratorTarget.CLASH_MASQUE -> {
                            val masqueCreds = apiClient.fetchMasqueConfig()
                            val warpCreds = if (
                                settingsSnapshot.clashCombineMasque ||
                                settingsSnapshot.clashForeignServers
                            ) {
                                apiClient.fetchWarpConfig()
                            } else {
                                null
                            }
                            configGenerator.generateClashMasque(settingsSnapshot, masqueCreds, warpCreds)
                        }
                        GeneratorTarget.WIRESOCK -> {
                            val creds = apiClient.fetchWarpConfig()
                            configGenerator.generateWireSock(settingsSnapshot, creds)
                        }
                        GeneratorTarget.XRAY -> {
                            val creds = apiClient.fetchWarpConfig()
                            configGenerator.generateXray(settingsSnapshot, creds)
                        }
                    }

                    historyRepo.add(generated)
                    generated
                }

                _uiState.update {
                    it.copy(
                        activeResult = config,
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        loadingTarget = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        hasCachedKeys = apiClient.hasCachedKeys(),
                        loadingTarget = null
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

    private fun extractEndpointFromConfig(content: String): String? =
        content.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("Endpoint", ignoreCase = true) && it.contains('=') }
            ?.substringAfter('=')
            ?.trim()
            ?.takeIf { it.isNotBlank() }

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

    fun onApplyChatAwg3Preset() {
        settingsRepo.update {
            it.copy(
                awg3Enabled = true,
                awg3Params = configGenerator.chatRecommendedAwg3Params()
            )
        }
    }

    fun onApplyChatClashAwg3Preset() {
        settingsRepo.update {
            it.copy(
                clashAwg3Enabled = true,
                clashAwg3Params = configGenerator.chatRecommendedAwg3Params()
            )
        }
    }

    fun onAwg3Toggled(enabled: Boolean) {
        settingsRepo.update { it.copy(awg3Enabled = enabled) }
    }

    fun onAwg3ParamsChanged(params: Awg3Params) {
        settingsRepo.update { it.copy(awg3Params = params) }
    }

    fun onRandomizeAwg3() {
        settingsRepo.update { it.copy(awg3Params = configGenerator.randomizeAwg3Params()) }
    }

    fun onAwg31Toggled(enabled: Boolean) {
        settingsRepo.update { it.copy(awg31Enabled = enabled) }
    }

    fun onAwg31RandomTrailersToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(awg31RandomTrailers = enabled) }
    }

    fun onAwg31DisableCookiesToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(awg31DisableCookies = enabled) }
    }

    fun onClashForeignServersToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(clashForeignServers = enabled) }
    }

    fun onClashCombineMasqueToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(clashCombineMasque = enabled) }
    }

    fun onClashMtuChanged(value: String) {
        val digits = value.filter { it.isDigit() }.take(MAX_MTU_LENGTH)
        settingsRepo.update { it.copy(clashMtu = digits) }
    }

    fun onClashAwg3Toggled(enabled: Boolean) {
        settingsRepo.update { it.copy(clashAwg3Enabled = enabled) }
    }

    fun onClashAwg3ParamsChanged(params: Awg3Params) {
        settingsRepo.update { it.copy(clashAwg3Params = params) }
    }

    fun onRandomizeClashAwg3() {
        settingsRepo.update { it.copy(clashAwg3Params = configGenerator.randomizeAwg3Params()) }
    }

    fun onClashAwg31Toggled(enabled: Boolean) {
        settingsRepo.update { it.copy(clashAwg31Enabled = enabled) }
    }

    fun onClashAwg31RandomTrailersToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(clashAwg31RandomTrailers = enabled) }
    }

    fun onClashAwg31DisableCookiesToggled(enabled: Boolean) {
        settingsRepo.update { it.copy(clashAwg31DisableCookies = enabled) }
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

    companion object {
        private const val MAX_MTU_LENGTH = 4
        private const val MAX_KEEPALIVE_LENGTH = 3
        private const val MAX_JUNK_LENGTH = 4
        private val SERVER_WARNING_TARGETS = setOf(
            GeneratorTarget.AWG_V1,
            GeneratorTarget.AWG_V2,
            GeneratorTarget.AWG_V3,
            GeneratorTarget.WIRESOCK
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
                        val apiClient = WarpApiClient()
                        val splitTunnelRepo = AssetSplitTunnelRepository(application)
                        val configGenerator = ConfigGenerator(splitTunnelRepo)
                        val vpnManager = GlwarpVpnManager.getInstance(application)
                        return GlwarpViewModel(
                            appContext = application.applicationContext,
                            settingsRepo = settingsRepo,
                            historyRepo = historyRepo,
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

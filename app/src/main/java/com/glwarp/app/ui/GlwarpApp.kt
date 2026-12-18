package com.glwarp.app.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.glwarp.app.model.AppRoute
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.ui.components.ConfigResultSheet
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpBottomSheet
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic
import com.glwarp.app.ui.components.ImportConfigSheet
import com.glwarp.app.ui.components.ProjectsBottomSheet
import com.glwarp.app.ui.screens.AppSplitTunnelScreen
import com.glwarp.app.ui.screens.ConnectScreen
import com.glwarp.app.ui.screens.DiagnosticsScreen
import com.glwarp.app.ui.screens.GeneratorScreen
import com.glwarp.app.ui.screens.HistoryScreen
import com.glwarp.app.ui.screens.SettingsScreen
import com.glwarp.app.ui.screens.SettingsTunerScreen
import com.glwarp.app.viewmodel.GlwarpUiState
import com.glwarp.app.viewmodel.GlwarpViewModel
import com.glwarp.app.viewmodel.UiEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val WARP_BOT_URL = "https://t.me/warp_generator_bot?start=user_cabinet"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlwarpApp(
    uiState: GlwarpUiState,
    viewModel: GlwarpViewModel,
    onCopyConfig: (GeneratedConfig) -> Unit,
    onCopyText: (label: String, text: String, toastMessage: String) -> Unit,
    onCopyWgUri: (GeneratedConfig) -> Unit,
    onSaveConfig: (GeneratedConfig) -> Unit,
    onShareConfig: (GeneratedConfig) -> Unit,
    onRequestVpnPermission: (Intent) -> Unit,
    onEnsureNotificationPermission: () -> Unit,
    onPickConfigFile: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var lastSnackbarIsError by remember { mutableStateOf(false) }
    val sheetSnackbarHostState = remember { SnackbarHostState() }
    var sheetSnackbarIsError by remember { mutableStateOf(false) }
    val snackbarScope = rememberCoroutineScope()
    var snackbarJob by remember { mutableStateOf<Job?>(null) }
    var sheetSnackbarJob by remember { mutableStateOf<Job?>(null) }
    var activeHelpTopic by remember { mutableStateOf<HelpTopic?>(null) }
    var showImportSheet by remember { mutableStateOf(false) }
    var showProjectsSheet by remember { mutableStateOf(false) }

    val diagnosticReport by viewModel.diagnosticReport.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val isLoadingApps by viewModel.isLoadingApps.collectAsState()
    val autoPortPickerState by viewModel.autoPortPickerState.collectAsState()
    val tunerState by viewModel.tunerState.collectAsState()

    LaunchedEffect(uiState.activeResult == null) {
        if (uiState.activeResult == null) {
            sheetSnackbarJob?.cancel()
            sheetSnackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowSnackbar -> {
                    val showInResultSheet = viewModel.uiState.value.activeResult != null
                    if (showInResultSheet) {
                        sheetSnackbarJob?.cancel()
                        sheetSnackbarIsError = event.isError
                        sheetSnackbarHostState.currentSnackbarData?.dismiss()
                        sheetSnackbarJob = snackbarScope.launch {
                            sheetSnackbarHostState.showSnackbar(
                                message = event.message,
                                duration = SnackbarDuration.Short
                            )
                        }
                    } else {
                        snackbarJob?.cancel()
                        lastSnackbarIsError = event.isError
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarJob = snackbarScope.launch {
                            snackbarHostState.showSnackbar(
                                message = event.message,
                                duration = SnackbarDuration.Short
                            )
                        }
                    }
                }

                is UiEvent.RequestVpnPermission -> {
                    onRequestVpnPermission(event.intent)
                }
            }
        }
    }

    BackHandler(enabled = uiState.canNavigateBack) {
        viewModel.onNavigateBack()
    }

    val handleConnectConfig = remember(viewModel) {
        { config: GeneratedConfig ->
            val currentStatus = viewModel.uiState.value.vpnStatus
            if (currentStatus.activeConfig?.id == config.id &&
                currentStatus.state == VpnConnectionState.CONNECTED
            ) {
                viewModel.onDisconnectVpn()
            } else {
                onEnsureNotificationPermission()
                viewModel.onConnectConfig(config)
            }
        }
    }

    val handleToggleQuickConnect = remember(viewModel) {
        {
            if (viewModel.uiState.value.vpnStatus.state != VpnConnectionState.CONNECTED) {
                onEnsureNotificationPermission()
            }
            viewModel.onToggleQuickConnect()
        }
    }

    val handleRerollEndpoint = remember(viewModel) {
        {
            onEnsureNotificationPermission()
            viewModel.onRerollEndpointAndReconnect()
        }
    }

    val handleRerollSni = remember(viewModel) {
        {
            onEnsureNotificationPermission()
            viewModel.onRerollSniAndReconnect()
        }
    }

    val handleCycleJunk = remember(viewModel) {
        {
            onEnsureNotificationPermission()
            viewModel.onCycleJunkAndReconnect()
        }
    }

    val handleAutoPickPort = remember(viewModel) {
        {
            onEnsureNotificationPermission()
            viewModel.onStartAutoPortPicker()
        }
    }

    val handleStartTuner = remember(viewModel) {
        { ignoreWhitelist: Boolean ->
            onEnsureNotificationPermission()
            viewModel.onStartSettingsTuner(ignoreWhitelist = ignoreWhitelist)
        }
    }

    val handleConnectSavedRecipe = remember(viewModel) {
        {
            onEnsureNotificationPermission()
            viewModel.onConnectSavedNetworkRecipe()
        }
    }

    val selectedAwgConfig = uiState.selectedAwgConfig
    val isVpnConnected = uiState.vpnStatus.state == VpnConnectionState.CONNECTED
    val isVpnTransitioning = uiState.vpnStatus.state == VpnConnectionState.CONNECTING ||
        uiState.vpnStatus.state == VpnConnectionState.DISCONNECTING

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = {
                    if (uiState.canNavigateBack) {
                        IconButton(onClick = viewModel::onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад"
                            )
                        }
                    } else if (uiState.currentRoute == AppRoute.CONNECT) {
                        val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                        val heartTint = if (isDark) Color(0xFFFF6B81) else Color(0xFFE53935)
                        IconButton(onClick = { showProjectsSheet = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = "Наши проекты",
                                tint = heartTint
                            )
                        }
                    }
                },
                title = {
                    when (uiState.currentRoute) {
                        AppRoute.CONNECT -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "GLWARP",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                if (isVpnConnected) {
                                    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                                    val connectedColor = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .background(connectedColor, CircleShape)
                                        )
                                        Text(
                                            text = "Подключено",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = connectedColor
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "AWG 3.1 + WARP",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        AppRoute.CONFIGS -> Text(
                            text = "Конфиги",
                            style = MaterialTheme.typography.titleLarge
                        )

                        AppRoute.GENERATOR -> Text(
                            text = "Создать конфиг",
                            style = MaterialTheme.typography.titleLarge
                        )

                        AppRoute.SETTINGS -> Text(
                            text = "Настройки",
                            style = MaterialTheme.typography.titleLarge
                        )

                        AppRoute.DIAGNOSTICS -> Text(
                            text = "Диагностика",
                            style = MaterialTheme.typography.titleLarge
                        )

                        AppRoute.APP_SPLIT_TUNNEL -> Text(
                            text = "Приложения для VPN",
                            style = MaterialTheme.typography.titleLarge
                        )

                        AppRoute.SETTINGS_TUNER -> Text(
                            text = "Подбор настроек",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                },
                actions = {
                    if (uiState.currentRoute == AppRoute.CONNECT) {
                        IconButton(onClick = { viewModel.navigateTo(AppRoute.DIAGNOSTICS) }) {
                            Icon(
                                imageVector = Icons.Rounded.NetworkCheck,
                                contentDescription = "Диагностика"
                            )
                        }
                    }
                    val overviewTopic = when (uiState.currentRoute) {
                        AppRoute.CONNECT -> GlwarpHelpTopics.connectOverview
                        AppRoute.CONFIGS -> GlwarpHelpTopics.configsOverview
                        AppRoute.GENERATOR -> GlwarpHelpTopics.generatorOverview
                        AppRoute.SETTINGS -> GlwarpHelpTopics.settingsOverview
                        AppRoute.DIAGNOSTICS -> GlwarpHelpTopics.diagnosticsOverview
                        AppRoute.APP_SPLIT_TUNNEL -> GlwarpHelpTopics.appSplitTunnelHelp
                        AppRoute.SETTINGS_TUNER -> GlwarpHelpTopics.settingsTunerOverview
                    }
                    HelpIconButton(
                        onClick = { activeHelpTopic = overviewTopic },
                        contentDescription = "Справка по экрану"
                    )
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = uiState.activeBottomTab == AppRoute.CONNECT,
                    onClick = { viewModel.onSelectBottomTab(AppRoute.CONNECT) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = null
                        )
                    },
                    label = { Text("Подключение") }
                )
                NavigationBarItem(
                    selected = uiState.activeBottomTab == AppRoute.CONFIGS,
                    onClick = { viewModel.onSelectBottomTab(AppRoute.CONFIGS) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null
                        )
                    },
                    label = { Text("Конфиги") }
                )
                NavigationBarItem(
                    selected = uiState.activeBottomTab == AppRoute.SETTINGS,
                    onClick = { viewModel.onSelectBottomTab(AppRoute.SETTINGS) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null
                        )
                    },
                    label = { Text("Настройки") }
                )
            }
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = if (lastSnackbarIsError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.inverseSurface
                    },
                    contentColor = if (lastSnackbarIsError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.inverseOnSurface
                    }
                )
            }
        }
    ) { innerPadding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)

        when (uiState.currentRoute) {
            AppRoute.CONNECT -> ConnectScreen(
                vpnStatus = uiState.vpnStatus,
                trafficStatsFlow = viewModel.vpnTrafficStats,
                selectedConfig = selectedAwgConfig,
                history = uiState.history,
                settings = uiState.settings,
                autoPortPickerState = autoPortPickerState,
                onToggleConnect = handleToggleQuickConnect,
                onSelectConfig = viewModel::onSelectConfig,
                onConnectConfig = handleConnectConfig,
                onRerollEndpoint = handleRerollEndpoint,
                onRerollSni = handleRerollSni,
                onCycleJunk = handleCycleJunk,
                onAutoPickPort = handleAutoPickPort,
                onCancelAutoPickPort = viewModel::onCancelAutoPortPicker,
                onOpenMyConfigs = { viewModel.navigateTo(AppRoute.CONFIGS) },
                onOpenGenerator = { viewModel.navigateTo(AppRoute.GENERATOR) },
                onOpenSettings = { viewModel.navigateTo(AppRoute.SETTINGS) },
                onOpenAppSplitTunnel = { viewModel.navigateTo(AppRoute.APP_SPLIT_TUNNEL) },
                onOpenDiagnostics = { viewModel.navigateTo(AppRoute.DIAGNOSTICS) },
                onOpenSettingsTuner = { viewModel.navigateTo(AppRoute.SETTINGS_TUNER) },
                onShowHelp = { activeHelpTopic = it },
                configHealth = viewModel.configHealth.collectAsState().value,
                healthProgress = viewModel.configHealthProgress.collectAsState().value,
                onCheckConfigHealth = viewModel::onCheckConfigHealth,
                onCheckAllConfigsHealth = viewModel::onCheckAllConfigsHealth,
                onCancelConfigHealthChecks = viewModel::onCancelConfigHealthChecks,
                onRetryOriginalConfig = viewModel::onRetryOriginalConfig,
                onDismissFallbackNotice = viewModel::onDismissFallbackNotice,
                onOpenSettingsFor = viewModel::onOpenSettingsFor,
                onCopyText = { text -> onCopyText("Скопировано", text, "Скопировано") },
                onRotatePort = viewModel::onRotatePortAndReconnect,
                modifier = contentModifier
            )

            AppRoute.CONFIGS -> HistoryScreen(
                history = uiState.history,
                activeConfigId = uiState.vpnStatus.activeConfig?.id,
                selectedConfigId = uiState.settings.selectedConfigId,
                hasCachedKeys = uiState.hasCachedKeys,
                cachedKeySource = uiState.cachedKeySource,
                isVpnConnected = isVpnConnected,
                isVpnTransitioning = isVpnTransitioning,
                onCreateConfig = { viewModel.navigateTo(AppRoute.GENERATOR) },
                onImportConfigClick = { showImportSheet = true },
                onRefreshKeys = viewModel::onRefreshKeys,
                onOpenItem = viewModel::onOpenHistoryItem,
                onConnectClick = handleConnectConfig,
                onShareItem = onShareConfig,
                onCopyItem = onCopyConfig,
                onDeleteItem = viewModel::onDeleteHistoryItem,
                onClearAll = viewModel::onClearHistory,
                onShowHelp = { activeHelpTopic = it },
                configHealth = viewModel.configHealth.collectAsState().value,
                healthProgress = viewModel.configHealthProgress.collectAsState().value,
                onCheckConfigHealth = viewModel::onCheckConfigHealth,
                onCheckAllConfigsHealth = viewModel::onCheckAllConfigsHealth,
                onCancelConfigHealthChecks = viewModel::onCancelConfigHealthChecks,
                modifier = contentModifier
            )

            AppRoute.GENERATOR -> GeneratorScreen(
                settings = uiState.settings,
                loadingTarget = uiState.loadingTarget,
                generationStatusText = uiState.generationStatusText,
                hasCachedKeys = uiState.hasCachedKeys,
                cachedKeySource = uiState.cachedKeySource,
                onGenerateClick = viewModel::onGenerateClick,
                onRefreshKeys = viewModel::onRefreshKeys,
                onOpenSettingsFor = viewModel::onOpenSettingsFor,
                onShowHelp = { activeHelpTopic = it },
                protonSessionActive = uiState.protonSessionActive,
                protonSessionExpiresAtMillis = uiState.protonSessionExpiresAtMillis,
                protonServers = uiState.protonServers,
                protonSelectedServerId = uiState.protonSelectedServerId,
                protonSelectedCountry = uiState.protonSelectedCountry,
                protonServersLoading = uiState.protonLoading,
                protonStatusText = uiState.protonStatusText,
                onProviderSelected = viewModel::onProviderSelected,
                onProtonLoadServers = viewModel::onProtonLoadServers,
                onProtonResetAndRefresh = viewModel::onProtonResetAndRefresh,
                onProtonCountrySelected = viewModel::onProtonCountrySelected,
                onProtonServerSelected = viewModel::onProtonServerSelected,
                onProtonPortSelected = viewModel::onProtonPortSelected,
                onProtonVariantSelected = viewModel::onProtonVariantSelected,
                onGenerateProtonClick = viewModel::onGenerateProtonClick,
                modifier = contentModifier
            )

            AppRoute.SETTINGS -> SettingsScreen(
                settings = uiState.settings,
                selectedSection = uiState.selectedSettingsSection,
                customI1Preview = uiState.customI1Preview,
                onSelectSection = viewModel::onSelectSettingsSection,
                onDnsSelected = viewModel::onDnsSelected,
                onServerSelected = viewModel::onServerSelected,
                onJunkPresetSelected = viewModel::onJunkPresetSelected,
                onCustomJunkChanged = viewModel::onCustomJunkChanged,
                onAwg3ModeSelected = viewModel::onAwg3ModeSelected,
                onCustomAwg3Changed = viewModel::onCustomAwg3Changed,
                onCustomDisableCookiesToggled = viewModel::onCustomDisableCookiesToggled,
                onExcludeLanToggled = viewModel::onExcludeLanToggled,
                onSiteToggled = viewModel::onSiteToggled,
                onOpenAppSplitTunnel = { viewModel.navigateTo(AppRoute.APP_SPLIT_TUNNEL) },
                onExcludeRussianApps = viewModel::onExcludeRussianApps,
                onCustomEndpointChanged = viewModel::onCustomEndpointChanged,
                onMtuChanged = viewModel::onMtuChanged,
                onIpv6Toggled = viewModel::onIpv6Toggled,
                onKeepaliveToggled = viewModel::onKeepaliveToggled,
                onKeepaliveSecondsChanged = viewModel::onKeepaliveSecondsChanged,
                onAutoFailoverToggled = viewModel::onAutoFailoverToggled,
                onCustomI1Toggled = viewModel::onCustomI1Toggled,
                onCustomI1DomainChanged = viewModel::onCustomI1DomainChanged,
                onThemeModeChanged = viewModel::onThemeModeChanged,
                onDynamicColorToggled = viewModel::onDynamicColorToggled,
                onResetSettings = viewModel::onResetSettings,
                onOpenUrlFailed = {
                    viewModel.notifyMessage(
                        "Не удалось открыть ссылку: нет подходящего приложения",
                        isError = true
                    )
                },
                onShowHelp = { activeHelpTopic = it },
                modifier = contentModifier
            )

            AppRoute.DIAGNOSTICS -> DiagnosticsScreen(
                report = diagnosticReport,
                vpnStatus = uiState.vpnStatus,
                autoPortPickerState = autoPortPickerState,
                onRunDiagnostics = viewModel::onRunDiagnostics,
                onCopyReport = {
                    val txt = viewModel.buildDiagnosticReportText()
                    onCopyText("GLWARP Диагностика", txt, "Отчёт диагностики скопирован")
                },
                onRerollEndpoint = handleRerollEndpoint,
                onRerollSni = handleRerollSni,
                onCycleJunk = handleCycleJunk,
                onAutoPickPort = handleAutoPickPort,
                onCancelAutoPickPort = viewModel::onCancelAutoPortPicker,
                onOpenSettingsTuner = { viewModel.navigateTo(AppRoute.SETTINGS_TUNER) },
                onShowHelp = { activeHelpTopic = it },
                modifier = contentModifier
            )

            AppRoute.APP_SPLIT_TUNNEL -> AppSplitTunnelScreen(
                appSplitMode = uiState.settings.appSplitMode,
                selectedPackages = uiState.settings.splitAppPackages,
                installedApps = installedApps,
                isLoadingApps = isLoadingApps,
                isVpnConnected = isVpnConnected,
                onModeChanged = viewModel::onAppSplitModeChanged,
                onToggleApp = viewModel::onToggleSplitApp,
                onExcludeRussianApps = viewModel::onExcludeRussianApps,
                onClearAll = viewModel::onClearSplitApps,
                onReconnectVpn = {
                    onEnsureNotificationPermission()
                    viewModel.onReconnectActiveVpn()
                },
                onLoadApps = { viewModel.loadInstalledApps() },
                onShowHelp = { activeHelpTopic = it },
                modifier = contentModifier
            )

            AppRoute.SETTINGS_TUNER -> SettingsTunerScreen(
                state = tunerState,
                onRefreshNetwork = viewModel::onRefreshTunerNetwork,
                onGoalSelected = viewModel::onTunerGoalSelected,
                onModeSelected = viewModel::onTunerModeSelected,
                onAllowLteRelaysChanged = viewModel::onTunerAllowLteRelaysChanged,
                onStartTuning = handleStartTuner,
                onSearchFasterDeep = {
                    onEnsureNotificationPermission()
                    viewModel.onStartDeepSearchFromCurrent()
                },
                onSelectCandidate = { candidate ->
                    onEnsureNotificationPermission()
                    viewModel.onSelectTunerCandidate(candidate)
                },
                onCancelTuning = viewModel::onCancelSettingsTuner,
                onApplyToDefaults = viewModel::onApplyTunerWinnerToDefaults,
                onConnectSavedRecipe = handleConnectSavedRecipe,
                onGoToConnect = { viewModel.onSelectBottomTab(AppRoute.CONNECT) },
                onShowHelp = { activeHelpTopic = it },
                modifier = contentModifier
            )
        }
    }

    if (uiState.pendingWarningTarget != null) {
        ServerWarningDialog(
            onConfirm = viewModel::onConfirmServerWarning,
            onDismiss = viewModel::onDismissServerWarning,
            onOpenUrlFailed = {
                viewModel.notifyMessage(
                    "Не удалось открыть ссылку: нет подходящего приложения",
                    isError = true
                )
            }
        )
    }

    uiState.activeResult?.let { config ->
        ConfigResultSheet(
            config = config,
            isConnectedToThis = isVpnConnected && uiState.vpnStatus.activeConfig?.id == config.id,
            isVpnTransitioning = isVpnTransitioning,
            isDisconnecting = uiState.vpnStatus.state == VpnConnectionState.DISCONNECTING,
            snackbarHostState = sheetSnackbarHostState,
            isSnackbarError = sheetSnackbarIsError,
            onDismiss = viewModel::onDismissResult,
            onConnectClick = handleConnectConfig,
            onShare = onShareConfig,
            onSave = onSaveConfig,
            onCopy = onCopyConfig,
            onCopyWgUri = onCopyWgUri
        )
    }

    activeHelpTopic?.let { topic ->
        HelpBottomSheet(
            topic = topic,
            onDismiss = { activeHelpTopic = null }
        )
    }

    if (showProjectsSheet) {
        ProjectsBottomSheet(
            onDismiss = { showProjectsSheet = false },
            onOpenUrlFailed = {
                viewModel.notifyMessage(
                    "Не удалось открыть ссылку: нет подходящего приложения",
                    isError = true
                )
            }
        )
    }

    if (showImportSheet) {
        ImportConfigSheet(
            onDismiss = { showImportSheet = false },
            onPickFile = {
                showImportSheet = false
                onPickConfigFile()
            },
            onImportText = { raw, name -> viewModel.onImportConfig(raw, name, notifyError = false) }
        )
    }
}

@Composable
private fun ServerWarningDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onOpenUrlFailed: () -> Unit
) {
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Нестандартный сервер")
        },
        text = {
            Column {
                Text(
                    text = "Для работы выбранного сервера требуется предварительная регистрация в Telegram-боте @warp_generator_bot.\n\nПожалуйста, используйте сервер ответственно и не злоупотребляйте трафиком (торренты, массовые загрузки и т.п.).",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.size(10.dp))
                TextButton(
                    onClick = {
                        runCatching { uriHandler.openUri(WARP_BOT_URL) }
                            .onFailure { onOpenUrlFailed() }
                    }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Открыть @warp_generator_bot")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Продолжить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

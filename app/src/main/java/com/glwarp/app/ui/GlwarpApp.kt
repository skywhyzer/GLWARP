package com.glwarp.app.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.glwarp.app.BuildConfig
import com.glwarp.app.model.AppRoute
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.ui.components.ConfigResultSheet
import com.glwarp.app.ui.components.HelpBottomSheet
import com.glwarp.app.ui.components.HelpTopic
import com.glwarp.app.ui.components.ImportConfigSheet
import com.glwarp.app.ui.components.ProjectsBottomSheet
import com.glwarp.app.ui.components.TopBarLogPill
import com.glwarp.app.ui.components.VpnLogBottomSheet
import com.glwarp.app.ui.screens.AppSplitTunnelScreen
import com.glwarp.app.ui.screens.ConnectScreen
import com.glwarp.app.ui.screens.DiagnosticsScreen
import com.glwarp.app.ui.screens.LocationsScreen
import com.glwarp.app.ui.screens.SelfHostedServerScreen
import com.glwarp.app.ui.screens.SettingsScreen
import com.glwarp.app.ui.screens.SettingsTunerScreen
import com.glwarp.app.ui.screens.VlessScreen
import com.glwarp.app.ui.screens.VpsDeployScreen
import com.glwarp.app.ui.screens.WarpScannerScreen
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.v2LocationCardTitle
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.viewmodel.GlwarpUiState
import com.glwarp.app.viewmodel.GlwarpViewModel
import com.glwarp.app.viewmodel.UiEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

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
    onRequestInstallPermission: (Intent) -> Unit = {},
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
    var showDiagnosticsSheet by remember { mutableStateOf(false) }
    var showLogSheet by remember { mutableStateOf(false) }

    val diagnosticReport by viewModel.diagnosticReport.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val isLoadingApps by viewModel.isLoadingApps.collectAsState()
    val autoPortPickerState by viewModel.autoPortPickerState.collectAsState()
    val tunerState by viewModel.tunerState.collectAsState()
    val warpScannerState by viewModel.warpScannerState.collectAsState()
    val vpsDeployState by viewModel.vpsDeployState.collectAsState()
    val selfHostedServerState by viewModel.selfHostedServerState.collectAsState()
    val configHealth by viewModel.configHealth.collectAsState()
    val updateCheckState by viewModel.updateCheckState.collectAsState()
    val updateInstallState by viewModel.updateInstallState.collectAsState()
    val geoIpState by viewModel.geoIpState.collectAsState()
    val vlessState by viewModel.vlessState.collectAsState()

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

                is UiEvent.RequestInstallPermission -> {
                    onRequestInstallPermission(event.intent)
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
    val isOnConnectWithSelfHosted = uiState.currentRoute == AppRoute.CONNECT &&
        (selectedAwgConfig?.provider ?: uiState.settings.provider) == VpnProvider.SELF_HOSTED
    val isOnMyServer = uiState.currentRoute == AppRoute.MY_SERVER

    LaunchedEffect(isOnMyServer, selfHostedServerState.isConfigured) {
        if (isOnMyServer && selfHostedServerState.isConfigured) {
            viewModel.onRefreshSelfHostedStatus(force = false)
        }
    }

    LaunchedEffect(isOnConnectWithSelfHosted, selectedAwgConfig?.id, selfHostedServerState.isConfigured) {
        if (isOnConnectWithSelfHosted && selfHostedServerState.isConfigured) {
            viewModel.onRefreshSelfHostedStatus(force = false)
        }
    }

    val isVpnConnected = uiState.vpnStatus.state == VpnConnectionState.CONNECTED
    val isVpnTransitioning = uiState.vpnStatus.state == VpnConnectionState.CONNECTING ||
        uiState.vpnStatus.state == VpnConnectionState.DISCONNECTING
    val isRootBottomTab = uiState.currentRoute == AppRoute.CONNECT ||
        uiState.currentRoute == AppRoute.MY_SERVER ||
        uiState.currentRoute == AppRoute.CONFIGS ||
        uiState.currentRoute == AppRoute.SETTINGS

    val heartTint by animateColorAsState(
        targetValue = if (isVpnConnected) GlwarpTheme.colors.danger else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "topBarHeartTint"
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = {
                    if (uiState.canNavigateBack && !isRootBottomTab) {
                        IconButton(onClick = viewModel::onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад"
                            )
                        }
                    } else if (uiState.currentRoute == AppRoute.CONNECT) {
                        IconButton(onClick = { showProjectsSheet = true }) {
                            Icon(
                                imageVector = if (isVpnConnected) {
                                    Icons.Rounded.Favorite
                                } else {
                                    Icons.Rounded.FavoriteBorder
                                },
                                contentDescription = "Наши проекты",
                                tint = heartTint
                            )
                        }
                    }
                },
                title = {
                    if (uiState.currentRoute == AppRoute.CONNECT) {
                        TopBarLogPill(
                            vpnLogsFlow = viewModel.vpnLogs,
                            onClick = { showLogSheet = true }
                        )
                    } else {
                        val titleText = when (uiState.currentRoute) {
                            AppRoute.CONNECT -> "GLWARP"
                            AppRoute.MY_SERVER -> "Мой сервер"
                            AppRoute.CONFIGS, AppRoute.GENERATOR -> "Локации"
                            AppRoute.SETTINGS -> "Настройки"
                            AppRoute.DIAGNOSTICS -> "Диагностика"
                            AppRoute.APP_SPLIT_TUNNEL -> "Приложения для VPN"
                            AppRoute.SETTINGS_TUNER -> "Подбор настроек"
                            AppRoute.WARP_SCANNER -> "Сканер WARP"
                            AppRoute.VPS_DEPLOY -> "Свой сервер (VPS)"
                            AppRoute.VLESS -> "VLESS · Каскад"
                        }
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                },
                actions = {
                    if (uiState.currentRoute == AppRoute.CONNECT) {
                        IconButton(onClick = { showDiagnosticsSheet = true }) {
                            Icon(
                                imageVector = Icons.Rounded.HealthAndSafety,
                                contentDescription = "Диагностика"
                            )
                        }
                    } else if (uiState.currentRoute == AppRoute.MY_SERVER && selfHostedServerState.isConfigured) {
                        IconButton(
                            onClick = { viewModel.onRefreshSelfHostedStatus(force = true) },
                            enabled = !selfHostedServerState.isLoading && !selfHostedServerState.isMutating
                        ) {
                            if (selfHostedServerState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Обновить"
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            Column {
                HorizontalDivider(
                    thickness = 0.6.dp,
                    color = GlwarpTheme.colors.divider
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp
                ) {
                    val navItemColors = NavigationBarItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NavigationBarItem(
                        selected = uiState.activeBottomTab == AppRoute.CONNECT,
                        onClick = { viewModel.onSelectBottomTab(AppRoute.CONNECT) },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null
                            )
                        },
                        label = { Text("Подключение") },
                        colors = navItemColors
                    )
                    NavigationBarItem(
                        selected = uiState.activeBottomTab == AppRoute.MY_SERVER,
                        onClick = { viewModel.onSelectBottomTab(AppRoute.MY_SERVER) },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null
                            )
                        },
                        label = { Text("Сервер") },
                        colors = navItemColors
                    )
                    NavigationBarItem(
                        selected = uiState.activeBottomTab == AppRoute.CONFIGS,
                        onClick = { viewModel.onSelectBottomTab(AppRoute.CONFIGS) },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null
                            )
                        },
                        label = { Text("Локации") },
                        colors = navItemColors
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
                        label = { Text("Настройки") },
                        colors = navItemColors
                    )
                }
            }
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = if (lastSnackbarIsError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (lastSnackbarIsError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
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
                defaultProtonLabel = remember(uiState.history) {
                    uiState.history.firstOrNull {
                        it.provider == VpnProvider.PROTON_VPN && it.target.supportsBuiltInVpn
                    }?.v2LocationCardTitle()
                },
                defaultSelfHostedLabel = remember(uiState.history) {
                    uiState.history.firstOrNull {
                        it.provider == VpnProvider.SELF_HOSTED && it.target.supportsBuiltInVpn
                    }?.v2LocationCardTitle()
                },
                settings = uiState.settings,
                diagnosticReport = diagnosticReport,
                autoPortPickerState = autoPortPickerState,
                showDiagnosticsSheet = showDiagnosticsSheet,
                onShowDiagnosticsSheetChange = { showDiagnosticsSheet = it },
                onToggleConnect = handleToggleQuickConnect,
                onSelectWarpProvider = {
                    onEnsureNotificationPermission()
                    viewModel.onSelectWarpProvider()
                },
                onSelectProtonProvider = {
                    onEnsureNotificationPermission()
                    viewModel.onSelectProtonProvider()
                },
                onSelectSelfHostedProvider = {
                    onEnsureNotificationPermission()
                    viewModel.onSelectSelfHostedProvider()
                },
                onOpenVless = viewModel::onOpenVless,
                vlessSummaryLabel = remember(vlessState.selectedNode, vlessState.cascadeMode) {
                    vlessState.selectedNode?.let { node ->
                        "${vlessState.cascadeMode.shortLabel} · ${node.name}"
                    }
                },
                onOpenVpsDeploy = viewModel::onOpenVpsDeploy,
                selfHostedServerState = selfHostedServerState,
                onOpenMyServer = { tab -> viewModel.onOpenMyServer(tab) },
                onImportProfile = { showImportSheet = true },
                onRunDiagnostics = viewModel::onRunDiagnostics,
                onStartAutoRecovery = handleAutoPickPort,
                onCancelAutoRecovery = viewModel::onCancelAutoPortPicker,
                onOpenFullDiagnostics = { viewModel.navigateTo(AppRoute.DIAGNOSTICS) },
                onOpenWarpScanner = viewModel::onOpenWarpScanner,
                onApplyQuickJunk = { preset, jc, jmin, jmax ->
                    onEnsureNotificationPermission()
                    viewModel.onApplyQuickJunk(preset, jc, jmin, jmax)
                },
                onCycleJunk = handleCycleJunk,
                onApplyQuickPort = { input ->
                    onEnsureNotificationPermission()
                    viewModel.onApplyQuickPort(input)
                },
                onRerollEndpoint = handleRerollEndpoint,
                onApplyQuickSni = { domain ->
                    onEnsureNotificationPermission()
                    viewModel.onApplyQuickSni(domain)
                },
                onRerollSni = handleRerollSni,
                modifier = contentModifier
            )

            AppRoute.MY_SERVER -> SelfHostedServerScreen(
                state = selfHostedServerState,
                onSelectTab = viewModel::onSelectSelfHostedTab,
                onRefresh = { viewModel.onRefreshSelfHostedStatus(force = true) },
                onSaveApiConfig = viewModel::onSaveSelfHostedApiConfig,
                onClearApiConfig = viewModel::onClearSelfHostedApiConfig,
                onSetMonthlyLimit = viewModel::onSetSelfHostedMonthlyLimit,
                onCreateClient = viewModel::onCreateSelfHostedClient,
                onClearCreatedClient = viewModel::onClearLastCreatedSelfHostedClient,
                onImportCreatedClient = viewModel::onImportCreatedSelfHostedClient,
                onCopyText = onCopyText,
                onShareConf = { fileName, conf ->
                    onShareConfig(
                        GeneratedConfig(
                            id = "share-${UUID.randomUUID()}",
                            fileName = fileName,
                            content = conf,
                            target = GeneratorTarget.IMPORTED,
                            createdAtMillis = System.currentTimeMillis(),
                            summary = "Свой сервер · $fileName",
                            provider = VpnProvider.SELF_HOSTED
                        )
                    )
                },
                onRenamePeer = viewModel::onRenameSelfHostedPeer,
                onDeletePeer = viewModel::onDeleteSelfHostedPeer,
                onRotatePort = viewModel::onRotateSelfHostedPort,
                onOpenServerDiagnostics = {
                    viewModel.navigateTo(AppRoute.DIAGNOSTICS)
                    viewModel.onRunDiagnostics()
                },
                onOpenVpsDeploy = viewModel::onOpenVpsDeploy,
                onCheckAiProxy = { viewModel.onCheckServerAiProxy(silent = false) },
                onInstallAiProxy = viewModel::onInstallServerAiProxy,
                onToggleAiProxy = viewModel::onToggleServerAiProxy,
                onUpdateAiProxyConfig = viewModel::onUpdateServerAiProxyConfig,
                onRotateAiProxyIp = viewModel::onRotateServerAiProxyIp,
                onDismissAiProxyError = viewModel::onDismissSelfHostedAiProxyError,
                onStartServerApiUpdate = viewModel::onStartServerApiUpdate,
                onCancelServerApiUpdate = viewModel::onCancelServerApiUpdate,
                onResetServerApiUpdate = viewModel::onResetServerApiUpdate,
                modifier = contentModifier
            )

            AppRoute.CONFIGS, AppRoute.GENERATOR -> LocationsScreen(
                settings = uiState.settings,
                history = uiState.history,
                vpnStatus = uiState.vpnStatus,
                loadingTarget = uiState.loadingTarget,
                generationStatusText = uiState.generationStatusText,
                autoPortPickerState = autoPortPickerState,
                configHealth = configHealth,
                protonSessionActive = uiState.protonSessionActive,
                protonSessionExpiresAtMillis = uiState.protonSessionExpiresAtMillis,
                protonServers = uiState.protonServers,
                protonSelectedServerId = uiState.protonSelectedServerId,
                protonServersLoading = uiState.protonLoading,
                protonStatusText = uiState.protonStatusText,
                onProviderSelected = viewModel::onProviderSelected,
                onSelectConfig = viewModel::onSelectConfig,
                onConnectConfig = handleConnectConfig,
                onOpenConfigDetails = viewModel::onOpenHistoryItem,
                onRenameConfig = viewModel::onRenameConfig,
                onDeleteConfig = viewModel::onDeleteHistoryItem,
                onGenerateWarpWithPreset = { preset, autoPickAndVerify ->
                    if (autoPickAndVerify) {
                        onEnsureNotificationPermission()
                    }
                    viewModel.onGenerateWarpWithPreset(preset, autoPickAndVerify)
                },
                onMaskVariantSelected = viewModel::onQuickConnectVariantSelected,
                onImportConfigClick = { showImportSheet = true },
                onCancelAutoPickWarp = viewModel::onCancelAutoPortPicker,
                onProtonLoadServers = viewModel::onProtonLoadServers,
                onProtonResetAndRefresh = viewModel::onProtonResetAndRefresh,
                onProtonServerSelected = viewModel::onProtonServerSelected,
                onGenerateAndConnectProton = {
                    onEnsureNotificationPermission()
                    viewModel.onGenerateAndConnectProton()
                },
                onOpenVpsDeploy = viewModel::onOpenVpsDeploy,
                selfHostedServerState = selfHostedServerState,
                onOpenMyServer = { tab -> viewModel.onOpenMyServer(tab) },
                modifier = contentModifier
            )

            AppRoute.SETTINGS -> SettingsScreen(
                settings = uiState.settings,
                isProtonActive = selectedAwgConfig?.provider == VpnProvider.PROTON_VPN,
                appVersionName = BuildConfig.VERSION_NAME,
                updateCheckState = updateCheckState,
                updateInstallState = updateInstallState,
                onCheckForUpdates = viewModel::onCheckForUpdates,
                onDownloadAndInstallUpdate = viewModel::onDownloadAndInstallUpdate,
                onCancelUpdateDownload = viewModel::onCancelUpdateDownload,
                onInstallDownloadedUpdate = viewModel::onInstallDownloadedUpdate,
                onAppSplitModeChanged = viewModel::onAppSplitModeChanged,
                geoIpState = geoIpState,
                onGeoIpBypassModeChanged = viewModel::onGeoIpBypassModeChanged,
                onRefreshGeoIpDatabase = viewModel::onRefreshGeoIpDatabase,
                onApplyPopularAppsPreset = viewModel::onApplyPopularAppsPreset,
                onExcludeRussianApps = viewModel::onExcludeRussianApps,
                onOpenAppSplitTunnel = { viewModel.navigateTo(AppRoute.APP_SPLIT_TUNNEL) },
                onAwg3ModeSelected = viewModel::onAwg3ModeSelected,
                onMaskVariantSelected = viewModel::onQuickConnectVariantSelected,
                onJunkPresetSelected = viewModel::onJunkPresetSelected,
                onCustomJunkChanged = viewModel::onCustomJunkChanged,
                onCustomAwg3Changed = viewModel::onCustomAwg3Changed,
                onCustomDisableCookiesToggled = viewModel::onCustomDisableCookiesToggled,
                onCustomI1Toggled = viewModel::onCustomI1Toggled,
                onCustomI1DomainChanged = viewModel::onCustomI1DomainChanged,
                onDnsSelected = viewModel::onDnsSelected,
                onCustomDnsChanged = viewModel::onCustomDnsChanged,
                onApplyDnsToCurrentProfile = {
                    onEnsureNotificationPermission()
                    viewModel.onApplyDnsToCurrentProfile()
                },
                onMtuChanged = viewModel::onMtuChanged,
                onIpv6Toggled = viewModel::onIpv6Toggled,
                onKeepaliveToggled = viewModel::onKeepaliveToggled,
                onKeepaliveSecondsChanged = viewModel::onKeepaliveSecondsChanged,
                onExcludeLanToggled = viewModel::onExcludeLanToggled,
                onAutoFailoverToggled = viewModel::onAutoFailoverToggled,
                onAutoStartOnBootToggled = viewModel::onAutoStartOnBootToggled,
                onCustomEndpointChanged = viewModel::onCustomEndpointChanged,
                onThemeModeChanged = viewModel::onThemeModeChanged,
                onDynamicColorToggled = viewModel::onDynamicColorToggled,
                onOpenProjectsSheet = { showProjectsSheet = true },
                onExportDiagnosticLogs = {
                    val txt = viewModel.buildDiagnosticReportText()
                    onCopyText("GLWARP Диагностика", txt, "Отчёт диагностики скопирован")
                },
                onResetSettings = viewModel::onResetSettings,
                selfHostedServerState = selfHostedServerState,
                onOpenMyServer = { tab -> viewModel.onOpenMyServer(tab) },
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
                onOpenWarpScanner = viewModel::onOpenWarpScanner,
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

            AppRoute.WARP_SCANNER -> WarpScannerScreen(
                state = warpScannerState,
                vpnStatus = uiState.vpnStatus,
                currentWarpEndpoint = (uiState.vpnStatus.activeConfig
                    ?.takeIf { it.provider == VpnProvider.CLOUDFLARE_WARP }
                    ?: selectedAwgConfig?.takeIf { it.provider == VpnProvider.CLOUDFLARE_WARP })
                    ?.extractEndpoint(),
                onModeSelected = viewModel::onWarpScanModeSelected,
                onAwgMaskToggled = viewModel::onWarpScanAwgMaskToggled,
                onStartScan = viewModel::onStartWarpScan,
                onCancelScan = viewModel::onCancelWarpScan,
                onDisconnectVpn = viewModel::onDisconnectVpn,
                onApplyEndpoint = { result ->
                    onEnsureNotificationPermission()
                    viewModel.onApplyScannedEndpoint(result)
                },
                onCopyEndpoint = { endpoint ->
                    onCopyText("WARP Endpoint", endpoint, "Скопировано: $endpoint")
                },
                onSaveTopToMemory = viewModel::onSaveScannedEndpointsToMemory,
                onShowHelp = { activeHelpTopic = it },
                modifier = contentModifier
            )

            AppRoute.VPS_DEPLOY -> VpsDeployScreen(
                deployState = vpsDeployState,
                selfHostedServerState = selfHostedServerState,
                onStartDeploy = viewModel::onStartVpsDeploy,
                onCancelDeploy = viewModel::onCancelVpsDeploy,
                onResetDeploy = viewModel::onResetVpsDeploy,
                onCopyCommand = { cmd ->
                    onCopyText("Команда установки AWG 3.1", cmd, "Команда скопирована")
                },
                onCopyLog = { logText ->
                    onCopyText("Лог установки VPS", logText, "Лог скопирован")
                },
                onImportConfig = { showImportSheet = true },
                onConnectDeployed = { cfg ->
                    onEnsureNotificationPermission()
                    viewModel.onConnectDeployedVps(cfg)
                },
                onShowConfig = viewModel::onOpenHistoryItem,
                onInstallAiProxyAfterDeploy = { country ->
                    viewModel.onInstallServerAiProxy(country = country)
                },
                onOpenMyServer = { viewModel.onOpenMyServer(null) },
                modifier = contentModifier
            )

            AppRoute.VLESS -> VlessScreen(
                state = vlessState,
                vpnStatus = uiState.vpnStatus,
                warpProfiles = remember(uiState.history) {
                    uiState.history.filter { it.provider == VpnProvider.CLOUDFLARE_WARP }
                },
                onAddSubscriptionOrLinks = viewModel::onAddVlessSubscriptionOrLinks,
                onRefreshSubscription = viewModel::onRefreshVlessSubscription,
                onDeleteSubscription = viewModel::onDeleteVlessSubscription,
                onSelectNode = viewModel::onSelectVlessNode,
                onSetCascadeMode = viewModel::onSetVlessCascadeMode,
                onSelectWarpBridge = viewModel::onSetVlessWarpBridgeConfig,
                onTestNode = viewModel::onTestVlessNode,
                onTestAllNodes = viewModel::onTestAllVlessNodes,
                onConnectVless = { nodeId ->
                    onEnsureNotificationPermission()
                    viewModel.onConnectVless(nodeId)
                },
                onDisconnectVpn = viewModel::onDisconnectVpn,
                modifier = contentModifier
            )
        }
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
            onCopyWgUri = onCopyWgUri,
            onRename = { target, newName -> viewModel.onRenameConfig(target.id, newName) }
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

    if (showLogSheet) {
        VpnLogBottomSheet(
            vpnLogsFlow = viewModel.vpnLogs,
            onFormatExport = viewModel::formatVpnLogsForExport,
            onClear = viewModel::onClearVpnLogs,
            onCopied = {
                viewModel.notifyMessage("Журнал скопирован в буфер обмена")
            },
            onDismiss = { showLogSheet = false }
        )
    }
}

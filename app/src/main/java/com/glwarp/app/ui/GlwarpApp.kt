package com.glwarp.app.ui

import android.content.Intent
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.ui.components.ConfigResultSheet
import com.glwarp.app.ui.screens.GeneratorScreen
import com.glwarp.app.ui.screens.HistoryScreen
import com.glwarp.app.ui.screens.SettingsScreen
import com.glwarp.app.viewmodel.GlwarpUiState
import com.glwarp.app.viewmodel.GlwarpViewModel
import com.glwarp.app.viewmodel.UiEvent

private const val WARP_BOT_URL = "https://t.me/warp_generator_bot?start=user_cabinet"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlwarpApp(
    uiState: GlwarpUiState,
    viewModel: GlwarpViewModel,
    onCopyConfig: (GeneratedConfig) -> Unit,
    onSaveConfig: (GeneratedConfig) -> Unit,
    onShareConfig: (GeneratedConfig) -> Unit,
    onRequestVpnPermission: (Intent) -> Unit,
    onEnsureNotificationPermission: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var lastSnackbarIsError by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowSnackbar -> {
                    lastSnackbarIsError = event.isError
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        message = event.message,
                        duration = SnackbarDuration.Short
                    )
                }

                is UiEvent.RequestVpnPermission -> {
                    onRequestVpnPermission(event.intent)
                }
            }
        }
    }

    val handleConnectConfig: (GeneratedConfig) -> Unit = { config ->
        if (uiState.vpnStatus.activeConfig?.id == config.id &&
            uiState.vpnStatus.state == VpnConnectionState.CONNECTED
        ) {
            viewModel.onDisconnectVpn()
        } else {
            onEnsureNotificationPermission()
            viewModel.onConnectConfig(config)
        }
    }

    val handleToggleQuickConnect: () -> Unit = {
        if (uiState.vpnStatus.state != VpnConnectionState.CONNECTED) {
            onEnsureNotificationPermission()
        }
        viewModel.onToggleQuickConnect()
    }

    val handleRerollEndpoint: () -> Unit = {
        onEnsureNotificationPermission()
        viewModel.onRerollEndpointAndReconnect()
    }

    val handleCycleJunk: () -> Unit = {
        onEnsureNotificationPermission()
        viewModel.onCycleJunkAndReconnect()
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "GLWARP",
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (uiState.vpnStatus.state == VpnConnectionState.CONNECTED) {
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
                                text = "AWG + WARP",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::onRefreshKeys) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Обновить ключи"
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = uiState.selectedTab == 0,
                    onClick = { viewModel.onSelectTab(0) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null
                        )
                    },
                    label = { Text("Генератор") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == 1,
                    onClick = { viewModel.onSelectTab(1) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null
                        )
                    },
                    label = { Text("Настройки") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == 2,
                    onClick = { viewModel.onSelectTab(2) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null
                        )
                    },
                    label = { Text("История") }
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

        when (uiState.selectedTab) {
            0 -> GeneratorScreen(
                settings = uiState.settings,
                loadingTarget = uiState.loadingTarget,
                hasCachedKeys = uiState.hasCachedKeys,
                vpnStatus = uiState.vpnStatus,
                onQuickConnectVariantSelected = viewModel::onQuickConnectVariantSelected,
                onToggleQuickConnect = handleToggleQuickConnect,
                onRerollEndpointAndReconnect = handleRerollEndpoint,
                onCycleJunkAndReconnect = handleCycleJunk,
                onGenerateClick = viewModel::onGenerateClick,
                onOpenSettingsFor = viewModel::onOpenSettingsFor,
                modifier = contentModifier
            )

            1 -> SettingsScreen(
                settings = uiState.settings,
                selectedSection = uiState.selectedSettingsSection,
                customI1Preview = uiState.customI1Preview,
                onSelectSection = viewModel::onSelectSettingsSection,
                onDnsSelected = viewModel::onDnsSelected,
                onServerSelected = viewModel::onServerSelected,
                onJunkPresetSelected = viewModel::onJunkPresetSelected,
                onCustomJunkChanged = viewModel::onCustomJunkChanged,
                onExcludeLanToggled = viewModel::onExcludeLanToggled,
                onSiteToggled = viewModel::onSiteToggled,
                onCustomEndpointChanged = viewModel::onCustomEndpointChanged,
                onMtuChanged = viewModel::onMtuChanged,
                onIpv6Toggled = viewModel::onIpv6Toggled,
                onKeepaliveToggled = viewModel::onKeepaliveToggled,
                onKeepaliveSecondsChanged = viewModel::onKeepaliveSecondsChanged,
                onCustomI1Toggled = viewModel::onCustomI1Toggled,
                onCustomI1DomainChanged = viewModel::onCustomI1DomainChanged,
                onAwg3Toggled = viewModel::onAwg3Toggled,
                onAwg3ParamsChanged = viewModel::onAwg3ParamsChanged,
                onRandomizeAwg3 = viewModel::onRandomizeAwg3,
                onApplyChatAwg3Preset = viewModel::onApplyChatAwg3Preset,
                onAwg31Toggled = viewModel::onAwg31Toggled,
                onAwg31RandomTrailersToggled = viewModel::onAwg31RandomTrailersToggled,
                onAwg31DisableCookiesToggled = viewModel::onAwg31DisableCookiesToggled,
                onClashForeignServersToggled = viewModel::onClashForeignServersToggled,
                onClashCombineMasqueToggled = viewModel::onClashCombineMasqueToggled,
                onClashMtuChanged = viewModel::onClashMtuChanged,
                onClashAwg3Toggled = viewModel::onClashAwg3Toggled,
                onClashAwg3ParamsChanged = viewModel::onClashAwg3ParamsChanged,
                onRandomizeClashAwg3 = viewModel::onRandomizeClashAwg3,
                onApplyChatClashAwg3Preset = viewModel::onApplyChatClashAwg3Preset,
                onClashAwg31Toggled = viewModel::onClashAwg31Toggled,
                onClashAwg31RandomTrailersToggled = viewModel::onClashAwg31RandomTrailersToggled,
                onClashAwg31DisableCookiesToggled = viewModel::onClashAwg31DisableCookiesToggled,
                onThemeModeChanged = viewModel::onThemeModeChanged,
                onDynamicColorToggled = viewModel::onDynamicColorToggled,
                onResetSettings = viewModel::onResetSettings,
                modifier = contentModifier
            )

            else -> HistoryScreen(
                history = uiState.history,
                vpnStatus = uiState.vpnStatus,
                onOpenItem = viewModel::onOpenHistoryItem,
                onConnectClick = handleConnectConfig,
                onShareItem = onShareConfig,
                onCopyItem = onCopyConfig,
                onDeleteItem = viewModel::onDeleteHistoryItem,
                onClearAll = viewModel::onClearHistory,
                modifier = contentModifier
            )
        }
    }

    if (uiState.pendingWarningTarget != null) {
        ServerWarningDialog(
            onConfirm = viewModel::onConfirmServerWarning,
            onDismiss = viewModel::onDismissServerWarning
        )
    }

    uiState.activeResult?.let { config ->
        ConfigResultSheet(
            config = config,
            vpnStatus = uiState.vpnStatus,
            onDismiss = viewModel::onDismissResult,
            onConnectClick = handleConnectConfig,
            onShare = onShareConfig,
            onSave = onSaveConfig,
            onCopy = onCopyConfig
        )
    }
}

@Composable
private fun ServerWarningDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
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
                    onClick = { uriHandler.openUri(WARP_BOT_URL) }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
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

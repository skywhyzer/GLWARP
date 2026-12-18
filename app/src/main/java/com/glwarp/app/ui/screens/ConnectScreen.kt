package com.glwarp.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.AutoPortPickerState
import com.glwarp.app.model.ConfigHealthCheckProgress
import com.glwarp.app.model.ConfigHealthState
import com.glwarp.app.model.ConfigHealthStatus
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.TunnelVerificationState
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.formatAddedDateTime
import com.glwarp.app.model.resolveSniDomain
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic
import com.glwarp.app.vpn.AwgConfigSanitizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

@Composable
fun ConnectScreen(
    vpnStatus: VpnStatus,
    trafficStatsFlow: StateFlow<VpnTrafficStats>,
    selectedConfig: GeneratedConfig?,
    history: List<GeneratedConfig>,
    settings: GeneratorSettings,
    autoPortPickerState: AutoPortPickerState = AutoPortPickerState(),
    onToggleConnect: () -> Unit,
    onSelectConfig: (GeneratedConfig) -> Unit,
    onConnectConfig: (GeneratedConfig) -> Unit,
    onRerollEndpoint: () -> Unit,
    onRerollSni: () -> Unit = {},
    onCycleJunk: () -> Unit,
    onAutoPickPort: () -> Unit = {},
    onCancelAutoPickPort: () -> Unit = {},
    onOpenMyConfigs: () -> Unit,
    onOpenGenerator: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppSplitTunnel: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSettingsTuner: () -> Unit = {},
    onShowHelp: (HelpTopic) -> Unit,
    configHealth: Map<String, ConfigHealthStatus> = emptyMap(),
    healthProgress: ConfigHealthCheckProgress = ConfigHealthCheckProgress(),
    onCheckConfigHealth: (GeneratedConfig) -> Unit = {},
    onCheckAllConfigsHealth: () -> Unit = {},
    onCancelConfigHealthChecks: () -> Unit = {},
    onRetryOriginalConfig: () -> Unit = {},
    onDismissFallbackNotice: () -> Unit = {},
    onOpenSettingsFor: (SettingsSection) -> Unit = {},
    onCopyText: (String) -> Unit = {},
    onRotatePort: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val connectedAccent = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val connectedOnAccent = if (isDark) Color(0xFF052E16) else Color.White

    val isConnected = vpnStatus.state == VpnConnectionState.CONNECTED
    val isDisconnected = vpnStatus.state == VpnConnectionState.DISCONNECTED
    val isError = vpnStatus.state == VpnConnectionState.ERROR
    val isTransitioning = vpnStatus.state == VpnConnectionState.CONNECTING ||
        vpnStatus.state == VpnConnectionState.DISCONNECTING

    var showProfilePicker by remember { mutableStateOf(false) }

    val rememberedConfigEndpoint = remember(selectedConfig?.id, selectedConfig?.content) {
        selectedConfig?.extractEndpoint()
    }
    val activeEndpointLabel = vpnStatus.endpoint.ifBlank {
        rememberedConfigEndpoint ?: settings.server.label
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ConnectHeroSection(
            vpnStatus = vpnStatus,
            selectedConfig = selectedConfig,
            activeEndpointLabel = activeEndpointLabel,
            connectedAccent = connectedAccent,
            connectedOnAccent = connectedOnAccent,
            isTransitioning = isTransitioning,
            onToggleConnect = onToggleConnect
        )

        AnimatedVisibility(visible = vpnStatus.fallbackFromConfigName != null) {
            FallbackNoticeCard(
                fallbackFromName = vpnStatus.fallbackFromConfigName.orEmpty(),
                fallbackReason = vpnStatus.fallbackReason,
                activeConfigName = vpnStatus.activeConfig?.fileName,
                onRetryOriginalConfig = onRetryOriginalConfig,
                onDismissFallbackNotice = onDismissFallbackNotice
            )
        }

        val recoveryStep = vpnStatus.recoveryStepText
        if (!recoveryStep.isNullOrBlank() &&
            (vpnStatus.verificationState == TunnelVerificationState.RECOVERING ||
                vpnStatus.verificationState == TunnelVerificationState.CHECKING)
        ) {
            RecoveryStepRow(text = recoveryStep)
        }

        ActiveProfileCard(
            selectedConfig = selectedConfig,
            settings = settings,
            endpointLabel = activeEndpointLabel,
            healthStatus = selectedConfig?.let { configHealth[it.id] },
            onOpenPicker = { showProfilePicker = true },
            onOpenGenerator = onOpenGenerator,
            onOpenAppSplitTunnel = onOpenAppSplitTunnel,
            onOpenSettingsFor = onOpenSettingsFor,
            onRerollSni = onRerollSni,
            onCopyText = onCopyText,
            onRotatePort = onRotatePort
        )

        AnimatedVisibility(visible = autoPortPickerState.isRunning) {
            AutoPortPickerCard(
                state = autoPortPickerState,
                onCancel = onCancelAutoPickPort
            )
        }

        AnimatedVisibility(visible = isDisconnected) {
            QuickActionsCard(
                selectedConfig = selectedConfig,
                autoPickRunning = autoPortPickerState.isRunning,
                onAutoPickPort = onAutoPickPort,
                onOpenSettingsTuner = onOpenSettingsTuner,
                onOpenSettings = onOpenSettings,
                onOpenAppSplitTunnel = onOpenAppSplitTunnel,
                onOpenDiagnostics = onOpenDiagnostics,
                onOpenMyConfigs = onOpenMyConfigs,
                onShowHelp = { onShowHelp(GlwarpHelpTopics.connectOverview) }
            )
        }

        AnimatedVisibility(visible = isConnected) {
            VpnLiveStatsCard(
                trafficStatsFlow = trafficStatsFlow,
                connectedSinceMillis = vpnStatus.connectedSinceMillis,
                strippedAwg3Notice = vpnStatus.strippedAwg3Notice,
                connectedAccent = connectedAccent,
                onShowHandshakeHelp = { onShowHelp(GlwarpHelpTopics.connectHandshake) }
            )
        }

        AnimatedVisibility(visible = isConnected || isError) {
            QuickRecoveryCard(
                isTransitioning = isTransitioning,
                autoPickRunning = autoPortPickerState.isRunning,
                onAutoPickPort = onAutoPickPort,
                onOpenSettingsTuner = onOpenSettingsTuner,
                onRerollEndpoint = onRerollEndpoint,
                onRerollSni = onRerollSni,
                onCycleJunk = onCycleJunk,
                onOpenDiagnostics = onOpenDiagnostics,
                onShowHelp = { onShowHelp(GlwarpHelpTopics.connectRecovery) }
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
    }

    if (showProfilePicker) {
        ProfilePickerSheet(
            history = history,
            activeConfigId = vpnStatus.activeConfig?.id,
            selectedConfigId = selectedConfig?.id,
            isConnected = isConnected,
            isTransitioning = isTransitioning,
            connectedAccent = connectedAccent,
            onSelectProfile = { item ->
                if (isConnected) {
                    onConnectConfig(item)
                } else {
                    onSelectConfig(item)
                }
                showProfilePicker = false
            },
            configHealth = configHealth,
            healthProgress = healthProgress,
            onCheckConfigHealth = onCheckConfigHealth,
            onCheckAllConfigsHealth = onCheckAllConfigsHealth,
            onCancelConfigHealthChecks = onCancelConfigHealthChecks,
            onOpenGenerator = {
                showProfilePicker = false
                onOpenGenerator()
            },
            onOpenMyConfigs = {
                showProfilePicker = false
                onOpenMyConfigs()
            },
            onDismiss = { showProfilePicker = false }
        )
    }
}

@Composable
private fun ConnectHeroSection(
    vpnStatus: VpnStatus,
    selectedConfig: GeneratedConfig?,
    activeEndpointLabel: String,
    connectedAccent: Color,
    connectedOnAccent: Color,
    isTransitioning: Boolean,
    onToggleConnect: () -> Unit
) {
    val isConnected = vpnStatus.state == VpnConnectionState.CONNECTED
    val isError = vpnStatus.state == VpnConnectionState.ERROR
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val warningAmber = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
    val warningOnAmber = if (isDark) Color(0xFF2B1700) else Color.White

    val targetContainerColor = when (vpnStatus.state) {
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHigh
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> MaterialTheme.colorScheme.tertiaryContainer
        VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> connectedAccent
            TunnelVerificationState.CHECKING,
            TunnelVerificationState.RECOVERING,
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> warningAmber
            TunnelVerificationState.NO_TRAFFIC -> MaterialTheme.colorScheme.errorContainer
        }
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.errorContainer
    }
    val targetIconColor = when (vpnStatus.state) {
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.primary
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> MaterialTheme.colorScheme.onTertiaryContainer
        VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> connectedOnAccent
            TunnelVerificationState.CHECKING,
            TunnelVerificationState.RECOVERING,
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> warningOnAmber
            TunnelVerificationState.NO_TRAFFIC -> MaterialTheme.colorScheme.error
        }
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.error
    }
    val targetHaloColor = when (vpnStatus.state) {
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.primary
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> MaterialTheme.colorScheme.tertiary
        VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> connectedAccent
            TunnelVerificationState.CHECKING,
            TunnelVerificationState.RECOVERING,
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> warningAmber
            TunnelVerificationState.NO_TRAFFIC -> MaterialTheme.colorScheme.error
        }
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.error
    }
    val targetOuterHaloSize = when (vpnStatus.state) {
        VpnConnectionState.DISCONNECTED -> 144.dp
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> 154.dp
        VpnConnectionState.CONNECTED -> 158.dp
        VpnConnectionState.ERROR -> 150.dp
    }
    val targetInnerHaloSize = when (vpnStatus.state) {
        VpnConnectionState.DISCONNECTED -> 132.dp
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> 138.dp
        VpnConnectionState.CONNECTED -> 142.dp
        VpnConnectionState.ERROR -> 136.dp
    }

    val buttonContainerColor by animateColorAsState(
        targetValue = targetContainerColor,
        label = "connectPowerContainer"
    )
    val buttonIconColor by animateColorAsState(
        targetValue = targetIconColor,
        label = "connectPowerIcon"
    )
    val haloColor by animateColorAsState(
        targetValue = targetHaloColor,
        label = "connectHeroHaloColor"
    )
    val outerHaloSize by animateDpAsState(
        targetValue = targetOuterHaloSize,
        label = "connectHeroOuterHaloSize"
    )
    val innerHaloSize by animateDpAsState(
        targetValue = targetInnerHaloSize,
        label = "connectHeroInnerHaloSize"
    )

    val statusTitle = when (vpnStatus.state) {
        VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> "Подключено"
            TunnelVerificationState.CHECKING -> "Проверка канала…"
            TunnelVerificationState.RECOVERING -> "Поиск рабочего канала…"
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> "Нет доступа к Telegram"
            TunnelVerificationState.NO_TRAFFIC -> "Нет трафика"
        }
        VpnConnectionState.CONNECTING -> "Подключение…"
        VpnConnectionState.DISCONNECTING -> "Отключение…"
        VpnConnectionState.ERROR -> "Ошибка подключения"
        VpnConnectionState.DISCONNECTED -> "Отключено"
    }

    val statusSubtitle = when (vpnStatus.state) {
        VpnConnectionState.ERROR -> vpnStatus.errorMessage?.takeIf { it.isNotBlank() }
            ?: "Не удалось установить туннель"
        VpnConnectionState.CONNECTED,
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> activeEndpointLabel
        VpnConnectionState.DISCONNECTED -> {
            if (selectedConfig == null) {
                "Нажмите, чтобы создать профиль и подключиться"
            } else {
                "Нажмите для подключения"
            }
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier.size(160.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(outerHaloSize)
                    .background(
                        color = haloColor.copy(alpha = if (isConnected) 0.14f else 0.08f),
                        shape = CircleShape
                    )
            )
            Box(
                modifier = Modifier
                    .size(innerHaloSize)
                    .background(
                        color = haloColor.copy(alpha = if (isConnected) 0.24f else 0.14f),
                        shape = CircleShape
                    )
            )

            Surface(
                onClick = onToggleConnect,
                enabled = !isTransitioning,
                shape = CircleShape,
                color = buttonContainerColor,
                contentColor = buttonIconColor,
                shadowElevation = if (isConnected) 8.dp else 4.dp,
                border = if (isConnected) {
                    null
                } else {
                    BorderStroke(
                        width = 1.5.dp,
                        color = haloColor.copy(alpha = 0.35f)
                    )
                },
                modifier = Modifier.size(122.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isTransitioning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(38.dp),
                            strokeWidth = 3.5.dp,
                            color = buttonIconColor
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = if (isConnected) "Отключить VPN" else "Подключить VPN",
                            modifier = Modifier.size(48.dp),
                            tint = buttonIconColor
                        )
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = statusTitle,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = statusSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val exitBadge = if (isConnected && !vpnStatus.exitCountryCode.isNullOrBlank()) {
                DiagnosticsEngine.formatExitBadge(vpnStatus.exitCountryCode, vpnStatus.exitColo)
            } else {
                ""
            }
            if (exitBadge.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = exitBadge,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveProfileCard(
    selectedConfig: GeneratedConfig?,
    settings: GeneratorSettings,
    endpointLabel: String,
    healthStatus: ConfigHealthStatus?,
    onOpenPicker: () -> Unit,
    onOpenGenerator: () -> Unit,
    onOpenAppSplitTunnel: () -> Unit,
    onOpenSettingsFor: (SettingsSection) -> Unit,
    onRerollSni: () -> Unit,
    onCopyText: (String) -> Unit,
    onRotatePort: () -> Unit
) {
    val profileTitle = selectedConfig?.fileName ?: "Автоматический профиль"
    val variantLabel = selectedConfig?.target?.displayTitle
        ?: when (settings.quickConnectVariant) {
            1 -> GeneratorTarget.AWG_V1.displayTitle
            2 -> GeneratorTarget.AWG_V2.displayTitle
            3 -> GeneratorTarget.AWG_V3.displayTitle
            4 -> GeneratorTarget.AWG_V4.displayTitle
            else -> "Вариант ${settings.quickConnectVariant}"
        }
    val endpointPort = remember(endpointLabel) {
        endpointLabel.substringAfterLast(':', "").trim()
            .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Активный профиль",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Surface(
                    onClick = onOpenGenerator,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "+ Новый",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .clickable(onClick = onOpenPicker)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Сменить",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Выбрать профиль",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = profileTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenPicker)
                )

                val isAwg3Config = remember(selectedConfig?.id, selectedConfig?.content) {
                    selectedConfig != null && AwgConfigSanitizer.hasAwg3Parameters(selectedConfig.content)
                }
                val sniDomain = remember(selectedConfig?.id, selectedConfig?.usedSniDomain, selectedConfig?.content) {
                    selectedConfig?.resolveSniDomain()
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactInfoChip(
                        text = variantLabel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (isAwg3Config) {
                        CompactInfoChip(
                            text = "AWG 3.1",
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f),
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                    ConfigHealthBadge(status = healthStatus)
                    if (!sniDomain.isNullOrBlank()) {
                        CompactInfoChip(
                            text = "SNI: $sniDomain",
                            onClick = onRerollSni
                        )
                    }
                    CompactInfoChip(
                        text = endpointLabel,
                        onClick = { onCopyText(endpointLabel) }
                    )
                    CompactInfoChip(
                        text = if (endpointPort != null) "Порт $endpointPort" else "Порт",
                        onClick = onRotatePort
                    )
                }

                val addedText = remember(selectedConfig?.id, selectedConfig?.createdAtMillis) {
                    selectedConfig?.createdAtMillis?.let { formatAddedDateTime(it) }.orEmpty()
                }
                if (addedText.isNotBlank()) {
                    Text(
                        text = "Добавлен: $addedText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))

            val appsLabel = when (settings.appSplitMode) {
                AppSplitMode.ALL -> "Все"
                AppSplitMode.EXCLUDE -> "Исключ.: ${settings.splitAppPackages.size}"
                AppSplitMode.INCLUDE -> "Только: ${settings.splitAppPackages.size}"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProfileMetaTile(
                    label = "Мусор",
                    value = settings.junkPreset.label,
                    icon = Icons.Rounded.AutoFixHigh,
                    onClick = { onOpenSettingsFor(SettingsSection.AWG) },
                    modifier = Modifier.weight(1.2f)
                )
                ProfileMetaTile(
                    label = "DNS",
                    value = settings.dns.label,
                    icon = Icons.Rounded.Dns,
                    onClick = { onOpenSettingsFor(SettingsSection.NETWORK) },
                    modifier = Modifier.weight(1f)
                )
                ProfileMetaTile(
                    label = "Приложения",
                    value = appsLabel,
                    icon = Icons.Rounded.Apps,
                    onClick = onOpenAppSplitTunnel,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ProfileMetaTile(
    label: String,
    value: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Открыть: $label",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun FallbackNoticeCard(
    fallbackFromName: String,
    fallbackReason: String?,
    activeConfigName: String?,
    onRetryOriginalConfig: () -> Unit,
    onDismissFallbackNotice: () -> Unit
) {
    val reasonText = fallbackReason?.trim()?.takeIf { it.isNotBlank() }
    val activeName = activeConfigName?.trim()?.takeIf { it.isNotBlank() } ?: "резервный профиль"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapHoriz,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Переключено на резерв: $activeName",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            if (reasonText != null) {
                Text(
                    text = "Причина: $reasonText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Text(
                text = "Исходный профиль: $fallbackFromName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = onRetryOriginalConfig,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Повторить исходный")
                }
                TextButton(
                    onClick = onDismissFallbackNotice,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Оставить")
                }
            }
        }
    }
}

@Composable
private fun RecoveryStepRow(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp
            )
            Text(
                text = "Автовосстановление: $text",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun AutoPortPickerCard(
    state: AutoPortPickerState,
    onCancel: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Автоподбор (${state.currentStep}/${state.totalSteps})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Отмена")
                }
            }
            if (state.totalSteps > 0) {
                LinearProgressIndicator(
                    progress = {
                        (state.currentStep.toFloat() / state.totalSteps.toFloat()).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (state.statusText.isNotBlank()) {
                Text(
                    text = state.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun QuickActionsCard(
    selectedConfig: GeneratedConfig?,
    autoPickRunning: Boolean,
    onAutoPickPort: () -> Unit,
    onOpenSettingsTuner: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppSplitTunnel: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenMyConfigs: () -> Unit,
    onShowHelp: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Быстрые действия",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                HelpIconButton(
                    onClick = onShowHelp,
                    modifier = Modifier.size(34.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Настройки",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onOpenAppSplitTunnel,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Apps,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Приложения",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Диагностика",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = onOpenMyConfigs,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Конфиги",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (selectedConfig == null) {
                Text(
                    text = "При первом нажатии на кнопку подключения профиль создастся автоматически.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalButton(
                onClick = onOpenSettingsTuner,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Мастер подбора настроек",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = onAutoPickPort,
                enabled = !autoPickRunning,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.TravelExplore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Автоподбор порта и SNI",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun VpnLiveStatsCard(
    trafficStatsFlow: StateFlow<VpnTrafficStats>,
    connectedSinceMillis: Long,
    strippedAwg3Notice: Boolean,
    connectedAccent: Color,
    onShowHandshakeHelp: () -> Unit
) {
    val stats by trafficStatsFlow.collectAsState()
    var nowMillis by remember(connectedSinceMillis) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(connectedSinceMillis) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val elapsedSeconds = if (connectedSinceMillis > 0L) {
        ((nowMillis - connectedSinceMillis).coerceAtLeast(0L)) / 1000L
    } else {
        0L
    }
    val hasHandshake = stats.lastHandshakeMillis > 0L
    val handshakeText = if (hasHandshake) {
        val ageSec = ((nowMillis - stats.lastHandshakeMillis).coerceAtLeast(0L)) / 1000L
        "Handshake: ${ageSec}с назад"
    } else {
        "Handshake: ожидание…"
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val waitingAmber = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
    val errorRed = MaterialTheme.colorScheme.error
    val (statusLineText, indicatorColor) = when (stats.verificationState) {
        TunnelVerificationState.VERIFIED -> {
            val latencySuffix = stats.verifiedLatencyMs?.takeIf { it > 0L }?.let { " • ${it} мс" }.orEmpty()
            "Интернет и Telegram доступны$latencySuffix" to connectedAccent
        }
        TunnelVerificationState.RECOVERING -> {
            "Переподключение туннеля…" to waitingAmber
        }
        TunnelVerificationState.TELEGRAM_UNREACHABLE -> {
            "Интернет есть, но Telegram не отвечает" to waitingAmber
        }
        TunnelVerificationState.NO_TRAFFIC -> {
            "Туннель поднят, но трафик не проходит" to errorRed
        }
        TunnelVerificationState.CHECKING -> {
            if (hasHandshake) {
                "Проверка интернета и Telegram…" to waitingAmber
            } else {
                handshakeText to waitingAmber
            }
        }
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConnectStatMetric(
                    label = "Время",
                    value = formatDuration(elapsedSeconds)
                )
                ConnectStatMetric(
                    label = "↓ RX",
                    value = formatBytes(stats.rxBytes)
                )
                ConnectStatMetric(
                    label = "↑ TX",
                    value = formatBytes(stats.txBytes)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color = indicatorColor, shape = CircleShape)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusLineText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (statusLineText != handshakeText) {
                        Text(
                            text = handshakeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HelpIconButton(
                    onClick = onShowHandshakeHelp,
                    modifier = Modifier.size(32.dp)
                )
            }

            val warningBannerText = when {
                stats.verificationState == TunnelVerificationState.TELEGRAM_UNREACHABLE ->
                    "Интернет работает, но Telegram не отвечает — смените сервер, порт или SNI"
                stats.verificationState == TunnelVerificationState.NO_TRAFFIC ->
                    "Трафик через туннель не проходит — подождите автопереподключение или смените сервер/SNI"
                !hasHandshake && elapsedSeconds >= 10L && stats.verificationState != TunnelVerificationState.RECOVERING ->
                    "Долгое ожидание — попробуйте «Сменить SNI» или «Автоподбор порта и SNI»"
                else -> null
            }
            if (warningBannerText != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = waitingAmber.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = warningBannerText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (strippedAwg3Notice) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Встроенный туннель: AWG 2.0 (полный AWG 3.x доступен при экспорте)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickRecoveryCard(
    isTransitioning: Boolean,
    autoPickRunning: Boolean,
    onAutoPickPort: () -> Unit,
    onOpenSettingsTuner: () -> Unit,
    onRerollEndpoint: () -> Unit,
    onRerollSni: () -> Unit,
    onCycleJunk: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onShowHelp: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Быстрое восстановление",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                HelpIconButton(
                    onClick = onShowHelp,
                    modifier = Modifier.size(34.dp)
                )
            }

            FilledTonalButton(
                onClick = onOpenSettingsTuner,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Мастер подбора настроек",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = onAutoPickPort,
                enabled = !isTransitioning && !autoPickRunning,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.TravelExplore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Автоподбор порта и SNI",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onRerollEndpoint,
                    enabled = !isTransitioning,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Сменить порт",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onRerollSni,
                    enabled = !isTransitioning,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Сменить SNI",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCycleJunk,
                    enabled = !isTransitioning,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Сменить мусор",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Диагностика",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilePickerSheet(
    history: List<GeneratedConfig>,
    activeConfigId: String?,
    selectedConfigId: String?,
    isConnected: Boolean,
    isTransitioning: Boolean,
    connectedAccent: Color,
    onSelectProfile: (GeneratedConfig) -> Unit,
    configHealth: Map<String, ConfigHealthStatus> = emptyMap(),
    healthProgress: ConfigHealthCheckProgress = ConfigHealthCheckProgress(),
    onCheckConfigHealth: (GeneratedConfig) -> Unit = {},
    onCheckAllConfigsHealth: () -> Unit = {},
    onCancelConfigHealthChecks: () -> Unit = {},
    onOpenGenerator: () -> Unit,
    onOpenMyConfigs: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sortedHistory = remember(history, configHealth) {
        val priority = mapOf(
            ConfigHealthState.WORKING to 0,
            ConfigHealthState.PARTIAL to 1,
            ConfigHealthState.CHECKING to 2,
            ConfigHealthState.UNKNOWN to 3,
            ConfigHealthState.FAILED to 4
        )
        history.sortedWith(
            compareBy<GeneratedConfig> {
                priority[configHealth[it.id]?.state ?: ConfigHealthState.UNKNOWN] ?: 3
            }.thenByDescending { it.createdAtMillis }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Выбор профиля",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = if (isConnected) {
                            "Нажмите на профиль, чтобы переключить VPN"
                        } else {
                            "Выберите профиль для следующего подключения"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть"
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (healthProgress.running) {
                    Text(
                        text = buildString {
                            append("Проверено ${healthProgress.checked} из ${healthProgress.total}")
                            healthProgress.currentConfigName
                                ?.takeIf { it.isNotBlank() }
                                ?.let { append(" • $it") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onCancelConfigHealthChecks,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Отмена")
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = onCheckAllConfigsHealth,
                        enabled = history.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NetworkCheck,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Проверить все")
                    }
                }
            }
            if (healthProgress.running) {
                if (healthProgress.total > 0) {
                    LinearProgressIndicator(
                        progress = {
                            (healthProgress.checked.toFloat() / healthProgress.total.toFloat())
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            if (history.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Text(
                            text = "Сохранённых профилей пока нет. Создайте новый конфиг или просто нажмите кнопку подключения на главном экране.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = sortedHistory,
                        key = { it.id }
                    ) { item ->
                        val isActive = item.id == activeConfigId
                        val isSelected = item.id == selectedConfigId
                        val endpointPreview = remember(item.id) { item.extractEndpoint() }
                        val sniPreview = remember(item.id, item.usedSniDomain, item.content) {
                            item.resolveSniDomain()
                        }

                        val containerColor = when {
                            isActive -> connectedAccent.copy(alpha = 0.14f)
                            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        }
                        val borderStroke = when {
                            isActive -> BorderStroke(1.2.dp, connectedAccent.copy(alpha = 0.65f))
                            isSelected -> BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                            else -> null
                        }

                        Surface(
                            onClick = { onSelectProfile(item) },
                            enabled = !isTransitioning,
                            shape = RoundedCornerShape(16.dp),
                            color = containerColor,
                            border = borderStroke,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = item.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(item.target.displayTitle)
                                            if (!endpointPreview.isNullOrBlank()) {
                                                append(" · ")
                                                append(endpointPreview)
                                            }
                                            if (!sniPreview.isNullOrBlank()) {
                                                append(" · SNI: ")
                                                append(sniPreview)
                                            }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val addedAt = remember(item.id, item.createdAtMillis) {
                                        formatAddedDateTime(item.createdAtMillis)
                                    }
                                    if (addedAt.isNotBlank()) {
                                        Text(
                                            text = "Добавлен: $addedAt",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    val health = configHealth[item.id]
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ConfigHealthBadge(status = health)
                                        ConfigHealthCountryChip(status = health)
                                    }
                                }

                                if (isActive) {
                                    CompactInfoChip(
                                        text = "Активен",
                                        containerColor = connectedAccent.copy(alpha = 0.22f),
                                        contentColor = connectedAccent
                                    )
                                } else if (isSelected) {
                                    CompactInfoChip(
                                        text = "Выбран",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }

                                IconButton(onClick = { onCheckConfigHealth(item) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.NetworkCheck,
                                        contentDescription = "Проверить профиль",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenGenerator,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Создать новый",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onOpenMyConfigs,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Все конфиги",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun CompactInfoChip(
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null
) {
    val chipContent: @Composable () -> Unit = {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            color = containerColor
        ) {
            chipContent()
        }
    } else {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = containerColor
        ) {
            chipContent()
        }
    }
}

@Composable
internal fun ConfigHealthBadge(
    status: ConfigHealthStatus?,
    modifier: Modifier = Modifier
) {
    val state = status?.state ?: ConfigHealthState.UNKNOWN
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val workingColor = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val partialColor = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
    val failedColor = MaterialTheme.colorScheme.error

    val text = when (state) {
        ConfigHealthState.WORKING -> {
            val latency = status?.latencyMs?.takeIf { it > 0L }?.let { " • $it мс" }.orEmpty()
            "Работает$latency"
        }
        ConfigHealthState.PARTIAL -> "Нет ТГ"
        ConfigHealthState.FAILED -> "Не отвечает"
        ConfigHealthState.CHECKING -> "Проверка…"
        ConfigHealthState.UNKNOWN -> "Не проверен"
    }
    val containerColor = when (state) {
        ConfigHealthState.WORKING -> workingColor.copy(alpha = 0.16f)
        ConfigHealthState.PARTIAL -> partialColor.copy(alpha = 0.18f)
        ConfigHealthState.FAILED -> failedColor.copy(alpha = 0.14f)
        ConfigHealthState.CHECKING -> MaterialTheme.colorScheme.primaryContainer
        ConfigHealthState.UNKNOWN -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (state) {
        ConfigHealthState.WORKING -> workingColor
        ConfigHealthState.PARTIAL -> partialColor
        ConfigHealthState.FAILED -> failedColor
        ConfigHealthState.CHECKING -> MaterialTheme.colorScheme.onPrimaryContainer
        ConfigHealthState.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
internal fun ConfigHealthCountryChip(status: ConfigHealthStatus?) {
    val countryCode = status?.countryCode
    if (!countryCode.isNullOrBlank()) {
        CompactInfoChip(
            text = DiagnosticsEngine.formatExitBadge(countryCode, status?.colo),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ConnectStatMetric(
    label: String,
    value: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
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

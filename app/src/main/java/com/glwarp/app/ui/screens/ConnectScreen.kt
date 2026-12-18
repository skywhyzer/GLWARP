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
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.TunnelVerificationState
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.availableEndpointPorts
import com.glwarp.app.model.displayMetaLine
import com.glwarp.app.model.displayTitle
import com.glwarp.app.model.effectiveConfigHealthStatus
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.resolveSniDomain
import com.glwarp.app.ui.components.CompactInfoChip
import com.glwarp.app.ui.components.ConfigHealthBadge
import com.glwarp.app.ui.components.ConfigHealthCountryChip
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic
import com.glwarp.app.ui.components.junkPresetShortLabel
import com.glwarp.app.ui.components.splitTunnelShortLabel
import com.glwarp.app.ui.theme.GlwarpTokens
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
    onJunkPresetSelected: (JunkPreset) -> Unit = {},
    onDnsSelected: (DnsOption) -> Unit = {},
    onSelectPort: (Int) -> Unit = {},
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
    var showJunkPicker by remember { mutableStateOf(false) }
    var showDnsPicker by remember { mutableStateOf(false) }
    var showPortPicker by remember { mutableStateOf(false) }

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
            .padding(horizontal = GlwarpTokens.ScreenPadding, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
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
                activeConfigName = vpnStatus.activeConfig?.displayTitle(),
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
            healthStatus = selectedConfig?.let {
                effectiveConfigHealthStatus(it.id, configHealth[it.id], vpnStatus)
            },
            onOpenPicker = { showProfilePicker = true },
            onOpenGenerator = onOpenGenerator,
            onOpenAppSplitTunnel = onOpenAppSplitTunnel,
            onOpenJunkPicker = { showJunkPicker = true },
            onOpenDnsPicker = { showDnsPicker = true },
            onOpenPortPicker = { showPortPicker = true },
            onRerollSni = onRerollSni,
            onCopyText = onCopyText
        )

        AnimatedVisibility(visible = autoPortPickerState.isRunning) {
            AutoPortPickerCard(
                state = autoPortPickerState,
                onCancel = onCancelAutoPickPort
            )
        }

        AnimatedVisibility(visible = isDisconnected) {
            QuickActionsCard(
                autoPickRunning = autoPortPickerState.isRunning,
                onAutoPickPort = onAutoPickPort,
                onOpenSettingsTuner = onOpenSettingsTuner,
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
                onShowHelp = { onShowHelp(GlwarpHelpTopics.connectRecovery) }
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
    }

    if (showProfilePicker) {
        ProfilePickerSheet(
            history = history,
            vpnStatus = vpnStatus,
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

    if (showJunkPicker) {
        JunkPresetPickerSheet(
            current = settings.junkPreset,
            onSelect = onJunkPresetSelected,
            onOpenSettings = {
                showJunkPicker = false
                onOpenSettingsFor(SettingsSection.AWG)
            },
            onDismiss = { showJunkPicker = false }
        )
    }

    if (showDnsPicker) {
        DnsPickerSheet(
            current = settings.dns,
            onSelect = onDnsSelected,
            onOpenSettings = {
                showDnsPicker = false
                onOpenSettingsFor(SettingsSection.NETWORK)
            },
            onDismiss = { showDnsPicker = false }
        )
    }

    if (showPortPicker) {
        val provider = selectedConfig?.provider ?: settings.provider
        val ports = remember(provider) { availableEndpointPorts(provider) }
        val currentPort = remember(selectedConfig?.id, selectedConfig?.content, provider, settings.protonPort) {
            selectedConfig?.let { AwgConfigSanitizer.extractEndpointPort(it.content) }
                ?: if (provider == VpnProvider.PROTON_VPN) settings.protonPort else null
        }
        PortPickerSheet(
            ports = ports,
            currentPort = currentPort,
            isProton = provider == VpnProvider.PROTON_VPN,
            onSelect = onSelectPort,
            onDismiss = { showPortPicker = false }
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
            TunnelVerificationState.RECOVERING -> "Подбор канала…"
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
                CompactInfoChip(
                    text = exitBadge,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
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
    onOpenJunkPicker: () -> Unit,
    onOpenDnsPicker: () -> Unit,
    onOpenPortPicker: () -> Unit,
    onRerollSni: () -> Unit,
    onCopyText: (String) -> Unit
) {
    val profileTitle = selectedConfig?.displayTitle() ?: "Автоматический профиль"
    val profileMeta = selectedConfig?.displayMetaLine()
        ?: "Профиль будет создан автоматически при подключении"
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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

                CompactInfoChip(
                    text = "+ Новый",
                    onClick = onOpenGenerator,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )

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

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenPicker)
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = profileTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = profileMeta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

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
                    onClick = onOpenPortPicker
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))

            val appsLabel = splitTunnelShortLabel(settings)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProfileMetaTile(
                    label = "Мусор",
                    value = junkPresetShortLabel(settings.junkPreset),
                    icon = Icons.Rounded.AutoFixHigh,
                    onClick = onOpenJunkPicker,
                    modifier = Modifier.weight(1f)
                )
                ProfileMetaTile(
                    label = "DNS",
                    value = settings.dns.label,
                    icon = Icons.Rounded.Dns,
                    onClick = onOpenDnsPicker,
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
        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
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
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AutoPortPickerCard(
    state: AutoPortPickerState,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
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
    autoPickRunning: Boolean,
    onAutoPickPort: () -> Unit,
    onOpenSettingsTuner: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenMyConfigs: () -> Unit,
    onShowHelp: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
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

            FilledTonalButton(
                onClick = onOpenSettingsTuner,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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

            OutlinedButton(
                onClick = onAutoPickPort,
                enabled = !autoPickRunning,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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
            "Канал работает$latencySuffix" to connectedAccent
        }
        TunnelVerificationState.RECOVERING -> {
            "Подбор рабочего канала…" to waitingAmber
        }
        TunnelVerificationState.TELEGRAM_UNREACHABLE -> {
            "Интернет есть, Telegram недоступен" to waitingAmber
        }
        TunnelVerificationState.NO_TRAFFIC -> {
            "Нет трафика" to errorRed
        }
        TunnelVerificationState.CHECKING -> {
            if (hasHandshake) {
                "Проверка канала…" to waitingAmber
            } else {
                handshakeText to waitingAmber
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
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
                    "Telegram недоступен — попробуйте «Сменить SNI»"
                stats.verificationState == TunnelVerificationState.NO_TRAFFIC ->
                    "Нет трафика — попробуйте «Сменить SNI»"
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
    onShowHelp: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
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
                onClick = onAutoPickPort,
                enabled = !isTransitioning && !autoPickRunning,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRerollEndpoint,
                    enabled = !isTransitioning,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Сменить порт",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onRerollSni,
                    enabled = !isTransitioning,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Сменить SNI",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onCycleJunk,
                    enabled = !isTransitioning,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Сменить мусор",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenSettingsTuner,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilePickerSheet(
    history: List<GeneratedConfig>,
    vpnStatus: VpnStatus,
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
    val sortedHistory = remember(history, configHealth, vpnStatus) {
        val priority = mapOf(
            ConfigHealthState.WORKING to 0,
            ConfigHealthState.PARTIAL to 1,
            ConfigHealthState.CONNECTING to 2,
            ConfigHealthState.CHECKING to 2,
            ConfigHealthState.RECOVERING to 2,
            ConfigHealthState.UNKNOWN to 3,
            ConfigHealthState.NO_TRAFFIC to 4,
            ConfigHealthState.FAILED to 4
        )
        history.sortedWith(
            compareBy<GeneratedConfig> {
                val state = effectiveConfigHealthStatus(it.id, configHealth[it.id], vpnStatus)?.state
                    ?: ConfigHealthState.UNKNOWN
                priority[state] ?: 3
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
                .padding(horizontal = GlwarpTokens.ScreenPadding)
                .padding(bottom = GlwarpTokens.ScreenPadding),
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
                                        text = item.displayTitle(),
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
                                    val health = effectiveConfigHealthStatus(
                                        item.id,
                                        configHealth[item.id],
                                        vpnStatus
                                    )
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
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickPickerSheet(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = GlwarpTokens.ScreenPadding)
                .padding(bottom = GlwarpTokens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun QuickPickerOptionRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    onClick: () -> Unit
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
        color = containerColor,
        contentColor = contentColor,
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
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.78f)
                    )
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Выбрано",
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun JunkPresetPickerSheet(
    current: JunkPreset,
    onSelect: (JunkPreset) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    QuickPickerSheet(
        title = "Профиль мусора",
        subtitle = "Jc / Jmin / Jmax для новых подключений",
        onDismiss = onDismiss
    ) {
        JunkPreset.entries.forEach { preset ->
            QuickPickerOptionRow(
                title = preset.label,
                subtitle = junkPresetPickerSubtitle(preset),
                selected = preset == current,
                onClick = {
                    onSelect(preset)
                    onDismiss()
                }
            )
        }
        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Настроить в разделе VPN")
        }
    }
}

@Composable
private fun DnsPickerSheet(
    current: DnsOption,
    onSelect: (DnsOption) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    QuickPickerSheet(
        title = "DNS",
        subtitle = "DNS для новых подключений",
        onDismiss = onDismiss
    ) {
        DnsOption.entries.forEach { option ->
            QuickPickerOptionRow(
                title = option.label,
                subtitle = dnsPickerSubtitle(option),
                selected = option == current,
                onClick = {
                    onSelect(option)
                    onDismiss()
                }
            )
        }
        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Настроить в разделе Сеть")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PortPickerSheet(
    ports: List<Int>,
    currentPort: Int?,
    isProton: Boolean,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    QuickPickerSheet(
        title = "Порт Endpoint",
        subtitle = if (isProton) {
            "Порт удалённого сервера Proton VPN"
        } else {
            "Порт удалённого сервера WARP"
        },
        onDismiss = onDismiss
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ports.forEach { port ->
                FilterChip(
                    selected = port == currentPort,
                    onClick = {
                        onSelect(port)
                        onDismiss()
                    },
                    label = { Text(port.toString()) }
                )
            }
        }
        Text(
            text = "Выбранный порт применится сразу и VPN переподключится.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

private fun junkPresetPickerSubtitle(preset: JunkPreset): String = when (preset) {
    JunkPreset.STANDARD -> "Баланс для большинства сетей"
    JunkPreset.BALANCED -> "Усиленный пресет 16/40/70"
    JunkPreset.HEAVY -> "Максимальная плотность 120/25/1000"
    JunkPreset.LIGHT -> "Подобран для МГТС и МТС"
    JunkPreset.MINIMAL -> "Минимум мусора — быстрый старт"
    JunkPreset.NONE -> "Без мусора (Jc = 0)"
    JunkPreset.CUSTOM -> "Ручные Jc / Jmin / Jmax в настройках"
}

private fun dnsPickerSubtitle(option: DnsOption): String = when (option) {
    DnsOption.CLOUDFLARE -> "Быстрый DNS Cloudflare"
    DnsOption.GOOGLE -> "Стабильный DNS Google"
    DnsOption.MALW -> "Разблокировка, блокирующий режим"
    DnsOption.BEZMEZHAU -> "Разблокировка сервисов"
    DnsOption.GEOHIDE -> "Разблокировка, блокирующий режим"
    DnsOption.GEODEMA -> "Разблокировка сервисов"
    DnsOption.TRANSIT -> "Пул транзитных DNS"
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

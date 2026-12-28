package com.glwarp.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glwarp.app.core.ConfigGenerator
import com.glwarp.app.model.AutoPortPickerState
import com.glwarp.app.model.CountryCatalog
import com.glwarp.app.model.DiagnosticReport
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.SelfHostedServerTab
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.TunnelVerificationState
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.availableEndpointPorts
import com.glwarp.app.model.awgPresetShortLabel
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.protocolSummaryLabel
import com.glwarp.app.model.resolveSniDomain
import com.glwarp.app.model.resolvedCountryCode
import com.glwarp.app.model.v2LocationCardTitle
import com.glwarp.app.ui.components.CompactSelfHostedSummaryRow
import com.glwarp.app.ui.components.GlwarpGroupedCard
import com.glwarp.app.ui.components.GlwarpInsetDivider
import com.glwarp.app.ui.components.GlwarpSectionHeader
import com.glwarp.app.ui.components.GlwarpSheetHeader
import com.glwarp.app.ui.theme.GlwarpTheme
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
    defaultProtonLabel: String? = null,
    defaultSelfHostedLabel: String? = null,
    settings: GeneratorSettings,
    diagnosticReport: DiagnosticReport,
    autoPortPickerState: AutoPortPickerState,
    showDiagnosticsSheet: Boolean,
    onShowDiagnosticsSheetChange: (Boolean) -> Unit,
    onToggleConnect: () -> Unit,
    onSelectWarpProvider: () -> Unit,
    onSelectProtonProvider: () -> Unit,
    onSelectSelfHostedProvider: () -> Unit = {},
    onOpenVless: () -> Unit = {},
    vlessSummaryLabel: String? = null,
    onOpenVpsDeploy: () -> Unit = {},
    selfHostedServerState: SelfHostedServerUiState = SelfHostedServerUiState(),
    onOpenMyServer: (SelfHostedServerTab?) -> Unit = {},
    onImportProfile: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onStartAutoRecovery: () -> Unit,
    onCancelAutoRecovery: () -> Unit,
    onOpenFullDiagnostics: () -> Unit,
    onOpenWarpScanner: () -> Unit = {},
    onApplyQuickJunk: (JunkPreset, String, String, String) -> Unit = { _, _, _, _ -> },
    onCycleJunk: () -> Unit = {},
    onApplyQuickPort: (String) -> Unit = {},
    onRerollEndpoint: () -> Unit = {},
    onApplyQuickSni: (String) -> Unit = {},
    onRerollSni: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val semantic = GlwarpTheme.colors
    val connectedAccent = semantic.connected
    val connectedOnAccent = semantic.onConnected
    val warningAmber = semantic.warning
    val warningOnAmber = semantic.onWarning

    var showProviderSheet by remember { mutableStateOf(false) }
    var showJunkSheet by remember { mutableStateOf(false) }
    var showPortSheet by remember { mutableStateOf(false) }
    var showSniSheet by remember { mutableStateOf(false) }

    val activeProvider = selectedConfig?.provider ?: settings.provider
    val isSelfHosted = activeProvider == VpnProvider.SELF_HOSTED
    val activeCountryCode = remember(
        selectedConfig?.id,
        selectedConfig?.countryCode,
        selectedConfig?.summary,
        vpnStatus.exitCountryCode,
        diagnosticReport.exitCountryCode
    ) {
        selectedConfig?.resolvedCountryCode()
            ?: CountryCatalog.normalizeCode(vpnStatus.exitCountryCode)
            ?: CountryCatalog.normalizeCode(diagnosticReport.exitCountryCode)
    }
    val isVlessActive = vpnStatus.activeVlessNodeId != null &&
        (vpnStatus.state == VpnConnectionState.CONNECTED || vpnStatus.state == VpnConnectionState.CONNECTING)
    val providerCardSubtitle = remember(activeProvider, selectedConfig?.content, isVlessActive, vpnStatus.activeVlessCascadeLabel) {
        when {
            isVlessActive -> vpnStatus.activeVlessCascadeLabel ?: "VLESS"
            activeProvider == VpnProvider.SELF_HOSTED ->
                "Свой сервер · ${selectedConfig?.awgPresetShortLabel() ?: "AWG 3.1"}"
            else -> "Провайдер и локация"
        }
    }
    val providerCardTitle = remember(selectedConfig, settings.provider, activeCountryCode, isVlessActive, vpnStatus.activeVlessTitle) {
        if (isVlessActive) {
            vpnStatus.activeVlessTitle ?: "VLESS"
        } else if (activeProvider == VpnProvider.SELF_HOSTED) {
            val custom = selectedConfig?.customTitle?.trim()?.takeIf { it.isNotBlank() }
            if (custom != null) {
                custom
            } else {
                val countryRu = CountryCatalog.countryNameRu(activeCountryCode)
                val host = selectedConfig?.serverName?.trim()?.takeIf { it.isNotBlank() }
                    ?: selectedConfig?.extractEndpoint()?.substringBeforeLast(':')?.takeIf { it.isNotBlank() }
                when {
                    !countryRu.isNullOrBlank() && host != null -> "$countryRu · $host"
                    !countryRu.isNullOrBlank() -> countryRu
                    host != null -> host
                    else -> "Настроить VPS"
                }
            }
        } else {
            selectedConfig?.v2LocationCardTitle()
                ?: when (settings.provider) {
                    VpnProvider.PROTON_VPN -> "Proton VPN · Выбрать сервер"
                    VpnProvider.SELF_HOSTED -> "Свой сервер · Настроить VPS"
                    VpnProvider.CLOUDFLARE_WARP -> "Cloudflare WARP · Авто"
                }
        }
    }

    val currentJunkSummary = remember(selectedConfig?.content, settings.junkPreset, settings.customJc, settings.customJmin, settings.customJmax) {
        extractJunkSummary(selectedConfig, settings)
    }
    val currentPortSummary = remember(selectedConfig?.content, activeProvider, settings.customEndpoint, settings.protonPort) {
        extractPortSummary(selectedConfig, activeProvider, settings)
    }
    val currentSniSummary = remember(selectedConfig?.id, selectedConfig?.usedSniDomain, selectedConfig?.content, settings.customI1Enabled, settings.customI1Domain) {
        selectedConfig?.resolveSniDomain()?.takeIf { it.isNotBlank() }
            ?: settings.customI1Domain.trim().takeIf { settings.customI1Enabled && it.isNotBlank() }
            ?: "Авто"
    }

    val isRecovering = vpnStatus.state == VpnConnectionState.RECOVERING ||
        (vpnStatus.state == VpnConnectionState.CONNECTED &&
            vpnStatus.verificationState == TunnelVerificationState.RECOVERING) ||
        autoPortPickerState.isRunning

    val isTransitioning = vpnStatus.state == VpnConnectionState.CONNECTING ||
        vpnStatus.state == VpnConnectionState.DISCONNECTING

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = GlwarpTokens.ScreenPadding, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        ConnectPowerHero(
            vpnStatus = vpnStatus,
            isRecovering = isRecovering,
            isTransitioning = isTransitioning,
            recoveryDetail = autoPortPickerState.takeIf { it.isRunning }?.statusText
                ?: vpnStatus.recoveryStepText,
            connectedAccent = connectedAccent,
            connectedOnAccent = connectedOnAccent,
            warningAmber = warningAmber,
            warningOnAmber = warningOnAmber,
            onToggleConnect = onToggleConnect
        )

        Spacer(modifier = Modifier.height(18.dp))

        AnimatedVisibility(
            visible = vpnStatus.state == VpnConnectionState.CONNECTED ||
                vpnStatus.state == VpnConnectionState.RECOVERING,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                VpnLiveStatsCard(
                    vpnStatus = vpnStatus,
                    trafficStatsFlow = trafficStatsFlow
                )
                Spacer(modifier = Modifier.height(GlwarpTokens.SectionSpacing))
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
        ) {
            ProviderLocationCard(
                provider = activeProvider,
                subtitle = providerCardSubtitle,
                title = providerCardTitle,
                countryCode = if (isSelfHosted) activeCountryCode else null,
                onClick = { showProviderSheet = true }
            )

            if (isSelfHosted) {
                CompactSelfHostedSummaryRow(
                    state = selfHostedServerState,
                    onClick = { onOpenMyServer(null) },
                    onAiProxyClick = { onOpenMyServer(SelfHostedServerTab.AI_PROXY) }
                )
            }

            QuickBypassParamsCard(
                junkValue = currentJunkSummary,
                portValue = currentPortSummary,
                sniValue = currentSniSummary,
                showJunkAndPort = !isSelfHosted,
                enabled = !isTransitioning,
                onJunkClick = { showJunkSheet = true },
                onQuickCycleJunk = onCycleJunk,
                onPortClick = { showPortSheet = true },
                onQuickRerollPort = onRerollEndpoint,
                onSniClick = { showSniSheet = true },
                onQuickRerollSni = onRerollSni
            )

            CompactStatusRow(
                vpnStatus = vpnStatus,
                diagnosticReport = diagnosticReport,
                activeProvider = activeProvider,
                isRecovering = isRecovering,
                connectedAccent = connectedAccent,
                warningAmber = warningAmber,
                onClick = { onShowDiagnosticsSheetChange(true) }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showProviderSheet) {
        ProviderLocationSheet(
            activeProvider = activeProvider,
            currentProtonLabel = selectedConfig
                ?.takeIf { it.provider == VpnProvider.PROTON_VPN }
                ?.v2LocationCardTitle()
                ?: defaultProtonLabel,
            currentSelfHostedLabel = selectedConfig
                ?.takeIf { it.provider == VpnProvider.SELF_HOSTED }
                ?.v2LocationCardTitle()
                ?: defaultSelfHostedLabel,
            onSelectWarp = {
                showProviderSheet = false
                onSelectWarpProvider()
            },
            onSelectProton = {
                showProviderSheet = false
                onSelectProtonProvider()
            },
            onSelectSelfHosted = {
                showProviderSheet = false
                onSelectSelfHostedProvider()
            },
            vlessSummaryLabel = vlessSummaryLabel,
            onOpenVless = {
                showProviderSheet = false
                onOpenVless()
            },
            onDeployVps = {
                showProviderSheet = false
                onOpenVpsDeploy()
            },
            onImportProfile = {
                showProviderSheet = false
                onImportProfile()
            },
            onDismiss = { showProviderSheet = false }
        )
    }

    if (showJunkSheet) {
        QuickJunkBottomSheet(
            selectedConfig = selectedConfig,
            settings = settings,
            onApply = { preset, jc, jmin, jmax ->
                showJunkSheet = false
                onApplyQuickJunk(preset, jc, jmin, jmax)
            },
            onCycle = {
                showJunkSheet = false
                onCycleJunk()
            },
            onDismiss = { showJunkSheet = false }
        )
    }

    if (showPortSheet) {
        QuickPortBottomSheet(
            activeProvider = activeProvider,
            selectedConfig = selectedConfig,
            settings = settings,
            onApply = { input ->
                showPortSheet = false
                onApplyQuickPort(input)
            },
            onRandom = {
                showPortSheet = false
                onRerollEndpoint()
            },
            onOpenScanner = {
                showPortSheet = false
                onOpenWarpScanner()
            },
            onDismiss = { showPortSheet = false }
        )
    }

    if (showSniSheet) {
        QuickSniBottomSheet(
            currentSni = currentSniSummary.takeUnless { it == "Авто" }.orEmpty(),
            onApply = { domain ->
                showSniSheet = false
                onApplyQuickSni(domain)
            },
            onRandom = {
                showSniSheet = false
                onRerollSni()
            },
            onDismiss = { showSniSheet = false }
        )
    }

    if (showDiagnosticsSheet) {
        DiagnosticsBottomSheet(
            vpnStatus = vpnStatus,
            trafficStatsFlow = trafficStatsFlow,
            selectedConfig = selectedConfig,
            diagnosticReport = diagnosticReport,
            autoPortPickerState = autoPortPickerState,
            connectedAccent = connectedAccent,
            warningAmber = warningAmber,
            onRunDiagnostics = onRunDiagnostics,
            onStartAutoRecovery = onStartAutoRecovery,
            onCancelAutoRecovery = onCancelAutoRecovery,
            onOpenFullDiagnostics = {
                onShowDiagnosticsSheetChange(false)
                onOpenFullDiagnostics()
            },
            onOpenWarpScanner = {
                onShowDiagnosticsSheetChange(false)
                onOpenWarpScanner()
            },
            onDismiss = { onShowDiagnosticsSheetChange(false) }
        )
    }
}

@Composable
private fun VpnLiveStatsCard(
    vpnStatus: VpnStatus,
    trafficStatsFlow: StateFlow<VpnTrafficStats>,
    modifier: Modifier = Modifier
) {
    // Strictly isolated inside VpnLiveStatsCard (AGENTS.md #1): never hoist to ConnectScreen or GlwarpApp.
    val trafficStats by trafficStatsFlow.collectAsState()
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(vpnStatus.state, vpnStatus.connectedSinceMillis) {
        while (vpnStatus.state == VpnConnectionState.CONNECTED ||
            vpnStatus.state == VpnConnectionState.RECOVERING
        ) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val elapsedSeconds = remember(vpnStatus.connectedSinceMillis, nowMillis) {
        if (vpnStatus.connectedSinceMillis > 0L) {
            ((nowMillis - vpnStatus.connectedSinceMillis).coerceAtLeast(0L)) / 1000L
        } else {
            0L
        }
    }
    val semantic = GlwarpTheme.colors
    val latencyMs = trafficStats.verifiedLatencyMs?.takeIf { it > 0L }

    GlwarpGroupedCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (latencyMs != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val (pillBg, pillFg) = when {
                        latencyMs < 250L -> semantic.connectedContainer to semantic.connected
                        latencyMs < 600L -> semantic.warningContainer to semantic.warning
                        else -> semantic.dangerContainer to semantic.danger
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = pillBg
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = pillFg,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "$latencyMs мс",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = pillFg
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveStatColumn(
                    icon = Icons.Rounded.ArrowDownward,
                    iconTint = semantic.connected,
                    label = "Скачано",
                    value = formatTrafficBytes(trafficStats.rxBytes),
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier.height(32.dp),
                    thickness = 0.6.dp,
                    color = semantic.divider
                )
                LiveStatColumn(
                    icon = Icons.Rounded.ArrowUpward,
                    iconTint = MaterialTheme.colorScheme.primary,
                    label = "Отдано",
                    value = formatTrafficBytes(trafficStats.txBytes),
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier.height(32.dp),
                    thickness = 0.6.dp,
                    color = semantic.divider
                )
                LiveStatColumn(
                    icon = Icons.Rounded.Schedule,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "Время",
                    value = formatSessionDuration(elapsedSeconds),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun LiveStatColumn(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

private fun formatSessionDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

@Composable
private fun ConnectPowerHero(
    vpnStatus: VpnStatus,
    isRecovering: Boolean,
    isTransitioning: Boolean,
    recoveryDetail: String?,
    connectedAccent: Color,
    connectedOnAccent: Color,
    warningAmber: Color,
    warningOnAmber: Color,
    onToggleConnect: () -> Unit
) {
    val semantic = GlwarpTheme.colors
    val targetContainerColor = when {
        isRecovering -> warningAmber
        vpnStatus.state == VpnConnectionState.DISCONNECTED ->
            MaterialTheme.colorScheme.surfaceContainerLow
        vpnStatus.state == VpnConnectionState.CONNECTING ||
            vpnStatus.state == VpnConnectionState.DISCONNECTING ->
            MaterialTheme.colorScheme.primaryContainer
        vpnStatus.state == VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> connectedAccent
            TunnelVerificationState.CHECKING,
            TunnelVerificationState.RECOVERING,
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> warningAmber
            TunnelVerificationState.NO_TRAFFIC -> semantic.dangerContainer
        }
        else -> semantic.dangerContainer
    }

    val targetIconColor = when {
        isRecovering -> warningOnAmber
        vpnStatus.state == VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.primary
        vpnStatus.state == VpnConnectionState.CONNECTING ||
            vpnStatus.state == VpnConnectionState.DISCONNECTING ->
            MaterialTheme.colorScheme.onPrimaryContainer
        vpnStatus.state == VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> connectedOnAccent
            TunnelVerificationState.CHECKING,
            TunnelVerificationState.RECOVERING,
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> warningOnAmber
            TunnelVerificationState.NO_TRAFFIC -> semantic.danger
        }
        else -> semantic.danger
    }

    val targetHaloColor = when {
        isRecovering -> warningAmber
        vpnStatus.state == VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.primary
        vpnStatus.state == VpnConnectionState.CONNECTING ||
            vpnStatus.state == VpnConnectionState.DISCONNECTING ->
            MaterialTheme.colorScheme.primary
        vpnStatus.state == VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> connectedAccent
            TunnelVerificationState.CHECKING,
            TunnelVerificationState.RECOVERING,
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> warningAmber
            TunnelVerificationState.NO_TRAFFIC -> semantic.danger
        }
        else -> semantic.danger
    }

    val isPulsing = isRecovering ||
        isTransitioning ||
        vpnStatus.state == VpnConnectionState.CONNECTED

    val pulseTransition = rememberInfiniteTransition(label = "heroHaloPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.075f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isTransitioning || isRecovering) 1000 else 2200,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.20f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isTransitioning || isRecovering) 1000 else 2200,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    val containerColor by animateColorAsState(targetContainerColor, label = "powerContainer")
    val iconColor by animateColorAsState(targetIconColor, label = "powerIcon")
    val haloColor by animateColorAsState(targetHaloColor, label = "powerHalo")

    val statusText = when {
        isRecovering -> "Автопочинка…"
        vpnStatus.state == VpnConnectionState.DISCONNECTED -> "Отключено"
        vpnStatus.state == VpnConnectionState.CONNECTING -> "Подключение…"
        vpnStatus.state == VpnConnectionState.DISCONNECTING -> "Отключение…"
        vpnStatus.state == VpnConnectionState.ERROR -> "Ошибка подключения"
        vpnStatus.state == VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> "Подключено"
            TunnelVerificationState.CHECKING -> "Проверка канала…"
            TunnelVerificationState.RECOVERING -> "Автопочинка…"
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> "Подключено"
            TunnelVerificationState.NO_TRAFFIC -> "Нет трафика"
        }
        else -> "Отключено"
    }

    val statusTextColor = when {
        isRecovering -> warningAmber
        vpnStatus.state == VpnConnectionState.CONNECTED &&
            vpnStatus.verificationState == TunnelVerificationState.VERIFIED -> connectedAccent
        vpnStatus.state == VpnConnectionState.CONNECTED &&
            vpnStatus.verificationState == TunnelVerificationState.TELEGRAM_UNREACHABLE -> warningAmber
        vpnStatus.state == VpnConnectionState.ERROR ||
            (vpnStatus.state == VpnConnectionState.CONNECTED &&
                vpnStatus.verificationState == TunnelVerificationState.NO_TRAFFIC) ->
            semantic.danger
        else -> MaterialTheme.colorScheme.onSurface
    }

    val heroSubtitle = remember(
        isRecovering,
        recoveryDetail,
        vpnStatus.state,
        vpnStatus.verificationState,
        vpnStatus.errorMessage,
        vpnStatus.exitIp,
        vpnStatus.exitCountryCode,
        vpnStatus.exitColo
    ) {
        when {
            isRecovering && !recoveryDetail.isNullOrBlank() -> recoveryDetail
            vpnStatus.state == VpnConnectionState.ERROR && !vpnStatus.errorMessage.isNullOrBlank() ->
                vpnStatus.errorMessage
            vpnStatus.state == VpnConnectionState.CONNECTED &&
                vpnStatus.verificationState == TunnelVerificationState.VERIFIED -> {
                val loc = CountryCatalog.countryNameRu(vpnStatus.exitCountryCode) ?: vpnStatus.exitColo
                buildList {
                    if (!vpnStatus.exitIp.isNullOrBlank()) add(vpnStatus.exitIp)
                    if (!loc.isNullOrBlank()) add(loc)
                }.joinToString(" · ").ifBlank { "Защищённое соединение активно" }
            }
            vpnStatus.state == VpnConnectionState.CONNECTED &&
                vpnStatus.verificationState == TunnelVerificationState.TELEGRAM_UNREACHABLE ->
                "Туннель работает, Telegram недоступен"
            vpnStatus.state == VpnConnectionState.DISCONNECTED ->
                "Нажмите для подключения"
            else -> null
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier.size(214.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(192.dp)
                    .graphicsLayer {
                        val s = if (isPulsing) pulseScale else 1f
                        scaleX = s
                        scaleY = s
                        alpha = if (isPulsing) pulseAlpha else 0.08f
                    }
                    .clip(CircleShape)
                    .background(haloColor)
            )
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .graphicsLayer {
                        val s = if (isPulsing) 1f + (pulseScale - 1f) * 0.55f else 1f
                        scaleX = s
                        scaleY = s
                        alpha = if (isPulsing) 0.17f else 0.10f
                    }
                    .clip(CircleShape)
                    .background(haloColor)
            )
            Surface(
                onClick = onToggleConnect,
                enabled = !isTransitioning,
                shape = CircleShape,
                color = containerColor,
                shadowElevation = if (vpnStatus.state == VpnConnectionState.DISCONNECTED) 2.dp else 6.dp,
                modifier = Modifier.size(144.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isTransitioning || isRecovering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(68.dp),
                            strokeWidth = 3.dp,
                            color = iconColor.copy(alpha = 0.72f)
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = statusText,
                        tint = iconColor,
                        modifier = Modifier.size(54.dp)
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = statusTextColor,
                textAlign = TextAlign.Center
            )

            if (!heroSubtitle.isNullOrBlank()) {
                val isError = vpnStatus.state == VpnConnectionState.ERROR
                Text(
                    text = heroSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) semantic.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isError) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
    }
}

@Composable
private fun ProviderLocationCard(
    provider: VpnProvider,
    subtitle: String = "Провайдер и локация",
    title: String,
    countryCode: String? = null,
    onClick: () -> Unit
) {
    val flagEmoji = remember(countryCode) { CountryCatalog.flagEmoji(countryCode) }
    GlwarpGroupedCard(onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (flagEmoji.isNotEmpty()) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = flagEmoji,
                            fontSize = 22.sp
                        )
                    }
                }
            } else {
                ProviderBrandIcon(
                    provider = provider,
                    size = 42.dp
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Выбрать",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CompactStatusRow(
    vpnStatus: VpnStatus,
    diagnosticReport: DiagnosticReport,
    activeProvider: VpnProvider,
    isRecovering: Boolean,
    connectedAccent: Color,
    warningAmber: Color,
    onClick: () -> Unit
) {
    val semantic = GlwarpTheme.colors
    val dotColor = when {
        isRecovering -> warningAmber
        vpnStatus.state == VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> connectedAccent
            TunnelVerificationState.CHECKING,
            TunnelVerificationState.RECOVERING,
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> warningAmber
            TunnelVerificationState.NO_TRAFFIC -> semantic.danger
        }
        vpnStatus.state == VpnConnectionState.CONNECTING -> warningAmber
        vpnStatus.state == VpnConnectionState.ERROR -> semantic.danger
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    }

    val exitIp = vpnStatus.exitIp ?: diagnosticReport.exitIp
    val exitColo = vpnStatus.exitColo ?: diagnosticReport.exitColo
    val exitCountry = vpnStatus.exitCountryCode ?: diagnosticReport.exitCountryCode
    val warpState = vpnStatus.warpState ?: diagnosticReport.warpState

    val statusLine = when {
        isRecovering -> "Автопочинка туннеля…"
        vpnStatus.state == VpnConnectionState.CONNECTING -> "Установка защищённого канала…"
        vpnStatus.state == VpnConnectionState.ERROR -> "Ошибка связи · Открыть диагностику"
        vpnStatus.state == VpnConnectionState.DISCONNECTED -> "Диагностика соединения"
        vpnStatus.state == VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.CHECKING -> "Проверка соединения…"
            TunnelVerificationState.NO_TRAFFIC -> "Нет трафика · Открыть диагностику"
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> buildString {
                if (!exitIp.isNullOrBlank()) append("IP: $exitIp · ")
                append("Telegram недоступен")
            }
            TunnelVerificationState.RECOVERING -> "Автопочинка туннеля…"
            TunnelVerificationState.VERIFIED -> buildList {
                if (!exitIp.isNullOrBlank()) add("IP: $exitIp")
                when (activeProvider) {
                    VpnProvider.PROTON_VPN -> {
                        val loc = CountryCatalog.countryNameRu(exitCountry) ?: exitCountry
                        if (!loc.isNullOrBlank()) add(loc)
                        add("Proton активен")
                    }
                    VpnProvider.SELF_HOSTED -> {
                        val loc = CountryCatalog.countryNameRu(exitCountry) ?: exitCountry
                        if (!loc.isNullOrBlank()) add(loc)
                        add("AWG 3.1 VPS активен")
                    }
                    VpnProvider.CLOUDFLARE_WARP -> {
                        val warpLabel = when {
                            warpState.equals("plus", ignoreCase = true) -> "WARP+ активен"
                            warpState.equals("on", ignoreCase = true) -> "WARP активен"
                            !exitColo.isNullOrBlank() -> "Узел $exitColo"
                            else -> "WARP активен"
                        }
                        if (!exitColo.isNullOrBlank() && !warpLabel.contains(exitColo)) {
                            add(exitColo)
                        }
                        add(warpLabel)
                    }
                }
            }.joinToString(" · ")
        }
        else -> "Диагностика"
    }

    GlwarpGroupedCard(onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = statusLine,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Диагностика",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ProviderBrandIcon(
    provider: VpnProvider,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cornerRadius = size * 0.30f

    Canvas(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
    ) {
        val w = this.size.width
        val h = this.size.height
        val r = cornerRadius.toPx()

        when (provider) {
            VpnProvider.CLOUDFLARE_WARP -> {
                val bgBrush = Brush.linearGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFFFF8F3F), Color(0xFFD94A1E))
                    } else {
                        listOf(Color(0xFFFF822E), Color(0xFFE04819))
                    },
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                )
                drawRoundRect(
                    brush = bgBrush,
                    cornerRadius = CornerRadius(r, r)
                )
                // Soft warm highlight arc at top-left
                drawCircle(
                    color = Color.White.copy(alpha = 0.14f),
                    radius = w * 0.45f,
                    center = Offset(w * 0.22f, h * 0.18f)
                )

                // Stylized Cloudflare-inspired cloud silhouette
                val cloudPath = Path().apply {
                    moveTo(w * 0.25f, h * 0.67f)
                    cubicTo(w * 0.17f, h * 0.67f, w * 0.14f, h * 0.56f, w * 0.20f, h * 0.50f)
                    cubicTo(w * 0.23f, h * 0.47f, w * 0.27f, h * 0.47f, w * 0.29f, h * 0.48f)
                    cubicTo(w * 0.32f, h * 0.34f, w * 0.49f, h * 0.28f, w * 0.61f, h * 0.37f)
                    cubicTo(w * 0.65f, h * 0.40f, w * 0.68f, h * 0.45f, w * 0.69f, h * 0.49f)
                    cubicTo(w * 0.77f, h * 0.48f, w * 0.85f, h * 0.54f, w * 0.83f, h * 0.62f)
                    cubicTo(w * 0.82f, h * 0.65f, w * 0.79f, h * 0.67f, w * 0.74f, h * 0.67f)
                    close()
                }
                drawPath(path = cloudPath, color = Color.White)

                // Subtle warm amber speed underline under the cloud
                drawRoundRect(
                    color = Color(0xFFFFD8A8),
                    topLeft = Offset(w * 0.30f, h * 0.73f),
                    size = Size(w * 0.40f, h * 0.065f),
                    cornerRadius = CornerRadius(h * 0.04f, h * 0.04f)
                )
            }

            VpnProvider.SELF_HOSTED -> {
                val bgBrush = Brush.linearGradient(
                    colors = listOf(Color(0xFF14B8A6), Color(0xFF0F766E)),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                )
                drawRoundRect(
                    brush = bgBrush,
                    cornerRadius = CornerRadius(r, r)
                )
                // Soft mint highlight
                drawCircle(
                    color = Color(0xFF99F6E4).copy(alpha = 0.20f),
                    radius = w * 0.44f,
                    center = Offset(w * 0.80f, h * 0.20f)
                )
                // Stylized two-slot server rack
                val slotW = w * 0.58f
                val slotH = h * 0.19f
                val slotX = (w - slotW) / 2f
                val slotCorner = CornerRadius(h * 0.055f, h * 0.055f)

                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(slotX, h * 0.28f),
                    size = Size(slotW, slotH),
                    cornerRadius = slotCorner
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.90f),
                    topLeft = Offset(slotX, h * 0.53f),
                    size = Size(slotW, slotH),
                    cornerRadius = slotCorner
                )
                // Status LED dots
                drawCircle(
                    color = Color(0xFF0F766E),
                    radius = w * 0.038f,
                    center = Offset(slotX + slotW * 0.18f, h * 0.375f)
                )
                drawCircle(
                    color = Color(0xFF0F766E),
                    radius = w * 0.038f,
                    center = Offset(slotX + slotW * 0.18f, h * 0.625f)
                )
                // Rack vent lines
                drawRoundRect(
                    color = Color(0xFF14B8A6).copy(alpha = 0.65f),
                    topLeft = Offset(slotX + slotW * 0.34f, h * 0.355f),
                    size = Size(slotW * 0.50f, h * 0.042f),
                    cornerRadius = CornerRadius(h * 0.02f, h * 0.02f)
                )
                drawRoundRect(
                    color = Color(0xFF14B8A6).copy(alpha = 0.65f),
                    topLeft = Offset(slotX + slotW * 0.34f, h * 0.605f),
                    size = Size(slotW * 0.50f, h * 0.042f),
                    cornerRadius = CornerRadius(h * 0.02f, h * 0.02f)
                )
            }

            VpnProvider.PROTON_VPN -> {
                val bgBrush = Brush.linearGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFF8C6DFF), Color(0xFF5632D8))
                    } else {
                        listOf(Color(0xFF7D5CFF), Color(0xFF512DD4))
                    },
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                )
                drawRoundRect(
                    brush = bgBrush,
                    cornerRadius = CornerRadius(r, r)
                )
                // Soft violet-mint glow at top-right
                drawCircle(
                    color = Color(0xFF67F2C9).copy(alpha = 0.18f),
                    radius = w * 0.42f,
                    center = Offset(w * 0.82f, h * 0.20f)
                )

                // Stylized Proton VPN shield / inverted triangle emblem
                val outerV = Path().apply {
                    moveTo(w * 0.25f, h * 0.32f)
                    lineTo(w * 0.75f, h * 0.32f)
                    lineTo(w * 0.50f, h * 0.74f)
                    close()
                }
                drawPath(
                    path = outerV,
                    color = Color.White,
                    style = Stroke(
                        width = w * 0.095f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
                // Mint-cyan inner facet
                val innerFacet = Path().apply {
                    moveTo(w * 0.39f, h * 0.40f)
                    lineTo(w * 0.66f, h * 0.40f)
                    lineTo(w * 0.50f, h * 0.66f)
                    close()
                }
                drawPath(
                    path = innerFacet,
                    color = Color(0xFF67F2C9)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderLocationSheet(
    activeProvider: VpnProvider,
    currentProtonLabel: String?,
    currentSelfHostedLabel: String? = null,
    onSelectWarp: () -> Unit,
    onSelectProton: () -> Unit,
    onSelectSelfHosted: () -> Unit = {},
    vlessSummaryLabel: String? = null,
    onOpenVless: () -> Unit = {},
    onDeployVps: () -> Unit = {},
    onImportProfile: () -> Unit,
    onDismiss: () -> Unit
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
                .padding(horizontal = GlwarpTokens.ScreenPadding)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlwarpSheetHeader(
                title = "Выбор провайдера",
                subtitle = "Маршрут подключения и профиль",
                onDismiss = onDismiss
            )

            GlwarpGroupedCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                ProviderChoiceRow(
                    provider = VpnProvider.CLOUDFLARE_WARP,
                    title = "Cloudflare WARP",
                    subtitle = "Быстро, без выбора страны",
                    selected = activeProvider == VpnProvider.CLOUDFLARE_WARP,
                    onClick = onSelectWarp
                )
                GlwarpInsetDivider(startIndent = 68.dp)
                ProviderChoiceRow(
                    provider = VpnProvider.PROTON_VPN,
                    title = "Proton VPN",
                    subtitle = currentProtonLabel ?: "Выбор страны и сервера",
                    selected = activeProvider == VpnProvider.PROTON_VPN,
                    onClick = onSelectProton
                )
                GlwarpInsetDivider(startIndent = 68.dp)
                ProviderChoiceRow(
                    provider = VpnProvider.SELF_HOSTED,
                    title = "Свой сервер (VPS)",
                    subtitle = currentSelfHostedLabel ?: "AWG 3.1 макс. обфускация",
                    selected = activeProvider == VpnProvider.SELF_HOSTED,
                    onClick = onSelectSelfHosted
                )
                GlwarpInsetDivider(startIndent = 68.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenVless)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Hub,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "VLESS · WARP → VLESS",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = vlessSummaryLabel ?: "Подписки VLESS и каскад через WARP",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            FilledTonalButton(
                onClick = onDeployVps,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Dns,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Развернуть свой сервер (VPS)")
            }

            OutlinedButton(
                onClick = onImportProfile,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Импортировать свой профиль")
            }
        }
    }
}

@Composable
private fun ProviderChoiceRow(
    provider: VpnProvider,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.40f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ProviderBrandIcon(
            provider = provider,
            size = 40.dp
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Активен",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsBottomSheet(
    vpnStatus: VpnStatus,
    trafficStatsFlow: StateFlow<VpnTrafficStats>,
    selectedConfig: GeneratedConfig?,
    diagnosticReport: DiagnosticReport,
    autoPortPickerState: AutoPortPickerState,
    connectedAccent: Color,
    warningAmber: Color,
    onRunDiagnostics: () -> Unit,
    onStartAutoRecovery: () -> Unit,
    onCancelAutoRecovery: () -> Unit,
    onOpenFullDiagnostics: () -> Unit,
    onOpenWarpScanner: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Strictly isolated inside this bottom sheet (never hoisted to ConnectScreen or GlwarpApp).
    val trafficStats by trafficStatsFlow.collectAsState()
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(vpnStatus.state, trafficStats.lastHandshakeMillis) {
        while (vpnStatus.state == VpnConnectionState.CONNECTED ||
            vpnStatus.state == VpnConnectionState.RECOVERING
        ) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val exitIp = diagnosticReport.exitIp ?: vpnStatus.exitIp
    val exitCountry = diagnosticReport.exitCountryCode ?: vpnStatus.exitCountryCode
    val exitColo = diagnosticReport.exitColo ?: vpnStatus.exitColo
    val countryRu = CountryCatalog.countryNameRu(exitCountry) ?: exitCountry
    val locationDisplay = buildList {
        if (!countryRu.isNullOrBlank()) add(countryRu)
        if (!exitColo.isNullOrBlank()) add(exitColo)
    }.joinToString(" · ").ifBlank { "Не определён" }

    val handshakeLabel = when {
        vpnStatus.state != VpnConnectionState.CONNECTED &&
            vpnStatus.state != VpnConnectionState.RECOVERING -> "Нет подключения"
        trafficStats.lastHandshakeMillis <= 0L -> "Ожидание…"
        else -> {
            val ageSec = ((nowMillis - trafficStats.lastHandshakeMillis).coerceAtLeast(0L)) / 1000L
            "${ageSec}с назад"
        }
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = GlwarpTokens.ScreenPadding)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlwarpSheetHeader(
                title = "Диагностика",
                subtitle = when {
                    vpnStatus.state == VpnConnectionState.CONNECTED &&
                        vpnStatus.verificationState == TunnelVerificationState.VERIFIED -> "Туннель активен и проверен"
                    vpnStatus.state == VpnConnectionState.CONNECTED -> "Туннель подключён"
                    vpnStatus.state == VpnConnectionState.RECOVERING -> "Выполняется автопочинка"
                    else -> "Состояние и быстрая починка"
                },
                onDismiss = onDismiss
            )

            if (diagnosticReport.isRunning || autoPortPickerState.isRunning) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                )
                if (autoPortPickerState.isRunning && autoPortPickerState.statusText.isNotBlank()) {
                    Text(
                        text = autoPortPickerState.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = warningAmber
                    )
                }
            }

            GlwarpGroupedCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    DiagnosticMetricRow(
                        label = "Выходной IP",
                        value = exitIp ?: "—"
                    )
                    GlwarpInsetDivider(startIndent = 16.dp)
                    DiagnosticMetricRow(
                        label = "Страна / узел",
                        value = locationDisplay
                    )
                    GlwarpInsetDivider(startIndent = 16.dp)
                    DiagnosticMetricRow(
                        label = "Протокол",
                        value = selectedConfig?.protocolSummaryLabel() ?: "AWG 3.1"
                    )
                    GlwarpInsetDivider(startIndent = 16.dp)
                    DiagnosticMetricRow(
                        label = "Активный профиль",
                        value = selectedConfig?.v2LocationCardTitle() ?: "Не выбран"
                    )
                    GlwarpInsetDivider(startIndent = 16.dp)
                    DiagnosticMetricRow(
                        label = "Handshake",
                        value = handshakeLabel
                    )
                    GlwarpInsetDivider(startIndent = 16.dp)
                    DiagnosticMetricRow(
                        label = "Трафик",
                        value = "↓ ${formatTrafficBytes(trafficStats.rxBytes)}  •  ↑ ${formatTrafficBytes(trafficStats.txBytes)}"
                    )
                }
            }

            if (diagnosticReport.summaryTitle.isNotBlank()) {
                GlwarpGroupedCard(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = diagnosticReport.summaryTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (diagnosticReport.summaryAdvice.isNotBlank()) {
                            Text(
                                text = diagnosticReport.summaryAdvice,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onRunDiagnostics,
                    enabled = !diagnosticReport.isRunning,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Перепроверить", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (autoPortPickerState.isRunning) {
                    OutlinedButton(
                        onClick = onCancelAutoRecovery,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Text("Остановить", maxLines = 1)
                    }
                } else {
                    Button(
                        onClick = onStartAutoRecovery,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Автопочинка", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectedConfig?.provider == null || selectedConfig.provider == VpnProvider.CLOUDFLARE_WARP) {
                    TextButton(onClick = onOpenWarpScanner) {
                        Icon(
                            imageVector = Icons.Rounded.Radar,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Сканер WARP")
                    }
                }
                TextButton(onClick = onOpenFullDiagnostics) {
                    Text("Подробная диагностика")
                }
            }
        }
    }
}

@Composable
private fun DiagnosticMetricRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatTrafficBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes Б"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f КБ", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f МБ", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f ГБ", gb)
}

@Composable
private fun QuickBypassParamsCard(
    junkValue: String,
    portValue: String,
    sniValue: String,
    showJunkAndPort: Boolean = true,
    enabled: Boolean,
    onJunkClick: () -> Unit,
    onQuickCycleJunk: () -> Unit,
    onPortClick: () -> Unit,
    onQuickRerollPort: () -> Unit,
    onSniClick: () -> Unit,
    onQuickRerollSni: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        GlwarpSectionHeader(
            title = if (showJunkAndPort) "Параметры обхода" else "Маскировка трафика"
        )
        GlwarpGroupedCard {
            if (showJunkAndPort) {
                QuickBypassRow(
                    icon = Icons.Rounded.Tune,
                    label = "Мусор (Jc/Jmin/Jmax)",
                    value = junkValue,
                    enabled = enabled,
                    rerollContentDescription = "Сменить мусор",
                    onClick = onJunkClick,
                    onQuickReroll = onQuickCycleJunk
                )

                GlwarpInsetDivider(startIndent = 64.dp)

                QuickBypassRow(
                    icon = Icons.Rounded.Router,
                    label = "Порт / эндпоинт",
                    value = portValue,
                    enabled = enabled,
                    rerollContentDescription = "Случайный порт",
                    onClick = onPortClick,
                    onQuickReroll = onQuickRerollPort
                )

                GlwarpInsetDivider(startIndent = 64.dp)
            }

            QuickBypassRow(
                icon = Icons.Rounded.Language,
                label = "SNI маскировка",
                value = sniValue,
                enabled = enabled,
                rerollContentDescription = "Случайный SNI",
                onClick = onSniClick,
                onQuickReroll = onQuickRerollSni
            )
        }
    }
}

@Composable
private fun QuickBypassRow(
    icon: ImageVector,
    label: String,
    value: String,
    enabled: Boolean,
    rerollContentDescription: String,
    onClick: () -> Unit,
    onQuickReroll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 16.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onQuickReroll,
            enabled = enabled,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = rerollContentDescription,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp)
            )
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(19.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuickJunkBottomSheet(
    selectedConfig: GeneratedConfig?,
    settings: GeneratorSettings,
    onApply: (JunkPreset, String, String, String) -> Unit,
    onCycle: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialPreset = remember(selectedConfig?.content, settings.junkPreset) {
        val jc = selectedConfig?.content?.let { extractConfigInt(it, "Jc") }
        val jmin = selectedConfig?.content?.let { extractConfigInt(it, "Jmin") }
        val jmax = selectedConfig?.content?.let { extractConfigInt(it, "Jmax") }
        if (jc != null && jmin != null && jmax != null) {
            JunkPreset.entries.firstOrNull {
                it != JunkPreset.CUSTOM && it.jc == jc && it.jmin == jmin && it.jmax == jmax
            } ?: JunkPreset.CUSTOM
        } else {
            settings.junkPreset
        }
    }
    var chosenPreset by remember { mutableStateOf(initialPreset) }
    var customJc by remember {
        mutableStateOf(
            selectedConfig?.content?.let { extractConfigInt(it, "Jc")?.toString() }
                ?: settings.customJc
        )
    }
    var customJmin by remember {
        mutableStateOf(
            selectedConfig?.content?.let { extractConfigInt(it, "Jmin")?.toString() }
                ?: settings.customJmin
        )
    }
    var customJmax by remember {
        mutableStateOf(
            selectedConfig?.content?.let { extractConfigInt(it, "Jmax")?.toString() }
                ?: settings.customJmax
        )
    }

    val previewSettings = settings.copy(
        junkPreset = chosenPreset,
        customJc = customJc,
        customJmin = customJmin,
        customJmax = customJmax
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlwarpSheetHeader(
                title = "Мусорные пакеты",
                subtitle = "Пресеты или ручные значения Jc / Jmin / Jmax",
                onDismiss = onDismiss
            )

            Text(
                text = "При активном VPN туннель переподключится сразу после применения.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                JunkPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = chosenPreset == preset,
                        onClick = { chosenPreset = preset },
                        label = { Text(preset.label) }
                    )
                }
            }

            AnimatedVisibility(visible = chosenPreset == JunkPreset.CUSTOM) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customJc,
                        onValueChange = { customJc = it.filter(Char::isDigit).take(3) },
                        label = { Text("Jc") },
                        singleLine = true,
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customJmin,
                        onValueChange = { customJmin = it.filter(Char::isDigit).take(4) },
                        label = { Text("Jmin") },
                        singleLine = true,
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customJmax,
                        onValueChange = { customJmax = it.filter(Char::isDigit).take(4) },
                        label = { Text("Jmax") },
                        singleLine = true,
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            AnimatedVisibility(visible = previewSettings.hasJunkMtuConflict) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    color = GlwarpTheme.colors.dangerContainer
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = GlwarpTheme.colors.danger,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Jmax (${previewSettings.effectiveJmax}) слишком велик для MTU ${previewSettings.resolvedMtu}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = GlwarpTheme.colors.danger
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onCycle,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Следующий", maxLines = 1)
                }
                Button(
                    onClick = { onApply(chosenPreset, customJc, customJmin, customJmax) },
                    enabled = !previewSettings.hasJunkMtuConflict,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text("Применить", maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuickPortBottomSheet(
    activeProvider: VpnProvider,
    selectedConfig: GeneratedConfig?,
    settings: GeneratorSettings,
    onApply: (String) -> Unit,
    onRandom: () -> Unit,
    onOpenScanner: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isProton = activeProvider == VpnProvider.PROTON_VPN
    val isSelfHosted = activeProvider == VpnProvider.SELF_HOSTED
    val currentEndpoint = remember(selectedConfig?.content) {
        selectedConfig?.extractEndpoint().orEmpty()
    }
    val currentPort = remember(currentEndpoint, isProton, settings.protonPort) {
        currentEndpoint.substringAfterLast(':', "").toIntOrNull()
            ?: if (isProton) settings.protonPort else null
    }
    var inputText by remember {
        mutableStateOf(
            when {
                isProton -> (currentPort ?: settings.protonPort).toString()
                isSelfHosted -> currentEndpoint
                else -> currentEndpoint.ifBlank { settings.customEndpoint }
            }
        )
    }

    val quickPorts = remember(activeProvider) {
        when (activeProvider) {
            VpnProvider.PROTON_VPN -> ProtonDefaults.PORTS
            VpnProvider.SELF_HOSTED -> availableEndpointPorts(VpnProvider.SELF_HOSTED)
            VpnProvider.CLOUDFLARE_WARP -> (ConfigGenerator.resilientLtePorts + listOf(2371, 4198)).distinct()
        }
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlwarpSheetHeader(
                title = when (activeProvider) {
                    VpnProvider.PROTON_VPN -> "Порт Proton VPN"
                    VpnProvider.SELF_HOSTED -> "Порт своего сервера"
                    VpnProvider.CLOUDFLARE_WARP -> "Порт и эндпоинт WARP"
                },
                subtitle = when (activeProvider) {
                    VpnProvider.PROTON_VPN -> "UDP-порт сервера Proton"
                    VpnProvider.SELF_HOSTED -> "UDP-порт или IP:порт VPS"
                    VpnProvider.CLOUDFLARE_WARP -> "Смена порта или IP:порт"
                },
                onDismiss = onDismiss
            )

            Text(
                text = when (activeProvider) {
                    VpnProvider.PROTON_VPN ->
                        "Выберите UDP-порт сервера Proton или нажмите «Случайный», чтобы сменить локальный сокет и SNI."
                    VpnProvider.SELF_HOSTED ->
                        "Укажите UDP-порт или IP:порт своего VPS. Кнопка «Случайный» меняет локальный порт и SNI, не меняя IP:Port VPS."
                    VpnProvider.CLOUDFLARE_WARP ->
                        "Нажмите на порт, чтобы сменить его на текущем IP, введите свой IP:порт или выберите «Случайный»."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickPorts.forEach { port ->
                    val isSelected = currentPort == port || inputText.trim() == port.toString() ||
                        inputText.trim().endsWith(":$port")
                    FilterChip(
                        selected = isSelected,
                        onClick = { onApply(port.toString()) },
                        label = { Text(port.toString()) }
                    )
                }
            }

            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                label = {
                    Text(if (isProton) "Порт (1–65535)" else "Порт или IP:порт")
                },
                placeholder = {
                    Text(
                        when (activeProvider) {
                            VpnProvider.PROTON_VPN -> "51820"
                            VpnProvider.SELF_HOSTED -> "443 или 203.0.113.10:443"
                            VpnProvider.CLOUDFLARE_WARP -> "2408 или 162.159.192.1:2408"
                        }
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isProton) KeyboardType.Number else KeyboardType.Ascii
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onRandom,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Случайный", maxLines = 1)
                }
                Button(
                    onClick = { onApply(inputText) },
                    enabled = inputText.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text("Применить", maxLines = 1)
                }
            }

            if (activeProvider == VpnProvider.CLOUDFLARE_WARP) {
                OutlinedButton(
                    onClick = onOpenScanner,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 11.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radar,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Сканер WARP — найти быстрый IP:Port", maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuickSniBottomSheet(
    currentSni: String,
    onApply: (String) -> Unit,
    onRandom: () -> Unit,
    onOpenScanner: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var domainInput by remember { mutableStateOf(currentSni) }
    val popularSnis = remember {
        ConfigGenerator.neutralRuDomains.take(12)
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlwarpSheetHeader(
                title = "SNI маскировка (I1)",
                subtitle = "Домен для маскировки QUIC-хендшейка",
                onDismiss = onDismiss
            )

            Text(
                text = "Выберите домен для маскировки QUIC-хендшейка (I1) или введите свой. При активном VPN туннель переподключится сразу.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                popularSnis.forEach { domain ->
                    FilterChip(
                        selected = domainInput.trim().equals(domain, ignoreCase = true),
                        onClick = { onApply(domain) },
                        label = { Text(domain) }
                    )
                }
            }

            OutlinedTextField(
                value = domainInput,
                onValueChange = { domainInput = it },
                label = { Text("Свой домен SNI") },
                placeholder = { Text("dnevnik.ru") },
                singleLine = true,
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onRandom,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Случайный", maxLines = 1)
                }
                Button(
                    onClick = { onApply(domainInput) },
                    enabled = domainInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text("Применить", maxLines = 1)
                }
            }
        }
    }
}

private fun extractConfigInt(content: String, key: String): Int? =
    content.lineSequence()
        .map { it.trim() }
        .firstOrNull { line ->
            line.startsWith(key, ignoreCase = true) && line.contains('=') &&
                line.substringBefore('=').trim().equals(key, ignoreCase = true)
        }
        ?.substringAfter('=')
        ?.trim()
        ?.toIntOrNull()

private fun extractJunkSummary(config: GeneratedConfig?, settings: GeneratorSettings): String {
    val content = config?.content
    if (content != null) {
        val jc = extractConfigInt(content, "Jc")
        val jmin = extractConfigInt(content, "Jmin")
        val jmax = extractConfigInt(content, "Jmax")
        if (jc != null && jmin != null && jmax != null) {
            val matched = JunkPreset.entries.firstOrNull {
                it != JunkPreset.CUSTOM && it.jc == jc && it.jmin == jmin && it.jmax == jmax
            }
            return matched?.label ?: "$jc/$jmin/$jmax"
        }
    }
    return if (settings.junkPreset == JunkPreset.CUSTOM) {
        "Свой (${settings.effectiveJc}/${settings.effectiveJmin}/${settings.effectiveJmax})"
    } else {
        settings.junkPreset.label
    }
}

private fun extractPortSummary(
    config: GeneratedConfig?,
    provider: VpnProvider,
    settings: GeneratorSettings
): String {
    val endpoint = config?.extractEndpoint()?.takeIf { it.isNotBlank() }
    if (provider == VpnProvider.PROTON_VPN) {
        val remotePort = endpoint?.substringAfterLast(':', "")?.toIntOrNull() ?: settings.protonPort
        val localPort = config?.content?.let { AwgConfigSanitizer.extractListenPort(it) }
        return if (localPort != null) {
            "Порт $remotePort · лок. $localPort"
        } else {
            "Порт $remotePort"
        }
    }
    if (provider == VpnProvider.SELF_HOSTED) {
        val localPort = config?.content?.let { AwgConfigSanitizer.extractListenPort(it) }
        return when {
            endpoint != null && localPort != null -> "$endpoint · лок. $localPort"
            endpoint != null -> endpoint
            else -> "Не настроен"
        }
    }
    return endpoint ?: settings.customEndpoint.trim().takeIf { it.isNotBlank() } ?: "Авто"
}

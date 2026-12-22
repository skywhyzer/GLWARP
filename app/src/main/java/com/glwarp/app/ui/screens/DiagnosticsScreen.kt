package com.glwarp.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.model.AutoPortPickerState
import com.glwarp.app.model.DiagnosticCheckItem
import com.glwarp.app.model.DiagnosticCheckStatus
import com.glwarp.app.model.DiagnosticReport
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.ui.components.CompactInfoChip
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsScreen(
    report: DiagnosticReport,
    vpnStatus: VpnStatus,
    autoPortPickerState: AutoPortPickerState = AutoPortPickerState(),
    onRunDiagnostics: () -> Unit,
    onCopyReport: () -> Unit,
    onRerollEndpoint: () -> Unit,
    onRerollSni: () -> Unit = {},
    onCycleJunk: () -> Unit,
    onAutoPickPort: () -> Unit = {},
    onCancelAutoPickPort: () -> Unit = {},
    onOpenSettingsTuner: () -> Unit = {},
    onOpenWarpScanner: () -> Unit = {},
    onShowHelp: (HelpTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) {
        if (!report.isRunning) {
            onRunDiagnostics()
        }
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val okGreen = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val warnAmber = if (isDark) Color(0xFFFFB74D) else Color(0xFFB26A00)
    val errorRed = MaterialTheme.colorScheme.error

    val hasIssues = report.checks.any {
        it.status == DiagnosticCheckStatus.WARNING || it.status == DiagnosticCheckStatus.ERROR
    }
    val showRecoveryRow = (vpnStatus.state == VpnConnectionState.CONNECTED ||
        vpnStatus.state == VpnConnectionState.ERROR) && hasIssues
    val showTunerShortcut = !report.isRunning &&
        !report.whitelistSuspected &&
        (showRecoveryRow || (hasIssues && vpnStatus.state == VpnConnectionState.DISCONNECTED))

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "summary_card") {
            DiagnosticsSummaryCard(
                report = report,
                vpnStatus = vpnStatus,
                okGreen = okGreen,
                warnAmber = warnAmber,
                onShowHelp = { onShowHelp(GlwarpHelpTopics.diagnosticsOverview) }
            )
        }

        item(key = "action_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onRunDiagnostics,
                    enabled = !report.isRunning,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    if (report.isRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Проверка…",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Проверить снова",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onCopyReport,
                    enabled = report.checks.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Скопировать отчёт",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item(key = "auto_port_picker") {
            AnimatedVisibility(visible = autoPortPickerState.isRunning) {
                AutoPortPickerProgressCard(
                    state = autoPortPickerState,
                    onCancel = onCancelAutoPickPort
                )
            }
        }

        item(key = "warp_scanner_shortcut") {
            OutlinedButton(
                onClick = onOpenWarpScanner,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Radar,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Сканер WARP (поиск IP:Port)",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        item(key = "tuner_shortcut") {
            AnimatedVisibility(visible = showTunerShortcut) {
                FilledTonalButton(
                    onClick = onOpenSettingsTuner,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Мастер подбора настроек",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item(key = "recovery_row") {
            AnimatedVisibility(visible = showRecoveryRow) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onAutoPickPort,
                        enabled = !autoPortPickerState.isRunning,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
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
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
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
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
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

                    OutlinedButton(
                        onClick = onCycleJunk,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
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
                }
            }
        }

        items(
            items = report.checks,
            key = { it.id }
        ) { item ->
            DiagnosticCheckCard(
                item = item,
                okGreen = okGreen,
                warnAmber = warnAmber,
                errorRed = errorRed
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticsSummaryCard(
    report: DiagnosticReport,
    vpnStatus: VpnStatus,
    okGreen: Color,
    warnAmber: Color,
    onShowHelp: () -> Unit
) {
    val headerTitle = report.summaryTitle.ifBlank {
        if (report.isRunning) "Выполняется диагностика…" else "Готово к проверке"
    }
    val activeProvider = vpnStatus.activeConfig?.provider
        ?.takeIf { vpnStatus.state == VpnConnectionState.CONNECTED }
    val warpNormalized = report.warpState?.trim()?.lowercase(Locale.US)
    val isWarpActive = warpNormalized == "on" || warpNormalized == "plus"
    val resolvedCountryCode = if (activeProvider != null) {
        DiagnosticsEngine.resolveExitCountryForProvider(
            provider = activeProvider,
            loc = report.exitCountryCode,
            colo = report.exitColo
        )
    } else {
        report.exitCountryCode
    }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val tealAccent = if (isDark) Color(0xFF5EEAD4) else Color(0xFF0F766E)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                HelpIconButton(onClick = onShowHelp)
            }

            if (report.summaryAdvice.isNotBlank()) {
                Text(
                    text = report.summaryAdvice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (report.whitelistSuspected) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = warnAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, warnAmber.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = warnAmber,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(20.dp)
                        )
                        Text(
                            text = "Вероятен полный белый список (БС): российские сайты открываются, а зарубежные цели недоступны. AWG/WARP/Proton под полным БС не работают, пока оператор не отключит БС.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (!report.exitIp.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = report.exitIp,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        Text(
                            text = DiagnosticsEngine.formatCountry(resolvedCountryCode),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        if (!report.exitColo.isNullOrBlank()) {
                            Text(
                                text = "узел ${report.exitColo}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                        val (chipText, chipBg, chipFg) = when {
                            activeProvider == VpnProvider.SELF_HOSTED -> Triple(
                                "Свой VPS",
                                tealAccent.copy(alpha = 0.16f),
                                tealAccent
                            )
                            activeProvider == VpnProvider.PROTON_VPN -> Triple(
                                "Proton VPN",
                                okGreen.copy(alpha = 0.16f),
                                okGreen
                            )
                            isWarpActive -> Triple(
                                "WARP активен",
                                okGreen.copy(alpha = 0.16f),
                                okGreen
                            )
                            else -> Triple(
                                "Без WARP",
                                MaterialTheme.colorScheme.surfaceContainerHighest,
                                MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CompactInfoChip(
                            text = chipText,
                            modifier = Modifier.align(Alignment.CenterVertically),
                            containerColor = chipBg,
                            contentColor = chipFg
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoPortPickerProgressCard(
    state: AutoPortPickerState,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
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
private fun DiagnosticCheckCard(
    item: DiagnosticCheckItem,
    okGreen: Color,
    warnAmber: Color,
    errorRed: Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (item.status) {
                DiagnosticCheckStatus.OK -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Успешно",
                    tint = okGreen,
                    modifier = Modifier.size(22.dp)
                )
                DiagnosticCheckStatus.WARNING -> Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = "Предупреждение",
                    tint = warnAmber,
                    modifier = Modifier.size(22.dp)
                )
                DiagnosticCheckStatus.ERROR -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Ошибка",
                    tint = errorRed,
                    modifier = Modifier.size(22.dp)
                )
                DiagnosticCheckStatus.RUNNING -> CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.5.dp
                )
                DiagnosticCheckStatus.PENDING -> Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "Ожидание",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = item.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

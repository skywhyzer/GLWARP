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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.WarpScanMode
import com.glwarp.app.model.WarpScanPhase
import com.glwarp.app.model.WarpScanResult
import com.glwarp.app.model.WarpScannerUiState
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WarpScannerScreen(
    state: WarpScannerUiState,
    vpnStatus: VpnStatus,
    currentWarpEndpoint: String?,
    onModeSelected: (WarpScanMode) -> Unit,
    onAwgMaskToggled: (Boolean) -> Unit,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onDisconnectVpn: () -> Unit,
    onApplyEndpoint: (WarpScanResult) -> Unit,
    onCopyEndpoint: (String) -> Unit,
    onSaveTopToMemory: () -> Unit,
    onShowHelp: (HelpTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val okGreen = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val warnAmber = if (isDark) Color(0xFFFFB74D) else Color(0xFFB26A00)
    val errorRed = MaterialTheme.colorScheme.error
    val isVpnActive = vpnStatus.state == VpnConnectionState.CONNECTED ||
        vpnStatus.state == VpnConnectionState.CONNECTING

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "scanner_controls") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Поиск живых IP:Port WARP",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            val subtitle = buildString {
                                if (state.networkLabel.isNotBlank()) {
                                    append(state.networkLabel)
                                }
                                if (!currentWarpEndpoint.isNullOrBlank()) {
                                    if (isNotEmpty()) append(" • ")
                                    append("текущий: ")
                                    append(currentWarpEndpoint)
                                }
                            }
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HelpIconButton(
                            onClick = { onShowHelp(GlwarpHelpTopics.warpScannerOverview) }
                        )
                    }

                    AnimatedVisibility(visible = isVpnActive) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "VPN активен — пакеты GLWARP идут напрямую, но для точного пинга лучше временно отключить VPN.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onDisconnectVpn,
                                    enabled = !state.isRunning,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Откл.")
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Режим сканирования",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            WarpScanMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.mode == mode,
                                    onClick = { onModeSelected(mode) },
                                    enabled = !state.isRunning,
                                    modifier = Modifier.weight(1f),
                                    label = {
                                        Column(
                                            modifier = Modifier.padding(vertical = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(1.dp)
                                        ) {
                                            Text(
                                                text = mode.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = mode.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "AWG-маска для DPI (I1 + Jc)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Шлёт QUIC-маску и мусор перед Handshake, чтобы пробить ТСПУ",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.useAwgMask,
                            onCheckedChange = onAwgMaskToggled,
                            enabled = !state.isRunning
                        )
                    }

                    if (state.isRunning) {
                        OutlinedButton(
                            onClick = onCancelScan,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Остановить сканирование")
                        }
                    } else {
                        Button(
                            onClick = onStartScan,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (state.results.isEmpty()) "Начать сканирование"
                                else "Сканировать снова"
                            )
                        }
                    }
                }
            }
        }

        if (state.phase != WarpScanPhase.IDLE) {
            item(key = "scanner_progress") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (state.phase == WarpScanPhase.ERROR) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (state.isRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else if (state.phase == WarpScanPhase.ERROR) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = errorRed,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else if (state.results.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = okGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Text(
                                text = state.errorMessage ?: state.statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (state.phase == WarpScanPhase.PREPARING) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else if (state.totalCandidates > 0) {
                            LinearProgressIndicator(
                                progress = { state.progressFraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ScannerMetricBadge(
                                text = "Проверено: ${state.scannedCount}/${state.totalCandidates}",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                            ScannerMetricBadge(
                                text = "Найдено: ${state.foundCount}",
                                containerColor = if (state.foundCount > 0) {
                                    okGreen.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                contentColor = if (state.foundCount > 0) {
                                    okGreen
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (state.elapsedMs > 0L) {
                                val sec = String.format(Locale.US, "%.1f с", state.elapsedMs / 1000.0)
                                ScannerMetricBadge(
                                    text = sec,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!state.isRunning && state.results.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onSaveTopToMemory,
                                    enabled = !state.savedTopToMemory,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (state.savedTopToMemory) {
                                            Icons.Rounded.BookmarkAdded
                                        } else {
                                            Icons.Rounded.BookmarkBorder
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (state.savedTopToMemory) "В базе" else "В базу сети",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = { onApplyEndpoint(state.results.first()) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Применить лучший",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.results.isNotEmpty()) {
            item(key = "results_header") {
                Text(
                    text = "Найденные адреса (${state.results.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            itemsIndexed(
                items = state.results,
                key = { _, item -> item.endpoint }
            ) { index, item ->
                WarpScanResultCard(
                    rank = index + 1,
                    result = item,
                    isApplied = state.appliedEndpoint == item.endpoint,
                    isCurrent = currentWarpEndpoint == item.endpoint,
                    okGreen = okGreen,
                    warnAmber = warnAmber,
                    errorRed = errorRed,
                    onApply = { onApplyEndpoint(item) },
                    onCopy = { onCopyEndpoint(item.endpoint) }
                )
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WarpScanResultCard(
    rank: Int,
    result: WarpScanResult,
    isApplied: Boolean,
    isCurrent: Boolean,
    okGreen: Color,
    warnAmber: Color,
    errorRed: Color,
    onApply: () -> Unit,
    onCopy: () -> Unit
) {
    val rttColor = when {
        result.avgRttMs < 85L -> okGreen
        result.avgRttMs < 180L -> warnAmber
        else -> errorRed
    }
    val lossColor = when {
        result.lossPercent == 0 -> okGreen
        result.lossPercent <= 34 -> warnAmber
        else -> errorRed
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = if (isApplied || rank == 1) {
            BorderStroke(
                width = 1.dp,
                color = if (isApplied) okGreen.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            )
        } else null,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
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
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "#$rank",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (rank == 1) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = result.endpoint,
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ScannerMetricBadge(
                        text = "${result.avgRttMs} мс",
                        containerColor = rttColor.copy(alpha = 0.16f),
                        contentColor = rttColor
                    )
                    ScannerMetricBadge(
                        text = if (result.lossPercent == 0) {
                            "0% потерь"
                        } else {
                            "${result.lossPercent}% потерь"
                        },
                        containerColor = lossColor.copy(alpha = 0.14f),
                        contentColor = lossColor
                    )
                    if (result.respondedWithCookie) {
                        ScannerMetricBadge(
                            text = "Cookie",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isApplied) {
                        ScannerMetricBadge(
                            text = "Применён",
                            containerColor = okGreen.copy(alpha = 0.18f),
                            contentColor = okGreen
                        )
                    } else if (isCurrent) {
                        ScannerMetricBadge(
                            text = "Текущий",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Скопировать адрес",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            FilledTonalButton(
                onClick = onApply,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Применить",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ScannerMetricBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

package com.glwarp.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import kotlinx.coroutines.delay
import java.util.Locale

private const val ATTRIBUTION_URL = "https://warp-generation-config.github.io/"

@Composable
fun GeneratorScreen(
    settings: GeneratorSettings,
    loadingTarget: GeneratorTarget?,
    hasCachedKeys: Boolean,
    vpnStatus: VpnStatus,
    onQuickConnectVariantSelected: (Int) -> Unit,
    onToggleQuickConnect: () -> Unit,
    onRerollEndpointAndReconnect: () -> Unit,
    onCycleJunkAndReconnect: () -> Unit,
    onGenerateClick: (GeneratorTarget) -> Unit,
    onOpenSettingsFor: (SettingsSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    val awgVersion = settings.awgVersionLabel
    val clashVersion = settings.clashAwgVersionLabel
    val isBusy = loadingTarget != null

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            VpnHeroCard(
                settings = settings,
                vpnStatus = vpnStatus,
                onQuickConnectVariantSelected = onQuickConnectVariantSelected,
                onToggleQuickConnect = onToggleQuickConnect,
                onRerollEndpointAndReconnect = onRerollEndpointAndReconnect,
                onCycleJunkAndReconnect = onCycleJunkAndReconnect
            )
        }

        item {
            ProfileSummaryCard(
                settings = settings,
                hasCachedKeys = hasCachedKeys,
                onClick = { onOpenSettingsFor(SettingsSection.AWG) }
            )
        }

        item {
            GeneratorCard(
                icon = Icons.Rounded.Shield,
                title = "AmneziaWG",
                badge = "AWG $awgVersion",
                onSettingsClick = { onOpenSettingsFor(SettingsSection.AWG) }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GeneratorActionButton(
                        title = "AWG $awgVersion (1 вариант)",
                        subtitle = "Статическая маска",
                        isLoading = loadingTarget == GeneratorTarget.AWG_V1,
                        enabled = !isBusy,
                        isPrimary = true,
                        onClick = { onGenerateClick(GeneratorTarget.AWG_V1) }
                    )
                    GeneratorActionButton(
                        title = "AWG $awgVersion (2 вариант)",
                        subtitle = "QUIC маска",
                        isLoading = loadingTarget == GeneratorTarget.AWG_V2,
                        enabled = !isBusy,
                        isPrimary = false,
                        onClick = { onGenerateClick(GeneratorTarget.AWG_V2) }
                    )
                    GeneratorActionButton(
                        title = "AWG $awgVersion (3 вариант)",
                        subtitle = "SIP маска",
                        isLoading = loadingTarget == GeneratorTarget.AWG_V3,
                        enabled = !isBusy,
                        isPrimary = false,
                        onClick = { onGenerateClick(GeneratorTarget.AWG_V3) }
                    )
                }
            }
        }

        item {
            GeneratorCard(
                icon = Icons.Rounded.Hub,
                title = "Clash",
                badge = if (settings.clashCombineMasque) "AWG + MASQUE" else "AWG $clashVersion / MASQUE",
                onSettingsClick = { onOpenSettingsFor(SettingsSection.CLASH) }
            ) {
                if (settings.clashCombineMasque) {
                    GeneratorActionButton(
                        title = "AWG и MASQUE",
                        subtitle = "Комбинированный YAML профиль",
                        isLoading = loadingTarget == GeneratorTarget.CLASH_AWG,
                        enabled = !isBusy,
                        isPrimary = true,
                        onClick = { onGenerateClick(GeneratorTarget.CLASH_AWG) }
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CompactGeneratorButton(
                            text = "AWG $clashVersion",
                            isLoading = loadingTarget == GeneratorTarget.CLASH_AWG,
                            enabled = !isBusy,
                            isPrimary = true,
                            onClick = { onGenerateClick(GeneratorTarget.CLASH_AWG) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactGeneratorButton(
                            text = "MASQUE",
                            isLoading = loadingTarget == GeneratorTarget.CLASH_MASQUE,
                            enabled = !isBusy,
                            isPrimary = false,
                            onClick = { onGenerateClick(GeneratorTarget.CLASH_MASQUE) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item {
            GeneratorCard(
                icon = Icons.Rounded.Cable,
                title = "WireSock",
                badge = "AWG 2.0",
                onSettingsClick = { onOpenSettingsFor(SettingsSection.AWG) }
            ) {
                GeneratorActionButton(
                    title = "AWG 2.0",
                    subtitle = "Конфигурация для WireSock Secure Connect",
                    isLoading = loadingTarget == GeneratorTarget.WIRESOCK,
                    enabled = !isBusy,
                    isPrimary = false,
                    onClick = { onGenerateClick(GeneratorTarget.WIRESOCK) }
                )
            }
        }

        item {
            GeneratorCard(
                icon = Icons.Rounded.Public,
                title = "Xray",
                badge = "AWG 2.0",
                onSettingsClick = { onOpenSettingsFor(SettingsSection.AWG) }
            ) {
                GeneratorActionButton(
                    title = "AWG 2.0",
                    subtitle = "JSON-конфиг outbound для Xray-core",
                    isLoading = loadingTarget == GeneratorTarget.XRAY,
                    enabled = !isBusy,
                    isPrimary = false,
                    onClick = { onGenerateClick(GeneratorTarget.XRAY) }
                )
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { uriHandler.openUri(ATTRIBUTION_URL) },
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Алгоритмы генерации WARP / AWG",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "warp-generation-config.github.io",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = "Открыть сайт",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VpnHeroCard(
    settings: GeneratorSettings,
    vpnStatus: VpnStatus,
    onQuickConnectVariantSelected: (Int) -> Unit,
    onToggleQuickConnect: () -> Unit,
    onRerollEndpointAndReconnect: () -> Unit,
    onCycleJunkAndReconnect: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val connectedContainer = if (isDark) Color(0xFF183A26) else Color(0xFFD9F3E1)
    val connectedOnContainer = if (isDark) Color(0xFFC1F0CE) else Color(0xFF0B381B)
    val connectedAccent = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)

    val targetContainerColor = when (vpnStatus.state) {
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHigh
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> MaterialTheme.colorScheme.tertiaryContainer
        VpnConnectionState.CONNECTED -> connectedContainer
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.errorContainer
    }
    val targetContentColor = when (vpnStatus.state) {
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.onSurface
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> MaterialTheme.colorScheme.onTertiaryContainer
        VpnConnectionState.CONNECTED -> connectedOnContainer
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.onErrorContainer
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        label = "vpnHeroContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        label = "vpnHeroContent"
    )

    val isTransitioning = vpnStatus.state == VpnConnectionState.CONNECTING ||
        vpnStatus.state == VpnConnectionState.DISCONNECTING
    val isConnected = vpnStatus.state == VpnConnectionState.CONNECTED

    val statusTitle = when (vpnStatus.state) {
        VpnConnectionState.CONNECTED -> "Подключено"
        VpnConnectionState.CONNECTING -> "Подключение…"
        VpnConnectionState.DISCONNECTING -> "Отключение…"
        VpnConnectionState.ERROR -> "Ошибка подключения"
        VpnConnectionState.DISCONNECTED -> "VPN отключён"
    }

    val statusSubtitle = when (vpnStatus.state) {
        VpnConnectionState.ERROR -> vpnStatus.errorMessage?.takeIf { it.isNotBlank() }
            ?: "Не удалось установить туннель"
        VpnConnectionState.CONNECTED,
        VpnConnectionState.CONNECTING,
        VpnConnectionState.DISCONNECTING -> {
            val parts = buildList {
                vpnStatus.activeConfig?.fileName?.takeIf { it.isNotBlank() }?.let(::add)
                vpnStatus.endpoint.takeIf { it.isNotBlank() }?.let(::add)
            }
            if (parts.isNotEmpty()) parts.joinToString(" • ") else "AmneziaWG туннель"
        }
        VpnConnectionState.DISCONNECTED -> {
            val serverLabel = if (settings.dns.isBlocking) "Стандартный" else settings.server.label
            "Быстрый старт • $serverLabel • ${settings.junkPreset.label}"
        }
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = containerColor,
            contentColor = contentColor
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = statusTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = statusSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val powerButtonContainer = when {
                    isConnected -> connectedAccent
                    vpnStatus.state == VpnConnectionState.ERROR -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }
                val powerButtonContent = when {
                    isConnected -> Color.White
                    vpnStatus.state == VpnConnectionState.ERROR -> MaterialTheme.colorScheme.onError
                    else -> MaterialTheme.colorScheme.onPrimary
                }

                FilledIconButton(
                    onClick = onToggleQuickConnect,
                    enabled = !isTransitioning,
                    shape = CircleShape,
                    modifier = Modifier.size(62.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = powerButtonContainer,
                        contentColor = powerButtonContent,
                        disabledContainerColor = powerButtonContainer.copy(alpha = 0.6f),
                        disabledContentColor = powerButtonContent
                    )
                ) {
                    if (isTransitioning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.8.dp,
                            color = powerButtonContent
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = if (isConnected) "Отключить VPN" else "Подключить VPN",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }

            // Quick AWG variant selector chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val variants = listOf(
                    1 to "1 вариант",
                    2 to "2 · QUIC",
                    3 to "3 · SIP"
                )
                variants.forEach { (variant, label) ->
                    FilterChip(
                        selected = settings.quickConnectVariant == variant,
                        onClick = { onQuickConnectVariantSelected(variant) },
                        enabled = !isTransitioning,
                        label = { Text(label) }
                    )
                }
            }

            // Live stats strip when CONNECTED
            AnimatedVisibility(visible = isConnected) {
                var nowMillis by remember(vpnStatus.connectedSinceMillis) {
                    mutableLongStateOf(System.currentTimeMillis())
                }
                LaunchedEffect(vpnStatus.state, vpnStatus.connectedSinceMillis) {
                    if (vpnStatus.state == VpnConnectionState.CONNECTED) {
                        while (true) {
                            nowMillis = System.currentTimeMillis()
                            delay(1000L)
                        }
                    }
                }

                val elapsedSeconds = if (vpnStatus.connectedSinceMillis > 0L) {
                    ((nowMillis - vpnStatus.connectedSinceMillis).coerceAtLeast(0L)) / 1000L
                } else {
                    0L
                }
                val handshakeText = if (vpnStatus.lastHandshakeMillis > 0L) {
                    val ageSec = ((nowMillis - vpnStatus.lastHandshakeMillis).coerceAtLeast(0L)) / 1000L
                    "Handshake: ${ageSec}с назад"
                } else {
                    "Ожидание…"
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = contentColor.copy(alpha = 0.16f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatMetric(
                            label = "Время",
                            value = formatDuration(elapsedSeconds),
                            contentColor = contentColor
                        )
                        StatMetric(
                            label = "↓ RX",
                            value = formatBytes(vpnStatus.rxBytes),
                            contentColor = contentColor
                        )
                        StatMetric(
                            label = "↑ TX",
                            value = formatBytes(vpnStatus.txBytes),
                            contentColor = contentColor
                        )
                    }

                    Text(
                        text = handshakeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor.copy(alpha = 0.85f)
                    )

                    if (vpnStatus.strippedAwg3Notice) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = contentColor.copy(alpha = 0.85f),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Встроенный туннель: AWG 2.0 (полный AWG 3.x доступен при экспорте)",
                                style = MaterialTheme.typography.bodySmall,
                                color = contentColor.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // Quick recovery buttons when CONNECTED or ERROR
            AnimatedVisibility(
                visible = isConnected || vpnStatus.state == VpnConnectionState.ERROR
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRerollEndpointAndReconnect,
                        enabled = !isTransitioning,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Сменить порт",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onCycleJunkAndReconnect,
                        enabled = !isTransitioning,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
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
    }
}

@Composable
private fun StatMetric(
    label: String,
    value: String,
    contentColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor.copy(alpha = 0.72f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileSummaryCard(
    settings: GeneratorSettings,
    hasCachedKeys: Boolean,
    onClick: () -> Unit
) {
    val serverText = if (settings.dns.isBlocking) {
        "Сервер: Стандартный (блокирующий DNS)"
    } else {
        "Сервер: ${settings.server.label}"
    }
    val splitText = when {
        settings.dns.isBlocking -> "Сайты: недоступно (DNS)"
        settings.selectedSites.isNotEmpty() -> "Сайты: ${settings.selectedSites.size}"
        settings.excludeLan -> "Без LAN"
        else -> "Весь трафик"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        ),
        shape = RoundedCornerShape(20.dp)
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
                    text = "Активный профиль",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasCachedKeys) {
                        SummaryChip(text = "Ключи в кэше")
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Изменить профиль",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryChip(text = serverText)
                SummaryChip(text = "DNS: ${settings.dns.label}")
                SummaryChip(text = "AWG ${settings.awgVersionLabel}")
                SummaryChip(text = if (settings.ipv6Enabled) "IPv6 вкл." else "IPv6 выкл.")
                SummaryChip(text = splitText)
            }
        }
    }
}

@Composable
private fun SummaryChip(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(10.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun GeneratorCard(
    icon: ImageVector,
    title: String,
    badge: String,
    onSettingsClick: () -> Unit,
    content: @Composable () -> Unit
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(8.dp)
                                .size(24.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                IconButton(onClick = onSettingsClick) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Настройки $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            content()
        }
    }
}

@Composable
private fun GeneratorActionButton(
    title: String,
    subtitle: String,
    isLoading: Boolean,
    enabled: Boolean,
    isPrimary: Boolean,
    onClick: () -> Unit
) {
    val contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    if (isPrimary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = contentPadding
        ) {
            ButtonInnerContent(
                title = title,
                subtitle = subtitle,
                isLoading = isLoading,
                subtitleColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                progressColor = MaterialTheme.colorScheme.onPrimary
            )
        }
    } else {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = contentPadding
        ) {
            ButtonInnerContent(
                title = title,
                subtitle = subtitle,
                isLoading = isLoading,
                subtitleColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f),
                progressColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun ButtonInnerContent(
    title: String,
    subtitle: String,
    isLoading: Boolean,
    subtitleColor: Color,
    progressColor: Color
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
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isLoading) {
            Spacer(modifier = Modifier.width(12.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.5.dp,
                color = progressColor
            )
        }
    }
}

@Composable
private fun CompactGeneratorButton(
    text: String,
    isLoading: Boolean,
    enabled: Boolean,
    isPrimary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
    if (isPrimary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(14.dp),
            contentPadding = contentPadding,
            colors = ButtonDefaults.buttonColors()
        ) {
            CompactButtonLabel(
                text = text,
                isLoading = isLoading,
                progressColor = MaterialTheme.colorScheme.onPrimary
            )
        }
    } else {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(14.dp),
            contentPadding = contentPadding
        ) {
            CompactButtonLabel(
                text = text,
                isLoading = isLoading,
                progressColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun CompactButtonLabel(
    text: String,
    isLoading: Boolean,
    progressColor: Color
) {
    if (isLoading) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = progressColor
        )
        Spacer(modifier = Modifier.width(8.dp))
    }
    Text(
        text = text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

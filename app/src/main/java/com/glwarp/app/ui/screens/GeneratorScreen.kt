package com.glwarp.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.WarpKeySource
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun GeneratorScreen(
    settings: GeneratorSettings,
    loadingTarget: GeneratorTarget?,
    generationStatusText: String = "",
    hasCachedKeys: Boolean,
    cachedKeySource: WarpKeySource? = null,
    onGenerateClick: (GeneratorTarget) -> Unit,
    onRefreshKeys: () -> Unit,
    onOpenSettingsFor: (SettingsSection) -> Unit,
    onShowHelp: (HelpTopic) -> Unit,
    protonSessionActive: Boolean = false,
    protonSessionExpiresAtMillis: Long = 0L,
    protonServers: List<ProtonServer> = emptyList(),
    protonSelectedServerId: String? = null,
    protonSelectedCountry: String? = null,
    protonServersLoading: Boolean = false,
    protonStatusText: String = "",
    onProviderSelected: (VpnProvider) -> Unit = {},
    onProtonLoadServers: () -> Unit = {},
    onProtonResetAndRefresh: () -> Unit = {},
    onProtonCountrySelected: (String?) -> Unit = {},
    onProtonServerSelected: (String) -> Unit = {},
    onProtonPortSelected: (Int) -> Unit = {},
    onProtonVariantSelected: (Int) -> Unit = {},
    onGenerateProtonClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isBusy = loadingTarget != null
    val providers = remember { listOf(VpnProvider.CLOUDFLARE_WARP, VpnProvider.PROTON_VPN) }
    val protonCountries = remember(protonServers) {
        protonServers.map { it.exitCountry.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
    }
    val filteredProtonServers = remember(protonServers, protonSelectedCountry) {
        val list = if (protonSelectedCountry.isNullOrBlank()) {
            protonServers
        } else {
            protonServers.filter { it.exitCountry.trim() == protonSelectedCountry }
        }
        list.sortedWith(compareBy<ProtonServer> { it.load }.thenBy { it.name })
    }
    val groupedProtonServers = remember(filteredProtonServers) {
        filteredProtonServers
            .groupBy { it.exitCountry.trim().ifBlank { "XX" } }
            .toSortedMap()
    }
    var expandedProtonCountry by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(protonSelectedCountry) {
        expandedProtonCountry = null
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "provider_switch") {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                providers.forEachIndexed { index, provider ->
                    SegmentedButton(
                        selected = settings.provider == provider,
                        onClick = { onProviderSelected(provider) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = providers.size)
                    ) {
                        Text(
                            text = provider.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (settings.provider == VpnProvider.PROTON_VPN) {
            item(key = "proton_profile_summary") {
                ProtonProfileSummaryCard(
                    settings = settings,
                    onClick = { onOpenSettingsFor(SettingsSection.AWG) },
                    onHelpClick = { onShowHelp(GlwarpHelpTopics.generatorOverview) },
                    onSettingsClick = { onOpenSettingsFor(SettingsSection.AWG) }
                )
            }

            item(key = "proton_session") {
                ProtonSessionCard(
                    sessionActive = protonSessionActive,
                    sessionExpiresAtMillis = protonSessionExpiresAtMillis,
                    serversCount = protonServers.size,
                    loading = protonServersLoading,
                    statusText = protonStatusText,
                    onLoadServers = onProtonLoadServers,
                    onResetAndRefresh = onProtonResetAndRefresh
                )
            }

            if (protonServers.isNotEmpty()) {
                item(key = "proton_country_filter") {
                    ProtonCountryFilterCard(
                        countries = protonCountries,
                        selectedCountry = protonSelectedCountry,
                        onCountrySelected = onProtonCountrySelected
                    )
                }
            }

            item(key = "proton_port") {
                ProtonPortCard(
                    selectedPort = settings.protonPort,
                    onPortSelected = onProtonPortSelected
                )
            }

            item(key = "proton_variant") {
                ProtonVariantCard(
                    selectedVariant = settings.protonVariant,
                    onVariantSelected = onProtonVariantSelected
                )
            }

            item(key = "proton_generate") {
                val selectedServerName = protonServers
                    .firstOrNull { it.id == protonSelectedServerId }
                    ?.name
                    ?.let(::formatProtonServerName)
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
                        AnimatedVisibility(visible = loadingTarget != null) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Создание: ${loadingTarget?.displayTitle.orEmpty()}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)
                                    )
                                    Text(
                                        text = generationStatusText.ifBlank { "Подготовка конфигурации…" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Генерация профиля Proton VPN",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (selectedServerName != null) {
                                "Выбранный сервер: $selectedServerName"
                            } else {
                                "Выберите сервер из списка ниже"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onGenerateProtonClick,
                            enabled = !isBusy && protonServers.isNotEmpty() &&
                                protonSelectedServerId != null && !protonServersLoading,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            if (loadingTarget != null) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.5.dp,
                                    color = LocalContentColor.current
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                            Text(
                                text = "Сгенерировать конфиг",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (protonServers.isNotEmpty()) {
                item(key = "proton_servers_header") {
                    Text(
                        text = "Серверы Proton VPN (${filteredProtonServers.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (groupedProtonServers.isEmpty()) {
                    item(key = "proton_servers_empty") {
                        Text(
                            text = "В выбранной стране нет доступных серверов",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                groupedProtonServers.forEach { (country, servers) ->
                    val expanded = !protonSelectedCountry.isNullOrBlank() ||
                        expandedProtonCountry == country
                    item(key = "proton_country_header_$country") {
                        ProtonCountryGroupHeader(
                            country = country,
                            servers = servers,
                            selectedServerName = servers
                                .firstOrNull { it.id == protonSelectedServerId }
                                ?.name
                                ?.let(::formatProtonServerName),
                            expanded = expanded,
                            collapsible = protonSelectedCountry.isNullOrBlank(),
                            onClick = if (protonSelectedCountry.isNullOrBlank()) {
                                {
                                    expandedProtonCountry =
                                        if (expandedProtonCountry == country) null else country
                                }
                            } else {
                                null
                            }
                        )
                    }
                    if (expanded) {
                        items(
                            items = servers,
                            key = { "proton_server_${it.id}" }
                        ) { server ->
                            ProtonServerItem(
                                server = server,
                                selected = server.id == protonSelectedServerId,
                                onClick = { onProtonServerSelected(server.id) }
                            )
                        }
                    }
                }
            }
        } else {
            item(key = "profile_summary") {
                ProfileSummaryCard(
                    settings = settings,
                    onClick = { onOpenSettingsFor(SettingsSection.AWG) }
                )
            }

            item(key = "card_awg") {
                GeneratorCard(
                    icon = Icons.Rounded.Shield,
                    title = "AmneziaWG",
                    badge = if (settings.isAwg3Enabled) "AWG 3.1" else "AWG 2.0",
                    onHelpClick = { onShowHelp(GlwarpHelpTopics.generatorOverview) },
                    onSettingsClick = { onOpenSettingsFor(SettingsSection.AWG) }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AnimatedVisibility(visible = loadingTarget != null) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Создание: ${loadingTarget?.displayTitle.orEmpty()}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)
                                    )
                                    Text(
                                        text = generationStatusText.ifBlank { "Подготовка конфигурации…" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                                    )
                                }
                            }
                        }

                        GeneratorActionButton(
                            title = "2 вариант · QUIC",
                            recommendedBadge = "Рекомендуется",
                            subtitle = "Маскируется под обычный HTTPS/QUIC-трафик — лучше всего проходит современные блокировки.",
                            isLoading = loadingTarget == GeneratorTarget.AWG_V2,
                            enabled = !isBusy,
                            isPrimary = true,
                            onClick = { onGenerateClick(GeneratorTarget.AWG_V2) }
                        )
                        GeneratorActionButton(
                            title = "1 вариант · Статическая маска",
                            recommendedBadge = null,
                            subtitle = "Классический стабильный пресет — подойдёт, если QUIC не сработал.",
                            isLoading = loadingTarget == GeneratorTarget.AWG_V1,
                            enabled = !isBusy,
                            isPrimary = false,
                            onClick = { onGenerateClick(GeneratorTarget.AWG_V1) }
                        )
                        GeneratorActionButton(
                            title = "3 вариант · SIP маска",
                            recommendedBadge = null,
                            subtitle = "Маскировка под VoIP/SIP-пакеты — запасной вариант для жёстких провайдеров.",
                            isLoading = loadingTarget == GeneratorTarget.AWG_V3,
                            enabled = !isBusy,
                            isPrimary = false,
                            onClick = { onGenerateClick(GeneratorTarget.AWG_V3) }
                        )
                        GeneratorActionButton(
                            title = "4 вариант · Комби (I1–I3)",
                            recommendedBadge = "I1–I3",
                            subtitle = "Комбинированная обфускация: короткий QUIC-пакет (I1), фрагмент заголовка (I2) и энтропия <r 53> (I3) для жёсткого DPI.",
                            isLoading = loadingTarget == GeneratorTarget.AWG_V4,
                            enabled = !isBusy,
                            isPrimary = false,
                            onClick = { onGenerateClick(GeneratorTarget.AWG_V4) }
                        )
                    }
                }
            }

            item(key = "warp_keys") {
                WarpKeysCard(
                    hasCachedKeys = hasCachedKeys,
                    cachedKeySource = cachedKeySource,
                    enabled = !isBusy,
                    onRefreshKeys = onRefreshKeys,
                    onHelpClick = { onShowHelp(GlwarpHelpTopics.warpKeys) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileSummaryCard(
    settings: GeneratorSettings,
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
                    text = "Текущие параметры профиля",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Изменить параметры профиля",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryChip(text = "Протокол: ${settings.awg3Mode.label}")
                SummaryChip(text = serverText)
                SummaryChip(text = "DNS: ${settings.dns.label}")
                SummaryChip(text = "Мусор: ${settings.junkPreset.label}")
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
    onHelpClick: () -> Unit,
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

                Row(verticalAlignment = Alignment.CenterVertically) {
                    HelpIconButton(
                        onClick = onHelpClick,
                        contentDescription = "Справка о вариантах маскировки"
                    )
                    IconButton(onClick = onSettingsClick) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Настройки $title",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            content()
        }
    }
}

@Composable
private fun GeneratorActionButton(
    title: String,
    recommendedBadge: String?,
    subtitle: String,
    isLoading: Boolean,
    enabled: Boolean,
    isPrimary: Boolean,
    onClick: () -> Unit
) {
    val contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    val loadingColors = ButtonDefaults.buttonColors(
        disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
        disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
    if (isPrimary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            colors = if (isLoading) loadingColors else ButtonDefaults.buttonColors(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = contentPadding
        ) {
            ButtonInnerContent(
                title = title,
                recommendedBadge = recommendedBadge,
                subtitle = subtitle,
                isLoading = isLoading,
                badgeContainerColor = when {
                    enabled -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f)
                    isLoading -> MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                    else -> LocalContentColor.current.copy(alpha = 0.12f)
                },
                badgeContentColor = when {
                    enabled -> MaterialTheme.colorScheme.onPrimary
                    isLoading -> MaterialTheme.colorScheme.onSurface
                    else -> LocalContentColor.current.copy(alpha = 0.82f)
                }
            )
        }
    } else {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            colors = if (isLoading) loadingColors else ButtonDefaults.filledTonalButtonColors(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = contentPadding
        ) {
            ButtonInnerContent(
                title = title,
                recommendedBadge = recommendedBadge,
                subtitle = subtitle,
                isLoading = isLoading,
                badgeContainerColor = when {
                    enabled -> MaterialTheme.colorScheme.primaryContainer
                    isLoading -> MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                    else -> LocalContentColor.current.copy(alpha = 0.12f)
                },
                badgeContentColor = when {
                    enabled -> MaterialTheme.colorScheme.onPrimaryContainer
                    isLoading -> MaterialTheme.colorScheme.onSurface
                    else -> LocalContentColor.current.copy(alpha = 0.82f)
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonInnerContent(
    title: String,
    recommendedBadge: String?,
    subtitle: String,
    isLoading: Boolean,
    badgeContainerColor: Color,
    badgeContentColor: Color
) {
    val contentColor = LocalContentColor.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                if (!recommendedBadge.isNullOrBlank()) {
                    Surface(
                        color = badgeContainerColor,
                        contentColor = badgeContentColor,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text(
                            text = recommendedBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.82f)
            )
        }
        if (isLoading) {
            Spacer(modifier = Modifier.width(12.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.5.dp,
                color = contentColor
            )
        }
    }
}

@Composable
private fun WarpKeysCard(
    hasCachedKeys: Boolean,
    cachedKeySource: WarpKeySource? = null,
    enabled: Boolean,
    onRefreshKeys: () -> Unit,
    onHelpClick: () -> Unit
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = if (hasCachedKeys) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Ключи WARP",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (hasCachedKeys) {
                                when (cachedKeySource) {
                                    WarpKeySource.LOCAL_CLOUDFLARE -> "Ключи созданы локально • в кэше"
                                    WarpKeySource.MIRROR -> "Ключи через зеркало • в кэше"
                                    null -> "Регистрация Cloudflare в кэше"
                                }
                            } else {
                                "Ключи ещё не сохранены"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HelpIconButton(
                    onClick = onHelpClick,
                    contentDescription = "Справка о ключах WARP"
                )
            }

            Text(
                text = "Приложение создаёт ключи локально на устройстве (с резервным переключением на зеркала) и кэширует регистрацию Cloudflare, чтобы новые профили создавались мгновенно. Обновите ключи, если хотите получить новую пару ключей и внутренний адрес.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = onRefreshKeys,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Обновить ключи WARP")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProtonProfileSummaryCard(
    settings: GeneratorSettings,
    onClick: () -> Unit,
    onHelpClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    val splitText = when {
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
                    text = "Текущие параметры профиля",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HelpIconButton(
                        onClick = onHelpClick,
                        contentDescription = "Справка о параметрах профиля"
                    )
                    IconButton(onClick = onSettingsClick) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Настройки AmneziaWG",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryChip(text = "Протокол: ${settings.awg3Mode.label}")
                SummaryChip(text = "Мусор: ${settings.junkPreset.label}")
                SummaryChip(text = "MTU: ${settings.resolvedMtu}")
                SummaryChip(text = if (settings.ipv6Enabled) "IPv6 вкл." else "IPv6 выкл.")
                SummaryChip(text = splitText)
            }
        }
    }
}

@Composable
private fun ProtonSessionCard(
    sessionActive: Boolean,
    sessionExpiresAtMillis: Long,
    serversCount: Int,
    loading: Boolean,
    statusText: String,
    onLoadServers: () -> Unit,
    onResetAndRefresh: () -> Unit
) {
    var nowMillis by remember(sessionExpiresAtMillis) {
        mutableStateOf(System.currentTimeMillis())
    }

    LaunchedEffect(sessionActive, sessionExpiresAtMillis) {
        if (!sessionActive || sessionExpiresAtMillis <= 0L) {
            nowMillis = System.currentTimeMillis()
            return@LaunchedEffect
        }
        while (true) {
            nowMillis = System.currentTimeMillis()
            if (nowMillis >= sessionExpiresAtMillis) break
            delay(1000L)
        }
    }

    val remainingMillis = if (sessionActive && sessionExpiresAtMillis > 0L) {
        (sessionExpiresAtMillis - nowMillis).coerceAtLeast(0L)
    } else {
        0L
    }
    val remainingText = formatCountdown(remainingMillis)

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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Сессия Proton VPN",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (sessionActive) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Сессия активна",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (sessionActive) {
                Text(
                    text = "Осталось: $remainingText",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (serversCount == 0) {
                    Button(
                        onClick = onLoadServers,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.5.dp,
                                color = LocalContentColor.current
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Text(text = "Получить серверы")
                    }
                    OutlinedButton(
                        onClick = onResetAndRefresh,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(text = "Сбросить / Обновить")
                    }
                } else {
                    Button(
                        onClick = onResetAndRefresh,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(text = "Сбросить / Обновить")
                    }
                }
            } else {
                Text(
                    text = "Proton VPN создаёт временную гостевую сессию на 24 часа. Получите список серверов — ключи и серверы подтянутся автоматически. Если сессия истечёт, её можно сбросить вручную.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onLoadServers,
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.5.dp,
                            color = LocalContentColor.current
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Text(text = "Получить серверы")
                }
            }

            if (loading || statusText.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)
                        )
                        Text(
                            text = statusText.ifBlank { "Загрузка…" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                        )
                    }
                }
            }

            if (serversCount > 0) {
                Text(
                    text = "Серверов доступно: $serversCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProtonCountryFilterCard(
    countries: List<String>,
    selectedCountry: String?,
    onCountrySelected: (String?) -> Unit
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
            Text(
                text = "Страна выхода",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCountry == null,
                    onClick = { onCountrySelected(null) },
                    label = { Text("Все") }
                )
                countries.forEach { country ->
                    val flag = getFlagEmoji(country)
                    val name = protonCountryName(country)
                    val label = if (flag.isNotBlank()) "$flag $name" else name
                    FilterChip(
                        selected = selectedCountry == country,
                        onClick = { onCountrySelected(country) },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProtonPortCard(
    selectedPort: Int,
    onPortSelected: (Int) -> Unit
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
            Text(
                text = "Порт Endpoint",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "По умолчанию 51820",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProtonDefaults.PORTS.forEach { port ->
                    FilterChip(
                        selected = selectedPort == port,
                        onClick = { onPortSelected(port) },
                        label = { Text(port.toString()) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ProtonCountryGroupHeader(
    country: String,
    servers: List<ProtonServer>,
    selectedServerName: String?,
    expanded: Boolean,
    collapsible: Boolean,
    onClick: (() -> Unit)?
) {
    val flag = getFlagEmoji(country)
    val countryName = protonCountryName(country)
    val bestLoad = servers.minOfOrNull { it.load } ?: 0
    val loadColor = when {
        bestLoad < 30 -> Color(0xFF2E7D32)
        bestLoad < 60 -> Color(0xFFF9A825)
        bestLoad < 90 -> Color(0xFFFF8F00)
        else -> Color(0xFFD32F2F)
    }
    val containerColor = if (collapsible) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (flag.isNotBlank()) flag else country,
                style = MaterialTheme.typography.titleLarge
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = countryName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (countryName != country.uppercase()) {
                        Text(
                            text = country.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(loadColor, CircleShape)
                    )
                    Text(
                        text = "Серверов: ${servers.size} · мин. нагрузка $bestLoad%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!selectedServerName.isNullOrBlank()) {
                    Text(
                        text = "Выбран: $selectedServerName",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (collapsible) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Свернуть серверы" else "Развернуть серверы",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProtonServerItem(
    server: ProtonServer,
    selected: Boolean,
    onClick: () -> Unit
) {
    val loadColor = when {
        server.load < 30 -> Color(0xFF2E7D32)
        server.load < 60 -> Color(0xFFF9A825)
        server.load < 90 -> Color(0xFFFF8F00)
        else -> Color(0xFFD32F2F)
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RadioButton(
                selected = selected,
                onClick = onClick
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = formatProtonServerName(server.name),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val country = server.exitCountry.trim()
                val flag = getFlagEmoji(country)
                val location = buildList {
                    if (country.isNotBlank()) {
                        add(if (flag.isNotBlank()) "$flag $country" else country)
                    }
                    if (server.city.isNotBlank()) {
                        add(server.city.trim())
                    }
                }.joinToString(" · ")
                if (location.isNotBlank()) {
                    Text(
                        text = location,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(loadColor, CircleShape)
                    )
                    Text(
                        text = "Нагрузка: ${server.load}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProtonVariantCard(
    selectedVariant: Int,
    onVariantSelected: (Int) -> Unit
) {
    val variants = remember {
        listOf(
            1 to "1 · Статическая",
            2 to "2 · QUIC",
            3 to "3 · SIP",
            4 to "4 · Комби (I1–I3)"
        )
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
            Text(
                text = "Вариант маскировки AWG",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Рекомендуется QUIC (вариант 2) — лучше всего проходит современные блокировки.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                variants.forEach { (value, label) ->
                    FilterChip(
                        selected = selectedVariant == value,
                        onClick = { onVariantSelected(value) },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}

private fun formatProtonServerName(name: String): String =
    name.replace("-FREE#", " ")
        .replace(Regex("\\s+"), " ")
        .trim()

private val PROTON_COUNTRY_NAMES = mapOf(
    "AT" to "Австрия",
    "AU" to "Австралия",
    "BE" to "Бельгия",
    "BR" to "Бразилия",
    "CA" to "Канада",
    "CH" to "Швейцария",
    "CZ" to "Чехия",
    "DE" to "Германия",
    "DK" to "Дания",
    "ES" to "Испания",
    "FI" to "Финляндия",
    "FR" to "Франция",
    "GB" to "Великобритания",
    "HK" to "Гонконг",
    "IE" to "Ирландия",
    "IL" to "Израиль",
    "IN" to "Индия",
    "IT" to "Италия",
    "JP" to "Япония",
    "KR" to "Южная Корея",
    "MX" to "Мексика",
    "NL" to "Нидерланды",
    "NO" to "Норвегия",
    "NZ" to "Новая Зеландия",
    "PL" to "Польша",
    "PT" to "Португалия",
    "RO" to "Румыния",
    "SE" to "Швеция",
    "SG" to "Сингапур",
    "TR" to "Турция",
    "UA" to "Украина",
    "US" to "США",
    "XX" to "Другие"
)

private fun protonCountryName(countryCode: String): String {
    val code = countryCode.trim().uppercase()
    return PROTON_COUNTRY_NAMES[code] ?: code
}

private fun getFlagEmoji(countryCode: String?): String {
    val code = countryCode?.trim()?.uppercase().orEmpty()
    if (code.length != 2 || code.any { it !in 'A'..'Z' }) return ""
    val first = 0x1F1E6 + (code[0] - 'A')
    val second = 0x1F1E6 + (code[1] - 'A')
    val builder = StringBuilder()
    builder.appendCodePoint(first)
    builder.appendCodePoint(second)
    return builder.toString()
}

private fun formatCountdown(remainingMillis: Long): String {
    val totalSeconds = (remainingMillis / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return "${hours.toString().padStart(2, '0')}:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}

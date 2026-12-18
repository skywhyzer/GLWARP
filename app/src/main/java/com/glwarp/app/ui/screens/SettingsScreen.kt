package com.glwarp.app.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic

private const val BOT_URL = "https://t.me/warp_generator_bot?start=user_cabinet"
private const val IPLIST_URL = "https://iplist.opencck.org/"
private val QUICK_SNI_DOMAINS = listOf(
    "dnevnik.ru",
    "ozon.ru",
    "yandex.ru",
    "vk.ru",
    "about.gitlab.com",
    "osu.ppy.sh"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: GeneratorSettings,
    selectedSection: SettingsSection,
    customI1Preview: String,
    onSelectSection: (SettingsSection) -> Unit,
    onDnsSelected: (DnsOption) -> Unit,
    onServerSelected: (ServerOption) -> Unit,
    onJunkPresetSelected: (JunkPreset) -> Unit,
    onCustomJunkChanged: (jc: String, jmin: String, jmax: String) -> Unit,
    onAwg3ModeSelected: (Awg3Mode) -> Unit,
    onCustomAwg3Changed: (contentPadding: String, rekeyAfterTime: String) -> Unit,
    onCustomDisableCookiesToggled: (Boolean) -> Unit,
    onExcludeLanToggled: (Boolean) -> Unit,
    onSiteToggled: (SplitTunnelSite) -> Unit,
    onOpenAppSplitTunnel: () -> Unit,
    onExcludeRussianApps: () -> Unit,
    onCustomEndpointChanged: (String) -> Unit,
    onMtuChanged: (String) -> Unit,
    onIpv6Toggled: (Boolean) -> Unit,
    onKeepaliveToggled: (Boolean) -> Unit,
    onKeepaliveSecondsChanged: (String) -> Unit,
    onAutoFailoverToggled: (Boolean) -> Unit = {},
    onCustomI1Toggled: (Boolean) -> Unit,
    onCustomI1DomainChanged: (String) -> Unit,
    onThemeModeChanged: (AppThemeMode) -> Unit,
    onDynamicColorToggled: (Boolean) -> Unit,
    onResetSettings: () -> Unit,
    onOpenUrlFailed: () -> Unit = {},
    onShowHelp: (HelpTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        val sections = listOf(
            SettingsSection.AWG to "VPN",
            SettingsSection.NETWORK to "Сеть",
            SettingsSection.APP to "Приложение"
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            sections.forEachIndexed { index, (section, label) ->
                SegmentedButton(
                    selected = selectedSection == section,
                    onClick = { onSelectSection(section) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sections.size)
                ) {
                    Text(
                        text = label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        when (selectedSection) {
            SettingsSection.AWG -> AwgGeneralSettingsContent(
                settings = settings,
                customI1Preview = customI1Preview,
                onServerSelected = onServerSelected,
                onJunkPresetSelected = onJunkPresetSelected,
                onCustomJunkChanged = onCustomJunkChanged,
                onAwg3ModeSelected = onAwg3ModeSelected,
                onCustomAwg3Changed = onCustomAwg3Changed,
                onCustomDisableCookiesToggled = onCustomDisableCookiesToggled,
                onExcludeLanToggled = onExcludeLanToggled,
                onSiteToggled = onSiteToggled,
                onOpenAppSplitTunnel = onOpenAppSplitTunnel,
                onExcludeRussianApps = onExcludeRussianApps,
                onCustomEndpointChanged = onCustomEndpointChanged,
                onAutoFailoverToggled = onAutoFailoverToggled,
                onCustomI1Toggled = onCustomI1Toggled,
                onCustomI1DomainChanged = onCustomI1DomainChanged,
                onOpenUrlFailed = onOpenUrlFailed,
                onShowHelp = onShowHelp
            )

            SettingsSection.NETWORK -> NetworkSettingsContent(
                settings = settings,
                onDnsSelected = onDnsSelected,
                onMtuChanged = onMtuChanged,
                onIpv6Toggled = onIpv6Toggled,
                onKeepaliveToggled = onKeepaliveToggled,
                onKeepaliveSecondsChanged = onKeepaliveSecondsChanged,
                onShowHelp = onShowHelp
            )

            SettingsSection.APP -> AppSettingsContent(
                settings = settings,
                onThemeModeChanged = onThemeModeChanged,
                onDynamicColorToggled = onDynamicColorToggled,
                onResetSettings = onResetSettings
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AwgGeneralSettingsContent(
    settings: GeneratorSettings,
    customI1Preview: String,
    onServerSelected: (ServerOption) -> Unit,
    onJunkPresetSelected: (JunkPreset) -> Unit,
    onCustomJunkChanged: (jc: String, jmin: String, jmax: String) -> Unit,
    onAwg3ModeSelected: (Awg3Mode) -> Unit,
    onCustomAwg3Changed: (contentPadding: String, rekeyAfterTime: String) -> Unit,
    onCustomDisableCookiesToggled: (Boolean) -> Unit,
    onExcludeLanToggled: (Boolean) -> Unit,
    onSiteToggled: (SplitTunnelSite) -> Unit,
    onOpenAppSplitTunnel: () -> Unit,
    onExcludeRussianApps: () -> Unit,
    onCustomEndpointChanged: (String) -> Unit,
    onAutoFailoverToggled: (Boolean) -> Unit,
    onCustomI1Toggled: (Boolean) -> Unit,
    onCustomI1DomainChanged: (String) -> Unit,
    onOpenUrlFailed: () -> Unit,
    onShowHelp: (HelpTopic) -> Unit
) {
    val uriHandler = LocalUriHandler.current
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // AWG 3.1 Traffic Protection Card
        item(key = "awg_v3") {
            SettingsCard(
                title = "Защита трафика (AWG 3.1)",
                subtitle = "Скрывает размеры транспортных пакетов и тайминги от поведенческого DPI",
                onHelpClick = { onShowHelp(GlwarpHelpTopics.settingsAwg3) }
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Awg3Mode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.awg3Mode == mode,
                            onClick = { onAwg3ModeSelected(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Text(
                    text = awg3ModeDescription(settings.awg3Mode),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                AnimatedVisibility(visible = settings.awg3Mode == Awg3Mode.CUSTOM) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = settings.customContentPadding,
                            onValueChange = {
                                onCustomAwg3Changed(it, settings.customRekeyAfterTime)
                            },
                            label = { Text("ContentPaddingAddition (байт)") },
                            placeholder = { Text("27-97") },
                            supportingText = {
                                Text("Случайный padding к каждому пакету (например, 16-64 или 27-97)")
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = settings.customRekeyAfterTime,
                            onValueChange = {
                                onCustomAwg3Changed(settings.customContentPadding, it)
                            },
                            label = { Text("RekeyAfterTime (сек.)") },
                            placeholder = { Text("110-140") },
                            supportingText = {
                                Text("Интервал или диапазон смены ключей сессии (например, 110-140)")
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SwitchSettingRow(
                            title = "DisableCookies",
                            subtitle = "Отключает cookie-ответы при активном зондировании DPI",
                            checked = settings.customDisableCookies,
                            onCheckedChange = onCustomDisableCookiesToggled
                        )
                    }
                }
            }
        }

        // Junk Preset Card
        item(key = "awg_junk") {
            SettingsCard(
                title = "Профиль мусора (Jc / Jmin / Jmax)",
                subtitle = "Добавляет случайные пакеты в начале подключения, чтобы сбить DPI-фильтры провайдера",
                onHelpClick = { onShowHelp(GlwarpHelpTopics.settingsJunk) }
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    JunkPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = settings.junkPreset == preset,
                            onClick = { onJunkPresetSelected(preset) },
                            label = { Text(preset.label) }
                        )
                    }
                }

                Text(
                    text = junkPresetDescription(settings.junkPreset),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                AnimatedVisibility(visible = settings.junkPreset == JunkPreset.CUSTOM) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = settings.customJc,
                            onValueChange = {
                                onCustomJunkChanged(it, settings.customJmin, settings.customJmax)
                            },
                            label = { Text("Jc") },
                            placeholder = { Text("6") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = settings.customJmin,
                            onValueChange = {
                                onCustomJunkChanged(settings.customJc, it, settings.customJmax)
                            },
                            label = { Text("Jmin") },
                            placeholder = { Text("10") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = settings.customJmax,
                            onValueChange = {
                                onCustomJunkChanged(settings.customJc, settings.customJmin, it)
                            },
                            label = { Text("Jmax") },
                            placeholder = { Text("50") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                AnimatedVisibility(visible = settings.hasJunkMtuConflict) {
                    JunkMtuWarningBanner(
                        jmax = settings.effectiveJmax,
                        mtu = settings.resolvedMtu
                    )
                }
            }
        }

        // Failover Card
        item(key = "awg_failover") {
            SettingsCard(
                title = "Резервирование",
                subtitle = "Автоматическое переключение при сбое основного профиля"
            ) {
                SwitchSettingRow(
                    title = "Автопереключение на резерв при сбое",
                    subtitle = "При сбое туннеля GLWARP автоматически перейдёт на WARP или другой рабочий профиль и сообщит об этом на главном экране.",
                    checked = settings.autoFailoverEnabled,
                    onCheckedChange = onAutoFailoverToggled
                )
            }
        }

        // Split Tunneling Card
        item(key = "awg_split") {
            SettingsCard(
                title = "Раздельное туннелирование",
                subtitle = "Управляет тем, какой трафик пойдёт через VPN, а какой напрямую",
                onHelpClick = { onShowHelp(GlwarpHelpTopics.settingsSplitTunnel) }
            ) {
                Text(
                    text = "По приложениям (для всех конфигов)",
                    style = MaterialTheme.typography.titleSmall
                )
                val appSplitStatus = buildString {
                    append(settings.appSplitMode.label)
                    if (settings.splitAppPackages.isNotEmpty()) {
                        append(" • выбрано: ${settings.splitAppPackages.size}")
                    }
                }
                Text(
                    text = appSplitStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(onClick = onOpenAppSplitTunnel) {
                        Text("Настроить приложения")
                    }
                    OutlinedButton(onClick = onExcludeRussianApps) {
                        Text("Исключить РФ-приложения")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    text = "По сайтам и локальной сети (для новых конфигов)",
                    style = MaterialTheme.typography.titleSmall
                )

                val sitesEnabled = !settings.dns.isBlocking
                val excludeLanEnabled = sitesEnabled && settings.selectedSites.isEmpty()
                SwitchSettingRow(
                    title = "Исключить LAN",
                    subtitle = if (settings.selectedSites.isNotEmpty()) {
                        "Отключите выбор сервисов ниже, чтобы использовать исключение LAN"
                    } else {
                        "Локальная сеть (роутер, принтеры, NAS) пойдёт напрямую без VPN. На Android 13+ сохраняется основной маршрут."
                    },
                    checked = settings.excludeLan,
                    enabled = excludeLanEnabled,
                    onCheckedChange = onExcludeLanToggled
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    text = if (sitesEnabled) {
                        "Выбор конкретных сервисов: если ничего не отмечено — через VPN идёт весь трафик, иначе только выбранные сервисы."
                    } else {
                        "Выбор сервисов недоступен при включённом блокирующем DNS."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SplitTunnelSite.entries.forEach { site ->
                        FilterChip(
                            selected = site in settings.selectedSites,
                            onClick = { onSiteToggled(site) },
                            enabled = sitesEnabled,
                            label = { Text(site.label) }
                        )
                    }
                }

                ExternalHintLink(
                    text = "Списки IP-адресов: iplist.opencck.org",
                    onClick = {
                        runCatching { uriHandler.openUri(IPLIST_URL) }
                            .onFailure { onOpenUrlFailed() }
                    }
                )
            }
        }

        // Advanced Settings Expandable Card
        item(key = "awg_advanced") {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { advancedExpanded = !advancedExpanded }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Дополнительные настройки",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Endpoint, I1, сервер",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            HelpIconButton(
                                onClick = { onShowHelp(GlwarpHelpTopics.settingsAdvanced) },
                                contentDescription = "Справка: Дополнительные настройки"
                            )
                            Icon(
                                imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (advancedExpanded) "Свернуть" else "Развернуть"
                            )
                        }
                    }

                    AnimatedVisibility(visible = advancedExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = settings.customEndpoint,
                                onValueChange = onCustomEndpointChanged,
                                label = { Text("Свой Endpoint") },
                                placeholder = { Text("Авто (54 порта WARP)") },
                                supportingText = {
                                    Text("Формат IP:port (например, 162.159.192.1:2408). Оставьте пустым для автоподбора 54 портов.")
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            SwitchSettingRow(
                                title = "Собственный I1 (SNI)",
                                subtitle = "Для мобильного интернета (LTE) лучше подходят российские домены (dnevnik.ru, ozon.ru, yandex.ru)",
                                checked = settings.customI1Enabled,
                                onCheckedChange = onCustomI1Toggled
                            )

                            AnimatedVisibility(visible = settings.customI1Enabled) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = settings.customI1Domain,
                                        onValueChange = onCustomI1DomainChanged,
                                        label = { Text("Домен для I1") },
                                        placeholder = { Text("dnevnik.ru") },
                                        supportingText = {
                                            Text("Выберите готовый домен ниже или введите свой")
                                        },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        QUICK_SNI_DOMAINS.forEach { domain ->
                                            AssistChip(
                                                onClick = { onCustomI1DomainChanged(domain) },
                                                label = { Text(domain) }
                                            )
                                        }
                                    }

                                    if (customI1Preview.isNotBlank()) {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .horizontalScroll(rememberScrollState())
                                                    .padding(10.dp)
                                            ) {
                                                Text(
                                                    text = customI1Preview,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Сервер",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Стандартный Cloudflare WARP или серверы llimonix с регистрацией в @warp_generator_bot.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val serverSelectionEnabled = !settings.dns.isBlocking
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ServerOption.entries.forEach { option ->
                                    FilterChip(
                                        selected = settings.server == option,
                                        onClick = { onServerSelected(option) },
                                        enabled = serverSelectionEnabled,
                                        label = { Text(option.label) }
                                    )
                                }
                            }
                            ExternalHintLink(
                                text = "Регистрация в Telegram-боте @warp_generator_bot для серверов llimonix",
                                onClick = {
                                    runCatching { uriHandler.openUri(BOT_URL) }
                                        .onFailure { onOpenUrlFailed() }
                                }
                            )
                        }
                    }
                }
            }
        }

        item(key = "awg_bottom_spacer") { Spacer(modifier = Modifier.size(4.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkSettingsContent(
    settings: GeneratorSettings,
    onDnsSelected: (DnsOption) -> Unit,
    onMtuChanged: (String) -> Unit,
    onIpv6Toggled: (Boolean) -> Unit,
    onKeepaliveToggled: (Boolean) -> Unit,
    onKeepaliveSecondsChanged: (String) -> Unit,
    onShowHelp: (HelpTopic) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // DNS Card
        item(key = "net_dns") {
            SettingsCard(
                title = "DNS",
                subtitle = "Обычные (1.1.1.1, 8.8.8.8), транзитный (4.2.2.1 — если режется DNS Cloudflare) или DNS с разблокировкой сервисов",
                onHelpClick = { onShowHelp(GlwarpHelpTopics.settingsDns) }
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DnsOption.entries.forEach { option ->
                        FilterChip(
                            selected = settings.dns == option,
                            onClick = { onDnsSelected(option) },
                            label = { Text(option.label) }
                        )
                    }
                }
                Text(
                    text = dnsOptionDescription(settings.dns),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (settings.dns.isBlocking) {
                    Text(
                        text = "Выбранный DNS с разблокировкой отключает выбор нестандартного сервера и раздельное туннелирование сайтов.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // MTU Card
        item(key = "net_mtu") {
            SettingsCard(
                title = "MTU",
                subtitle = "Размер пакета туннеля: меньше — стабильнее в мобильных сетях, больше — выше скорость"
            ) {
                OutlinedTextField(
                    value = settings.mtu,
                    onValueChange = onMtuChanged,
                    label = { Text("MTU") },
                    placeholder = { Text("1280") },
                    supportingText = {
                        Text("Размер пакета: 1280 — стабильнее в мобильных сетях, 1360 — баланс, 1420 — для чистых сетей.")
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        "1280" to "1280 · стабильный",
                        "1360" to "1360 · баланс",
                        "1420" to "1420 · чистые сети"
                    ).forEach { (presetValue, presetLabel) ->
                        AssistChip(
                            onClick = { onMtuChanged(presetValue) },
                            label = { Text(presetLabel) }
                        )
                    }
                }

                AnimatedVisibility(visible = settings.hasJunkMtuConflict) {
                    JunkMtuWarningBanner(
                        jmax = settings.effectiveJmax,
                        mtu = settings.resolvedMtu
                    )
                }
            }
        }

        // Transport Card
        item(key = "net_transport") {
            SettingsCard(
                title = "Транспорт",
                subtitle = "IPv6 и keepalive для удержания туннеля через NAT"
            ) {
                SwitchSettingRow(
                    title = "IPv6",
                    subtitle = "Отключите, если провайдер плохо работает с IPv6",
                    checked = settings.ipv6Enabled,
                    onCheckedChange = onIpv6Toggled
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SwitchSettingRow(
                    title = "PersistentKeepalive",
                    subtitle = "Удерживает туннель через NAT и мобильную сеть (обычно 25 сек.)",
                    checked = settings.keepaliveEnabled,
                    onCheckedChange = onKeepaliveToggled
                )

                AnimatedVisibility(visible = settings.keepaliveEnabled) {
                    OutlinedTextField(
                        value = settings.keepaliveSeconds,
                        onValueChange = onKeepaliveSecondsChanged,
                        label = { Text("Интервал (секунды или диапазон)") },
                        placeholder = { Text("25") },
                        supportingText = {
                            Text("Например: 25 или диапазон AWG 3.1 (20-30)")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item(key = "net_bottom_spacer") { Spacer(modifier = Modifier.size(4.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppSettingsContent(
    settings: GeneratorSettings,
    onThemeModeChanged: (AppThemeMode) -> Unit,
    onDynamicColorToggled: (Boolean) -> Unit,
    onResetSettings: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "app_appearance") {
            SettingsCard(title = "Внешний вид") {
                Text(
                    text = "Тема приложения",
                    style = MaterialTheme.typography.titleSmall
                )
                val themeModes = listOf(
                    AppThemeMode.SYSTEM to "Системная",
                    AppThemeMode.LIGHT to "Светлая",
                    AppThemeMode.DARK to "Тёмная"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    themeModes.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeModeChanged(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = themeModes.size
                            )
                        ) {
                            Text(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchSettingRow(
                        title = "Динамические цвета (Material You)",
                        subtitle = "Использовать палитру обоев Android 12+",
                        checked = settings.dynamicColor,
                        onCheckedChange = onDynamicColorToggled
                    )
                }
            }
        }

        item(key = "app_reset") {
            SettingsCard(title = "Сброс параметров") {
                Text(
                    text = "Вернёт DNS, сервер, профиль мусора, раздельное туннелирование и параметры VPN к значениям по умолчанию.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onResetSettings,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Сбросить настройки конфига")
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String? = null,
    onHelpClick: (() -> Unit)? = null,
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
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (onHelpClick != null) {
                    HelpIconButton(
                        onClick = onHelpClick,
                        contentDescription = "Справка: $title"
                    )
                }
            }
            content()
        }
    }
}

private fun awg3ModeDescription(mode: Awg3Mode): String = when (mode) {
    Awg3Mode.OFF -> "Классический режим AWG 2.0: обфускация только стартовых пакетов (Jc/I1–I3)."
    Awg3Mode.STANDARD -> "Рекомендуется для WARP: ContentPaddingAddition (16-64), плавающий RekeyAfterTime (110-140) и KeepaliveTimeout (8-14)."
    Awg3Mode.ENHANCED -> "Максимальная маскировка для жёсткого DPI: усиленный padding (27-97), рандомизация всех таймеров и DisableCookies."
    Awg3Mode.CUSTOM -> "Ручная настройка ContentPaddingAddition, RekeyAfterTime и DisableCookies."
}

private fun junkPresetDescription(preset: JunkPreset): String = when (preset) {
    JunkPreset.STANDARD -> "Стандартный баланс — подходит большинству сетей. Если соединение не пробивается, попробуйте «Большой» (120/25/1000) или «МГТС/МТС»."
    JunkPreset.BALANCED -> "Усиленный пресет (16/40/70) для сложных провайдеров. При жёстком DPI также попробуйте «Большой» (120/25/1000)."
    JunkPreset.HEAVY -> "Максимальная плотность мусора (120/25/1000) — включайте, если обычные профили не проходят жёсткую блокировку."
    JunkPreset.LIGHT -> "Профиль «МГТС/МТС» (5/40/70) — специально подобран для стабильной работы на сетях МГТС и МТС."
    JunkPreset.MINIMAL -> "Минимальный объём мусора — быстрый старт для сетей без жёсткой фильтрации."
    JunkPreset.NONE -> "Без мусорных пакетов (Jc = 0) — работает только маскировка I1–I3 (полезно, если ТСПУ режет burst-пакеты перед handshake)."
    JunkPreset.CUSTOM -> "Ручной ввод Jc / Jmin / Jmax. При жёстких блокировках ориентируйтесь на «Большой» (120/25/1000), на МТС/МГТС — на 5/40/70."
}

private fun dnsOptionDescription(option: DnsOption): String = when (option) {
    DnsOption.CLOUDFLARE -> "1.1.1.1 — быстрый публичный DNS Cloudflare по умолчанию."
    DnsOption.GOOGLE -> "8.8.8.8 — стабильный публичный DNS от Google."
    DnsOption.TRANSIT -> "4.2.2.1, 4.2.2.2, 74.82.42.42, 129.250.35.250, 64.6.64.6 — пул транзитных DNS, если провайдер режет DNS Cloudflare."
    DnsOption.MALW -> "dns.malw.link — DNS с разблокировкой сервисов (блокирующий режим)."
    DnsOption.BEZMEZHAU -> "bezmezhau.com — DNS с разблокировкой отдельных сервисов."
    DnsOption.GEOHIDE -> "geohide.ru — DNS с разблокировкой сервисов (блокирующий режим)."
    DnsOption.GEODEMA -> "dns.geodema.love — DNS с разблокировкой отдельных сервисов."
}

@Composable
private fun JunkMtuWarningBanner(
    jmax: Int,
    mtu: Int
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val warnColor = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = warnColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, warnColor.copy(alpha = 0.35f))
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
                tint = warnColor,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp)
            )
            Text(
                text = "Jmax ($jmax) ≥ MTU ($mtu): фрагментированный мусор хуже проходит DPI. Рекомендуем снизить Jmax или увеличить MTU.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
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
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                }
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    }
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

@Composable
private fun ExternalHintLink(
    text: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = "Открыть ссылку",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp)
        )
    }
}

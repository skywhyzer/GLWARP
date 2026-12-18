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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.Awg3Params
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.SplitTunnelSite

private const val BOT_URL = "https://t.me/warp_generator_bot?start=user_cabinet"
private const val IPLIST_URL = "https://iplist.opencck.org/"
private val QUICK_SNI_DOMAINS = listOf("about.gitlab.com", "osu.ppy.sh", "code.blender.org")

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
    onExcludeLanToggled: (Boolean) -> Unit,
    onSiteToggled: (SplitTunnelSite) -> Unit,
    onCustomEndpointChanged: (String) -> Unit,
    onMtuChanged: (String) -> Unit,
    onIpv6Toggled: (Boolean) -> Unit,
    onKeepaliveToggled: (Boolean) -> Unit,
    onKeepaliveSecondsChanged: (String) -> Unit,
    onCustomI1Toggled: (Boolean) -> Unit,
    onCustomI1DomainChanged: (String) -> Unit,
    onAwg3Toggled: (Boolean) -> Unit,
    onAwg3ParamsChanged: (Awg3Params) -> Unit,
    onRandomizeAwg3: () -> Unit,
    onApplyChatAwg3Preset: () -> Unit,
    onAwg31Toggled: (Boolean) -> Unit,
    onAwg31RandomTrailersToggled: (Boolean) -> Unit,
    onAwg31DisableCookiesToggled: (Boolean) -> Unit,
    onClashForeignServersToggled: (Boolean) -> Unit,
    onClashCombineMasqueToggled: (Boolean) -> Unit,
    onClashMtuChanged: (String) -> Unit,
    onClashAwg3Toggled: (Boolean) -> Unit,
    onClashAwg3ParamsChanged: (Awg3Params) -> Unit,
    onRandomizeClashAwg3: () -> Unit,
    onApplyChatClashAwg3Preset: () -> Unit,
    onClashAwg31Toggled: (Boolean) -> Unit,
    onClashAwg31RandomTrailersToggled: (Boolean) -> Unit,
    onClashAwg31DisableCookiesToggled: (Boolean) -> Unit,
    onThemeModeChanged: (AppThemeMode) -> Unit,
    onDynamicColorToggled: (Boolean) -> Unit,
    onResetSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        val sections = listOf(
            SettingsSection.AWG to "AWG / Общие",
            SettingsSection.CLASH to "Clash",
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
                onDnsSelected = onDnsSelected,
                onServerSelected = onServerSelected,
                onJunkPresetSelected = onJunkPresetSelected,
                onCustomJunkChanged = onCustomJunkChanged,
                onExcludeLanToggled = onExcludeLanToggled,
                onSiteToggled = onSiteToggled,
                onCustomEndpointChanged = onCustomEndpointChanged,
                onMtuChanged = onMtuChanged,
                onIpv6Toggled = onIpv6Toggled,
                onKeepaliveToggled = onKeepaliveToggled,
                onKeepaliveSecondsChanged = onKeepaliveSecondsChanged,
                onCustomI1Toggled = onCustomI1Toggled,
                onCustomI1DomainChanged = onCustomI1DomainChanged,
                onAwg3Toggled = onAwg3Toggled,
                onAwg3ParamsChanged = onAwg3ParamsChanged,
                onRandomizeAwg3 = onRandomizeAwg3,
                onApplyChatAwg3Preset = onApplyChatAwg3Preset,
                onAwg31Toggled = onAwg31Toggled,
                onAwg31RandomTrailersToggled = onAwg31RandomTrailersToggled,
                onAwg31DisableCookiesToggled = onAwg31DisableCookiesToggled
            )

            SettingsSection.CLASH -> ClashSettingsContent(
                settings = settings,
                onClashForeignServersToggled = onClashForeignServersToggled,
                onClashCombineMasqueToggled = onClashCombineMasqueToggled,
                onClashMtuChanged = onClashMtuChanged,
                onClashAwg3Toggled = onClashAwg3Toggled,
                onClashAwg3ParamsChanged = onClashAwg3ParamsChanged,
                onRandomizeClashAwg3 = onRandomizeClashAwg3,
                onApplyChatClashAwg3Preset = onApplyChatClashAwg3Preset,
                onClashAwg31Toggled = onClashAwg31Toggled,
                onClashAwg31RandomTrailersToggled = onClashAwg31RandomTrailersToggled,
                onClashAwg31DisableCookiesToggled = onClashAwg31DisableCookiesToggled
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
    onDnsSelected: (DnsOption) -> Unit,
    onServerSelected: (ServerOption) -> Unit,
    onJunkPresetSelected: (JunkPreset) -> Unit,
    onCustomJunkChanged: (jc: String, jmin: String, jmax: String) -> Unit,
    onExcludeLanToggled: (Boolean) -> Unit,
    onSiteToggled: (SplitTunnelSite) -> Unit,
    onCustomEndpointChanged: (String) -> Unit,
    onMtuChanged: (String) -> Unit,
    onIpv6Toggled: (Boolean) -> Unit,
    onKeepaliveToggled: (Boolean) -> Unit,
    onKeepaliveSecondsChanged: (String) -> Unit,
    onCustomI1Toggled: (Boolean) -> Unit,
    onCustomI1DomainChanged: (String) -> Unit,
    onAwg3Toggled: (Boolean) -> Unit,
    onAwg3ParamsChanged: (Awg3Params) -> Unit,
    onRandomizeAwg3: () -> Unit,
    onApplyChatAwg3Preset: () -> Unit,
    onAwg31Toggled: (Boolean) -> Unit,
    onAwg31RandomTrailersToggled: (Boolean) -> Unit,
    onAwg31DisableCookiesToggled: (Boolean) -> Unit
) {
    val uriHandler = LocalUriHandler.current
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // DNS Card
        item {
            SettingsCard(title = "DNS") {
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
                if (settings.dns.isBlocking) {
                    Text(
                        text = "Выбранный DNS с разблокировкой отключает выбор нестандартного сервера и раздельное туннелирование сайтов.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Server Card
        item {
            SettingsCard(title = "Сервер") {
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
                    onClick = { uriHandler.openUri(BOT_URL) }
                )
            }
        }

        // Junk Preset Card
        item {
            SettingsCard(title = "Профиль мусора (Jc / Jmin / Jmax)") {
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
            }
        }

        // Split Tunneling Card
        item {
            SettingsCard(title = "Раздельное туннелирование") {
                val sitesEnabled = !settings.dns.isBlocking
                val excludeLanEnabled = sitesEnabled && settings.selectedSites.isEmpty()
                SwitchSettingRow(
                    title = "Исключить LAN",
                    subtitle = if (settings.selectedSites.isNotEmpty()) {
                        "Недоступно при выборе отдельных сайтов"
                    } else {
                        "Пропускать локальные подсети напрямую"
                    },
                    checked = settings.excludeLan,
                    enabled = excludeLanEnabled,
                    onCheckedChange = onExcludeLanToggled
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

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
                    onClick = { uriHandler.openUri(IPLIST_URL) }
                )
            }
        }

        // Advanced Settings Expandable Card
        item {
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
                                text = "Endpoint, MTU, IPv6, Keepalive, I1, AWG 3.0 и 3.1",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (advancedExpanded) "Свернуть" else "Развернуть"
                        )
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
                                supportingText = { Text("Формат IP:port, например 162.159.192.1:2408") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = settings.mtu,
                                onValueChange = onMtuChanged,
                                label = { Text("MTU") },
                                placeholder = { Text("1280") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth()
                            )

                            SwitchSettingRow(
                                title = "IPv6",
                                subtitle = "Включить маршрутизацию IPv6 внутри туннеля",
                                checked = settings.ipv6Enabled,
                                onCheckedChange = onIpv6Toggled
                            )

                            SwitchSettingRow(
                                title = "PersistentKeepalive",
                                subtitle = "Поддерживать соединение через NAT",
                                checked = settings.keepaliveEnabled,
                                onCheckedChange = onKeepaliveToggled
                            )

                            AnimatedVisibility(visible = settings.keepaliveEnabled) {
                                OutlinedTextField(
                                    value = settings.keepaliveSeconds,
                                    onValueChange = onKeepaliveSecondsChanged,
                                    label = { Text("Интервал (секунды)") },
                                    placeholder = { Text("25") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            SwitchSettingRow(
                                title = "Собственный I1",
                                subtitle = "Генерировать CPS-пакет маскировки под домен",
                                checked = settings.customI1Enabled,
                                onCheckedChange = onCustomI1Toggled
                            )

                            AnimatedVisibility(visible = settings.customI1Enabled) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = settings.customI1Domain,
                                        onValueChange = onCustomI1DomainChanged,
                                        label = { Text("Домен для I1") },
                                        placeholder = { Text("example.com") },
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

                            Awg3Section(
                                title = "AWG 3.0",
                                enabled = settings.awg3Enabled,
                                params = settings.awg3Params,
                                onToggle = onAwg3Toggled,
                                onParamsChanged = onAwg3ParamsChanged,
                                onRandomize = onRandomizeAwg3,
                                onApplyChatPreset = onApplyChatAwg3Preset
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Awg31Section(
                                title = "AWG 3.1",
                                enabled = settings.awg31Enabled,
                                randomTrailers = settings.awg31RandomTrailers,
                                disableCookies = settings.awg31DisableCookies,
                                onToggle = onAwg31Toggled,
                                onRandomTrailersToggled = onAwg31RandomTrailersToggled,
                                onDisableCookiesToggled = onAwg31DisableCookiesToggled
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.size(4.dp)) }
    }
}

@Composable
private fun ClashSettingsContent(
    settings: GeneratorSettings,
    onClashForeignServersToggled: (Boolean) -> Unit,
    onClashCombineMasqueToggled: (Boolean) -> Unit,
    onClashMtuChanged: (String) -> Unit,
    onClashAwg3Toggled: (Boolean) -> Unit,
    onClashAwg3ParamsChanged: (Awg3Params) -> Unit,
    onRandomizeClashAwg3: () -> Unit,
    onApplyChatClashAwg3Preset: () -> Unit,
    onClashAwg31Toggled: (Boolean) -> Unit,
    onClashAwg31RandomTrailersToggled: (Boolean) -> Unit,
    onClashAwg31DisableCookiesToggled: (Boolean) -> Unit
) {
    val uriHandler = LocalUriHandler.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SettingsCard(title = "Основные параметры Clash") {
                SwitchSettingRow(
                    title = "Иностранные сервера",
                    subtitle = "Добавить прокси-узлы llimonix в конфиг",
                    checked = settings.clashForeignServers,
                    onCheckedChange = onClashForeignServersToggled
                )
                ExternalHintLink(
                    text = "Требуется регистрация в боте @warp_generator_bot (llimonix)",
                    onClick = { uriHandler.openUri(BOT_URL) }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SwitchSettingRow(
                    title = "Совместить MASQUE и AWG",
                    subtitle = "Объединить оба протокола в одном YAML-файле",
                    checked = settings.clashCombineMasque,
                    onCheckedChange = onClashCombineMasqueToggled
                )

                OutlinedTextField(
                    value = settings.clashMtu,
                    onValueChange = onClashMtuChanged,
                    label = { Text("MTU") },
                    placeholder = { Text("1280") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item {
            SettingsCard(title = "Параметры AWG для Clash") {
                Awg3Section(
                    title = "AWG 3.0 (Clash)",
                    enabled = settings.clashAwg3Enabled,
                    params = settings.clashAwg3Params,
                    onToggle = onClashAwg3Toggled,
                    onParamsChanged = onClashAwg3ParamsChanged,
                    onRandomize = onRandomizeClashAwg3,
                    onApplyChatPreset = onApplyChatClashAwg3Preset
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Awg31Section(
                    title = "AWG 3.1 (Clash)",
                    enabled = settings.clashAwg31Enabled,
                    randomTrailers = settings.clashAwg31RandomTrailers,
                    disableCookies = settings.clashAwg31DisableCookies,
                    onToggle = onClashAwg31Toggled,
                    onRandomTrailersToggled = onClashAwg31RandomTrailersToggled,
                    onDisableCookiesToggled = onClashAwg31DisableCookiesToggled
                )
            }
        }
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
        item {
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

        item {
            SettingsCard(title = "Сброс параметров") {
                Text(
                    text = "Вернёт DNS, сервер, профиль мусора, раздельное туннелирование, параметры AWG и Clash к значениям по умолчанию.",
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            content()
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
private fun Awg3Section(
    title: String,
    enabled: Boolean,
    params: Awg3Params,
    onToggle: (Boolean) -> Unit,
    onParamsChanged: (Awg3Params) -> Unit,
    onRandomize: () -> Unit,
    onApplyChatPreset: () -> Unit
) {
    SwitchSettingRow(
        title = title,
        subtitle = "Дополнительные параметры обфускации и таймаутов",
        checked = enabled,
        onCheckedChange = onToggle
    )

    AnimatedVisibility(visible = enabled) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Awg3ParamField(
                    label = "ContentPaddingAddition",
                    placeholder = Awg3Params.PLACEHOLDER_CPA,
                    value = params.contentPaddingAddition,
                    onValueChange = { onParamsChanged(params.copy(contentPaddingAddition = it)) },
                    modifier = Modifier.weight(1f)
                )
                Awg3ParamField(
                    label = "MaxHandshakeAttempts",
                    placeholder = Awg3Params.PLACEHOLDER_MHA,
                    value = params.maxHandshakeAttempts,
                    onValueChange = { onParamsChanged(params.copy(maxHandshakeAttempts = it)) },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Awg3ParamField(
                    label = "KeepaliveTimeout",
                    placeholder = Awg3Params.PLACEHOLDER_KT,
                    value = params.keepaliveTimeout,
                    onValueChange = { onParamsChanged(params.copy(keepaliveTimeout = it)) },
                    modifier = Modifier.weight(1f)
                )
                Awg3ParamField(
                    label = "RejectAfterTime",
                    placeholder = Awg3Params.PLACEHOLDER_RAT,
                    value = params.rejectAfterTime,
                    onValueChange = { onParamsChanged(params.copy(rejectAfterTime = it)) },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Awg3ParamField(
                    label = "RekeyAfterTime",
                    placeholder = Awg3Params.PLACEHOLDER_RKAT,
                    value = params.rekeyAfterTime,
                    onValueChange = { onParamsChanged(params.copy(rekeyAfterTime = it)) },
                    modifier = Modifier.weight(1f)
                )
                Awg3ParamField(
                    label = "RekeyTimeout",
                    placeholder = Awg3Params.PLACEHOLDER_RT,
                    value = params.rekeyTimeout,
                    onValueChange = { onParamsChanged(params.copy(rekeyTimeout = it)) },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onRandomize,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Casino,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Случайно",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onApplyChatPreset,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Chat,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Пресет чата",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun Awg3ParamField(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 11.sp
            )
        },
        placeholder = { Text(placeholder) },
        singleLine = true,
        modifier = modifier
    )
}

@Composable
private fun Awg31Section(
    title: String,
    enabled: Boolean,
    randomTrailers: Boolean,
    disableCookies: Boolean,
    onToggle: (Boolean) -> Unit,
    onRandomTrailersToggled: (Boolean) -> Unit,
    onDisableCookiesToggled: (Boolean) -> Unit
) {
    SwitchSettingRow(
        title = title,
        subtitle = "Расширенная защита заголовков протокола",
        checked = enabled,
        onCheckedChange = onToggle
    )

    AnimatedVisibility(visible = enabled) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SwitchSettingRow(
                title = "Random trailers",
                checked = randomTrailers,
                onCheckedChange = onRandomTrailersToggled
            )
            SwitchSettingRow(
                title = "Disable cookies",
                checked = disableCookies,
                onCheckedChange = onDisableCookiesToggled
            )
            Text(
                text = "Не рекомендуется для WARP — Cloudflare может рвать соединение",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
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
            imageVector = Icons.Rounded.OpenInNew,
            contentDescription = "Открыть ссылку",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp)
        )
    }
}

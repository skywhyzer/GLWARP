package com.glwarp.app.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glwarp.app.BuildConfig
import com.glwarp.app.core.BackgroundWorkHelper
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeoIpBypassMode
import com.glwarp.app.model.GeoIpUiState
import com.glwarp.app.model.GitHubRelease
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.SelfHostedServerTab
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.UpdateCheckState
import com.glwarp.app.model.UpdateInstallState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.ui.components.GlwarpGroupedCard
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.GlwarpInsetDivider
import com.glwarp.app.ui.components.GlwarpListRow
import com.glwarp.app.ui.components.GlwarpSectionHeader
import com.glwarp.app.ui.components.GlwarpSheetHeader
import com.glwarp.app.ui.components.HelpBottomSheet
import com.glwarp.app.ui.components.HelpTopic
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.ui.theme.GlwarpTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: GeneratorSettings,
    isProtonActive: Boolean,
    appVersionName: String = BuildConfig.VERSION_NAME,
    updateCheckState: UpdateCheckState = UpdateCheckState.Idle,
    updateInstallState: UpdateInstallState = UpdateInstallState.Idle,
    onCheckForUpdates: () -> Unit = {},
    onDownloadAndInstallUpdate: (GitHubRelease) -> Unit = {},
    onCancelUpdateDownload: () -> Unit = {},
    onInstallDownloadedUpdate: () -> Unit = {},
    onAppSplitModeChanged: (AppSplitMode) -> Unit,
    geoIpState: GeoIpUiState = GeoIpUiState(),
    onGeoIpBypassModeChanged: (GeoIpBypassMode) -> Unit = {},
    onRefreshGeoIpDatabase: () -> Unit = {},
    onApplyPopularAppsPreset: () -> Unit,
    onExcludeRussianApps: () -> Unit,
    onOpenAppSplitTunnel: () -> Unit,
    onAwg3ModeSelected: (Awg3Mode) -> Unit,
    onMaskVariantSelected: (Int) -> Unit,
    onJunkPresetSelected: (JunkPreset) -> Unit,
    onCustomJunkChanged: (jc: String, jmin: String, jmax: String) -> Unit,
    onCustomAwg3Changed: (contentPadding: String, rekeyAfterTime: String) -> Unit,
    onCustomDisableCookiesToggled: (Boolean) -> Unit,
    onCustomI1Toggled: (Boolean) -> Unit,
    onCustomI1DomainChanged: (String) -> Unit,
    onDnsSelected: (DnsOption) -> Unit,
    onCustomDnsChanged: (String) -> Unit = {},
    onApplyDnsToCurrentProfile: () -> Unit = {},
    onMtuChanged: (String) -> Unit,
    onIpv6Toggled: (Boolean) -> Unit,
    onKeepaliveToggled: (Boolean) -> Unit,
    onKeepaliveSecondsChanged: (String) -> Unit,
    onExcludeLanToggled: (Boolean) -> Unit,
    onAutoFailoverToggled: (Boolean) -> Unit,
    onAutoStartOnBootToggled: (Boolean) -> Unit = {},
    onCustomEndpointChanged: (String) -> Unit,
    onThemeModeChanged: (AppThemeMode) -> Unit,
    onDynamicColorToggled: (Boolean) -> Unit,
    onOpenProjectsSheet: () -> Unit,
    onExportDiagnosticLogs: () -> Unit,
    onResetSettings: () -> Unit,
    selfHostedServerState: SelfHostedServerUiState = SelfHostedServerUiState(),
    onOpenMyServer: (SelfHostedServerTab?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    var showHelpCatalog by remember { mutableStateOf(false) }
    var selectedHelpTopic by remember { mutableStateOf<HelpTopic?>(null) }

    val colors = GlwarpTheme.colors
    val showProtonCompatibilityNotice = isProtonActive || settings.provider == VpnProvider.PROTON_VPN
    val fieldShape = RoundedCornerShape(GlwarpTokens.InnerRadius)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
    ) {
        // 5.1. Маршрутизация (Split Tunneling)
        item(key = "settings_routing") {
            SettingsGroupCard(
                title = "Маршрутизация",
                subtitle = "Split Tunneling — какие приложения и подсети идут через VPN"
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GlwarpTokens.CardPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val modes = listOf(
                        AppSplitMode.ALL to "Весь трафик",
                        AppSplitMode.INCLUDE to "Выбранные",
                        AppSplitMode.EXCLUDE to "Исключить"
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { index, (mode, label) ->
                            SegmentedButton(
                                selected = settings.appSplitMode == mode,
                                onClick = { onAppSplitModeChanged(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistChip(
                            onClick = onApplyPopularAppsPreset,
                            label = { Text("Telegram + YouTube + Discord") }
                        )
                        AssistChip(
                            onClick = onExcludeRussianApps,
                            label = { Text("Исключить РФ-приложения") }
                        )
                    }
                }

                GlwarpInsetDivider()

                val countSummary = when (settings.appSplitMode) {
                    AppSplitMode.ALL -> "Весь трафик через VPN"
                    AppSplitMode.EXCLUDE -> "Исключ.: ${settings.splitAppPackages.size}"
                    AppSplitMode.INCLUDE -> "Выбрано: ${settings.splitAppPackages.size}"
                }

                SettingsNavigationRow(
                    icon = Icons.Rounded.Apps,
                    title = "Приложения (${settings.splitAppPackages.size})",
                    subtitle = countSummary,
                    onClick = onOpenAppSplitTunnel
                )

                GlwarpInsetDivider(startIndent = 16.dp)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GlwarpTokens.CardPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Обход подсетей (roscomvpn-geoip)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    val geoModes = listOf(
                        GeoIpBypassMode.OFF,
                        GeoIpBypassMode.RU_BY_DIRECT,
                        GeoIpBypassMode.RU_WHITELIST
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        geoModes.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = settings.geoIpBypassMode == mode,
                                onClick = { onGeoIpBypassModeChanged(mode) },
                                enabled = mode == GeoIpBypassMode.OFF || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = geoModes.size)
                            ) {
                                Text(
                                    text = mode.shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Text(
                        text = settings.geoIpBypassMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (settings.geoIpBypassMode != GeoIpBypassMode.OFF) {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            Text(
                                text = "Нативное исключение подсетей требует Android 13 или новее.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.danger
                            )
                        } else {
                            val meta = geoIpState.metaFor(settings.geoIpBypassMode)
                            val metaLine = if (meta.isReady) {
                                val formattedDate = remember(meta.updatedAtMillis) {
                                    java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault())
                                        .format(java.util.Date(meta.updatedAtMillis))
                                }
                                val covPart = if (meta.coveragePercent > 0) " (~${meta.coveragePercent}% IP)" else ""
                                "Активно: ${meta.activeRouteCount} подсетей$covPart · обновлено $formattedDate"
                            } else if (geoIpState.isUpdating) {
                                "Загрузка базы roscomvpn-geoip..."
                            } else {
                                "База ещё не загружена — нажмите «Обновить»"
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                FilledTonalButton(
                                    onClick = onRefreshGeoIpDatabase,
                                    enabled = !geoIpState.isUpdating,
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    if (geoIpState.isUpdating) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = "Обновить",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }

                            geoIpState.errorMessage?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.danger
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5.2. Обход DPI (AmneziaWG)
        item(key = "settings_dpi") {
            SettingsGroupCard(
                title = "Обход DPI (AmneziaWG)",
                subtitle = "Пресет маскировки и параметры протокола"
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GlwarpTokens.CardPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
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

                    AnimatedVisibility(visible = showProtonCompatibilityNotice) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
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
                                    text = "Для Proton используются совместимые параметры (стандартные H1–H4, S1/S2 = 0, без HeaderProtectionKey и RandomTrailers).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }

                GlwarpInsetDivider(startIndent = 16.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(
                            horizontal = GlwarpTokens.ListRowHorizontalPadding,
                            vertical = GlwarpTokens.ListRowVerticalPadding
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Дополнительно (экспертно)",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Маска, Jc/Jmin/Jmax, AWG 3.1, MTU, DNS, IPv6",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (advancedExpanded) "Свернуть" else "Развернуть",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = advancedExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = GlwarpTokens.CardPadding,
                                end = GlwarpTokens.CardPadding,
                                bottom = GlwarpTokens.CardPadding
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)

                        // Вариант маскировки
                        Text(
                            text = "Вариант маскировки",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val variants = listOf(
                            2 to "QUIC",
                            5 to "STUN",
                            6 to "DNS",
                            3 to "SIP",
                            1 to "Статика",
                            4 to "Комби"
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            variants.forEach { (variant, label) ->
                                FilterChip(
                                    selected = settings.quickConnectVariant == variant,
                                    onClick = { onMaskVariantSelected(variant) },
                                    label = { Text(label) }
                                )
                            }
                        }

                        // Jc / Jmin / Jmax
                        Text(
                            text = "Мусорные пакеты (Jc / Jmin / Jmax)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                                    singleLine = true,
                                    shape = fieldShape,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = settings.customJmin,
                                    onValueChange = {
                                        onCustomJunkChanged(settings.customJc, it, settings.customJmax)
                                    },
                                    label = { Text("Jmin") },
                                    singleLine = true,
                                    shape = fieldShape,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = settings.customJmax,
                                    onValueChange = {
                                        onCustomJunkChanged(settings.customJc, settings.customJmin, it)
                                    },
                                    label = { Text("Jmax") },
                                    singleLine = true,
                                    shape = fieldShape,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        AnimatedVisibility(visible = settings.hasJunkMtuConflict) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                                color = colors.dangerContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = colors.danger,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Jmax (${settings.effectiveJmax}) слишком велик для MTU ${settings.resolvedMtu}.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        // AWG 3.1 поля (Custom)
                        AnimatedVisibility(visible = settings.awg3Mode == Awg3Mode.CUSTOM) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = settings.customContentPadding,
                                    onValueChange = {
                                        onCustomAwg3Changed(it, settings.customRekeyAfterTime)
                                    },
                                    label = { Text("ContentPaddingAddition (байт)") },
                                    placeholder = { Text("27-97") },
                                    singleLine = true,
                                    shape = fieldShape,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = settings.customRekeyAfterTime,
                                    onValueChange = {
                                        onCustomAwg3Changed(settings.customContentPadding, it)
                                    },
                                    label = { Text("RekeyAfterTime (сек.)") },
                                    placeholder = { Text("110-140") },
                                    singleLine = true,
                                    shape = fieldShape,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (!showProtonCompatibilityNotice) {
                                    InlineSwitchRow(
                                        title = "DisableCookies (экспериментально)",
                                        subtitle = "Только для своего AWG-сервера (WARP/Proton отключают автоматически)",
                                        checked = settings.customDisableCookies,
                                        onCheckedChange = onCustomDisableCookiesToggled
                                    )
                                }
                            }
                        }

                        // Custom SNI (I1)
                        InlineSwitchRow(
                            title = "Свой SNI-домен (I1)",
                            subtitle = "Маскировка QUIC под выбранный домен",
                            checked = settings.customI1Enabled,
                            onCheckedChange = onCustomI1Toggled
                        )
                        AnimatedVisibility(visible = settings.customI1Enabled) {
                            OutlinedTextField(
                                value = settings.customI1Domain,
                                onValueChange = onCustomI1DomainChanged,
                                label = { Text("Домен SNI") },
                                placeholder = { Text("ozon.ru") },
                                singleLine = true,
                                shape = fieldShape,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)

                        // DNS
                        Text(
                            text = "DNS",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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

                        AnimatedVisibility(visible = settings.dns == DnsOption.CUSTOM) {
                            val customValid = settings.customDns.isBlank() ||
                                GeneratorSettings.sanitizeCustomDns(
                                    settings.customDns,
                                    settings.ipv6Enabled
                                ) != null
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = settings.customDns,
                                    onValueChange = onCustomDnsChanged,
                                    label = { Text("IP-адреса DNS через запятую") },
                                    placeholder = { Text("94.140.14.14, 94.140.15.15") },
                                    singleLine = true,
                                    shape = fieldShape,
                                    isError = !customValid,
                                    supportingText = {
                                        Text(
                                            text = if (customValid) {
                                                "Поддерживаются IPv4 и IPv6 через запятую"
                                            } else {
                                                "Введите корректные IP-адреса (например: 94.140.14.14, 1.1.1.1)"
                                            }
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        "AdGuard" to "94.140.14.14, 94.140.15.15",
                                        "Quad9" to "9.9.9.9, 149.112.112.112",
                                        "ControlD" to "76.76.2.2, 76.76.10.2"
                                    ).forEach { (title, ips) ->
                                        FilterChip(
                                            selected = settings.customDns.trim() == ips,
                                            onClick = { onCustomDnsChanged(ips) },
                                            label = { Text(title) }
                                        )
                                    }
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = onApplyDnsToCurrentProfile,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Text("Применить DNS к текущему профилю")
                        }

                        // MTU & Custom Endpoint
                        OutlinedTextField(
                            value = settings.mtu,
                            onValueChange = onMtuChanged,
                            label = { Text("MTU (пусто = 1280)") },
                            placeholder = { Text("1280") },
                            singleLine = true,
                            shape = fieldShape,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = settings.customEndpoint,
                            onValueChange = onCustomEndpointChanged,
                            label = { Text("Свой WARP Endpoint (опционально)") },
                            placeholder = { Text("162.159.192.1:2408") },
                            singleLine = true,
                            shape = fieldShape,
                            modifier = Modifier.fillMaxWidth()
                        )

                        InlineSwitchRow(
                            title = "IPv6",
                            subtitle = "Маршрутизировать IPv6 внутри туннеля",
                            checked = settings.ipv6Enabled,
                            onCheckedChange = onIpv6Toggled
                        )

                        InlineSwitchRow(
                            title = "PersistentKeepalive",
                            subtitle = "Поддерживать NAT-сессию активной",
                            checked = settings.keepaliveEnabled,
                            onCheckedChange = onKeepaliveToggled
                        )
                        AnimatedVisibility(visible = settings.keepaliveEnabled) {
                            OutlinedTextField(
                                value = settings.keepaliveSeconds,
                                onValueChange = onKeepaliveSecondsChanged,
                                label = { Text("Интервал Keepalive (сек.)") },
                                placeholder = { Text("25") },
                                singleLine = true,
                                shape = fieldShape,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        InlineSwitchRow(
                            title = "Исключить локальную сеть (LAN)",
                            subtitle = "Прямой доступ к роутеру и локальным устройствам",
                            checked = settings.excludeLan,
                            onCheckedChange = onExcludeLanToggled
                        )

                        InlineSwitchRow(
                            title = "Автопочинка и резерв",
                            subtitle = "Автоматическая ротация при сбое Handshake",
                            checked = settings.autoFailoverEnabled,
                            onCheckedChange = onAutoFailoverToggled
                        )
                    }
                }

                GlwarpInsetDivider()

                val myServerSubtitle = when {
                    !selfHostedServerState.isConfigured -> "Не настроен · подключить API или развернуть VPS"
                    selfHostedServerState.status?.server?.externalIp?.isNotBlank() == true ->
                        "Подключён · ${selfHostedServerState.status.server.externalIp}"
                    else -> "Подключён · ${selfHostedServerState.apiBaseUrl}"
                }
                SettingsNavigationRow(
                    title = "Мой сервер (API и управление)",
                    subtitle = myServerSubtitle,
                    icon = Icons.Rounded.Dns,
                    iconTint = colors.teal,
                    iconBackground = colors.tealContainer,
                    onClick = { onOpenMyServer(SelfHostedServerTab.SETTINGS) }
                )
            }
        }

        // 5.3. Приложение
        item(key = "settings_app") {
            val context = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current
            var ignoringBattery by remember {
                mutableStateOf(BackgroundWorkHelper.isIgnoringBatteryOptimizations(context))
            }
            val autostartAvailable = remember(context) {
                BackgroundWorkHelper.autostartIntent(context) != null
            }
            DisposableEffect(lifecycleOwner, context) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        ignoringBattery = BackgroundWorkHelper.isIgnoringBatteryOptimizations(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            SettingsGroupCard(
                title = "Приложение",
                subtitle = "Автозапуск, фоновая работа, справка и оформление"
            ) {
                SwitchRow(
                    title = "Автозапуск после перезагрузки и обновления",
                    subtitle = "Поднимать VPN, если туннель был включён до перезагрузки",
                    checked = settings.autoStartOnBoot,
                    onCheckedChange = onAutoStartOnBootToggled
                )

                GlwarpInsetDivider(startIndent = 16.dp)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GlwarpTokens.CardPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Фоновая работа",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (ignoringBattery) {
                            "Ограничения батареи отключены — туннель защищён от остановки системой."
                        } else {
                            "Оптимизация батареи активна — система может прерывать VPN в фоне."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ignoringBattery) {
                            colors.connected
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    if (!ignoringBattery) {
                        FilledTonalButton(
                            onClick = { BackgroundWorkHelper.openBatteryOptimizationSettings(context) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                        ) {
                            Text("Отключить ограничения батареи")
                        }
                    }
                    if (autostartAvailable) {
                        OutlinedButton(
                            onClick = { BackgroundWorkHelper.openAutostartSettings(context) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                        ) {
                            Text("Настройки автозапуска")
                        }
                    }
                }

                GlwarpInsetDivider()

                SettingsNavigationRow(
                    icon = Icons.AutoMirrored.Rounded.HelpOutline,
                    title = "Справка / FAQ",
                    subtitle = "Ответы по подключению, Handshake и DPI",
                    onClick = { showHelpCatalog = true }
                )

                GlwarpInsetDivider()

                SettingsNavigationRow(
                    icon = Icons.Rounded.Favorite,
                    iconTint = colors.danger,
                    iconBackground = colors.dangerContainer,
                    title = "Наши проекты",
                    subtitle = "Telegram-канал, GhostNodeVPN, TurnPlus, GitHub",
                    onClick = onOpenProjectsSheet
                )

                GlwarpInsetDivider()

                SettingsNavigationRow(
                    icon = Icons.Rounded.Share,
                    title = "Экспорт диагностических логов",
                    subtitle = "Скопировать отчёт диагностики в буфер",
                    onClick = onExportDiagnosticLogs
                )

                GlwarpInsetDivider(startIndent = 16.dp)

                // Theme selector
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GlwarpTokens.CardPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Тема оформления",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val themes = listOf(
                        AppThemeMode.SYSTEM to "Системная",
                        AppThemeMode.LIGHT to "Светлая",
                        AppThemeMode.DARK to "Тёмная"
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        themes.forEachIndexed { index, (mode, label) ->
                            SegmentedButton(
                                selected = settings.themeMode == mode,
                                onClick = { onThemeModeChanged(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = themes.size)
                            ) {
                                Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    GlwarpInsetDivider(startIndent = 16.dp)
                    SwitchRow(
                        title = "Динамические цвета (Material You)",
                        subtitle = "Подстраивать палитру под обои",
                        checked = settings.dynamicColor,
                        onCheckedChange = onDynamicColorToggled
                    )
                }

                GlwarpInsetDivider(startIndent = 16.dp)

                // Updates + Version
                UpdateSection(
                    appVersionName = appVersionName,
                    updateCheckState = updateCheckState,
                    updateInstallState = updateInstallState,
                    onCheckForUpdates = onCheckForUpdates,
                    onDownloadAndInstallUpdate = onDownloadAndInstallUpdate,
                    onCancelUpdateDownload = onCancelUpdateDownload,
                    onInstallDownloadedUpdate = onInstallDownloadedUpdate
                )

                GlwarpInsetDivider(startIndent = 16.dp)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GlwarpTokens.CardPadding, vertical = 12.dp)
                ) {
                    OutlinedButton(
                        onClick = onResetSettings,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Сбросить настройки")
                    }
                }
            }
        }
    }

    if (showHelpCatalog) {
        HelpCatalogBottomSheet(
            topics = GlwarpHelpTopics.allTopics,
            onSelectTopic = { topic ->
                showHelpCatalog = false
                selectedHelpTopic = topic
            },
            onDismiss = { showHelpCatalog = false }
        )
    }

    selectedHelpTopic?.let { topic ->
        HelpBottomSheet(
            topic = topic,
            onDismiss = { selectedHelpTopic = null }
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        GlwarpSectionHeader(title = title)
        GlwarpGroupedCard(content = content)
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp)
            )
        }
    }
}

@Composable
private fun SettingsNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconBackground: Color = iconTint.copy(alpha = 0.12f),
    onClick: () -> Unit
) {
    GlwarpListRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        iconTint = iconTint,
        iconBackground = iconBackground,
        showChevron = true,
        onClick = onClick
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(
                horizontal = GlwarpTokens.ListRowHorizontalPadding,
                vertical = 10.dp
            ),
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
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun InlineSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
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
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun UpdateSection(
    appVersionName: String,
    updateCheckState: UpdateCheckState,
    updateInstallState: UpdateInstallState,
    onCheckForUpdates: () -> Unit,
    onDownloadAndInstallUpdate: (GitHubRelease) -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallDownloadedUpdate: () -> Unit
) {
    val colors = GlwarpTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GlwarpTokens.CardPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Версия приложения",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "v$appVersionName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledTonalButton(
                onClick = onCheckForUpdates,
                enabled = updateCheckState !is UpdateCheckState.Checking &&
                    updateInstallState !is UpdateInstallState.Downloading,
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (updateCheckState is UpdateCheckState.Checking) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Обновления", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        when (updateCheckState) {
            is UpdateCheckState.UpToDate -> {
                Text(
                    text = "Установлена актуальная версия",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.connected
                )
            }

            is UpdateCheckState.Error -> {
                Text(
                    text = updateCheckState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.danger
                )
            }

            is UpdateCheckState.UpdateAvailable -> {
                val release = updateCheckState.release
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Доступна версия ${release.version}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        when (updateInstallState) {
                            is UpdateInstallState.Downloading -> {
                                val progress = updateInstallState.progress
                                if (progress != null) {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                OutlinedButton(
                                    onClick = onCancelUpdateDownload,
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Отменить загрузку")
                                }
                            }

                            is UpdateInstallState.ReadyToInstall -> {
                                FilledTonalButton(
                                    onClick = onInstallDownloadedUpdate,
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Установить обновление")
                                }
                            }

                            else -> {
                                FilledTonalButton(
                                    onClick = { onDownloadAndInstallUpdate(release) },
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Скачать и установить")
                                }
                            }
                        }
                    }
                }
            }

            else -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HelpCatalogBottomSheet(
    topics: List<HelpTopic>,
    onSelectTopic: (HelpTopic) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = GlwarpTokens.ScreenPadding)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlwarpSheetHeader(
                title = "Справка и FAQ",
                subtitle = "Выберите тему для подробного ответа",
                onDismiss = onDismiss
            )

            GlwarpGroupedCard {
                topics.forEachIndexed { index, topic ->
                    GlwarpListRow(
                        title = topic.title,
                        subtitle = topic.subtitle,
                        showChevron = true,
                        onClick = { onSelectTopic(topic) }
                    )
                    if (index < topics.lastIndex) {
                        GlwarpInsetDivider(startIndent = 16.dp)
                    }
                }
            }
        }
    }
}

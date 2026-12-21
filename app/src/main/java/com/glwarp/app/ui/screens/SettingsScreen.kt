package com.glwarp.app.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.UpdateCheckState
import com.glwarp.app.model.UpdateInstallState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.formatCompactServerSummary
import com.glwarp.app.model.staleAgeMinutes
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpBottomSheet
import com.glwarp.app.ui.components.HelpTopic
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
    onSaveSelfHostedApiConfig: (apiBaseUrl: String, apiToken: String, certSha256Pin: String) -> Unit = { _, _, _ -> },
    onClearSelfHostedApiConfig: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    var selfHostedApiExpanded by rememberSaveable { mutableStateOf(false) }
    var apiUrlInput by remember(selfHostedServerState.apiBaseUrl) {
        mutableStateOf(selfHostedServerState.apiBaseUrl)
    }
    // Токен хранится строго в remember (не rememberSaveable), чтобы не попадать в saved instance state.
    var apiTokenInput by remember { mutableStateOf("") }
    var apiTokenVisible by remember { mutableStateOf(false) }
    var apiCertPinInput by remember(selfHostedServerState.certSha256Pin) {
        mutableStateOf(selfHostedServerState.certSha256Pin)
    }
    var showClearSelfHostedApiDialog by remember { mutableStateOf(false) }
    var showHelpCatalog by remember { mutableStateOf(false) }
    var selectedHelpTopic by remember { mutableStateOf<HelpTopic?>(null) }

    val showProtonCompatibilityNotice = isProtonActive || settings.provider == VpnProvider.PROTON_VPN
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val heartTint = if (isDark) Color(0xFFFF6B81) else Color(0xFFE53935)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 5.1. Маршрутизация (Split Tunneling)
        item(key = "settings_routing") {
            SettingsGroupCard(
                title = "Маршрутизация",
                subtitle = "Split Tunneling — какие приложения идут через VPN"
            ) {
                val modes = listOf(
                    AppSplitMode.ALL to "Весь трафик",
                    AppSplitMode.INCLUDE to "Только выбранные",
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                color = MaterialTheme.colorScheme.error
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
                                "База ещё не загружена — нажмите «Обновить базу»"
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
                                OutlinedButton(
                                    onClick = onRefreshGeoIpDatabase,
                                    enabled = !geoIpState.isUpdating,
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
                                    color = MaterialTheme.colorScheme.error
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
                        shape = RoundedCornerShape(12.dp),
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Дополнительно (экспертно)",
                            style = MaterialTheme.typography.titleSmall,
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
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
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
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        AnimatedVisibility(visible = settings.hasJunkMtuConflict) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Jmax (${settings.effectiveJmax}) слишком велик для MTU ${settings.resolvedMtu}.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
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
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (!showProtonCompatibilityNotice) {
                                    SwitchRow(
                                        title = "DisableCookies (экспериментально)",
                                        subtitle = "Только для своего AWG-сервера (WARP/Proton отключают автоматически)",
                                        checked = settings.customDisableCookies,
                                        onCheckedChange = onCustomDisableCookiesToggled
                                    )
                                }
                            }
                        }

                        // Custom SNI (I1)
                        SwitchRow(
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
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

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
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = settings.customEndpoint,
                            onValueChange = onCustomEndpointChanged,
                            label = { Text("Свой WARP Endpoint (опционально)") },
                            placeholder = { Text("162.159.192.1:2408") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        SwitchRow(
                            title = "IPv6",
                            subtitle = "Маршрутизировать IPv6 внутри туннеля",
                            checked = settings.ipv6Enabled,
                            onCheckedChange = onIpv6Toggled
                        )

                        SwitchRow(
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
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        SwitchRow(
                            title = "Исключить локальную сеть (LAN)",
                            subtitle = "Прямой доступ к роутеру и локальным устройствам",
                            checked = settings.excludeLan,
                            onCheckedChange = onExcludeLanToggled
                        )

                        SwitchRow(
                            title = "Автопочинка и резерв",
                            subtitle = "Автоматическая ротация при сбое Handshake",
                            checked = settings.autoFailoverEnabled,
                            onCheckedChange = onAutoFailoverToggled
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selfHostedApiExpanded = !selfHostedApiExpanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "API своего сервера (GLWARP VPS)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (selfHostedServerState.isConfigured) {
                                "Подключено · ${selfHostedServerState.apiBaseUrl}"
                            } else {
                                "Не настроено"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (selfHostedApiExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (selfHostedApiExpanded) "Свернуть" else "Развернуть",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = selfHostedApiExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = apiUrlInput,
                            onValueChange = { apiUrlInput = it },
                            label = { Text("Адрес API") },
                            placeholder = { Text("https://203.0.113.10/api/glwarp") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = apiTokenInput,
                            onValueChange = { apiTokenInput = it },
                            label = { Text("Токен API") },
                            placeholder = {
                                Text(
                                    if (selfHostedServerState.hasToken) {
                                        "Токен сохранён (оставьте пустым, чтобы не менять)"
                                    } else {
                                        "Введите bearer-токен"
                                    }
                                )
                            },
                            singleLine = true,
                            visualTransformation = if (apiTokenVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { apiTokenVisible = !apiTokenVisible }) {
                                    Icon(
                                        imageVector = if (apiTokenVisible) {
                                            Icons.Rounded.VisibilityOff
                                        } else {
                                            Icons.Rounded.Visibility
                                        },
                                        contentDescription = if (apiTokenVisible) "Скрыть токен" else "Показать токен"
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = apiCertPinInput,
                            onValueChange = { apiCertPinInput = it },
                            label = { Text("SHA-256 отпечаток TLS (опционально)") },
                            placeholder = { Text("AA:BB:CC:… или hex") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        val statusText = when {
                            !selfHostedServerState.errorMessage.isNullOrBlank() ->
                                selfHostedServerState.errorMessage
                            selfHostedServerState.isLoading ->
                                "Проверка подключения к API сервера…"
                            selfHostedServerState.status != null ->
                                formatCompactServerSummary(selfHostedServerState.status)
                            else -> null
                        }
                        if (!statusText.isNullOrBlank()) {
                            val isError = !selfHostedServerState.errorMessage.isNullOrBlank()
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isError) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                if (isError && selfHostedServerState.status != null) {
                                    Text(
                                        text = "Кэш устарел на ${staleAgeMinutes(selfHostedServerState.status.fetchedAtMillis)} мин.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val tokenToSave = apiTokenInput
                                    apiTokenInput = ""
                                    onSaveSelfHostedApiConfig(
                                        apiUrlInput.trim(),
                                        tokenToSave.trim(),
                                        apiCertPinInput.trim()
                                    )
                                },
                                enabled = !selfHostedServerState.isLoading && !selfHostedServerState.isMutating,
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "Сохранить и проверить",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (selfHostedServerState.isConfigured) {
                                OutlinedButton(
                                    onClick = { showClearSelfHostedApiDialog = true },
                                    enabled = !selfHostedServerState.isMutating,
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                                ) {
                                    Text("Очистить")
                                }
                            }
                        }
                    }
                }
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

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Фоновая работа",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (ignoringBattery) {
                                "Ограничения батареи отключены — туннель защищён от остановки системой."
                            } else {
                                "Оптимизация батареи активна — система может прерывать VPN в фоне."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ignoringBattery) {
                                MaterialTheme.colorScheme.primary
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
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                SettingsNavigationRow(
                    icon = Icons.AutoMirrored.Rounded.HelpOutline,
                    title = "Справка / FAQ",
                    subtitle = "Ответы по подключению, Handshake и DPI",
                    onClick = { showHelpCatalog = true }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                SettingsNavigationRow(
                    icon = Icons.Rounded.Favorite,
                    iconTint = heartTint,
                    title = "Наши проекты",
                    subtitle = "Telegram-канал, GhostNodeVPN, TurnPlus, GitHub",
                    onClick = onOpenProjectsSheet
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                SettingsNavigationRow(
                    icon = Icons.Rounded.Share,
                    title = "Экспорт диагностических логов",
                    subtitle = "Скопировать отчёт диагностики в буфер",
                    onClick = onExportDiagnosticLogs
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // Theme selector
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

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SwitchRow(
                        title = "Динамические цвета (Material You)",
                        subtitle = "Подстраивать палитру под обои",
                        checked = settings.dynamicColor,
                        onCheckedChange = onDynamicColorToggled
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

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

    if (showClearSelfHostedApiDialog) {
        AlertDialog(
            onDismissRequest = { showClearSelfHostedApiDialog = false },
            title = { Text("Удалить настройки API сервера?") },
            text = {
                Text("Сохранённый адрес, токен доступа, TLS-отпечаток и кэш статистики будут удалены с устройства.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearSelfHostedApiDialog = false
                        apiTokenInput = ""
                        onClearSelfHostedApiConfig()
                    }
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearSelfHostedApiDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.size(36.dp),
            shape = RoundedCornerShape(10.dp),
            color = iconTint.copy(alpha = 0.14f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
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
                fontWeight = FontWeight.Medium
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Версия приложения",
                    style = MaterialTheme.typography.bodyMedium,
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
                shape = RoundedCornerShape(12.dp),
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
                    color = MaterialTheme.colorScheme.primary
                )
            }

            is UpdateCheckState.Error -> {
                Text(
                    text = updateCheckState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            is UpdateCheckState.UpdateAvailable -> {
                val release = updateCheckState.release
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Доступна версия ${release.version}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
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
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Отменить загрузку")
                                }
                            }

                            is UpdateInstallState.ReadyToInstall -> {
                                FilledTonalButton(
                                    onClick = onInstallDownloadedUpdate,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Установить обновление")
                                }
                            }

                            else -> {
                                FilledTonalButton(
                                    onClick = { onDownloadAndInstallUpdate(release) },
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Справка и FAQ",
                    style = MaterialTheme.typography.titleLarge
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть"
                    )
                }
            }

            topics.forEach { topic ->
                Surface(
                    onClick = { onSelectTopic(topic) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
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
                                text = topic.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (!topic.subtitle.isNullOrBlank()) {
                                Text(
                                    text = topic.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

package com.glwarp.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.model.AutoPortPickerState
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.ConfigHealthStatus
import com.glwarp.app.model.CountryCatalog
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.SelfHostedServerTab
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.awgPresetShortLabel
import com.glwarp.app.model.effectiveConfigHealthStatus
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.formatAddedDateTime
import com.glwarp.app.model.v2LocationCardTitle
import com.glwarp.app.ui.components.CompactSelfHostedSummaryRow
import com.glwarp.app.ui.components.ConfigHealthBadge
import com.glwarp.app.ui.theme.GlwarpTokens
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationsScreen(
    settings: GeneratorSettings,
    history: List<GeneratedConfig>,
    vpnStatus: VpnStatus,
    loadingTarget: GeneratorTarget?,
    generationStatusText: String,
    autoPortPickerState: AutoPortPickerState,
    configHealth: Map<String, ConfigHealthStatus>,
    protonSessionActive: Boolean,
    protonSessionExpiresAtMillis: Long,
    protonServers: List<ProtonServer>,
    protonSelectedServerId: String?,
    protonServersLoading: Boolean,
    protonStatusText: String,
    onProviderSelected: (VpnProvider) -> Unit,
    onSelectConfig: (GeneratedConfig) -> Unit,
    onConnectConfig: (GeneratedConfig) -> Unit,
    onOpenConfigDetails: (GeneratedConfig) -> Unit,
    onRenameConfig: (String, String) -> Unit = { _, _ -> },
    onDeleteConfig: (String) -> Unit,
    onGenerateWarpWithPreset: (Awg3Mode, Boolean) -> Unit,
    onMaskVariantSelected: (Int) -> Unit = {},
    onImportConfigClick: () -> Unit,
    onCancelAutoPickWarp: () -> Unit,
    onProtonLoadServers: () -> Unit,
    onProtonResetAndRefresh: () -> Unit,
    onProtonServerSelected: (String) -> Unit,
    onGenerateAndConnectProton: () -> Unit,
    onOpenVpsDeploy: () -> Unit = {},
    selfHostedServerState: SelfHostedServerUiState = SelfHostedServerUiState(),
    onOpenMyServer: (SelfHostedServerTab?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showNewWarpSheet by remember { mutableStateOf(false) }
    var renameTargetConfig by remember { mutableStateOf<GeneratedConfig?>(null) }
    val providers = remember {
        listOf(
            VpnProvider.CLOUDFLARE_WARP,
            VpnProvider.PROTON_VPN,
            VpnProvider.SELF_HOSTED
        )
    }
    val effectiveSelectedConfigId = remember(vpnStatus.activeConfig, settings.selectedConfigId, history) {
        vpnStatus.activeConfig?.id
            ?: history.firstOrNull { it.id == settings.selectedConfigId && it.target.supportsBuiltInVpn }?.id
            ?: history.firstOrNull { it.target.supportsBuiltInVpn }?.id
    }

    Column(modifier = modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GlwarpTokens.ScreenPadding, vertical = 10.dp)
        ) {
            providers.forEachIndexed { index, provider ->
                SegmentedButton(
                    selected = settings.provider == provider,
                    onClick = { onProviderSelected(provider) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = providers.size)
                ) {
                    Text(
                        text = when (provider) {
                            VpnProvider.CLOUDFLARE_WARP -> "WARP"
                            VpnProvider.PROTON_VPN -> "Proton"
                            VpnProvider.SELF_HOSTED -> "Свой VPS"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        when (settings.provider) {
            VpnProvider.CLOUDFLARE_WARP -> WarpLocationsTab(
                history = history,
                effectiveSelectedConfigId = effectiveSelectedConfigId,
                vpnStatus = vpnStatus,
                loadingTarget = loadingTarget,
                generationStatusText = generationStatusText,
                autoPortPickerState = autoPortPickerState,
                configHealth = configHealth,
                onSelectConfig = onSelectConfig,
                onConnectConfig = onConnectConfig,
                onOpenConfigDetails = onOpenConfigDetails,
                onRenameConfig = { renameTargetConfig = it },
                onDeleteConfig = onDeleteConfig,
                onOpenNewWarpSheet = { showNewWarpSheet = true },
                onImportConfigClick = onImportConfigClick,
                onCancelAutoPickWarp = onCancelAutoPickWarp
            )

            VpnProvider.PROTON_VPN -> ProtonLocationsTab(
                history = history,
                effectiveSelectedConfigId = effectiveSelectedConfigId,
                vpnStatus = vpnStatus,
                loadingTarget = loadingTarget,
                generationStatusText = generationStatusText,
                configHealth = configHealth,
                protonSessionActive = protonSessionActive,
                protonSessionExpiresAtMillis = protonSessionExpiresAtMillis,
                protonServers = protonServers,
                protonSelectedServerId = protonSelectedServerId,
                protonServersLoading = protonServersLoading,
                protonStatusText = protonStatusText,
                onProtonLoadServers = onProtonLoadServers,
                onProtonResetAndRefresh = onProtonResetAndRefresh,
                onProtonServerSelected = onProtonServerSelected,
                onGenerateAndConnectProton = onGenerateAndConnectProton,
                onSelectConfig = onSelectConfig,
                onConnectConfig = onConnectConfig,
                onOpenConfigDetails = onOpenConfigDetails,
                onRenameConfig = { renameTargetConfig = it },
                onDeleteConfig = onDeleteConfig
            )

            VpnProvider.SELF_HOSTED -> SelfHostedLocationsTab(
                history = history,
                effectiveSelectedConfigId = effectiveSelectedConfigId,
                vpnStatus = vpnStatus,
                configHealth = configHealth,
                onSelectConfig = onSelectConfig,
                onConnectConfig = onConnectConfig,
                onOpenConfigDetails = onOpenConfigDetails,
                onRenameConfig = { renameTargetConfig = it },
                onDeleteConfig = onDeleteConfig,
                onOpenVpsDeploy = onOpenVpsDeploy,
                onImportConfigClick = onImportConfigClick,
                selfHostedServerState = selfHostedServerState,
                onOpenMyServer = onOpenMyServer
            )
        }
    }

    if (showNewWarpSheet) {
        NewWarpProfileSheet(
            initialPreset = settings.awg3Mode,
            selectedVariant = settings.quickConnectVariant,
            onVariantSelected = onMaskVariantSelected,
            isGenerating = loadingTarget != null || autoPortPickerState.isRunning,
            onGenerate = { preset, autoPickAndVerify ->
                showNewWarpSheet = false
                onGenerateWarpWithPreset(preset, autoPickAndVerify)
            },
            onDismiss = { showNewWarpSheet = false }
        )
    }

    renameTargetConfig?.let { target ->
        RenameProfileDialog(
            config = target,
            onConfirm = { newTitle ->
                onRenameConfig(target.id, newTitle)
                renameTargetConfig = null
            },
            onDismiss = { renameTargetConfig = null }
        )
    }
}

@Composable
private fun WarpLocationsTab(
    history: List<GeneratedConfig>,
    effectiveSelectedConfigId: String?,
    vpnStatus: VpnStatus,
    loadingTarget: GeneratorTarget?,
    generationStatusText: String,
    autoPortPickerState: AutoPortPickerState,
    configHealth: Map<String, ConfigHealthStatus>,
    onSelectConfig: (GeneratedConfig) -> Unit,
    onConnectConfig: (GeneratedConfig) -> Unit,
    onOpenConfigDetails: (GeneratedConfig) -> Unit,
    onRenameConfig: (GeneratedConfig) -> Unit,
    onDeleteConfig: (String) -> Unit,
    onOpenNewWarpSheet: () -> Unit,
    onImportConfigClick: () -> Unit,
    onCancelAutoPickWarp: () -> Unit
) {
    val warpConfigs = remember(history) {
        history.filter { it.provider == VpnProvider.CLOUDFLARE_WARP }
    }
    val isConnected = vpnStatus.state == VpnConnectionState.CONNECTED
    val isBusy = loadingTarget != null || autoPortPickerState.isRunning

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isBusy) {
            item(key = "warp_progress_card") {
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
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (loadingTarget != null) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = generationStatusText.ifBlank { "Создание профиля WARP…" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else if (autoPortPickerState.isRunning) {
                            if (autoPortPickerState.totalSteps > 0) {
                                LinearProgressIndicator(
                                    progress = {
                                        (autoPortPickerState.currentStep.toFloat() /
                                            autoPortPickerState.totalSteps.toFloat()).coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Text(
                                text = autoPortPickerState.statusText.ifBlank { "Проверка рабочих узлов WARP…" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            OutlinedButton(
                                onClick = onCancelAutoPickWarp,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                contentPadding = PaddingValues(vertical = 10.dp)
                            ) {
                                Text("Отменить подбор")
                            }
                        }
                    }
                }
            }
        }

        item(key = "warp_actions_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenNewWarpSheet,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Новый WARP",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onImportConfigClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.UploadFile,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Импорт .conf",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item(key = "warp_list_header") {
            Text(
                text = "Сохранённые профили WARP (${warpConfigs.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (warpConfigs.isEmpty()) {
            item(key = "warp_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Text(
                        text = "Профилей WARP пока нет. Нажмите «Новый WARP» или кнопку питания на главном экране.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(warpConfigs, key = { it.id }) { config ->
                val isSelected = effectiveSelectedConfigId == config.id
                val isActiveTunnel = isConnected && vpnStatus.activeConfig?.id == config.id
                val health = effectiveConfigHealthStatus(config.id, configHealth[config.id], vpnStatus)
                val title = config.customTitle?.takeIf { it.isNotBlank() }
                    ?: config.awgPresetShortLabel()
                val subtitle = buildList {
                    if (!config.customTitle.isNullOrBlank()) {
                        add(config.awgPresetShortLabel())
                    } else {
                        add(config.v2LocationCardTitle().removePrefix("Cloudflare WARP · "))
                    }
                    val added = formatAddedDateTime(config.createdAtMillis)
                    if (added.isNotBlank()) add(added)
                }.joinToString(" · ")
                LocationProfileItemCard(
                    title = title,
                    subtitle = subtitle,
                    isSelected = isSelected,
                    isActiveTunnel = isActiveTunnel,
                    health = health,
                    onSelect = { onSelectConfig(config) },
                    onConnect = { onConnectConfig(config) },
                    onDetails = { onOpenConfigDetails(config) },
                    onRename = { onRenameConfig(config) },
                    onDelete = { onDeleteConfig(config.id) }
                )
            }
        }
    }
}

@Composable
private fun LocationProfileItemCard(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    isActiveTunnel: Boolean,
    health: ConfigHealthStatus?,
    onSelect: () -> Unit,
    onConnect: () -> Unit,
    onDetails: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val isHighlighted = isSelected || isActiveTunnel
    val borderColor = if (isHighlighted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }

    Card(
        onClick = onSelect,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isHighlighted) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        border = BorderStroke(if (isHighlighted) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isHighlighted) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Выбран",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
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
                if (health != null) {
                    ConfigHealthBadge(status = health)
                }
            }

            IconButton(onClick = onConnect, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = if (isActiveTunnel) "Отключить" else "Подключить",
                    tint = if (isActiveTunnel) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onRename, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Переименовать",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onDetails, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Подробнее",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Удалить",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private enum class ProtonSubTab {
    SAVED,
    NEW
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtonLocationsTab(
    history: List<GeneratedConfig>,
    effectiveSelectedConfigId: String?,
    vpnStatus: VpnStatus,
    loadingTarget: GeneratorTarget?,
    generationStatusText: String,
    configHealth: Map<String, ConfigHealthStatus>,
    protonSessionActive: Boolean,
    protonSessionExpiresAtMillis: Long,
    protonServers: List<ProtonServer>,
    protonSelectedServerId: String?,
    protonServersLoading: Boolean,
    protonStatusText: String,
    onProtonLoadServers: () -> Unit,
    onProtonResetAndRefresh: () -> Unit,
    onProtonServerSelected: (String) -> Unit,
    onGenerateAndConnectProton: () -> Unit,
    onSelectConfig: (GeneratedConfig) -> Unit,
    onConnectConfig: (GeneratedConfig) -> Unit,
    onOpenConfigDetails: (GeneratedConfig) -> Unit,
    onRenameConfig: (GeneratedConfig) -> Unit,
    onDeleteConfig: (String) -> Unit
) {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(protonSessionActive, protonSessionExpiresAtMillis) {
        while (protonSessionActive && protonSessionExpiresAtMillis > 0L) {
            nowMillis = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    val groupedCountries = remember(protonServers) {
        protonServers
            .groupBy { it.exitCountry.trim().uppercase().ifBlank { "XX" } }
            .entries
            .map { (code, servers) ->
                code to servers.sortedWith(compareBy<ProtonServer> { it.load }.thenBy { it.name })
            }
            .sortedBy { (code, _) -> CountryCatalog.countryNameRu(code) ?: code }
    }

    val protonHistory = remember(history) {
        history.filter { it.provider == VpnProvider.PROTON_VPN }
    }

    var activeSubTab by rememberSaveable {
        mutableStateOf(if (protonHistory.isNotEmpty()) ProtonSubTab.SAVED else ProtonSubTab.NEW)
    }
    LaunchedEffect(activeSubTab) {
        if (activeSubTab == ProtonSubTab.NEW && protonServers.isEmpty() && !protonServersLoading) {
            onProtonLoadServers()
        }
    }
    var expandedCountry by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedServer = remember(protonServers, protonSelectedServerId) {
        protonServers.firstOrNull { it.id == protonSelectedServerId }
    }

    val remainingLabel = remember(protonSessionActive, protonSessionExpiresAtMillis, nowMillis) {
        if (!protonSessionActive || protonSessionExpiresAtMillis <= nowMillis) {
            "Гостевая сессия не активна"
        } else {
            val totalMinutes = ((protonSessionExpiresAtMillis - nowMillis) / 60_000L).coerceAtLeast(1L)
            val hours = totalMinutes / 60L
            val mins = totalMinutes % 60L
            if (hours > 0L) "Сессия активна · ${hours}ч ${mins}м" else "Сессия активна · ${mins}м"
        }
    }

    val subTabs = remember { listOf(ProtonSubTab.SAVED, ProtonSubTab.NEW) }

    Column(modifier = Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GlwarpTokens.ScreenPadding)
                .padding(bottom = 8.dp)
        ) {
            subTabs.forEachIndexed { index, tab ->
                SegmentedButton(
                    selected = activeSubTab == tab,
                    onClick = { activeSubTab = tab },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = subTabs.size)
                ) {
                    Text(
                        text = if (tab == ProtonSubTab.SAVED) {
                            "Сохранённые (${protonHistory.size})"
                        } else {
                            "Новый"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (activeSubTab == ProtonSubTab.SAVED) {
                if (protonHistory.isEmpty()) {
                    item(key = "proton_saved_empty") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Сохранённых профилей Proton пока нет",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Перейдите во вкладку «Новый», чтобы выбрать страну и создать профиль.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = {
                                        activeSubTab = ProtonSubTab.NEW
                                        if (protonServers.isEmpty() && !protonServersLoading) {
                                            onProtonLoadServers()
                                        }
                                    },
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Выбрать сервер")
                                }
                            }
                        }
                    }
                } else {
                    items(protonHistory, key = { "saved_proton_${it.id}" }) { config ->
                        val isSelected = effectiveSelectedConfigId == config.id
                        val isActiveTunnel = vpnStatus.state == VpnConnectionState.CONNECTED &&
                            vpnStatus.activeConfig?.id == config.id
                        val health = effectiveConfigHealthStatus(config.id, configHealth[config.id], vpnStatus)
                        val subtitle = buildList {
                            if (!config.customTitle.isNullOrBlank()) {
                                add(config.copy(customTitle = null).v2LocationCardTitle())
                            }
                            val added = formatAddedDateTime(config.createdAtMillis)
                            if (added.isNotBlank()) add(added)
                        }.joinToString(" · ")
                        LocationProfileItemCard(
                            title = config.v2LocationCardTitle(),
                            subtitle = subtitle,
                            isSelected = isSelected,
                            isActiveTunnel = isActiveTunnel,
                            health = health,
                            onSelect = { onSelectConfig(config) },
                            onConnect = { onConnectConfig(config) },
                            onDetails = { onOpenConfigDetails(config) },
                            onRename = { onRenameConfig(config) },
                            onDelete = { onDeleteConfig(config.id) }
                        )
                    }

                    item(key = "proton_add_new_btn") {
                        OutlinedButton(
                            onClick = { activeSubTab = ProtonSubTab.NEW },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            contentPadding = PaddingValues(vertical = 11.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Выбрать новый сервер Proton")
                        }
                    }
                }
            } else {
                item(key = "proton_session_bar") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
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
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = remainingLabel,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = protonStatusText.ifBlank {
                                            "Для Proton используются совместимые параметры"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                FilledTonalButton(
                                    onClick = {
                                        if (protonServers.isEmpty()) onProtonLoadServers() else onProtonResetAndRefresh()
                                    },
                                    enabled = !protonServersLoading,
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    if (protonServersLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (protonServers.isEmpty()) "Загрузить" else "Обновить сессию",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }

                            if (protonServersLoading) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                if (selectedServer != null) {
                    item(key = "proton_connect_cta") {
                        val flag = CountryCatalog.flagEmoji(selectedServer.exitCountry)
                        val countryRu = CountryCatalog.countryNameRu(selectedServer.exitCountry) ?: selectedServer.exitCountry
                        val shortName = formatShortProtonName(selectedServer.name)
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Выбран: $flag $countryRu ($shortName) · нагрузка ${selectedServer.load}%",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                AnimatedVisibility(visible = loadingTarget != null) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        Text(
                                            text = generationStatusText.ifBlank { "Генерация профиля Proton…" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Button(
                                    onClick = onGenerateAndConnectProton,
                                    enabled = loadingTarget == null && !protonServersLoading,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                    contentPadding = PaddingValues(vertical = 12.dp)
                                ) {
                                    if (loadingTarget != null) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = LocalContentColor.current
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = "Сгенерировать и подключить",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                if (groupedCountries.isEmpty() && protonServersLoading) {
                    item(key = "proton_loading_servers") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = protonStatusText.ifBlank { "Загрузка списка серверов Proton VPN…" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else if (groupedCountries.isEmpty() && !protonServersLoading) {
                    item(key = "proton_empty_servers") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Список серверов Proton VPN не загружен",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Нажмите кнопку ниже, чтобы создать гостевую сессию и получить список доступных стран.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = onProtonLoadServers,
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                                ) {
                                    Text("Загрузить серверы Proton")
                                }
                            }
                        }
                    }
                } else {
                    items(groupedCountries, key = { (code, _) -> "proton_country_$code" }) { (code, servers) ->
                        val isExpanded = expandedCountry == code
                        val flag = CountryCatalog.flagEmoji(code)
                        val countryRu = CountryCatalog.countryNameRu(code) ?: code
                        val minLoad = servers.minOfOrNull { it.load } ?: 0
                        val hasSelectedInside = servers.any { it.id == protonSelectedServerId }

                        ProtonCountryAccordionCard(
                            flag = flag,
                            countryRu = countryRu,
                            countryCode = code,
                            servers = servers,
                            minLoad = minLoad,
                            isExpanded = isExpanded,
                            hasSelectedInside = hasSelectedInside,
                            selectedServerId = protonSelectedServerId,
                            onToggleExpand = {
                                expandedCountry = if (isExpanded) null else code
                            },
                            onSelectServer = onProtonServerSelected
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProtonCountryAccordionCard(
    flag: String,
    countryRu: String,
    countryCode: String,
    servers: List<ProtonServer>,
    minLoad: Int,
    isExpanded: Boolean,
    hasSelectedInside: Boolean,
    selectedServerId: String?,
    onToggleExpand: () -> Unit,
    onSelectServer: (String) -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val lowLoadColor = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val midLoadColor = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
    val highLoadColor = MaterialTheme.colorScheme.error

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(
            if (hasSelectedInside) 1.5.dp else 1.dp,
            if (hasSelectedInside) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = flag.ifEmpty { countryCode },
                    style = MaterialTheme.typography.titleLarge
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "$countryRu · $countryCode",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Серверов: ${servers.size} · мин. нагрузка $minLoad%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (isExpanded) "Свернуть" else "Развернуть",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    servers.forEach { server ->
                        val isSelected = server.id == selectedServerId
                        val loadColor = when {
                            server.load < 50 -> lowLoadColor
                            server.load < 80 -> midLoadColor
                            else -> highLoadColor
                        }
                        val cityRu = CountryCatalog.cityNameRu(server.city)
                        Surface(
                            onClick = { onSelectServer(server.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = formatShortProtonName(server.name),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                    if (!cityRu.isNullOrBlank()) {
                                        Text(
                                            text = cityRu,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "${server.load}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = loadColor
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Выбран",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun NewWarpProfileSheet(
    initialPreset: Awg3Mode,
    selectedVariant: Int,
    onVariantSelected: (Int) -> Unit,
    isGenerating: Boolean,
    onGenerate: (Awg3Mode, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedPreset by remember { mutableStateOf(initialPreset) }
    var autoPickAndVerify by remember { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Новый профиль WARP",
                    style = MaterialTheme.typography.titleLarge
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть"
                    )
                }
            }

            Text(
                text = "Вариант маскировки I1",
                style = MaterialTheme.typography.titleSmall,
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
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                variants.forEach { (variant, label) ->
                    FilterChip(
                        selected = selectedVariant == variant,
                        onClick = { onVariantSelected(variant) },
                        label = { Text(label) }
                    )
                }
            }

            Text(
                text = "Пресет маскировки AmneziaWG",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Awg3Mode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedPreset == mode,
                        onClick = { selectedPreset = mode },
                        label = { Text(mode.label) }
                    )
                }
            }

            Text(
                text = when (selectedPreset) {
                    Awg3Mode.AUTO -> "Оптимальные параметры AWG 3.1 с автоматическим фолбэком при сбое."
                    Awg3Mode.STANDARD -> "Сбалансированный AWG 3.1 для повседневной работы."
                    Awg3Mode.ENHANCED -> "Максимальная маскировка таймингов и размеров пакетов."
                    Awg3Mode.OFF -> "Классический AWG 2.0 для максимальной совместимости."
                    Awg3Mode.CUSTOM -> "Используются ваши ручные параметры из Настройки → Обход DPI."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { autoPickAndVerify = !autoPickAndVerify }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Проверить и подобрать рабочий узел",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Сразу найдёт рабочий порт и SNI и подключит профиль",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoPickAndVerify,
                        onCheckedChange = { autoPickAndVerify = it }
                    )
                }
            }

            Button(
                onClick = { onGenerate(selectedPreset, autoPickAndVerify) },
                enabled = !isGenerating,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(vertical = 13.dp)
            ) {
                Text(
                    text = if (autoPickAndVerify) "Создать и подобрать" else "Сгенерировать",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun RenameProfileDialog(
    config: GeneratedConfig,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var nameInput by remember(config.id, config.customTitle) {
        mutableStateOf(config.customTitle.orEmpty())
    }
    val defaultTitle = remember(config.id) {
        config.copy(customTitle = null).v2LocationCardTitle()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Переименовать профиль") },
        text = {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { if (it.length <= 64) nameInput = it },
                label = { Text("Название профиля") },
                placeholder = { Text(defaultTitle) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(nameInput.trim()) }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            Row {
                if (!config.customTitle.isNullOrBlank()) {
                    TextButton(onClick = { onConfirm("") }) {
                        Text("Сбросить")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Отмена")
                }
            }
        }
    )
}

@Composable
private fun SelfHostedLocationsTab(
    history: List<GeneratedConfig>,
    effectiveSelectedConfigId: String?,
    vpnStatus: VpnStatus,
    configHealth: Map<String, ConfigHealthStatus>,
    onSelectConfig: (GeneratedConfig) -> Unit,
    onConnectConfig: (GeneratedConfig) -> Unit,
    onOpenConfigDetails: (GeneratedConfig) -> Unit,
    onRenameConfig: (GeneratedConfig) -> Unit,
    onDeleteConfig: (String) -> Unit,
    onOpenVpsDeploy: () -> Unit,
    onImportConfigClick: () -> Unit,
    selfHostedServerState: SelfHostedServerUiState = SelfHostedServerUiState(),
    onOpenMyServer: (SelfHostedServerTab?) -> Unit = {}
) {
    val selfHostedConfigs = remember(history) {
        history.filter { it.provider == VpnProvider.SELF_HOSTED }
    }
    val isConnected = vpnStatus.state == VpnConnectionState.CONNECTED

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "self_hosted_actions_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenVpsDeploy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Развернуть VPS",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onImportConfigClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.UploadFile,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Импорт .conf",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item(key = "self_hosted_server_mgmt") {
            CompactSelfHostedSummaryRow(
                state = selfHostedServerState,
                onClick = { onOpenMyServer(null) },
                onAiProxyClick = { onOpenMyServer(SelfHostedServerTab.AI_PROXY) }
            )
        }

        item(key = "self_hosted_list_header") {
            Text(
                text = "Свои серверы VPS (${selfHostedConfigs.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (selfHostedConfigs.isEmpty()) {
            item(key = "self_hosted_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "Своих серверов пока нет",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Разверните AWG 3.1 с максимальной обфускацией на вашем VPS по SSH или импортируйте готовый файл .conf.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onOpenVpsDeploy,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Развернуть AWG 3.1")
                        }
                    }
                }
            }
        } else {
            items(selfHostedConfigs, key = { "self_hosted_${it.id}" }) { config ->
                val isSelected = effectiveSelectedConfigId == config.id
                val isActiveTunnel = isConnected && vpnStatus.activeConfig?.id == config.id
                val health = effectiveConfigHealthStatus(config.id, configHealth[config.id], vpnStatus)
                val subtitle = buildList {
                    add(config.awgPresetShortLabel())
                    config.extractEndpoint()?.takeIf { it.isNotBlank() }?.let(::add)
                    val added = formatAddedDateTime(config.createdAtMillis)
                    if (added.isNotBlank()) add(added)
                }.joinToString(" · ")
                LocationProfileItemCard(
                    title = config.v2LocationCardTitle(),
                    subtitle = subtitle,
                    isSelected = isSelected,
                    isActiveTunnel = isActiveTunnel,
                    health = health,
                    onSelect = { onSelectConfig(config) },
                    onConnect = { onConnectConfig(config) },
                    onDetails = { onOpenConfigDetails(config) },
                    onRename = { onRenameConfig(config) },
                    onDelete = { onDeleteConfig(config.id) }
                )
            }
        }
    }
}

private fun formatShortProtonName(raw: String): String =
    raw.trim()
        .replace("-FREE-", " ", ignoreCase = true)
        .replace("#", " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifBlank { raw }

package com.glwarp.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.model.AI_PROXY_COUNTRIES
import com.glwarp.app.model.AI_PROXY_PRESETS
import com.glwarp.app.model.AiProxyVerdictKind
import com.glwarp.app.model.DEFAULT_AI_PROXY_COUNTRY
import com.glwarp.app.model.LATEST_SERVER_API_VERSION
import com.glwarp.app.model.SelfHostedServerTab
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.ServerApiUpdateRequest
import com.glwarp.app.model.ServerAwgParams
import com.glwarp.app.model.ServerCreateClientRequest
import com.glwarp.app.model.ServerCreatedClientResult
import com.glwarp.app.model.ServerPeerInfo
import com.glwarp.app.model.ServerStatusSnapshot
import com.glwarp.app.model.formatRelativeHandshake
import com.glwarp.app.model.formatServerUptime
import com.glwarp.app.model.formatTrafficBytes
import com.glwarp.app.model.resolveAiProxyVerdict
import com.glwarp.app.model.staleAgeMinutes
import com.glwarp.app.ui.components.ApiCredentialsForm
import com.glwarp.app.ui.components.CompactInfoChip
import com.glwarp.app.ui.components.CreateClientDialog
import com.glwarp.app.ui.components.CreatedClientResultCard
import com.glwarp.app.ui.components.GlwarpGroupedCard
import com.glwarp.app.ui.components.GlwarpInsetDivider
import com.glwarp.app.ui.components.GlwarpListRow
import com.glwarp.app.ui.components.GlwarpSectionHeader
import com.glwarp.app.ui.components.MonthlyLimitDialog
import com.glwarp.app.ui.components.RenamePeerDialog
import com.glwarp.app.ui.components.RotatePortDialog
import com.glwarp.app.ui.components.ServerApiUpdateDialog
import com.glwarp.app.ui.components.extractHostFromApiUrl
import com.glwarp.app.ui.components.sanitizeExportFileName
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.ui.theme.GlwarpTokens
import java.util.Locale

private val DomainRegex = Regex("^[a-z0-9]([a-z0-9.-]*[a-z0-9])?\\.[a-z]{2,}$")

private val ApiSettingsHintKeywords = listOf(
    "TLS",
    "сертификат",
    "токен",
    "401",
    "403",
    "соединение",
    "HTTP-ответа",
    "порт",
    "хост"
)

private fun shouldOfferApiSettings(errorMessage: String): Boolean =
    ApiSettingsHintKeywords.any { errorMessage.contains(it, ignoreCase = true) }

@Composable
fun SelfHostedServerScreen(
    state: SelfHostedServerUiState,
    onSelectTab: (SelfHostedServerTab) -> Unit,
    onRefresh: () -> Unit,
    onSaveApiConfig: (apiBaseUrl: String, apiToken: String, certSha256Pin: String) -> Unit,
    onClearApiConfig: () -> Unit,
    onSetMonthlyLimit: (Int?) -> Unit,
    onCreateClient: (ServerCreateClientRequest) -> Unit,
    onClearCreatedClient: () -> Unit,
    onImportCreatedClient: (ServerCreatedClientResult) -> Unit,
    onCopyText: (label: String, text: String, toastMessage: String) -> Unit,
    onShareConf: (fileName: String, conf: String) -> Unit,
    onRenamePeer: (peerId: String, newName: String) -> Unit,
    onDeletePeer: (peerId: String) -> Unit,
    onRotatePort: (port: Int?, hoppingRange: String?, random: Boolean) -> Unit,
    onOpenServerDiagnostics: () -> Unit,
    onOpenVpsDeploy: () -> Unit,
    onCheckAiProxy: () -> Unit,
    onInstallAiProxy: (country: String, presets: List<String>, customDomains: List<String>) -> Unit,
    onToggleAiProxy: (enabled: Boolean) -> Unit,
    onUpdateAiProxyConfig: (country: String, presets: List<String>, customDomains: List<String>) -> Unit,
    onRotateAiProxyIp: () -> Unit,
    onDismissAiProxyError: () -> Unit,
    onStartServerApiUpdate: (ServerApiUpdateRequest) -> Unit,
    onCancelServerApiUpdate: () -> Unit,
    onResetServerApiUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showLimitDialog by remember { mutableStateOf(false) }
    var showCreateClientDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ServerPeerInfo?>(null) }
    var deleteTarget by remember { mutableStateOf<ServerPeerInfo?>(null) }
    var showRotatePortDialog by remember { mutableStateOf(false) }
    var showApiUpdateDialog by remember { mutableStateOf(false) }
    var showDisconnectApiDialog by remember { mutableStateOf(false) }

    val status = state.status
    val isBusy = state.isMutating || state.isAiProxyMutating || state.isCheckingAiProxy

    if (!state.isConfigured) {
        ServerOnboardingContent(
            state = state,
            onOpenVpsDeploy = onOpenVpsDeploy,
            onSaveApiConfig = onSaveApiConfig,
            modifier = modifier
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        val tabs = remember { SelfHostedServerTab.entries }
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GlwarpTokens.ScreenPadding, vertical = 10.dp)
        ) {
            tabs.forEachIndexed { index, tab ->
                SegmentedButton(
                    selected = state.selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                    icon = {}
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GlwarpTokens.ScreenPadding)
            )
        }

        when (state.selectedTab) {
            SelfHostedServerTab.OVERVIEW -> OverviewTabContent(
                state = state,
                onRefresh = onRefresh,
                onOpenCreateClient = {
                    onSelectTab(SelfHostedServerTab.PEERS)
                    showCreateClientDialog = true
                },
                onOpenRotatePort = { showRotatePortDialog = true },
                onOpenAiProxyTab = { onSelectTab(SelfHostedServerTab.AI_PROXY) },
                onOpenApiSettings = { onSelectTab(SelfHostedServerTab.SETTINGS) },
                onOpenDiagnostics = onOpenServerDiagnostics,
                onOpenLimitDialog = { showLimitDialog = true },
                onOpenApiUpdate = {
                    onResetServerApiUpdate()
                    showApiUpdateDialog = true
                },
                onToggleAiProxy = onToggleAiProxy,
                onCopyText = onCopyText,
                modifier = Modifier.weight(1f)
            )

            SelfHostedServerTab.AI_PROXY -> AiProxyTabContent(
                state = state,
                onCheckAiProxy = onCheckAiProxy,
                onInstallAiProxy = onInstallAiProxy,
                onToggleAiProxy = onToggleAiProxy,
                onUpdateAiProxyConfig = onUpdateAiProxyConfig,
                onRotateAiProxyIp = onRotateAiProxyIp,
                onDismissError = onDismissAiProxyError,
                onOpenApiUpdate = {
                    onResetServerApiUpdate()
                    showApiUpdateDialog = true
                },
                modifier = Modifier.weight(1f)
            )

            SelfHostedServerTab.PEERS -> PeersTabContent(
                state = state,
                onCreateClientClick = { showCreateClientDialog = true },
                onImportCreatedClient = onImportCreatedClient,
                onClearCreatedClient = onClearCreatedClient,
                onCopyText = onCopyText,
                onShareConf = onShareConf,
                onRenamePeerClick = { renameTarget = it },
                onDeletePeerClick = { deleteTarget = it },
                modifier = Modifier.weight(1f)
            )

            SelfHostedServerTab.SETTINGS -> ServerSettingsTabContent(
                state = state,
                onRefresh = onRefresh,
                onOpenRotatePort = { showRotatePortDialog = true },
                onOpenApiUpdate = {
                    onResetServerApiUpdate()
                    showApiUpdateDialog = true
                },
                onSaveApiConfig = onSaveApiConfig,
                onDisconnectApiClick = { showDisconnectApiDialog = true },
                onOpenDiagnostics = onOpenServerDiagnostics,
                onOpenVpsDeploy = onOpenVpsDeploy,
                onCopyText = onCopyText,
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (showLimitDialog) {
        MonthlyLimitDialog(
            currentLimitGb = state.monthlyLimitGb,
            onDismiss = { showLimitDialog = false },
            onSave = { limit ->
                onSetMonthlyLimit(limit)
                showLimitDialog = false
            }
        )
    }

    if (showCreateClientDialog) {
        CreateClientDialog(
            onDismiss = { showCreateClientDialog = false },
            onConfirm = { req ->
                showCreateClientDialog = false
                onCreateClient(req)
            }
        )
    }

    renameTarget?.let { peer ->
        RenamePeerDialog(
            peer = peer,
            onDismiss = { renameTarget = null },
            onSave = { newName ->
                onRenamePeer(peer.id, newName)
                renameTarget = null
            }
        )
    }

    deleteTarget?.let { peer ->
        val colors = GlwarpTheme.colors
        val isCurrentDevice = isPeerCurrentDevice(
            peer = peer,
            currentPubKeyPrefix = state.currentDevicePublicKeyPrefix,
            currentAddressIp = state.currentDeviceAddressIp
        )
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(GlwarpTokens.CardRadius),
            title = { Text("Удалить устройство?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Доступ для «${peer.name.ifBlank { peer.publicKeyPrefix }}» (${peer.allowedIps}) будет сразу отозван на сервере."
                    )
                    if (isCurrentDevice) {
                        Surface(
                            shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                            color = colors.warningContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = colors.warning,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Внимание: это похоже на профиль текущего устройства. После удаления соединение VPN перестанет работать.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        onDeletePeer(peer.id)
                        deleteTarget = null
                    }
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showRotatePortDialog) {
        RotatePortDialog(
            currentPort = status?.server?.listenPort,
            currentRange = status?.server?.hoppingRange,
            onDismiss = { showRotatePortDialog = false },
            onConfirm = { params ->
                showRotatePortDialog = false
                onRotatePort(params.port, params.hoppingRange, params.random)
            }
        )
    }

    if (showApiUpdateDialog) {
        val initialHost = remember(status?.server?.externalIp, state.apiBaseUrl) {
            status?.server?.externalIp?.takeIf { it.isNotBlank() }
                ?: extractHostFromApiUrl(state.apiBaseUrl)
        }
        val initialSshPort = status?.server?.sshPort ?: 22
        ServerApiUpdateDialog(
            initialHost = initialHost,
            initialSshPort = initialSshPort,
            updateState = state.apiUpdateState,
            onStartUpdate = onStartServerApiUpdate,
            onCancelUpdate = onCancelServerApiUpdate,
            onDismiss = {
                if (!state.apiUpdateState.isRunning) {
                    showApiUpdateDialog = false
                    onResetServerApiUpdate()
                }
            }
        )
    }

    if (showDisconnectApiDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectApiDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(GlwarpTokens.CardRadius),
            title = { Text("Отключить API сервера?") },
            text = {
                Text("Сохранённый адрес API, токен и отпечаток сертификата будут удалены из приложения. Сам сервер и VPN-профили останутся без изменений.")
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        showDisconnectApiDialog = false
                        onClearApiConfig()
                    }
                ) {
                    Text("Отключить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectApiDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun ServerOnboardingContent(
    state: SelfHostedServerUiState,
    onOpenVpsDeploy: () -> Unit,
    onSaveApiConfig: (apiBaseUrl: String, apiToken: String, certSha256Pin: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GlwarpTheme.colors

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
    ) {
        item(key = "onboarding_hero") {
            GlwarpGroupedCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GlwarpTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.tealContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = colors.teal,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Свой AWG 3.1 сервер",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Личный VPS под полным контролем",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.teal
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OnboardingBullet("Личный туннель AmneziaWG 3.1 без чужих лимитов")
                        OnboardingBullet("AI-прокси для Gemini, ChatGPT и Claude в один тап")
                        OnboardingBullet("Создание QR/конфигов устройств и ротация портов")
                    }

                    Button(
                        onClick = onOpenVpsDeploy,
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 13.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RocketLaunch,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Развернуть новый VPS (SSH)", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item(key = "onboarding_api_form") {
            Column {
                GlwarpSectionHeader(title = "Подключение по API")
                GlwarpGroupedCard {
                    Box(modifier = Modifier.padding(GlwarpTokens.CardPadding)) {
                        ApiCredentialsForm(
                            state = state,
                            showCancel = false,
                            onCancel = {},
                            onSave = onSaveApiConfig
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingBullet(text: String) {
    val colors = GlwarpTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = colors.teal,
            modifier = Modifier.size(17.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewTabContent(
    state: SelfHostedServerUiState,
    onRefresh: () -> Unit,
    onOpenCreateClient: () -> Unit,
    onOpenRotatePort: () -> Unit,
    onOpenAiProxyTab: () -> Unit,
    onOpenApiSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenLimitDialog: () -> Unit,
    onOpenApiUpdate: () -> Unit,
    onToggleAiProxy: (Boolean) -> Unit,
    onCopyText: (label: String, text: String, toastMessage: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GlwarpTheme.colors
    val status = state.status

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
    ) {
        if (status?.hasApiUpdate == true) {
            item(key = "overview_api_update") {
                GlwarpGroupedCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GlwarpTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdateAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Доступно обновление API (v${status.apiVersion} → v$LATEST_SERVER_API_VERSION)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "Точная проверка Gemini/ChatGPT/Claude через Psiphon, защита TPROXY от обрывов и исправление API.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = onOpenApiUpdate,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                        ) {
                            Text("Обновить по SSH")
                        }
                    }
                }
            }
        }

        if (state.errorMessage != null) {
            item(key = "overview_error") {
                StatusErrorBanner(
                    errorMessage = state.errorMessage,
                    cachedFetchedAtMillis = status?.fetchedAtMillis,
                    onRetry = onRefresh,
                    onOpenApiSettings = onOpenApiSettings
                )
            }
        }

        if (status == null) {
            item(key = "overview_loading_placeholder") {
                GlwarpGroupedCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (state.isLoading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "Подключение к серверу…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "Не удалось загрузить статистику",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            FilledTonalButton(
                                onClick = onRefresh,
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Повторить")
                            }
                        }
                    }
                }
            }
            return@LazyColumn
        }

        item(key = "overview_hero") {
            val awgActive = status.server.awgStatus.equals("active", ignoreCase = true)
            val dotColor = if (awgActive) colors.connected else colors.danger
            val latestHandshake = status.peers.maxOfOrNull { it.latestHandshakeEpochSec } ?: 0L
            val portSummary = if (status.server.hoppingRange.isNotBlank()) {
                "${status.server.listenPort} (hop ${status.server.hoppingRange})"
            } else {
                "${status.server.listenPort}/udp"
            }

            GlwarpGroupedCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GlwarpTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(dotColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            }
                            Column {
                                Text(
                                    text = status.server.externalIp.ifBlank { "Мой сервер" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Порт: $portSummary",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (status.server.externalIp.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    onCopyText(
                                        "IP сервера",
                                        status.server.externalIp,
                                        "IP скопирован: ${status.server.externalIp}"
                                    )
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Скопировать IP",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ServiceStatusPill("AWG", status.server.awgStatus)
                        ServiceStatusPill("Nginx", status.server.nginxStatus)
                        if (status.server.blocklistStatus.isNotBlank() &&
                            !status.server.blocklistStatus.equals("unknown", ignoreCase = true)
                        ) {
                            ServiceStatusPill("Блоклист", status.server.blocklistStatus)
                        }
                        if (status.server.awgVersion.isNotBlank()) {
                            CompactInfoChip(text = "AWG ${status.server.awgVersion}")
                        }
                        CompactInfoChip(text = "API v${status.apiVersion}")
                    }

                    GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Аптайм",
                            value = formatServerUptime(status.server.uptimeSeconds),
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Нагрузка",
                            value = status.server.loadAverage.ifBlank { "—" },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Активные пиры",
                            value = "${status.activePeerCount} / ${status.totalPeerCount}",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Handshake",
                            value = formatRelativeHandshake(latestHandshake),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item(key = "overview_quick_actions") {
            Column {
                GlwarpSectionHeader(title = "Быстрые действия")
                GlwarpGroupedCard {
                    GlwarpListRow(
                        title = "Создать устройство",
                        subtitle = "Выпустить новый конфиг и QR-код",
                        icon = Icons.Rounded.Add,
                        iconTint = MaterialTheme.colorScheme.primary,
                        showChevron = true,
                        onClick = onOpenCreateClient
                    )
                    GlwarpInsetDivider()
                    GlwarpListRow(
                        title = "Сменить порт",
                        subtitle = "Ротация UDP-порта или Port-Hopping",
                        icon = Icons.Rounded.SwapHoriz,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        showChevron = true,
                        onClick = onOpenRotatePort
                    )
                    GlwarpInsetDivider()
                    GlwarpListRow(
                        title = "AI-прокси",
                        subtitle = "Маршрутизация Gemini, ChatGPT и Claude",
                        icon = Icons.Rounded.AutoAwesome,
                        iconTint = colors.teal,
                        iconBackground = colors.tealContainer,
                        showChevron = true,
                        onClick = onOpenAiProxyTab
                    )
                    GlwarpInsetDivider()
                    GlwarpListRow(
                        title = "Диагностика сервера",
                        subtitle = "Проверить доступность и маршруты",
                        icon = Icons.Rounded.HealthAndSafety,
                        iconTint = colors.connected,
                        iconBackground = colors.connectedContainer,
                        showChevron = true,
                        onClick = onOpenDiagnostics
                    )
                }
            }
        }

        item(key = "overview_traffic") {
            TrafficSummaryCard(
                status = status,
                monthlyLimitGb = state.monthlyLimitGb,
                onEditLimit = onOpenLimitDialog
            )
        }

        item(key = "overview_ai_proxy_summary") {
            val aiProxy = status.aiProxy
            val verdict = resolveAiProxyVerdict(aiProxy, state.aiProxyCheck)
            val accentColor = when (verdict.kind) {
                AiProxyVerdictKind.ACTIVE_WORKING,
                AiProxyVerdictKind.DIRECT_OK,
                AiProxyVerdictKind.DIRECT_OK_GEO_MISMATCH -> colors.connected
                AiProxyVerdictKind.ACTIVE_DEGRADED,
                AiProxyVerdictKind.DIRECT_BLOCKED -> colors.warning
                AiProxyVerdictKind.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val accentBg = when (verdict.kind) {
                AiProxyVerdictKind.ACTIVE_WORKING,
                AiProxyVerdictKind.DIRECT_OK,
                AiProxyVerdictKind.DIRECT_OK_GEO_MISMATCH -> colors.connectedContainer
                AiProxyVerdictKind.ACTIVE_DEGRADED,
                AiProxyVerdictKind.DIRECT_BLOCKED -> colors.warningContainer
                AiProxyVerdictKind.UNKNOWN -> MaterialTheme.colorScheme.surfaceContainer
            }

            Column {
                GlwarpSectionHeader(title = "AI-прокси")
                GlwarpGroupedCard {
                    GlwarpListRow(
                        title = verdict.title,
                        subtitle = verdict.description,
                        icon = Icons.Rounded.AutoAwesome,
                        iconTint = accentColor,
                        iconBackground = accentBg,
                        trailing = if (aiProxy?.installed == true) {
                            {
                                Switch(
                                    checked = aiProxy.enabled,
                                    onCheckedChange = onToggleAiProxy,
                                    enabled = !state.isAiProxyMutating
                                )
                            }
                        } else {
                            null
                        },
                        showChevron = aiProxy?.installed != true,
                        onClick = onOpenAiProxyTab
                    )
                    GlwarpInsetDivider(startIndent = 16.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = GlwarpTokens.CardPadding, vertical = 12.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onOpenAiProxyTab,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (aiProxy?.installed == true) "Настроить AI-прокси" else "Открыть AI-прокси")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TrafficSummaryCard(
    status: ServerStatusSnapshot,
    monthlyLimitGb: Int?,
    onEditLimit: () -> Unit
) {
    val colors = GlwarpTheme.colors
    val traffic = status.traffic
    val monthTotalBytes = (traffic.rxMonth + traffic.txMonth).coerceAtLeast(0L)
    val limitBytes = monthlyLimitGb?.toLong()?.times(1024L * 1024L * 1024L) ?: 0L
    val progress = if (limitBytes > 0L) (monthTotalBytes.toFloat() / limitBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val progressColor = when {
        progress >= 0.9f -> colors.danger
        progress >= 0.75f -> colors.warning
        else -> colors.connected
    }

    Column {
        GlwarpSectionHeader(
            title = "Трафик",
            trailing = {
                Text(
                    text = if (monthlyLimitGb != null && monthlyLimitGb > 0) {
                        "Лимит: $monthlyLimitGb ГБ"
                    } else {
                        "Задать лимит"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onEditLimit)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        )
        GlwarpGroupedCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(GlwarpTokens.CardPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TrafficRow("Сегодня", traffic.rxToday, traffic.txToday)
                GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                TrafficRow("Месяц", traffic.rxMonth, traffic.txMonth)
                GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                TrafficRow("Всего", traffic.rxBytes, traffic.txBytes)

                if (monthlyLimitGb != null && monthlyLimitGb > 0) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = progressColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Text(
                            text = "${formatTrafficBytes(monthTotalBytes)} из $monthlyLimitGb ГБ (${(progress * 100).toInt()}%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrafficRow(label: String, rx: Long, tx: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "↓ ${formatTrafficBytes(rx)}  /  ↑ ${formatTrafficBytes(tx)}",
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiProxyTabContent(
    state: SelfHostedServerUiState,
    onCheckAiProxy: () -> Unit,
    onInstallAiProxy: (country: String, presets: List<String>, customDomains: List<String>) -> Unit,
    onToggleAiProxy: (enabled: Boolean) -> Unit,
    onUpdateAiProxyConfig: (country: String, presets: List<String>, customDomains: List<String>) -> Unit,
    onRotateAiProxyIp: () -> Unit,
    onDismissError: () -> Unit,
    onOpenApiUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GlwarpTheme.colors
    val status = state.status
    val aiProxy = status?.aiProxy
    val checkResult = state.aiProxyCheck
    val isBusy = state.isCheckingAiProxy || state.isAiProxyMutating

    var preInstallCountry by remember { mutableStateOf(DEFAULT_AI_PROXY_COUNTRY) }
    var preInstallPresets by remember { mutableStateOf(setOf("google_ai")) }

    var draftCountry by remember(aiProxy?.country) {
        mutableStateOf(aiProxy?.country?.ifBlank { DEFAULT_AI_PROXY_COUNTRY } ?: DEFAULT_AI_PROXY_COUNTRY)
    }
    var draftPresets by remember(aiProxy?.presets) {
        mutableStateOf(aiProxy?.presets?.toSet() ?: setOf("google_ai"))
    }
    var draftDomains by remember(aiProxy?.customDomains) {
        mutableStateOf(aiProxy?.customDomains ?: emptyList())
    }
    var newDomainInput by remember { mutableStateOf("") }
    var domainError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
    ) {
        if (status != null && !status.supportsAiProxy) {
            item(key = "ai_legacy_upgrade") {
                GlwarpGroupedCard(containerColor = colors.warningContainer) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GlwarpTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Требуется обновление API сервера",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "На сервере установлена устаревшая версия glwarp-api (v${status.apiVersion}). Обновите API по SSH — VPN, пиры, токен и TLS-сертификат не изменятся.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onOpenApiUpdate,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Обновить сервер по SSH")
                        }
                    }
                }
            }
            return@LazyColumn
        }

        if (!state.aiProxyErrorMessage.isNullOrBlank()) {
            item(key = "ai_error") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                    color = colors.dangerContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = colors.danger,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.aiProxyErrorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissError) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Закрыть",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Honest verdict card (NEVER claims Gemini is unavailable when it works or proxy is active!)
        item(key = "ai_verdict") {
            val verdict = resolveAiProxyVerdict(aiProxy, checkResult)
            val accent = when (verdict.kind) {
                AiProxyVerdictKind.ACTIVE_WORKING,
                AiProxyVerdictKind.DIRECT_OK,
                AiProxyVerdictKind.DIRECT_OK_GEO_MISMATCH -> colors.connected
                AiProxyVerdictKind.ACTIVE_DEGRADED,
                AiProxyVerdictKind.DIRECT_BLOCKED -> colors.warning
                AiProxyVerdictKind.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val containerColor = when (verdict.kind) {
                AiProxyVerdictKind.ACTIVE_WORKING,
                AiProxyVerdictKind.DIRECT_OK,
                AiProxyVerdictKind.DIRECT_OK_GEO_MISMATCH -> colors.connectedContainer
                AiProxyVerdictKind.ACTIVE_DEGRADED,
                AiProxyVerdictKind.DIRECT_BLOCKED -> colors.warningContainer
                AiProxyVerdictKind.UNKNOWN -> MaterialTheme.colorScheme.surfaceContainerLow
            }
            val icon = when (verdict.kind) {
                AiProxyVerdictKind.ACTIVE_WORKING,
                AiProxyVerdictKind.DIRECT_OK,
                AiProxyVerdictKind.DIRECT_OK_GEO_MISMATCH -> Icons.Rounded.CheckCircle
                AiProxyVerdictKind.ACTIVE_DEGRADED,
                AiProxyVerdictKind.DIRECT_BLOCKED -> Icons.Rounded.WarningAmber
                AiProxyVerdictKind.UNKNOWN -> Icons.Rounded.AutoAwesome
            }

            GlwarpGroupedCard(containerColor = containerColor) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GlwarpTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(22.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = verdict.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = verdict.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (!verdict.secondaryNote.isNullOrBlank()) {
                                Text(
                                    text = verdict.secondaryNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (checkResult != null) {
                        val psiphon = checkResult.psiphon
                        if (aiProxy?.enabled == true && psiphon != null && psiphon.active &&
                            (psiphon.geminiOk != null || psiphon.chatgptOk != null || psiphon.claudeOk != null)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Через AI-прокси (${psiphon.exitCountry.ifBlank { aiProxy.country }})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    psiphon.geminiOk?.let { AiServiceChip("Gemini", it) }
                                    psiphon.chatgptOk?.let { AiServiceChip("ChatGPT", it) }
                                    psiphon.claudeOk?.let { AiServiceChip("Claude", it) }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val directGeo = checkResult.direct.googleCountry.ifBlank { "—" }
                            Text(
                                text = "Напрямую с VPS (гео: $directGeo)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AiServiceChip("Gemini", checkResult.direct.geminiOk)
                                AiServiceChip("ChatGPT", checkResult.direct.chatgptOk)
                                AiServiceChip("Claude", checkResult.direct.claudeOk)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onCheckAiProxy,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isCheckingAiProxy) "Проверка…" else "Проверить")
                        }
                        if (aiProxy?.installed == true && aiProxy.enabled) {
                            FilledTonalButton(
                                onClick = onRotateAiProxyIp,
                                enabled = !isBusy,
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Сменить IP")
                            }
                        }
                    }
                }
            }
        }

        if (aiProxy == null || !aiProxy.installed) {
            item(key = "ai_preinstall") {
                Column {
                    GlwarpSectionHeader(title = "Установка AI-прокси")
                    GlwarpGroupedCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GlwarpTokens.CardPadding),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Направляет только трафик выбранных ИИ-сервисов через туннель Psiphon. Весь остальной интернет работает напрямую с максимальной скоростью VPS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            CountrySelectorGrouped(
                                selectedCode = preInstallCountry,
                                onSelect = { preInstallCountry = it }
                            )

                            GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)

                            Text(
                                text = "Какие сервисы направлять",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                AI_PROXY_PRESETS.forEach { preset ->
                                    val checked = preset.id in preInstallPresets
                                    PresetCheckboxRow(
                                        label = preset.label,
                                        description = preset.description,
                                        checked = checked,
                                        onToggle = {
                                            preInstallPresets = if (checked) {
                                                (preInstallPresets - preset.id).ifEmpty { setOf(preset.id) }
                                            } else {
                                                preInstallPresets + preset.id
                                            }
                                        }
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    onInstallAiProxy(
                                        preInstallCountry,
                                        preInstallPresets.toList(),
                                        emptyList()
                                    )
                                },
                                enabled = !isBusy,
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 13.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (state.isAiProxyMutating) {
                                        "Установка AI-прокси…"
                                    } else {
                                        "Установить и включить ($preInstallCountry)"
                                    },
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
            return@LazyColumn
        }

        // Installed state
        item(key = "ai_master_switch") {
            GlwarpGroupedCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GlwarpTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Прозрачный AI-прокси",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            val exitText = if (aiProxy.exitIp.isNotBlank()) {
                                "Выход: ${aiProxy.exitIp} (${aiProxy.exitCountry.ifBlank { aiProxy.country }})"
                            } else {
                                "Страна выхода: ${aiProxy.country}"
                            }
                            Text(
                                text = exitText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = aiProxy.enabled,
                            onCheckedChange = onToggleAiProxy,
                            enabled = !isBusy
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ServiceStatusPill("Туннель Psiphon", aiProxy.psiphonStatus)
                        ServiceStatusPill("Маршрутизатор", aiProxy.singboxStatus)
                        ServiceStatusPill("Перехват TPROXY", aiProxy.tproxyStatus)
                    }
                }
            }
        }

        item(key = "ai_country_card") {
            Column {
                GlwarpSectionHeader(title = "Страна выхода")
                GlwarpGroupedCard {
                    Box(modifier = Modifier.padding(GlwarpTokens.CardPadding)) {
                        CountrySelectorGrouped(
                            selectedCode = draftCountry,
                            onSelect = { draftCountry = it }
                        )
                    }
                }
            }
        }

        item(key = "ai_presets_domains") {
            Column {
                GlwarpSectionHeader(title = "Сервисы и домены")
                GlwarpGroupedCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GlwarpTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AI_PROXY_PRESETS.forEach { preset ->
                                val checked = preset.id in draftPresets
                                PresetCheckboxRow(
                                    label = preset.label,
                                    description = preset.description,
                                    checked = checked,
                                    onToggle = {
                                        draftPresets = if (checked) draftPresets - preset.id else draftPresets + preset.id
                                    }
                                )
                            }
                        }

                        GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)

                        Text(
                            text = "Свои домены",
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (draftDomains.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                draftDomains.forEach { domain ->
                                    InputChip(
                                        selected = false,
                                        onClick = { draftDomains = draftDomains - domain },
                                        label = { Text(domain, style = MaterialTheme.typography.labelMedium) },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Удалить",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = newDomainInput,
                                onValueChange = {
                                    newDomainInput = it
                                    domainError = null
                                },
                                placeholder = { Text("example.com") },
                                singleLine = true,
                                shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(
                                onClick = {
                                    val cleaned = normalizeCustomDomain(newDomainInput)
                                    when {
                                        cleaned == null -> domainError = "Некорректный домен"
                                        cleaned in draftDomains -> newDomainInput = ""
                                        else -> {
                                            draftDomains = draftDomains + cleaned
                                            newDomainInput = ""
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Добавить", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (!domainError.isNullOrBlank()) {
                            Text(
                                text = domainError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.danger
                            )
                        }
                    }
                }
            }
        }

        val hasUnsavedChanges = draftCountry != aiProxy.country ||
            draftPresets != aiProxy.presets.toSet() ||
            draftDomains != aiProxy.customDomains ||
            newDomainInput.isNotBlank()

        if (hasUnsavedChanges) {
            item(key = "ai_apply_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            draftCountry = aiProxy.country.ifBlank { DEFAULT_AI_PROXY_COUNTRY }
                            draftPresets = aiProxy.presets.toSet()
                            draftDomains = aiProxy.customDomains
                            newDomainInput = ""
                            domainError = null
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Сбросить")
                    }
                    Button(
                        onClick = {
                            var finalDomains = draftDomains
                            val pending = newDomainInput.trim()
                            if (pending.isNotEmpty()) {
                                val cleaned = normalizeCustomDomain(pending)
                                if (cleaned == null) {
                                    domainError = "Некорректный домен: $pending"
                                    return@Button
                                }
                                if (cleaned !in finalDomains) {
                                    finalDomains = finalDomains + cleaned
                                }
                                draftDomains = finalDomains
                                newDomainInput = ""
                            }
                            onUpdateAiProxyConfig(draftCountry, draftPresets.toList(), finalDomains)
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Применить", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun CountrySelectorGrouped(
    selectedCode: String,
    onSelect: (String) -> Unit
) {
    val europe = remember { AI_PROXY_COUNTRIES.filter { it.isEurope } }
    val other = remember { AI_PROXY_COUNTRIES.filterNot { it.isEurope } }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Европа",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            europe.forEach { option ->
                val flag = DiagnosticsEngine.countryCodeToFlagEmoji(option.code)
                FilterChip(
                    selected = selectedCode == option.code,
                    onClick = { onSelect(option.code) },
                    label = { Text("$flag ${option.label}", maxLines = 1) }
                )
            }
        }
        Text(
            text = "Другие регионы",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            other.forEach { option ->
                val flag = DiagnosticsEngine.countryCodeToFlagEmoji(option.code)
                FilterChip(
                    selected = selectedCode == option.code,
                    onClick = { onSelect(option.code) },
                    label = { Text("$flag ${option.label}", maxLines = 1) }
                )
            }
        }
    }
}

@Composable
private fun PresetCheckboxRow(
    label: String,
    description: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
        color = if (checked) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AiServiceChip(
    name: String,
    ok: Boolean
) {
    val colors = GlwarpTheme.colors
    val fg = if (ok) colors.connected else colors.warning
    val bg = if (ok) colors.connectedContainer else colors.warningContainer
    val mark = if (ok) "✓" else "✕"
    Surface(
        shape = RoundedCornerShape(GlwarpTokens.ChipRadius),
        color = bg
    ) {
        Text(
            text = "$name $mark",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun PeersTabContent(
    state: SelfHostedServerUiState,
    onCreateClientClick: () -> Unit,
    onImportCreatedClient: (ServerCreatedClientResult) -> Unit,
    onClearCreatedClient: () -> Unit,
    onCopyText: (label: String, text: String, toastMessage: String) -> Unit,
    onShareConf: (fileName: String, conf: String) -> Unit,
    onRenamePeerClick: (ServerPeerInfo) -> Unit,
    onDeletePeerClick: (ServerPeerInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val peers = state.status?.peers.orEmpty()
    val activeCount = peers.count { it.active }
    var query by remember { mutableStateOf("") }
    val filteredPeers = remember(peers, query) {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) {
            peers
        } else {
            peers.filter {
                it.name.lowercase(Locale.US).contains(q) ||
                    it.allowedIps.lowercase(Locale.US).contains(q) ||
                    it.publicKeyPrefix.lowercase(Locale.US).contains(q)
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "peers_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Устройства (${peers.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "$activeCount онлайн",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onCreateClientClick,
                    enabled = !state.isMutating,
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Создать")
                }
            }
        }

        state.lastCreatedClient?.let { created ->
            item(key = "peers_created_${created.id}") {
                CreatedClientResultCard(
                    result = created,
                    onImport = { onImportCreatedClient(created) },
                    onCopyConf = { onCopyText("Конфигурация", created.conf, "Конфиг скопирован") },
                    onCopyWgUri = { onCopyText("Ссылка wg://", created.wgUri, "Ссылка wg:// скопирована") },
                    onShare = { onShareConf("${sanitizeExportFileName(created.name)}.conf", created.conf) },
                    onDone = onClearCreatedClient
                )
            }
        }

        if (peers.size >= 5) {
            item(key = "peers_search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Поиск по имени, IP или ключу") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (filteredPeers.isEmpty()) {
            item(key = "peers_empty") {
                GlwarpGroupedCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Devices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = if (peers.isEmpty()) "Устройства ещё не добавлены" else "Ничего не найдено",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
            }
        } else {
            items(filteredPeers, key = { "peer_${it.id}" }) { peer ->
                val isCurrentDevice = isPeerCurrentDevice(
                    peer = peer,
                    currentPubKeyPrefix = state.currentDevicePublicKeyPrefix,
                    currentAddressIp = state.currentDeviceAddressIp
                )
                PeerItemCard(
                    peer = peer,
                    isCurrentDevice = isCurrentDevice,
                    enabled = !state.isMutating,
                    onRename = { onRenamePeerClick(peer) },
                    onDelete = { onDeletePeerClick(peer) }
                )
            }
        }
    }
}

@Composable
private fun PeerItemCard(
    peer: ServerPeerInfo,
    isCurrentDevice: Boolean,
    enabled: Boolean,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = GlwarpTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

    GlwarpGroupedCard(
        containerColor = if (isCurrentDevice) {
            colors.tealContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val dotColor = if (peer.active) colors.connected else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = peer.name.ifBlank { peer.publicKeyPrefix },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isCurrentDevice) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colors.tealContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = colors.teal,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "Это устройство",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.teal,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "${peer.publicKeyPrefix} · ${peer.allowedIps}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${formatRelativeHandshake(peer.latestHandshakeEpochSec)} · ↓ ${formatTrafficBytes(peer.rxBytes)} / ↑ ${formatTrafficBytes(peer.txBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = enabled
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Действия",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Переименовать") },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Удалить", color = colors.danger) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = colors.danger
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerSettingsTabContent(
    state: SelfHostedServerUiState,
    onRefresh: () -> Unit,
    onOpenRotatePort: () -> Unit,
    onOpenApiUpdate: () -> Unit,
    onSaveApiConfig: (apiBaseUrl: String, apiToken: String, certSha256Pin: String) -> Unit,
    onDisconnectApiClick: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenVpsDeploy: () -> Unit,
    onCopyText: (label: String, text: String, toastMessage: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GlwarpTheme.colors
    val status = state.status
    var editApiExpanded by remember { mutableStateOf(false) }
    var awgExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
    ) {
        if (status != null) {
            item(key = "settings_port_card") {
                Column {
                    GlwarpSectionHeader(title = "Порт и Port-Hopping")
                    GlwarpGroupedCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GlwarpTokens.CardPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            KeyValueRow("UDP порт", "${status.server.listenPort}")
                            GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                            KeyValueRow(
                                "Port-Hopping",
                                status.server.hoppingRange.ifBlank { "Отключён" }
                            )
                            Text(
                                text = "После смены порта локальный профиль GLWARP обновится автоматически.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilledTonalButton(
                                onClick = onOpenRotatePort,
                                enabled = !state.isMutating,
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Сменить порт / диапазон")
                            }
                        }
                    }
                }
            }
        }

        item(key = "settings_api_update_card") {
            val hasUpdate = status?.hasApiUpdate == true
            val badgeFg = if (hasUpdate) colors.warning else colors.connected
            val badgeBg = if (hasUpdate) colors.warningContainer else colors.connectedContainer
            val badgeText = if (status == null) {
                "v$LATEST_SERVER_API_VERSION"
            } else if (hasUpdate) {
                "v${status.apiVersion} → v$LATEST_SERVER_API_VERSION"
            } else {
                "v${status.apiVersion} · Актуально"
            }

            Column {
                GlwarpSectionHeader(
                    title = "API сервера и обновления",
                    trailing = {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeBg
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                )
                GlwarpGroupedCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GlwarpTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Безопасно обновляет glwarp-api и модуль AI-прокси по SSH без сброса туннеля, пиров, токена и TLS-сертификата.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onOpenApiUpdate,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (hasUpdate) "Обновить API до v$LATEST_SERVER_API_VERSION по SSH" else "Переустановить / обновить API по SSH"
                            )
                        }
                    }
                }
            }
        }

        item(key = "settings_api_connection") {
            Column {
                GlwarpSectionHeader(title = "Подключение к API")
                GlwarpGroupedCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GlwarpTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KeyValueRow("Адрес", state.apiBaseUrl)
                        GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                        KeyValueRow("Токен", if (state.hasToken) "Сохранён" else "Не задан")
                        GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                        KeyValueRow(
                            "TLS Pin",
                            if (state.certSha256Pin.isNotBlank()) state.certSha256Pin.take(16) + "…" else "Не задан"
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { editApiExpanded = !editApiExpanded },
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (editApiExpanded) "Скрыть форму" else "Изменить API")
                            }
                            TextButton(
                                onClick = onDisconnectApiClick,
                                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                colors = ButtonDefaults.textButtonColors(contentColor = colors.danger)
                            ) {
                                Text("Отключить")
                            }
                        }

                        AnimatedVisibility(visible = editApiExpanded) {
                            Column {
                                GlwarpInsetDivider(
                                    startIndent = 0.dp,
                                    endIndent = 0.dp,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                                ApiCredentialsForm(
                                    state = state,
                                    showCancel = true,
                                    onCancel = { editApiExpanded = false },
                                    onSave = { url, token, pin ->
                                        onSaveApiConfig(url, token, pin)
                                        editApiExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "settings_tools") {
            Column {
                GlwarpSectionHeader(title = "Инструменты")
                GlwarpGroupedCard {
                    GlwarpListRow(
                        title = "Обновить статус",
                        subtitle = if (state.isLoading) "Загрузка…" else "Запросить свежие метрики с VPS",
                        icon = Icons.Rounded.Refresh,
                        iconTint = MaterialTheme.colorScheme.primary,
                        enabled = !state.isLoading,
                        onClick = onRefresh
                    )
                    GlwarpInsetDivider()
                    GlwarpListRow(
                        title = "Диагностика сервера",
                        subtitle = "Проверить связь, задержку и доступ к сервисам",
                        icon = Icons.Rounded.HealthAndSafety,
                        iconTint = colors.connected,
                        iconBackground = colors.connectedContainer,
                        showChevron = true,
                        onClick = onOpenDiagnostics
                    )
                    GlwarpInsetDivider()
                    GlwarpListRow(
                        title = "Развернуть новый VPS",
                        subtitle = "Автоматическая установка AWG 3.1 по SSH",
                        icon = Icons.Rounded.RocketLaunch,
                        iconTint = colors.teal,
                        iconBackground = colors.tealContainer,
                        showChevron = true,
                        onClick = onOpenVpsDeploy
                    )
                }
            }
        }

        if (status != null) {
            item(key = "settings_awg_params") {
                GlwarpGroupedCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { awgExpanded = !awgExpanded }
                                .padding(GlwarpTokens.CardPadding),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Параметры AWG 3.1",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Icon(
                                imageVector = if (awgExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = awgExpanded) {
                            val awg = status.awg
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = GlwarpTokens.CardPadding,
                                        end = GlwarpTokens.CardPadding,
                                        bottom = GlwarpTokens.CardPadding
                                    ),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GlwarpInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                                KeyValueRow("Jc / Jmin / Jmax", "${awg.jc} / ${awg.jmin} / ${awg.jmax}", mono = true)
                                KeyValueRow("S1 / S2 / S3 / S4", "${awg.s1} / ${awg.s2} / ${awg.s3} / ${awg.s4}", mono = true)
                                KeyValueRow("H1", awg.h1.ifBlank { "—" }, mono = true)
                                KeyValueRow("H2", awg.h2.ifBlank { "—" }, mono = true)
                                KeyValueRow("H3", awg.h3.ifBlank { "—" }, mono = true)
                                KeyValueRow("H4", awg.h4.ifBlank { "—" }, mono = true)
                                KeyValueRow("DisableCookies", if (awg.disableCookies) "on" else "off", mono = true)
                                KeyValueRow("Padding", awg.contentPaddingAddition.ifBlank { "—" }, mono = true)
                                KeyValueRow("MTU", "${awg.mtu}", mono = true)
                                KeyValueRow("RandomTrailers", if (awg.randomTrailers) "on" else "off", mono = true)
                                FilledTonalButton(
                                    onClick = {
                                        onCopyText(
                                            "Параметры AWG 3.1",
                                            formatAwgParams(awg),
                                            "Параметры AWG 3.1 скопированы"
                                        )
                                    },
                                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Скопировать")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusErrorBanner(
    errorMessage: String,
    cachedFetchedAtMillis: Long?,
    onRetry: () -> Unit,
    onOpenApiSettings: (() -> Unit)? = null
) {
    val colors = GlwarpTheme.colors
    val isStale = cachedFetchedAtMillis != null && cachedFetchedAtMillis > 0L
    val offerSettings = onOpenApiSettings != null && shouldOfferApiSettings(errorMessage)
    val bgColor = if (isStale) colors.warningContainer else colors.dangerContainer
    val iconColor = if (isStale) colors.warning else colors.danger

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        color = bgColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (isStale) Icons.Rounded.WarningAmber else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(20.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isStale) {
                        Text(
                            text = "Показаны данные ${staleAgeMinutes(cachedFetchedAtMillis)} мин. назад",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.warning
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (offerSettings && onOpenApiSettings != null) {
                    TextButton(
                        onClick = onOpenApiSettings,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Настройки API",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onRetry,
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Повтор",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun ServiceStatusPill(name: String, status: String) {
    val colors = GlwarpTheme.colors
    val normalized = status.lowercase(Locale.US)
    val fg: Color
    val bg: Color
    when (normalized) {
        "active", "ok", "clean", "running" -> {
            fg = colors.connected
            bg = colors.connectedContainer
        }
        "inactive", "dead", "failed", "error" -> {
            fg = colors.danger
            bg = colors.dangerContainer
        }
        else -> {
            fg = colors.warning
            bg = colors.warningContainer
        }
    }
    Surface(
        shape = RoundedCornerShape(GlwarpTokens.ChipRadius),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = name,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun KeyValueRow(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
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
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun isPeerCurrentDevice(
    peer: ServerPeerInfo,
    currentPubKeyPrefix: String?,
    currentAddressIp: String?
): Boolean {
    if (!currentPubKeyPrefix.isNullOrBlank() && peer.publicKeyPrefix.isNotBlank()) {
        val a = peer.publicKeyPrefix.trim()
        val b = currentPubKeyPrefix.trim()
        val minLen = minOf(a.length, b.length)
        if (minLen >= 6 && a.take(minLen) == b.take(minLen)) {
            return true
        }
    }
    if (!currentAddressIp.isNullOrBlank() && peer.allowedIps.isNotBlank()) {
        val peerIps = peer.allowedIps.split(',').map { it.trim().substringBefore('/') }
        if (currentAddressIp.trim() in peerIps) {
            return true
        }
    }
    return false
}

private fun normalizeCustomDomain(raw: String): String? {
    val clean = raw.trim()
        .lowercase(Locale.US)
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
        .substringBefore(':')
        .removePrefix("www.")
        .trim('.')
    return clean.takeIf { it.isNotEmpty() && DomainRegex.matches(it) }
}

private fun formatAwgParams(awg: ServerAwgParams): String = buildString {
    appendLine("Jc = ${awg.jc}")
    appendLine("Jmin = ${awg.jmin}")
    appendLine("Jmax = ${awg.jmax}")
    appendLine("S1 = ${awg.s1}")
    appendLine("S2 = ${awg.s2}")
    appendLine("S3 = ${awg.s3}")
    appendLine("S4 = ${awg.s4}")
    appendLine("H1 = ${awg.h1}")
    appendLine("H2 = ${awg.h2}")
    appendLine("H3 = ${awg.h3}")
    appendLine("H4 = ${awg.h4}")
    appendLine("DisableCookies = ${if (awg.disableCookies) "on" else "off"}")
    if (awg.contentPaddingAddition.isNotBlank()) {
        appendLine("ContentPaddingAddition = ${awg.contentPaddingAddition}")
    }
    appendLine("MTU = ${awg.mtu}")
    appendLine("RandomTrailers = ${if (awg.randomTrailers) "on" else "off"}")
}.trimEnd()

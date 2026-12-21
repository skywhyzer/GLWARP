package com.glwarp.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.ServerAwgParams
import com.glwarp.app.model.ServerCreateClientRequest
import com.glwarp.app.model.ServerCreatedClientResult
import com.glwarp.app.model.ServerInfo
import com.glwarp.app.model.ServerPeerInfo
import com.glwarp.app.model.ServerStatusSnapshot
import com.glwarp.app.model.ServerTrafficInfo
import com.glwarp.app.model.formatCompactServerSummary
import com.glwarp.app.model.formatRelativeHandshake
import com.glwarp.app.model.formatServerUptime
import com.glwarp.app.model.formatTrafficBytes
import com.glwarp.app.model.staleAgeMinutes
import com.glwarp.app.ui.theme.GlwarpTokens

private val ClientNameRegex = Regex("^[a-zA-Z0-9._-]+$")
private val PortRangeRegex = Regex("^(\\d{1,5})-(\\d{1,5})$")

private data class ModeOption(val id: String, val label: String)

private val AwgModeOptions = listOf(
    ModeOption("standard", "Стандарт 3.1"),
    ModeOption("enhanced", "Усиленный 3.1"),
    ModeOption("custom", "Свой"),
    ModeOption("awg2", "AWG 2.0")
)

private val JunkPresetOptions = listOf(
    ModeOption("standard", "Стандарт"),
    ModeOption("balanced", "Баланс"),
    ModeOption("light", "Лёгкий"),
    ModeOption("minimal", "Мин."),
    ModeOption("none", "Нет")
)

private enum class RotatePortMode(val label: String) {
    SINGLE("Один порт"),
    RANGE("Диапазон"),
    RANDOM("Случайный")
}

private data class RotatePortParams(
    val port: Int?,
    val hoppingRange: String?,
    val random: Boolean,
    val summary: String
)

@Composable
fun CompactSelfHostedSummaryRow(
    state: SelfHostedServerUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val activeGreen = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val warningAmber = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)

    val status = state.status
    val isAwgActive = status?.server?.awgStatus.equals("active", ignoreCase = true)

    val dotColor = when {
        !state.isConfigured -> MaterialTheme.colorScheme.outline
        state.errorMessage != null || state.isLoading -> warningAmber
        status != null && isAwgActive -> activeGreen
        status != null -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }

    val primaryText = when {
        !state.isConfigured -> "Мой сервер · Подключить API управления"
        status != null -> formatCompactServerSummary(status)
        state.isLoading -> "Мой сервер · Загрузка статистики…"
        else -> "Мой сервер · Статистика недоступна"
    }

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = primaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (status != null && state.errorMessage != null) {
                    Text(
                        text = "Данные устарели ${staleAgeMinutes(status.fetchedAtMillis)} мин.",
                        style = MaterialTheme.typography.labelSmall,
                        color = warningAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (state.isLoading && status == null) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SelfHostedServerBottomSheet(
    state: SelfHostedServerUiState,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onSaveApiConfig: (apiBaseUrl: String, apiToken: String, certSha256Pin: String) -> Unit,
    onSetMonthlyLimit: (Int?) -> Unit,
    onCreateClient: (ServerCreateClientRequest) -> Unit,
    onClearCreatedClient: () -> Unit,
    onImportCreatedClient: (ServerCreatedClientResult) -> Unit,
    onCopyText: (label: String, text: String, toastMessage: String) -> Unit,
    onShareConf: (fileName: String, confContent: String) -> Unit,
    onRenamePeer: (peerId: String, newName: String) -> Unit,
    onDeletePeer: (peerId: String) -> Unit,
    onRotatePort: (port: Int?, hoppingRange: String?, random: Boolean) -> Unit,
    onOpenServerDiagnostics: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val activeGreen = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val warningAmber = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)

    var showMonthlyLimitDialog by remember { mutableStateOf(false) }
    var showCreateClientDialog by remember { mutableStateOf(false) }
    var pendingCreateRequest by remember { mutableStateOf<ServerCreateClientRequest?>(null) }
    var peerToRename by remember { mutableStateOf<ServerPeerInfo?>(null) }
    var peerToDelete by remember { mutableStateOf<ServerPeerInfo?>(null) }
    var showRotatePortDialog by remember { mutableStateOf(false) }
    var pendingRotateParams by remember { mutableStateOf<RotatePortParams?>(null) }
    var serverSectionExpanded by remember { mutableStateOf(false) }
    var awgParamsExpanded by remember { mutableStateOf(false) }
    var showEditApiCard by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = GlwarpTokens.ScreenPadding)
                .padding(bottom = GlwarpTokens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Мой сервер",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (state.status != null) {
                        Text(
                            text = state.status.server.externalIp,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.isConfigured) {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !state.isLoading && !state.isMutating
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Обновить"
                                )
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть"
                        )
                    }
                }
            }

            if (state.isMutating) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // Error / stale banner
            if (!state.errorMessage.isNullOrBlank()) {
                val staleStatus = state.status
                val hasStaleStatus = staleStatus != null
                val bannerContainer = if (hasStaleStatus) {
                    warningAmber.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.errorContainer
                }
                val bannerContent = if (hasStaleStatus) {
                    warningAmber
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                }
                val bannerBorder = if (hasStaleStatus) {
                    warningAmber.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                    color = bannerContainer,
                    border = BorderStroke(1.dp, bannerBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = bannerContent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasStaleStatus) MaterialTheme.colorScheme.onSurface else bannerContent
                            )
                            if (staleStatus != null) {
                                Text(
                                    text = "Данные устарели ${staleAgeMinutes(staleStatus.fetchedAtMillis)} мин.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = warningAmber
                                )
                            }
                        }
                    }
                }
            }

            // API setup card when unconfigured or user explicitly requested edit
            if (!state.isConfigured || showEditApiCard) {
                ApiSetupCard(
                    state = state,
                    showCancel = state.isConfigured && showEditApiCard,
                    onCancel = { showEditApiCard = false },
                    onSave = { url, token, pin ->
                        onSaveApiConfig(url, token, pin)
                        showEditApiCard = false
                    }
                )
            }

            // Newly created client result card
            val createdClient = state.lastCreatedClient
            if (createdClient != null) {
                CreatedClientResultCard(
                    result = createdClient,
                    onImport = { onImportCreatedClient(createdClient) },
                    onCopyConf = {
                        onCopyText(
                            "AmneziaWG .conf",
                            createdClient.conf,
                            "Конфиг скопирован"
                        )
                    },
                    onCopyWgUri = {
                        onCopyText(
                            "wg://",
                            createdClient.wgUri,
                            "Ссылка wg:// скопирована"
                        )
                    },
                    onShare = {
                        val fileName = "${sanitizeFileName(createdClient.name)}.conf"
                        onShareConf(fileName, createdClient.conf)
                    },
                    onDone = onClearCreatedClient
                )
            }

            // Main snapshot sections
            val status = state.status
            if (status != null) {
                // Section: Обзор
                OverviewSection(
                    status = status,
                    monthlyLimitGb = state.monthlyLimitGb,
                    activeGreen = activeGreen,
                    warningAmber = warningAmber,
                    onEditMonthlyLimit = { showMonthlyLimitDialog = true }
                )

                // Section: Пиры и устройства
                PeersSection(
                    peers = status.peers,
                    totalCount = status.totalPeerCount,
                    isMutating = state.isMutating,
                    activeGreen = activeGreen,
                    onCreateClick = { showCreateClientDialog = true },
                    onRenameClick = { peerToRename = it },
                    onDeleteClick = { peerToDelete = it }
                )
            }

            // Collapsible Section: Сервер
            if (state.isConfigured || status != null) {
                ServerManagementSection(
                    server = status?.server,
                    awg = status?.awg,
                    isLoading = state.isLoading,
                    isMutating = state.isMutating,
                    expanded = serverSectionExpanded,
                    awgExpanded = awgParamsExpanded,
                    onToggleExpanded = { serverSectionExpanded = !serverSectionExpanded },
                    onToggleAwgExpanded = { awgParamsExpanded = !awgParamsExpanded },
                    onRotatePortClick = { showRotatePortDialog = true },
                    onRefreshClick = onRefresh,
                    onDiagnosticsClick = onOpenServerDiagnostics,
                    onEditApiClick = if (state.isConfigured && !showEditApiCard) {
                        { showEditApiCard = true }
                    } else {
                        null
                    }
                )
            }
        }
    }

    if (showMonthlyLimitDialog) {
        MonthlyLimitDialog(
            currentLimitGb = state.monthlyLimitGb,
            onDismiss = { showMonthlyLimitDialog = false },
            onSave = { limit ->
                showMonthlyLimitDialog = false
                onSetMonthlyLimit(limit)
            }
        )
    }

    if (showCreateClientDialog) {
        CreateClientDialog(
            onDismiss = { showCreateClientDialog = false },
            onProceedToConfirm = { request ->
                showCreateClientDialog = false
                pendingCreateRequest = request
            }
        )
    }

    val confirmCreate = pendingCreateRequest
    if (confirmCreate != null) {
        AlertDialog(
            onDismissRequest = { pendingCreateRequest = null },
            title = { Text("Создать новое устройство «${confirmCreate.name}»?") },
            text = {
                val modeLabel = AwgModeOptions.find { it.id == confirmCreate.awgMode }?.label ?: confirmCreate.awgMode
                val junkLabel = JunkPresetOptions.find { it.id == confirmCreate.junkPreset }?.label ?: confirmCreate.junkPreset
                val details = buildList {
                    add("Режим: $modeLabel")
                    add("Мусорные пакеты: $junkLabel")
                    if (confirmCreate.sni.isNotBlank()) add("SNI: ${confirmCreate.sni}")
                    if (confirmCreate.port != null) add("Порт: ${confirmCreate.port}")
                }.joinToString("\n")
                Text(details)
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingCreateRequest = null
                        onCreateClient(confirmCreate)
                    }
                ) {
                    Text("Создать")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCreateRequest = null }) {
                    Text("Отмена")
                }
            }
        )
    }

    val renameTarget = peerToRename
    if (renameTarget != null) {
        RenamePeerDialog(
            peer = renameTarget,
            onDismiss = { peerToRename = null },
            onSave = { newName ->
                peerToRename = null
                onRenamePeer(renameTarget.id, newName)
            }
        )
    }

    val deleteTarget = peerToDelete
    if (deleteTarget != null) {
        val displayName = deleteTarget.name.ifBlank { deleteTarget.publicKeyPrefix }
        AlertDialog(
            onDismissRequest = { peerToDelete = null },
            title = { Text("Удалить пир?") },
            text = {
                Text("Устройство «$displayName» потеряет доступ к серверу. Это действие нельзя отменить.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        peerToDelete = null
                        onDeletePeer(deleteTarget.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(onClick = { peerToDelete = null }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showRotatePortDialog) {
        RotatePortDialog(
            currentPort = state.status?.server?.listenPort,
            currentRange = state.status?.server?.hoppingRange,
            onDismiss = { showRotatePortDialog = false },
            onProceedToConfirm = { params ->
                showRotatePortDialog = false
                pendingRotateParams = params
            }
        )
    }

    val confirmRotate = pendingRotateParams
    if (confirmRotate != null) {
        AlertDialog(
            onDismissRequest = { pendingRotateParams = null },
            title = { Text("Сменить порт сервера?") },
            text = {
                Text(
                    "Будет применено: ${confirmRotate.summary}.\n" +
                        "Активные клиенты переподключатся автоматически или потребуют обновления порта."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRotateParams = null
                        onRotatePort(confirmRotate.port, confirmRotate.hoppingRange, confirmRotate.random)
                    }
                ) {
                    Text("Сменить")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRotateParams = null }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun ApiSetupCard(
    state: SelfHostedServerUiState,
    showCancel: Boolean,
    onCancel: () -> Unit,
    onSave: (apiBaseUrl: String, apiToken: String, certSha256Pin: String) -> Unit
) {
    var apiBaseUrl by remember(state.apiBaseUrl) { mutableStateOf(state.apiBaseUrl) }
    // Token is kept strictly in volatile remember state — never rememberSaveable.
    var apiToken by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var certPin by remember(state.certSha256Pin) { mutableStateOf(state.certSha256Pin) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (state.isConfigured) "Настройки API управления" else "Подключить API управления",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Укажите адрес API на вашем VPS, токен доступа и (необязательно) SHA-256 отпечаток TLS-сертификата.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = apiBaseUrl,
                onValueChange = {
                    apiBaseUrl = it
                    validationError = null
                },
                label = { Text("Адрес API") },
                placeholder = { Text("https://203.0.113.10/api/glwarp") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = apiToken,
                onValueChange = {
                    apiToken = it
                    validationError = null
                },
                label = {
                    Text(
                        if (state.hasToken) "Токен API (оставьте пустым, чтобы не менять)" else "Токен API"
                    )
                },
                singleLine = true,
                visualTransformation = if (tokenVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { tokenVisible = !tokenVisible }) {
                        Icon(
                            imageVector = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (tokenVisible) "Скрыть токен" else "Показать токен"
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = certPin,
                onValueChange = { certPin = it },
                label = { Text("SHA-256 отпечаток TLS (необязательно)") },
                placeholder = { Text("AA:BB:CC:… или hex") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (!validationError.isNullOrBlank()) {
                Text(
                    text = validationError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showCancel) {
                    OutlinedButton(
                        onClick = {
                            apiToken = ""
                            onCancel()
                        },
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Отмена")
                    }
                }
                Button(
                    onClick = {
                        val trimmedUrl = apiBaseUrl.trim()
                        val trimmedToken = apiToken.trim()
                        val trimmedPin = certPin.trim()
                        when {
                            !trimmedUrl.startsWith("https://", ignoreCase = true) -> {
                                validationError = "Адрес API должен начинаться с https://"
                            }
                            trimmedToken.isBlank() && !state.hasToken -> {
                                validationError = "Введите токен API"
                            }
                            else -> {
                                apiToken = ""
                                onSave(trimmedUrl, trimmedToken, trimmedPin)
                            }
                        }
                    },
                    enabled = !state.isLoading && !state.isMutating,
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Сохранить и подключить")
                }
            }
        }
    }
}

@Composable
private fun CreatedClientResultCard(
    result: ServerCreatedClientResult,
    onImport: () -> Unit,
    onCopyConf: () -> Unit,
    onCopyWgUri: () -> Unit,
    onShare: () -> Unit,
    onDone: () -> Unit
) {
    val qrBitmap = remember(result.qrPngBase64) {
        decodeBase64Png(result.qrPngBase64)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Конфиг создан: ${result.name}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (result.allowedIps.isNotBlank()) {
                    Text(
                        text = result.allowedIps,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (qrBitmap != null) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR-код конфигурации ${result.name}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .padding(16.dp)
                                .size(180.dp)
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp, max = 210.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Box(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = result.conf,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Button(
                onClick = onImport,
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Импортировать в GLWARP")
            }

            val actionPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onCopyConf,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = actionPadding
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Копировать .conf",
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = onCopyWgUri,
                    enabled = result.wgUri.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = actionPadding
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Скопировать wg://",
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = actionPadding
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Поделиться",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                OutlinedButton(
                    onClick = onDone,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = actionPadding
                ) {
                    Text(
                        text = "Готово",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewSection(
    status: ServerStatusSnapshot,
    monthlyLimitGb: Int?,
    activeGreen: Color,
    warningAmber: Color,
    onEditMonthlyLimit: () -> Unit
) {
    val server = status.server
    val traffic = status.traffic
    val lastHandshake = remember(status.peers) {
        status.peers.maxOfOrNull { it.latestHandshakeEpochSec } ?: 0L
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Обзор",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatusChip(
                label = "AWG",
                value = server.awgStatus,
                activeGreen = activeGreen,
                warningAmber = warningAmber
            )
            StatusChip(
                label = "Nginx",
                value = server.nginxStatus,
                activeGreen = activeGreen,
                warningAmber = warningAmber
            )
            if (server.blocklistStatus.isNotBlank() &&
                !server.blocklistStatus.equals("unknown", ignoreCase = true)
            ) {
                StatusChip(
                    label = "Блоклист",
                    value = server.blocklistStatus,
                    activeGreen = activeGreen,
                    warningAmber = warningAmber
                )
            }
            if (server.awgVersion.isNotBlank()) {
                CompactInfoChip(text = "v${server.awgVersion}")
            }
        }

        // Server info card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InfoKeyValueRow(label = "Внешний IP", value = server.externalIp.ifBlank { "—" })
                InfoKeyValueRow(label = "Uptime", value = formatServerUptime(server.uptimeSeconds))
                InfoKeyValueRow(label = "Load average", value = server.loadAverage.ifBlank { "—" })
                InfoKeyValueRow(
                    label = "Активные пиры",
                    value = "${status.activePeerCount} / ${status.totalPeerCount}"
                )
                InfoKeyValueRow(
                    label = "Последний handshake",
                    value = formatRelativeHandshake(lastHandshake)
                )
            }
        }

        // Traffic card
        TrafficCard(
            traffic = traffic,
            monthlyLimitGb = monthlyLimitGb,
            warningAmber = warningAmber,
            onEditMonthlyLimit = onEditMonthlyLimit
        )
    }
}

@Composable
private fun StatusChip(
    label: String,
    value: String,
    activeGreen: Color,
    warningAmber: Color
) {
    val isActive = value.equals("active", ignoreCase = true) ||
        value.equals("ok", ignoreCase = true) ||
        value.equals("enabled", ignoreCase = true)
    val isInactive = value.equals("inactive", ignoreCase = true) ||
        value.equals("failed", ignoreCase = true) ||
        value.equals("error", ignoreCase = true)

    val containerColor = when {
        isActive -> activeGreen.copy(alpha = 0.16f)
        isInactive -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
        else -> warningAmber.copy(alpha = 0.16f)
    }
    val contentColor = when {
        isActive -> activeGreen
        isInactive -> MaterialTheme.colorScheme.error
        else -> warningAmber
    }
    val displayValue = when {
        value.equals("active", ignoreCase = true) -> "активен"
        value.equals("inactive", ignoreCase = true) -> "остановлен"
        value.equals("failed", ignoreCase = true) -> "ошибка"
        else -> value
    }

    CompactInfoChip(
        text = "$label: $displayValue",
        containerColor = containerColor,
        contentColor = contentColor
    )
}

@Composable
private fun TrafficCard(
    traffic: ServerTrafficInfo,
    monthlyLimitGb: Int?,
    warningAmber: Color,
    onEditMonthlyLimit: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Трафик",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = onEditMonthlyLimit,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = if (monthlyLimitGb != null) "Лимит: $monthlyLimitGb ГБ" else "Лимит",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            InfoKeyValueRow(
                label = "Сегодня",
                value = "↓ ${formatTrafficBytes(traffic.rxToday)} / ↑ ${formatTrafficBytes(traffic.txToday)}"
            )
            InfoKeyValueRow(
                label = "Месяц",
                value = "↓ ${formatTrafficBytes(traffic.rxMonth)} / ↑ ${formatTrafficBytes(traffic.txMonth)}"
            )
            InfoKeyValueRow(
                label = "Всего",
                value = "↓ ${formatTrafficBytes(traffic.rxBytes)} / ↑ ${formatTrafficBytes(traffic.txBytes)}"
            )

            if (monthlyLimitGb != null && monthlyLimitGb > 0) {
                val limitBytes = monthlyLimitGb.toLong() * 1024L * 1024L * 1024L
                val usedBytes = (traffic.rxMonth + traffic.txMonth).coerceAtLeast(0L)
                val ratio = (usedBytes.toDouble() / limitBytes.toDouble()).toFloat()
                val progress = ratio.coerceIn(0f, 1f)
                val percent = (ratio * 100f).toInt().coerceIn(0, 999)
                val barColor = when {
                    ratio >= 0.9f -> MaterialTheme.colorScheme.error
                    ratio >= 0.75f -> warningAmber
                    else -> MaterialTheme.colorScheme.primary
                }

                Spacer(modifier = Modifier.size(2.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    color = barColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                )
                Text(
                    text = "Использовано ${formatTrafficBytes(usedBytes)} из $monthlyLimitGb ГБ ($percent%)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PeersSection(
    peers: List<ServerPeerInfo>,
    totalCount: Int,
    isMutating: Boolean,
    activeGreen: Color,
    onCreateClick: () -> Unit,
    onRenameClick: (ServerPeerInfo) -> Unit,
    onDeleteClick: (ServerPeerInfo) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Пиры и устройства ($totalCount)",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(8.dp))
            FilledTonalButton(
                onClick = onCreateClick,
                enabled = !isMutating,
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Создать конфиг",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        if (peers.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "Пиров пока нет. Нажмите «Создать конфиг», чтобы добавить устройство.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            peers.forEach { peer ->
                PeerRowCard(
                    peer = peer,
                    isMutating = isMutating,
                    activeGreen = activeGreen,
                    onRenameClick = { onRenameClick(peer) },
                    onDeleteClick = { onDeleteClick(peer) }
                )
            }
        }
    }
}

@Composable
private fun PeerRowCard(
    peer: ServerPeerInfo,
    isMutating: Boolean,
    activeGreen: Color,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val dotColor = if (peer.active) activeGreen else MaterialTheme.colorScheme.outline
    val displayName = peer.name.ifBlank { "Без имени" }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildList {
                        if (peer.publicKeyPrefix.isNotBlank()) add(peer.publicKeyPrefix)
                        if (peer.allowedIps.isNotBlank()) add(peer.allowedIps)
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${formatRelativeHandshake(peer.latestHandshakeEpochSec)} · " +
                        "↓ ${formatTrafficBytes(peer.rxBytes)} / ↑ ${formatTrafficBytes(peer.txBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onRenameClick,
                    enabled = !isMutating
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Переименовать пир",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDeleteClick,
                    enabled = !isMutating
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Удалить пир",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerManagementSection(
    server: ServerInfo?,
    awg: ServerAwgParams?,
    isLoading: Boolean,
    isMutating: Boolean,
    expanded: Boolean,
    awgExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggleAwgExpanded: () -> Unit,
    onRotatePortClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onDiagnosticsClick: () -> Unit,
    onEditApiClick: (() -> Unit)?
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Сервер",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Свернуть" else "Развернуть",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    if (server != null) {
                        InfoKeyValueRow(
                            label = "UDP порт",
                            value = server.listenPort.toString()
                        )
                        if (server.hoppingRange.isNotBlank()) {
                            InfoKeyValueRow(
                                label = "Диапазон port-hopping",
                                value = server.hoppingRange
                            )
                        }
                    }

                    if (server != null) {
                        FilledTonalButton(
                            onClick = onRotatePortClick,
                            enabled = !isMutating,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Сменить порт / диапазон")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRefreshClick,
                            enabled = !isLoading && !isMutating,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Обновить статистику",
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }

                        OutlinedButton(
                            onClick = onDiagnosticsClick,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.HealthAndSafety,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Диагностика сервера",
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                    }

                    if (awg != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = onToggleAwgExpanded)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Параметры AWG 3.1",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = if (awgExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                AnimatedVisibility(visible = awgExpanded) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        InfoKeyValueRow(
                                            label = "Jc / Jmin / Jmax",
                                            value = "${awg.jc} / ${awg.jmin} / ${awg.jmax}",
                                            monospace = true
                                        )
                                        InfoKeyValueRow(
                                            label = "S1–S4",
                                            value = "${awg.s1}, ${awg.s2}, ${awg.s3}, ${awg.s4}",
                                            monospace = true
                                        )
                                        InfoKeyValueRow(
                                            label = "H1–H4",
                                            value = "${awg.h1.ifBlank { "—" }}, ${awg.h2.ifBlank { "—" }}, ${awg.h3.ifBlank { "—" }}, ${awg.h4.ifBlank { "—" }}",
                                            monospace = true
                                        )
                                        InfoKeyValueRow(
                                            label = "DisableCookies",
                                            value = if (awg.disableCookies) "вкл" else "выкл",
                                            monospace = true
                                        )
                                        InfoKeyValueRow(
                                            label = "ContentPaddingAddition",
                                            value = awg.contentPaddingAddition.ifBlank { "—" },
                                            monospace = true
                                        )
                                        InfoKeyValueRow(
                                            label = "MTU",
                                            value = awg.mtu.toString(),
                                            monospace = true
                                        )
                                        InfoKeyValueRow(
                                            label = "RandomTrailers",
                                            value = if (awg.randomTrailers) "вкл" else "выкл",
                                            monospace = true
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (onEditApiClick != null) {
                        TextButton(
                            onClick = onEditApiClick,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Настройки подключения API")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoKeyValueRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun MonthlyLimitDialog(
    currentLimitGb: Int?,
    onDismiss: () -> Unit,
    onSave: (Int?) -> Unit
) {
    var input by remember(currentLimitGb) {
        mutableStateOf(currentLimitGb?.toString().orEmpty())
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Месячный лимит трафика") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it.filter { ch -> ch.isDigit() }
                        errorText = null
                    },
                    label = { Text("Лимит (ГБ)") },
                    placeholder = { Text("Например, 1000") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Оставьте поле пустым или введите 0, чтобы отключить лимит.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = input.trim()
                    if (trimmed.isEmpty() || trimmed == "0") {
                        onSave(null)
                    } else {
                        val parsed = trimmed.toIntOrNull()
                        if (parsed == null || parsed <= 0 || parsed > 1_000_000) {
                            errorText = "Введите число от 1 до 1 000 000 ГБ"
                        } else {
                            onSave(parsed)
                        }
                    }
                }
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            Row {
                if (currentLimitGb != null) {
                    TextButton(onClick = { onSave(null) }) {
                        Text("Убрать")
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
private fun RenamePeerDialog(
    peer: ServerPeerInfo,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var nameInput by remember(peer.id, peer.name) { mutableStateOf(peer.name) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Переименовать пир") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = {
                        if (it.length <= 64) {
                            nameInput = it
                            errorText = null
                        }
                    },
                    label = { Text("Имя устройства") },
                    placeholder = { Text(peer.publicKeyPrefix) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = nameInput.trim()
                    if (trimmed.isEmpty()) {
                        errorText = "Введите имя устройства"
                    } else {
                        onSave(trimmed)
                    }
                }
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateClientDialog(
    onDismiss: () -> Unit,
    onProceedToConfirm: (ServerCreateClientRequest) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var awgMode by remember { mutableStateOf("standard") }
    var junkPreset by remember { mutableStateOf("standard") }
    var sni by remember { mutableStateOf("") }
    var portInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Создать конфиг") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        if (it.length <= 48) {
                            name = it
                            errorText = null
                        }
                    },
                    label = { Text("Имя устройства") },
                    placeholder = { Text("phone-main") },
                    supportingText = { Text("Латиница, цифры, ., _, -") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Режим AWG",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AwgModeOptions.forEach { option ->
                        FilterChip(
                            selected = awgMode == option.id,
                            onClick = { awgMode = option.id },
                            label = { Text(option.label) }
                        )
                    }
                }

                Text(
                    text = "Мусорные пакеты",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    JunkPresetOptions.forEach { option ->
                        FilterChip(
                            selected = junkPreset == option.id,
                            onClick = { junkPreset = option.id },
                            label = { Text(option.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = sni,
                    onValueChange = { sni = it },
                    label = { Text("SNI домен (необязательно)") },
                    placeholder = { Text("example.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = portInput,
                    onValueChange = {
                        portInput = it.filter { ch -> ch.isDigit() }
                        errorText = null
                    },
                    label = { Text("Порт (необязательно)") },
                    placeholder = { Text("По умолчанию") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedName = name.trim()
                    val trimmedSni = sni.trim()
                    val trimmedPort = portInput.trim()
                    val parsedPort = if (trimmedPort.isEmpty()) null else trimmedPort.toIntOrNull()

                    when {
                        trimmedName.isEmpty() -> {
                            errorText = "Введите имя устройства"
                        }
                        !ClientNameRegex.matches(trimmedName) -> {
                            errorText = "Допустимы только латинские буквы, цифры, точка, _ и -"
                        }
                        trimmedPort.isNotEmpty() && (parsedPort == null || parsedPort !in 1..65535) -> {
                            errorText = "Порт должен быть от 1 до 65535"
                        }
                        else -> {
                            onProceedToConfirm(
                                ServerCreateClientRequest(
                                    name = trimmedName,
                                    awgMode = awgMode,
                                    junkPreset = junkPreset,
                                    sni = trimmedSni,
                                    port = parsedPort
                                )
                            )
                        }
                    }
                }
            ) {
                Text("Создать")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RotatePortDialog(
    currentPort: Int?,
    currentRange: String?,
    onDismiss: () -> Unit,
    onProceedToConfirm: (RotatePortParams) -> Unit
) {
    var mode by remember { mutableStateOf(RotatePortMode.SINGLE) }
    var portInput by remember(currentPort) { mutableStateOf(currentPort?.toString().orEmpty()) }
    var rangeInput by remember(currentRange) { mutableStateOf(currentRange.orEmpty()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Сменить порт / диапазон") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RotatePortMode.entries.forEach { option ->
                        FilterChip(
                            selected = mode == option,
                            onClick = {
                                mode = option
                                errorText = null
                            },
                            label = { Text(option.label) }
                        )
                    }
                }

                when (mode) {
                    RotatePortMode.SINGLE -> {
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = {
                                portInput = it.filter { ch -> ch.isDigit() }
                                errorText = null
                            },
                            label = { Text("UDP порт") },
                            placeholder = { Text("443") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    RotatePortMode.RANGE -> {
                        OutlinedTextField(
                            value = rangeInput,
                            onValueChange = {
                                rangeInput = it
                                errorText = null
                            },
                            label = { Text("Диапазон (START-END)") },
                            placeholder = { Text("20000-40000") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    RotatePortMode.RANDOM -> {
                        Text(
                            text = "Сервер автоматически выберет новый случайный UDP порт.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (mode) {
                        RotatePortMode.SINGLE -> {
                            val parsed = portInput.trim().toIntOrNull()
                            if (parsed == null || parsed !in 1..65535) {
                                errorText = "Введите порт от 1 до 65535"
                            } else {
                                onProceedToConfirm(
                                    RotatePortParams(
                                        port = parsed,
                                        hoppingRange = null,
                                        random = false,
                                        summary = "UDP порт $parsed"
                                    )
                                )
                            }
                        }
                        RotatePortMode.RANGE -> {
                            val trimmed = rangeInput.trim()
                            val match = PortRangeRegex.matchEntire(trimmed)
                            val start = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                            val end = match?.groupValues?.getOrNull(2)?.toIntOrNull()
                            if (start == null || end == null || start !in 1..65535 || end !in 1..65535 || start >= end) {
                                errorText = "Укажите корректный диапазон START-END (1..65535, START < END)"
                            } else {
                                onProceedToConfirm(
                                    RotatePortParams(
                                        port = null,
                                        hoppingRange = "$start-$end",
                                        random = false,
                                        summary = "диапазон $start-$end"
                                    )
                                )
                            }
                        }
                        RotatePortMode.RANDOM -> {
                            onProceedToConfirm(
                                RotatePortParams(
                                    port = null,
                                    hoppingRange = null,
                                    random = true,
                                    summary = "случайный UDP порт"
                                )
                            )
                        }
                    }
                }
            ) {
                Text("Применить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

private fun sanitizeFileName(raw: String): String =
    raw.trim().replace(Regex("[^a-zA-Z0-9._-]+"), "_").ifBlank { "client" }

private fun decodeBase64Png(rawBase64: String): Bitmap? {
    if (rawBase64.isBlank()) return null
    return try {
        val clean = rawBase64
            .substringAfter("base64,", missingDelimiterValue = rawBase64)
            .trim()
        val bytes = Base64.decode(clean, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: Exception) {
        null
    }
}

package com.glwarp.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glwarp.app.model.LATEST_SERVER_API_VERSION
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.ServerApiUpdatePhase
import com.glwarp.app.model.ServerApiUpdateRequest
import com.glwarp.app.model.ServerApiUpdateUiState
import com.glwarp.app.model.ServerCreateClientRequest
import com.glwarp.app.model.ServerCreatedClientResult
import com.glwarp.app.model.ServerPeerInfo
import com.glwarp.app.model.VpsAuthMethod
import com.glwarp.app.model.formatCompactServerMetrics
import com.glwarp.app.model.staleAgeMinutes
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.ui.theme.GlwarpTokens

internal data class ServerChoiceOption(
    val id: String,
    val label: String
)

internal val AwgModeOptions = listOf(
    ServerChoiceOption("standard", "Стандарт"),
    ServerChoiceOption("strict", "Строгий DPI"),
    ServerChoiceOption("compat", "Совместимый")
)

internal val JunkPresetOptions = listOf(
    ServerChoiceOption("light", "Лёгкий"),
    ServerChoiceOption("standard", "Стандарт"),
    ServerChoiceOption("heavy", "Усиленный")
)

internal val ClientNameRegex = Regex("^[A-Za-z0-9._-]+$")
internal val PortRangeRegex = Regex("^(\\d{1,5})\\s*-\\s*(\\d{1,5})$")

enum class RotatePortMode(val label: String) {
    SINGLE("Один порт"),
    RANGE("Диапазон"),
    RANDOM("Случайный")
}

data class RotatePortParams(
    val port: Int?,
    val hoppingRange: String?,
    val random: Boolean,
    val summary: String
)

@Composable
fun CompactSelfHostedSummaryRow(
    state: SelfHostedServerUiState,
    onClick: () -> Unit,
    onAiProxyClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = GlwarpTheme.colors
    val status = state.status
    val isAwgActive = status?.server?.awgStatus.equals("active", ignoreCase = true)
    val aiProxy = status?.aiProxy

    val dotColor = when {
        !state.isConfigured -> MaterialTheme.colorScheme.outline
        state.errorMessage != null || state.isLoading -> colors.warning
        status != null && isAwgActive -> colors.connected
        status != null -> colors.danger
        else -> MaterialTheme.colorScheme.outline
    }

    val titleText = when {
        !state.isConfigured -> "Мой сервер"
        status != null && status.server.externalIp.isNotBlank() -> "Мой сервер · ${status.server.externalIp}"
        else -> "Мой сервер"
    }

    val subtitleText = when {
        !state.isConfigured -> "Подключить API или развернуть VPS"
        status != null -> formatCompactServerMetrics(status)
        state.isLoading -> "Загрузка статистики сервера…"
        state.errorMessage != null -> state.errorMessage
        else -> "Статистика недоступна"
    }

    GlwarpGroupedCard(
        modifier = modifier,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = GlwarpTokens.ListRowHorizontalPadding,
                    vertical = GlwarpTokens.ListRowVerticalPadding
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (aiProxy != null && aiProxy.installed && aiProxy.enabled) {
                        val badgeCountry = aiProxy.exitCountry.ifBlank { aiProxy.country }.uppercase()
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.tealContainer,
                            modifier = if (onAiProxyClick != null) {
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onAiProxyClick)
                            } else {
                                Modifier
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = colors.teal,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "AI · $badgeCountry",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.teal,
                                    maxLines = 1
                                )
                            }
                        }
                    } else if (status?.hasApiUpdate == true) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.warningContainer
                        ) {
                            Text(
                                text = "API v$LATEST_SERVER_API_VERSION",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = colors.warning,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status == null && state.errorMessage != null) {
                        colors.danger
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (status != null && state.errorMessage != null) {
                    Text(
                        text = "${state.errorMessage} (${staleAgeMinutes(status.fetchedAtMillis)} мин. назад)",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.warning,
                        maxLines = 2,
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
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun ApiCredentialsForm(
    state: SelfHostedServerUiState,
    showCancel: Boolean,
    onCancel: () -> Unit,
    onSave: (apiBaseUrl: String, apiToken: String, certSha256Pin: String) -> Unit,
    title: String = if (state.isConfigured) "Параметры подключения API" else "Подключить существующий сервер",
    subtitle: String = "Укажите адрес API на вашем VPS, токен доступа и (необязательно) SHA-256 отпечаток TLS-сертификата."
) {
    var apiBaseUrl by remember(state.apiBaseUrl) { mutableStateOf(state.apiBaseUrl) }
    // Token is kept strictly in volatile remember state — never rememberSaveable.
    var apiToken by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var certPin by remember(state.certSha256Pin) { mutableStateOf(state.certSha256Pin) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val existingHost = remember(state.apiBaseUrl) { extractHostFromApiUrl(state.apiBaseUrl) }
    val fieldShape = RoundedCornerShape(GlwarpTokens.InnerRadius)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = subtitle,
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
            shape = fieldShape,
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
                val inputHost = extractHostFromApiUrl(apiBaseUrl)
                val sameHost = existingHost.isNotBlank() && inputHost.equals(existingHost, ignoreCase = true)
                Text(
                    if (state.hasToken && sameHost) {
                        "Токен API (пусто — не менять)"
                    } else {
                        "Токен API"
                    }
                )
            },
            singleLine = true,
            shape = fieldShape,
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
            shape = fieldShape,
            modifier = Modifier.fillMaxWidth()
        )

        if (!validationError.isNullOrBlank()) {
            Text(
                text = validationError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = GlwarpTheme.colors.danger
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
                    val newHost = extractHostFromApiUrl(trimmedUrl)
                    val hostChanged = existingHost.isNotBlank() &&
                        !newHost.equals(existingHost, ignoreCase = true)
                    when {
                        !trimmedUrl.startsWith("https://", ignoreCase = true) -> {
                            validationError = "Адрес API должен начинаться с https://"
                        }
                        trimmedToken.isBlank() && (!state.hasToken || hostChanged) -> {
                            validationError = if (hostChanged) {
                                "Для нового сервера укажите токен API"
                            } else {
                                "Введите токен API"
                            }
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
                Text("Сохранить")
            }
        }
    }
}

@Composable
fun CreatedClientResultCard(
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

    GlwarpGroupedCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        fontFamily = FontFamily.Monospace,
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
                        shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                        color = Color.White
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR-код конфигурации ${result.name}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .padding(14.dp)
                                .size(180.dp)
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp, max = 200.dp),
                shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                color = MaterialTheme.colorScheme.surfaceContainerLowest
            ) {
                Box(
                    modifier = Modifier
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
                        text = ".conf",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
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
                        text = "wg://",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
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

                TextButton(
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

@Composable
fun MonthlyLimitDialog(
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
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
                    shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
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
                        color = GlwarpTheme.colors.danger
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
fun RenamePeerDialog(
    peer: ServerPeerInfo,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var nameInput by remember(peer.id, peer.name) { mutableStateOf(peer.name) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        title = { Text("Переименовать устройство") },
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
                    shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = GlwarpTheme.colors.danger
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
fun CreateClientDialog(
    onDismiss: () -> Unit,
    onConfirm: (ServerCreateClientRequest) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var awgMode by remember { mutableStateOf("standard") }
    var junkPreset by remember { mutableStateOf("standard") }
    var sni by remember { mutableStateOf("") }
    var portInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val fieldShape = RoundedCornerShape(GlwarpTokens.InnerRadius)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        title = { Text("Новое устройство") },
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
                    shape = fieldShape,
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
                    shape = fieldShape,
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
                    shape = fieldShape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = GlwarpTheme.colors.danger
                    )
                }
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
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
                            onConfirm(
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
fun RotatePortDialog(
    currentPort: Int?,
    currentRange: String?,
    onDismiss: () -> Unit,
    onConfirm: (RotatePortParams) -> Unit
) {
    var mode by remember { mutableStateOf(RotatePortMode.SINGLE) }
    var portInput by remember(currentPort) { mutableStateOf(currentPort?.toString().orEmpty()) }
    var rangeInput by remember(currentRange) { mutableStateOf(currentRange.orEmpty()) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val fieldShape = RoundedCornerShape(GlwarpTokens.InnerRadius)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        title = { Text("Сменить порт / диапазон") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "После смены локальный профиль GLWARP обновится автоматически.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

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
                            shape = fieldShape,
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
                            supportingText = { Text("От 1024 до 65535, START < END") },
                            singleLine = true,
                            shape = fieldShape,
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
                        color = GlwarpTheme.colors.danger
                    )
                }
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                onClick = {
                    when (mode) {
                        RotatePortMode.SINGLE -> {
                            val parsed = portInput.trim().toIntOrNull()
                            if (parsed == null || parsed !in 1..65535) {
                                errorText = "Введите порт от 1 до 65535"
                            } else {
                                onConfirm(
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
                            if (start == null || end == null || start !in 1024..65535 || end !in 1024..65535 || start >= end) {
                                errorText = "Укажите корректный диапазон START-END (1024..65535, START < END)"
                            } else {
                                onConfirm(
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
                            onConfirm(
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

@Composable
fun ServerApiUpdateDialog(
    initialHost: String,
    initialSshPort: Int = 22,
    updateState: ServerApiUpdateUiState,
    onStartUpdate: (ServerApiUpdateRequest) -> Unit,
    onCancelUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    var host by remember(initialHost) { mutableStateOf(initialHost) }
    var sshPortText by remember(initialSshPort) {
        mutableStateOf(initialSshPort.takeIf { it in 1..65535 }?.toString() ?: "22")
    }
    var username by remember { mutableStateOf("root") }
    var authMethod by remember { mutableStateOf(VpsAuthMethod.PASSWORD) }
    // Secrets strictly in volatile remember state
    var password by remember { mutableStateOf("") }
    var privateKeyPem by remember { mutableStateOf("") }
    var privateKeyPassphrase by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(updateState.phase) {
        if (updateState.phase == ServerApiUpdatePhase.SUCCESS) {
            password = ""
            privateKeyPem = ""
            privateKeyPassphrase = ""
        }
    }

    val formEnabled = !updateState.isRunning
    val fieldShape = RoundedCornerShape(GlwarpTokens.InnerRadius)

    AlertDialog(
        onDismissRequest = { if (!updateState.isRunning) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        title = { Text("Обновление API сервера") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Обновит только glwarp-api и модуль AI-прокси до v$LATEST_SERVER_API_VERSION. AmneziaWG, пиры, токен и TLS-сертификат останутся без изменений.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it; validationError = null },
                    enabled = formEnabled,
                    label = { Text("IP или хост сервера") },
                    singleLine = true,
                    shape = fieldShape,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = sshPortText,
                        onValueChange = { sshPortText = it.filter(Char::isDigit).take(5); validationError = null },
                        enabled = formEnabled,
                        label = { Text("Порт") },
                        singleLine = true,
                        shape = fieldShape,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.4f)
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it; validationError = null },
                        enabled = formEnabled,
                        label = { Text("Логин") },
                        singleLine = true,
                        shape = fieldShape,
                        modifier = Modifier.weight(0.6f)
                    )
                }

                val methods = remember { VpsAuthMethod.entries }
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    methods.forEachIndexed { idx, method ->
                        SegmentedButton(
                            selected = authMethod == method,
                            onClick = { authMethod = method; validationError = null },
                            enabled = formEnabled,
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = methods.size)
                        ) {
                            Text(method.label, maxLines = 1)
                        }
                    }
                }

                if (authMethod == VpsAuthMethod.PASSWORD) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; validationError = null },
                        enabled = formEnabled,
                        label = { Text("Пароль SSH") },
                        singleLine = true,
                        shape = fieldShape,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = privateKeyPem,
                        onValueChange = { privateKeyPem = it; validationError = null },
                        enabled = formEnabled,
                        label = { Text("Приватный SSH-ключ") },
                        minLines = 3,
                        maxLines = 5,
                        shape = fieldShape,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = privateKeyPassphrase,
                        onValueChange = { privateKeyPassphrase = it },
                        enabled = formEnabled,
                        label = { Text("Passphrase (необязательно)") },
                        singleLine = true,
                        shape = fieldShape,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = GlwarpTheme.colors.danger
                    )
                }

                if (updateState.phase != ServerApiUpdatePhase.IDLE) {
                    if (updateState.isRunning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (updateState.statusText.isNotBlank()) {
                        Text(
                            text = updateState.statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = when (updateState.phase) {
                                ServerApiUpdatePhase.ERROR -> GlwarpTheme.colors.danger
                                ServerApiUpdatePhase.SUCCESS -> GlwarpTheme.colors.connected
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                    if (updateState.logs.isNotEmpty()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 140.dp),
                            shape = RoundedCornerShape(GlwarpTokens.ChipRadius),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = updateState.logs.takeLast(12).joinToString("\n"),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp
                                ),
                                modifier = Modifier
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (updateState.phase == ServerApiUpdatePhase.SUCCESS) {
                Button(
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    onClick = onDismiss
                ) {
                    Text("Готово")
                }
            } else {
                Button(
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    enabled = formEnabled,
                    onClick = {
                        val cleanHost = host.trim()
                        val port = sshPortText.trim().toIntOrNull()
                        val cleanUser = username.trim()
                        val err = when {
                            cleanHost.isEmpty() -> "Укажите IP или хост сервера."
                            port == null || port !in 1..65535 -> "Некорректный SSH-порт."
                            cleanUser.isEmpty() -> "Укажите логин SSH."
                            authMethod == VpsAuthMethod.PASSWORD && password.isEmpty() -> "Введите пароль SSH."
                            authMethod == VpsAuthMethod.SSH_KEY && privateKeyPem.isBlank() -> "Вставьте приватный SSH-ключ."
                            else -> null
                        }
                        if (err != null) {
                            validationError = err
                        } else {
                            validationError = null
                            onStartUpdate(
                                ServerApiUpdateRequest(
                                    host = cleanHost,
                                    sshPort = port ?: 22,
                                    username = cleanUser,
                                    authMethod = authMethod,
                                    password = if (authMethod == VpsAuthMethod.PASSWORD) password else "",
                                    privateKeyPem = if (authMethod == VpsAuthMethod.SSH_KEY) privateKeyPem else "",
                                    privateKeyPassphrase = if (authMethod == VpsAuthMethod.SSH_KEY) privateKeyPassphrase else ""
                                )
                            )
                        }
                    }
                ) {
                    Text(if (updateState.phase == ServerApiUpdatePhase.ERROR) "Повторить" else "Обновить")
                }
            }
        },
        dismissButton = {
            if (updateState.isRunning) {
                TextButton(onClick = onCancelUpdate) {
                    Text("Прервать")
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Закрыть")
                }
            }
        }
    )
}

internal fun extractHostFromApiUrl(apiBaseUrl: String): String {
    val clean = apiBaseUrl.trim()
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
    return if (clean.startsWith("[")) {
        clean.substringAfter("[").substringBefore("]")
    } else {
        clean.substringBefore(':')
    }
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

internal fun sanitizeExportFileName(raw: String): String = sanitizeFileName(raw)

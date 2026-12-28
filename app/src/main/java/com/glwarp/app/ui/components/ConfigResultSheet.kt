package com.glwarp.app.ui.components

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.categoryLabel
import com.glwarp.app.model.displayMetaLine
import com.glwarp.app.model.displayTitle
import com.glwarp.app.model.formatAddedDateTime
import com.glwarp.app.model.resolveSniDomain
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.ui.theme.GlwarpTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConfigResultSheet(
    config: GeneratedConfig,
    isConnectedToThis: Boolean,
    isVpnTransitioning: Boolean,
    isDisconnecting: Boolean,
    snackbarHostState: SnackbarHostState? = null,
    isSnackbarError: Boolean = false,
    onDismiss: () -> Unit,
    onConnectClick: (GeneratedConfig) -> Unit,
    onShare: (GeneratedConfig) -> Unit,
    onSave: (GeneratedConfig) -> Unit,
    onCopy: (GeneratedConfig) -> Unit,
    onCopyWgUri: (GeneratedConfig) -> Unit,
    onRename: ((GeneratedConfig, String) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showExportHelp by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    val sni = remember(config.id, config.usedSniDomain, config.content) { config.resolveSniDomain() }
    val addedText = remember(config.id, config.createdAtMillis) {
        formatAddedDateTime(config.createdAtMillis)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = GlwarpTokens.ScreenPadding)
                    .padding(bottom = GlwarpTokens.ScreenPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlwarpSheetHeader(
                    title = config.displayTitle(),
                    subtitle = buildList {
                        add(config.displayMetaLine())
                        if (addedText.isNotBlank()) add(addedText)
                    }.joinToString(" · "),
                    onDismiss = onDismiss
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactInfoChip(
                            text = config.categoryLabel,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        CompactInfoChip(
                            text = config.target.format.extension.uppercase(),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        if (!sni.isNullOrBlank()) {
                            CompactInfoChip(
                                text = "SNI: $sni",
                                containerColor = GlwarpTheme.colors.tealContainer,
                                contentColor = GlwarpTheme.colors.teal
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onRename != null) {
                            TextButton(
                                onClick = { showRenameDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Имя")
                            }
                        }
                        HelpIconButton(
                            onClick = { showExportHelp = true },
                            contentDescription = "Справка о действиях с конфигом"
                        )
                    }
                }

                if (config.summary.isNotBlank() && config.provider != VpnProvider.PROTON_VPN) {
                    Text(
                        text = config.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                GlwarpGroupedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    val verticalScroll = rememberScrollState()
                    val horizontalScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .verticalScroll(verticalScroll)
                            .horizontalScroll(horizontalScroll)
                            .padding(14.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                text = config.content,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (config.target.supportsBuiltInVpn) {
                    val buttonColors = if (isConnectedToThis) {
                        ButtonDefaults.buttonColors(
                            containerColor = GlwarpTheme.colors.danger,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    }

                    Button(
                        onClick = { onConnectClick(config) },
                        enabled = !isVpnTransitioning,
                        colors = buttonColors,
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isVpnTransitioning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isDisconnecting) {
                                    "Отключение…"
                                } else {
                                    "Подключение…"
                                }
                            )
                        } else if (isConnectedToThis) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Отключить")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.VpnKey,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Подключить")
                        }
                    }
                }

                val actionPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { onShare(config) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        contentPadding = actionPadding
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Поделиться (.conf)",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    FilledTonalButton(
                        onClick = { onSave(config) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        contentPadding = actionPadding
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Сохранить в Загрузки",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (config.target.supportsBuiltInVpn) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onCopy(config) },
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
                                text = "Копировать текст",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = { onCopyWgUri(config) },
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
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = "Ссылка wg:// нужна для быстрого импорта в сторонние клиенты (например, WgTunnel).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FilledTonalButton(
                        onClick = { onCopy(config) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        contentPadding = actionPadding
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Копировать текст",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            if (snackbarHostState != null) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) { data ->
                    Snackbar(
                        snackbarData = data,
                        shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                        containerColor = if (isSnackbarError) {
                            GlwarpTheme.colors.dangerContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (isSnackbarError) {
                            GlwarpTheme.colors.danger
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }
    }

    if (showExportHelp) {
        HelpDialog(
            topic = GlwarpHelpTopics.configExport,
            onDismiss = { showExportHelp = false }
        )
    }

    if (showRenameDialog && onRename != null) {
        var nameInput by remember(config.id, config.customTitle) {
            mutableStateOf(config.customTitle.orEmpty())
        }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            shape = RoundedCornerShape(GlwarpTokens.CardRadius),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Переименовать профиль") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { if (it.length <= 64) nameInput = it },
                    label = { Text("Название профиля") },
                    placeholder = { Text(config.copy(customTitle = null).displayTitle()) },
                    singleLine = true,
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRename(config, nameInput.trim())
                        showRenameDialog = false
                    }
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                Row {
                    if (!config.customTitle.isNullOrBlank()) {
                        TextButton(
                            onClick = {
                                onRename(config, "")
                                showRenameDialog = false
                            }
                        ) {
                            Text("Сбросить")
                        }
                    }
                    TextButton(onClick = { showRenameDialog = false }) {
                        Text("Отмена")
                    }
                }
            }
        )
    }
}

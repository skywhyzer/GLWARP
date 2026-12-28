package com.glwarp.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.ui.theme.GlwarpTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportConfigSheet(
    onDismiss: () -> Unit,
    onPickFile: () -> Unit,
    onImportText: (rawInput: String, preferredFileName: String?) -> String?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboardManager = LocalClipboardManager.current

    var showImportHelp by remember { mutableStateOf(false) }
    var nameText by remember { mutableStateOf("") }
    var rawText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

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
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlwarpSheetHeader(
                title = "Загрузить свой конфиг",
                subtitle = "Файл .conf, текст конфигурации или ссылка wg://",
                onDismiss = onDismiss
            )

            GlwarpGroupedCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                GlwarpListRow(
                    title = "Выбрать файл .conf",
                    subtitle = "Открыть из памяти устройства",
                    icon = Icons.Rounded.UploadFile,
                    iconTint = MaterialTheme.colorScheme.primary,
                    showChevron = true,
                    onClick = onPickFile
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    thickness = 0.6.dp,
                    color = GlwarpTheme.colors.divider
                )
                Text(
                    text = "или вставьте вручную",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    thickness = 0.6.dp,
                    color = GlwarpTheme.colors.divider
                )
            }

            OutlinedTextField(
                value = nameText,
                onValueChange = {
                    nameText = it
                    errorMessage = null
                },
                label = { Text("Название (необязательно)") },
                placeholder = { Text("my-warp.conf") },
                singleLine = true,
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                modifier = Modifier.fillMaxWidth()
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Текст .conf или ссылка wg://",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HelpIconButton(
                            onClick = { showImportHelp = true },
                            contentDescription = "Справка по загрузке конфига"
                        )
                        TextButton(
                            onClick = {
                                val clipText = clipboardManager.getText()?.text
                                if (!clipText.isNullOrBlank()) {
                                    rawText = clipText
                                    errorMessage = null
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Вставить")
                        }
                    }
                }

                OutlinedTextField(
                    value = rawText,
                    onValueChange = {
                        rawText = it
                        errorMessage = null
                    },
                    placeholder = {
                        Text(
                            text = "[Interface]\nPrivateKey = ...\nили wg://...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    minLines = 4,
                    maxLines = 7,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            errorMessage?.let { error ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    color = GlwarpTheme.colors.dangerContainer
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = GlwarpTheme.colors.danger,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            Button(
                onClick = {
                    val err = onImportText(rawText, nameText.ifBlank { null })
                    if (err == null) {
                        onDismiss()
                    } else {
                        errorMessage = err
                    }
                },
                enabled = rawText.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(vertical = 13.dp)
            ) {
                Text(
                    text = "Импортировать",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (showImportHelp) {
        HelpDialog(
            topic = GlwarpHelpTopics.importConfigHelp,
            onDismiss = { showImportHelp = false }
        )
    }
}

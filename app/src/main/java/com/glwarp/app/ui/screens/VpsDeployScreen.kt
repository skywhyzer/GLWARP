package com.glwarp.app.ui.screens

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glwarp.app.core.VpsDeployEngine
import com.glwarp.app.model.AI_PROXY_COUNTRIES
import com.glwarp.app.model.AiProxyVerdictKind
import com.glwarp.app.model.DEFAULT_AI_PROXY_COUNTRY
import com.glwarp.app.model.resolveAiProxyVerdict
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.SelfHostedServerUiState
import com.glwarp.app.model.VpsAuthMethod
import com.glwarp.app.model.VpsDeployPhase
import com.glwarp.app.model.VpsDeployRequest
import com.glwarp.app.model.VpsDeployUiState
import com.glwarp.app.model.VpsMaskOption
import com.glwarp.app.model.awgPresetShortLabel
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.ui.theme.GlwarpTokens

private enum class VpsDeployTab(val label: String) {
    AUTO_SSH("Авто-деплой (SSH)"),
    MANUAL("Установить вручную")
}

private enum class VpsPortPreset(val label: String, val port: Int?) {
    PORT_443("443 (реком.)", 443),
    RANDOM("Случайный", null),
    PORT_8443("8443", 8443),
    PORT_51820("51820", 51820)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VpsDeployScreen(
    deployState: VpsDeployUiState,
    selfHostedServerState: SelfHostedServerUiState = SelfHostedServerUiState(),
    onStartDeploy: (VpsDeployRequest) -> Unit,
    onCancelDeploy: () -> Unit,
    onResetDeploy: () -> Unit,
    onCopyCommand: (String) -> Unit,
    onCopyLog: (String) -> Unit,
    onImportConfig: () -> Unit,
    onConnectDeployed: (GeneratedConfig) -> Unit,
    onShowConfig: (GeneratedConfig) -> Unit,
    onInstallAiProxyAfterDeploy: (country: String) -> Unit = {},
    onOpenMyServer: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var activeTab by rememberSaveable { mutableStateOf(VpsDeployTab.AUTO_SSH) }

    // Non-secret form fields
    var host by rememberSaveable { mutableStateOf("") }
    var sshPortText by rememberSaveable { mutableStateOf("22") }
    var username by rememberSaveable { mutableStateOf("root") }
    var authMethod by rememberSaveable { mutableStateOf(VpsAuthMethod.PASSWORD) }
    var profileName by rememberSaveable { mutableStateOf("") }
    var selectedPortPreset by rememberSaveable { mutableStateOf<VpsPortPreset?>(VpsPortPreset.PORT_443) }
    var customUdpPortText by rememberSaveable { mutableStateOf("") }
    var selectedMask by rememberSaveable { mutableStateOf(VpsMaskOption.QUIC) }
    var customSniDomain by rememberSaveable { mutableStateOf("") }
    var enableAiProxy by rememberSaveable { mutableStateOf(false) }
    var aiProxyCountry by rememberSaveable { mutableStateOf(DEFAULT_AI_PROXY_COUNTRY) }

    // CRITICAL SECURITY: secrets MUST use remember { mutableStateOf("") }, NEVER rememberSaveable.
    var password by remember { mutableStateOf("") }
    var privateKeyPem by remember { mutableStateOf("") }
    var privateKeyPassphrase by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showPassphrase by remember { mutableStateOf(false) }

    var validationError by remember { mutableStateOf<String?>(null) }
    var logsExpanded by rememberSaveable { mutableStateOf(false) }

    // Manual tab state
    var manualPortPreset by rememberSaveable { mutableStateOf(VpsPortPreset.PORT_443) }

    LaunchedEffect(deployState.phase) {
        if (deployState.phase == VpsDeployPhase.SUCCESS) {
            password = ""
            privateKeyPem = ""
            privateKeyPassphrase = ""
            showPassword = false
            showPassphrase = false
        }
    }

    val validateAndDeploy: () -> Unit = {
        val cleanHost = host.trim()
        val parsedSshPort = sshPortText.trim().toIntOrNull()
        val cleanUser = username.trim()
        val customUdpPortTrimmed = customUdpPortText.trim()
        val resolvedUdpPort: Int? = if (customUdpPortTrimmed.isNotEmpty()) {
            customUdpPortTrimmed.toIntOrNull()
        } else {
            selectedPortPreset?.port
        }

        val error = when {
            cleanHost.isEmpty() -> "Укажите IP-адрес или домен VPS."
            parsedSshPort == null || parsedSshPort !in 1..65535 ->
                "SSH-порт должен быть числом от 1 до 65535."
            cleanUser.isEmpty() -> "Укажите логин SSH."
            authMethod == VpsAuthMethod.PASSWORD && password.isEmpty() ->
                "Введите пароль SSH."
            authMethod == VpsAuthMethod.SSH_KEY && privateKeyPem.isBlank() ->
                "Вставьте приватный SSH-ключ."
            customUdpPortTrimmed.isNotEmpty() &&
                (resolvedUdpPort == null || resolvedUdpPort !in 1..65535) ->
                "UDP-порт должен быть числом от 1 до 65535."
            else -> null
        }

        if (error != null) {
            validationError = error
        } else {
            validationError = null
            onStartDeploy(
                VpsDeployRequest(
                    host = cleanHost,
                    sshPort = parsedSshPort ?: 22,
                    username = cleanUser,
                    authMethod = authMethod,
                    password = if (authMethod == VpsAuthMethod.PASSWORD) password else "",
                    privateKeyPem = if (authMethod == VpsAuthMethod.SSH_KEY) privateKeyPem else "",
                    privateKeyPassphrase = if (authMethod == VpsAuthMethod.SSH_KEY) {
                        privateKeyPassphrase
                    } else {
                        ""
                    },
                    udpPort = resolvedUdpPort,
                    maskOption = selectedMask,
                    customSniDomain = if (selectedMask == VpsMaskOption.QUIC) {
                        customSniDomain.trim()
                    } else {
                        ""
                    },
                    profileName = profileName.trim(),
                    enableAiProxy = enableAiProxy,
                    aiProxyCountry = aiProxyCountry
                )
            )
        }
    }

    val tabs = remember { VpsDeployTab.entries }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = GlwarpTokens.ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(GlwarpTokens.SectionSpacing)
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { index, tab ->
                SegmentedButton(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size)
                ) {
                    Text(
                        text = tab.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        when (activeTab) {
            VpsDeployTab.AUTO_SSH -> AutoSshDeployContent(
                host = host,
                onHostChange = {
                    host = it
                    validationError = null
                },
                sshPortText = sshPortText,
                onSshPortChange = {
                    sshPortText = it.filter(Char::isDigit).take(5)
                    validationError = null
                },
                username = username,
                onUsernameChange = {
                    username = it
                    validationError = null
                },
                authMethod = authMethod,
                onAuthMethodChange = {
                    authMethod = it
                    validationError = null
                },
                password = password,
                onPasswordChange = {
                    password = it
                    validationError = null
                },
                showPassword = showPassword,
                onToggleShowPassword = { showPassword = !showPassword },
                privateKeyPem = privateKeyPem,
                onPrivateKeyPemChange = {
                    privateKeyPem = it
                    validationError = null
                },
                privateKeyPassphrase = privateKeyPassphrase,
                onPrivateKeyPassphraseChange = {
                    privateKeyPassphrase = it
                    validationError = null
                },
                showPassphrase = showPassphrase,
                onToggleShowPassphrase = { showPassphrase = !showPassphrase },
                profileName = profileName,
                onProfileNameChange = { if (it.length <= 64) profileName = it },
                selectedPortPreset = selectedPortPreset,
                onSelectPortPreset = { preset ->
                    selectedPortPreset = preset
                    customUdpPortText = ""
                    validationError = null
                },
                customUdpPortText = customUdpPortText,
                onCustomUdpPortChange = { value ->
                    val digits = value.filter(Char::isDigit).take(5)
                    customUdpPortText = digits
                    if (digits.isNotEmpty()) {
                        selectedPortPreset = null
                    } else if (selectedPortPreset == null) {
                        selectedPortPreset = VpsPortPreset.PORT_443
                    }
                    validationError = null
                },
                selectedMask = selectedMask,
                onSelectMask = { selectedMask = it },
                customSniDomain = customSniDomain,
                onCustomSniDomainChange = { customSniDomain = it },
                enableAiProxy = enableAiProxy,
                onEnableAiProxyChange = { enableAiProxy = it },
                aiProxyCountry = aiProxyCountry,
                onAiProxyCountryChange = { aiProxyCountry = it },
                selfHostedServerState = selfHostedServerState,
                onInstallAiProxyAfterDeploy = { onInstallAiProxyAfterDeploy(aiProxyCountry) },
                validationError = validationError,
                deployState = deployState,
                logsExpanded = logsExpanded,
                onToggleLogsExpanded = { logsExpanded = !logsExpanded },
                onStartDeploy = validateAndDeploy,
                onCancelDeploy = onCancelDeploy,
                onRetryDeploy = {
                    onResetDeploy()
                    validateAndDeploy()
                },
                onCopyLog = onCopyLog,
                onConnectDeployed = onConnectDeployed,
                onShowConfig = onShowConfig,
                onOpenMyServer = onOpenMyServer
            )

            VpsDeployTab.MANUAL -> ManualDeployContent(
                selectedPortPreset = manualPortPreset,
                onSelectPortPreset = { manualPortPreset = it },
                onCopyCommand = onCopyCommand,
                onImportConfig = onImportConfig
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoSshDeployContent(
    host: String,
    onHostChange: (String) -> Unit,
    sshPortText: String,
    onSshPortChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    authMethod: VpsAuthMethod,
    onAuthMethodChange: (VpsAuthMethod) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    showPassword: Boolean,
    onToggleShowPassword: () -> Unit,
    privateKeyPem: String,
    onPrivateKeyPemChange: (String) -> Unit,
    privateKeyPassphrase: String,
    onPrivateKeyPassphraseChange: (String) -> Unit,
    showPassphrase: Boolean,
    onToggleShowPassphrase: () -> Unit,
    profileName: String,
    onProfileNameChange: (String) -> Unit,
    selectedPortPreset: VpsPortPreset?,
    onSelectPortPreset: (VpsPortPreset) -> Unit,
    customUdpPortText: String,
    onCustomUdpPortChange: (String) -> Unit,
    selectedMask: VpsMaskOption,
    onSelectMask: (VpsMaskOption) -> Unit,
    customSniDomain: String,
    onCustomSniDomainChange: (String) -> Unit,
    enableAiProxy: Boolean,
    onEnableAiProxyChange: (Boolean) -> Unit,
    aiProxyCountry: String,
    onAiProxyCountryChange: (String) -> Unit,
    selfHostedServerState: SelfHostedServerUiState,
    onInstallAiProxyAfterDeploy: () -> Unit,
    validationError: String?,
    deployState: VpsDeployUiState,
    logsExpanded: Boolean,
    onToggleLogsExpanded: () -> Unit,
    onStartDeploy: () -> Unit,
    onCancelDeploy: () -> Unit,
    onRetryDeploy: () -> Unit,
    onCopyLog: (String) -> Unit,
    onConnectDeployed: (GeneratedConfig) -> Unit,
    onShowConfig: (GeneratedConfig) -> Unit,
    onOpenMyServer: () -> Unit
) {
    val formEnabled = !deployState.isRunning

    // 1. VPS Connection Card
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Подключение к VPS (SSH)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            OutlinedTextField(
                value = host,
                onValueChange = onHostChange,
                enabled = formEnabled,
                label = { Text("IP-адрес или хост VPS") },
                placeholder = { Text("203.0.113.10") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = sshPortText,
                    onValueChange = onSshPortChange,
                    enabled = formEnabled,
                    label = { Text("SSH-порт") },
                    placeholder = { Text("22") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(0.42f)
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = onUsernameChange,
                    enabled = formEnabled,
                    label = { Text("Логин") },
                    placeholder = { Text("root") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.weight(0.58f)
                )
            }

            val authMethods = remember { VpsAuthMethod.entries }
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                authMethods.forEachIndexed { index, method ->
                    SegmentedButton(
                        selected = authMethod == method,
                        onClick = { onAuthMethodChange(method) },
                        enabled = formEnabled,
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = authMethods.size
                        ),
                        icon = {
                            Icon(
                                imageVector = if (method == VpsAuthMethod.PASSWORD) {
                                    Icons.Rounded.Lock
                                } else {
                                    Icons.Rounded.Key
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    ) {
                        Text(method.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            when (authMethod) {
                VpsAuthMethod.PASSWORD -> {
                    OutlinedTextField(
                        value = password,
                        onValueChange = onPasswordChange,
                        enabled = formEnabled,
                        label = { Text("Пароль SSH") },
                        singleLine = true,
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = onToggleShowPassword) {
                                Icon(
                                    imageVector = if (showPassword) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (showPassword) {
                                        "Скрыть пароль"
                                    } else {
                                        "Показать пароль"
                                    }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                VpsAuthMethod.SSH_KEY -> {
                    OutlinedTextField(
                        value = privateKeyPem,
                        onValueChange = onPrivateKeyPemChange,
                        enabled = formEnabled,
                        label = { Text("Приватный SSH-ключ") },
                        placeholder = { Text("-----BEGIN OPENSSH/RSA PRIVATE KEY-----") },
                        minLines = 4,
                        maxLines = 8,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = privateKeyPassphrase,
                        onValueChange = onPrivateKeyPassphraseChange,
                        enabled = formEnabled,
                        label = { Text("Passphrase ключа (необязательно)") },
                        singleLine = true,
                        visualTransformation = if (showPassphrase) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = onToggleShowPassphrase) {
                                Icon(
                                    imageVector = if (showPassphrase) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (showPassphrase) {
                                        "Скрыть passphrase"
                                    } else {
                                        "Показать passphrase"
                                    }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Пароль и приватный ключ хранятся только в памяти во время установки, не сохраняются на диск и не попадают в логи.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }

    // 2. AWG 3.1 Parameters Card
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Параметры AWG 3.1",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = "На сервере будут включены: HeaderProtectionKey, ненулевые S1–S4, случайные заголовки H1–H4, RandomTrailers, ContentPaddingAddition и плавающие таймеры.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = profileName,
                onValueChange = onProfileNameChange,
                enabled = formEnabled,
                label = { Text("Название профиля (необязательно)") },
                placeholder = { Text("Мой VPS") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "UDP-порт сервера",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VpsPortPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = customUdpPortText.isEmpty() && selectedPortPreset == preset,
                            onClick = { onSelectPortPreset(preset) },
                            enabled = formEnabled,
                            label = { Text(preset.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customUdpPortText,
                    onValueChange = onCustomUdpPortChange,
                    enabled = formEnabled,
                    label = { Text("Или свой UDP-порт (1–65535)") },
                    placeholder = { Text("Например, 4500") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Маскировка пакета I1",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VpsMaskOption.entries.forEach { option ->
                        FilterChip(
                            selected = selectedMask == option,
                            onClick = { onSelectMask(option) },
                            enabled = formEnabled,
                            label = { Text(option.label) }
                        )
                    }
                }
                Text(
                    text = selectedMask.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                AnimatedVisibility(visible = selectedMask == VpsMaskOption.QUIC) {
                    OutlinedTextField(
                        value = customSniDomain,
                        onValueChange = onCustomSniDomainChange,
                        enabled = formEnabled,
                        label = { Text("Домен SNI (необязательно)") },
                        placeholder = { Text("Авто (dnevnik.ru, ozon.ru...)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            text = "Установить AI-прокси (Psiphon для Gemini/ИИ)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Прозрачный обход гео-блокировок Google Gemini, ChatGPT и Claude прямо на VPS",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = enableAiProxy,
                        onCheckedChange = onEnableAiProxyChange,
                        enabled = formEnabled
                    )
                }

                AnimatedVisibility(visible = enableAiProxy) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Страна выхода Psiphon (рекомендуется Европа):",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AI_PROXY_COUNTRIES.forEach { option ->
                                FilterChip(
                                    selected = aiProxyCountry == option.code,
                                    onClick = { onAiProxyCountryChange(option.code) },
                                    enabled = formEnabled,
                                    label = { Text("${option.code} · ${option.label}") }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Validation Error
    AnimatedVisibility(visible = !validationError.isNullOrBlank()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.errorContainer
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                    text = validationError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }

    // 3. Main Action Button
    if (deployState.isRunning) {
        OutlinedButton(
            onClick = onCancelDeploy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
            contentPadding = PaddingValues(vertical = 14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
        ) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Остановить",
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.SemiBold
            )
        }
    } else {
        Button(
            onClick = onStartDeploy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
            contentPadding = PaddingValues(vertical = 14.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Развернуть сервер",
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    // 4. Progress Card
    if (deployState.phase != VpsDeployPhase.IDLE) {
        VpsDeployProgressCard(
            deployState = deployState,
            logsExpanded = logsExpanded,
            onToggleLogsExpanded = onToggleLogsExpanded,
            onCopyLog = onCopyLog,
            onRetry = onRetryDeploy
        )
    }

    // 5. Success Card
    val deployedConfig = deployState.deployedConfig
    if (deployState.phase == VpsDeployPhase.SUCCESS && deployedConfig != null) {
        VpsDeploySuccessCard(
            config = deployedConfig,
            selfHostedServerState = selfHostedServerState,
            aiProxyCountry = aiProxyCountry,
            onConnectDeployed = { onConnectDeployed(deployedConfig) },
            onShowConfig = { onShowConfig(deployedConfig) },
            onInstallAiProxyAfterDeploy = onInstallAiProxyAfterDeploy,
            onOpenMyServer = onOpenMyServer
        )
    }
}

@Composable
private fun VpsDeployProgressCard(
    deployState: VpsDeployUiState,
    logsExpanded: Boolean,
    onToggleLogsExpanded: () -> Unit,
    onCopyLog: (String) -> Unit,
    onRetry: () -> Unit
) {
    val headerText = when (deployState.phase) {
        VpsDeployPhase.CONNECTING -> "Подключение по SSH…"
        VpsDeployPhase.UPLOADING_SCRIPT -> "Загрузка скрипта установки…"
        VpsDeployPhase.INSTALLING -> {
            if (deployState.currentStep > 0) {
                "Шаг ${deployState.currentStep} / ${deployState.totalSteps}"
            } else {
                "Установка AWG 3.1…"
            }
        }
        VpsDeployPhase.PARSING_CONFIG -> "Чтение конфигурации клиента…"
        VpsDeployPhase.SUCCESS -> "Установка завершена"
        VpsDeployPhase.ERROR -> "Ошибка установки"
        VpsDeployPhase.IDLE -> ""
    }

    val isIndeterminate = deployState.isRunning && (
        deployState.phase == VpsDeployPhase.CONNECTING ||
            deployState.phase == VpsDeployPhase.UPLOADING_SCRIPT ||
            deployState.phase == VpsDeployPhase.PARSING_CONFIG ||
            deployState.currentStep <= 0
        )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (deployState.currentStep > 0 && deployState.totalSteps > 0 && deployState.isRunning) {
                    Text(
                        text = "${((deployState.currentStep.toFloat() / deployState.totalSteps.toFloat()) * 100).toInt().coerceIn(0, 100)}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (deployState.isRunning) {
                if (isIndeterminate) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(
                        progress = {
                            (deployState.currentStep.toFloat() / deployState.totalSteps.toFloat())
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else if (deployState.phase == VpsDeployPhase.SUCCESS) {
                LinearProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (deployState.statusText.isNotBlank() && deployState.phase != VpsDeployPhase.ERROR) {
                Text(
                    text = deployState.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (deployState.phase == VpsDeployPhase.ERROR) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = deployState.errorMessage
                                ?: deployState.statusText.ifBlank { "Не удалось развернуть сервер." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        FilledTonalButton(
                            onClick = onRetry,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Повторить")
                        }
                    }
                }
            }

            if (deployState.logs.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleLogsExpanded)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Лог установки (${deployState.logs.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { onCopyLog(deployState.logs.joinToString("\n")) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Копировать лог", style = MaterialTheme.typography.labelSmall)
                        }
                        Icon(
                            imageVector = if (logsExpanded) {
                                Icons.Rounded.ExpandLess
                            } else {
                                Icons.Rounded.ExpandMore
                            },
                            contentDescription = if (logsExpanded) "Свернуть" else "Развернуть",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AnimatedVisibility(visible = logsExpanded) {
                    val listState = rememberLazyListState()
                    LaunchedEffect(deployState.logs.size) {
                        if (deployState.logs.isNotEmpty()) {
                            listState.animateScrollToItem(deployState.logs.lastIndex)
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp, max = 240.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    ) {
                        SelectionContainer {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                itemsIndexed(
                                    items = deployState.logs,
                                    key = { idx, _ -> "vps_log_$idx" }
                                ) { _, line ->
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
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

@Composable
private fun VpsDeploySuccessCard(
    config: GeneratedConfig,
    selfHostedServerState: SelfHostedServerUiState,
    aiProxyCountry: String,
    onConnectDeployed: () -> Unit,
    onShowConfig: () -> Unit,
    onInstallAiProxyAfterDeploy: () -> Unit,
    onOpenMyServer: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accent = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val warningAmber = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
    val endpoint = config.extractEndpoint().orEmpty().ifBlank { "—" }
    val aiCheck = selfHostedServerState.aiProxyCheck
    val aiInstalled = selfHostedServerState.status?.aiProxy?.installed == true

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = accent.copy(alpha = if (isDark) 0.14f else 0.10f)
        ),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(28.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Сервер AWG 3.1 готов!",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$endpoint · ${config.awgPresetShortLabel()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val verdict = resolveAiProxyVerdict(selfHostedServerState.status?.aiProxy, aiCheck)
            if (verdict.kind == AiProxyVerdictKind.DIRECT_BLOCKED && !aiInstalled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = warningAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, warningAmber.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${verdict.title}. Можно сразу включить AI-прокси ($aiProxyCountry).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FilledTonalButton(
                            onClick = onInstallAiProxyAfterDeploy,
                            enabled = !selfHostedServerState.isAiProxyMutating,
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (selfHostedServerState.isAiProxyMutating) {
                                    "Установка AI-прокси…"
                                } else {
                                    "Установить и включить AI-прокси ($aiProxyCountry)"
                                }
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onConnectDeployed,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(vertical = 13.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Подключиться сейчас",
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenMyServer,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Управление", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onShowConfig,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text("Конфиг", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualDeployContent(
    selectedPortPreset: VpsPortPreset,
    onSelectPortPreset: (VpsPortPreset) -> Unit,
    onCopyCommand: (String) -> Unit,
    onImportConfig: () -> Unit
) {
    val installCommand = remember(selectedPortPreset) {
        VpsDeployEngine.buildManualInstallCommand(selectedPortPreset.port)
    }
    val addClientCommand = "sudo glwarp-awg31 --add-client phone2"

    // 1. Port picker + command card
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Команда для установки вручную",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = "Выберите UDP-порт сервера — команда обновится автоматически:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VpsPortPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedPortPreset == preset,
                        onClick = { onSelectPortPreset(preset) },
                        label = { Text(preset.label) }
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                SelectionContainer {
                    Text(
                        text = installCommand,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = { onCopyCommand(installCommand) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Скопировать команду", fontWeight = FontWeight.SemiBold)
            }
        }
    }

    // 2. Step-by-step instructions
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Как установить",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            ManualStepRow(number = "1", text = "Подключитесь к вашему VPS (Ubuntu/Debian) по SSH с правами root или sudo.")
            ManualStepRow(number = "2", text = "Вставьте и выполните скопированную команду установки AWG 3.1.")
            ManualStepRow(
                number = "3",
                text = "По завершении скопируйте весь текст между строками ---GLWARP-CONFIG-BEGIN--- и ---GLWARP-CONFIG-END---."
            )
            ManualStepRow(number = "4", text = "Нажмите кнопку ниже и вставьте конфиг для импорта в GLWARP.")

            Spacer(modifier = Modifier.height(2.dp))

            FilledTonalButton(
                onClick = onImportConfig,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                contentPadding = PaddingValues(vertical = 13.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Импортировать готовый конфиг", fontWeight = FontWeight.SemiBold)
            }
        }
    }

    // 3. Add client hint card
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GlwarpTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Добавление новых устройств",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Чтобы выпустить отдельный профиль AWG 3.1 для другого телефона или ПК, выполните на сервере:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        Text(
                            text = addClientCommand,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { onCopyCommand(addClientCommand) }) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Скопировать",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualStepRow(
    number: String,
    text: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            modifier = Modifier.size(24.dp),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

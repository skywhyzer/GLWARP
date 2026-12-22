package com.glwarp.app.core

import android.content.Context
import com.glwarp.app.model.DEFAULT_AI_PROXY_COUNTRY
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.SelfHostedServerConfig
import com.glwarp.app.model.ServerApiUpdateRequest
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpsAuthMethod
import com.glwarp.app.model.VpsDeployPhase
import com.glwarp.app.model.VpsDeployRequest
import com.glwarp.app.model.VpsDeployUiState
import com.glwarp.app.model.VpsMaskOption
import com.glwarp.app.vpn.AwgConfigSanitizer
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.amnezia.awg.config.Config
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class VpsDeployEngine(
    private val installScriptUrl: String = DEFAULT_INSTALL_SCRIPT_URL,
    private val bundledScriptLoader: (() -> ByteArray?)? = null
) {

    constructor(appContext: Context) : this(
        installScriptUrl = DEFAULT_INSTALL_SCRIPT_URL,
        bundledScriptLoader = createAssetScriptLoader(appContext.applicationContext)
    )

    private val _state = MutableStateFlow(VpsDeployUiState())
    val state: StateFlow<VpsDeployUiState> = _state.asStateFlow()

    @Volatile
    private var activeDeployCancelled: AtomicBoolean? = null

    fun reset() {
        activeDeployCancelled?.set(true)
        _state.value = VpsDeployUiState()
    }

    suspend fun deploy(
        request: VpsDeployRequest,
        onApiCredentialsExtracted: ((SelfHostedServerConfig) -> Unit)? = null
    ): Result<GeneratedConfig> =
        withContext(Dispatchers.IO) {
            val cancelled = AtomicBoolean(false)
            activeDeployCancelled = cancelled

            val validationError = validateRequest(request)
            if (validationError != null) {
                return@withContext fail(validationError, cancelled = cancelled)
            }

            val cleanScriptUrl = installScriptUrl.trim()
            if (cleanScriptUrl.isEmpty() ||
                !cleanScriptUrl.startsWith("https://") ||
                cleanScriptUrl.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }
            ) {
                return@withContext fail(
                    "Некорректный URL скрипта установки (требуется https://).",
                    cancelled = cancelled
                )
            }

            val host = request.host.trim()
            val username = request.username.trim()
            val secrets = listOf(request.password, request.privateKeyPassphrase)
                .filter { it.isNotEmpty() }

            var session: Session? = null
            var activeChannel: ChannelExec? = null
            var keyBytes: ByteArray? = null
            var passphraseBytes: ByteArray? = null

            try {
                _state.value = VpsDeployUiState(
                    phase = VpsDeployPhase.CONNECTING,
                    currentStep = 0,
                    totalSteps = 7,
                    statusText = "Подключение к $host:${request.sshPort}..."
                )
                appendLog("Подключение по SSH к $username@$host:${request.sshPort}...", cancelled)

                val jsch = JSch()
                if (request.authMethod == VpsAuthMethod.SSH_KEY) {
                    keyBytes = request.privateKeyPem.trim().toByteArray(StandardCharsets.UTF_8)
                    passphraseBytes = request.privateKeyPassphrase
                        .takeIf { it.isNotEmpty() }
                        ?.toByteArray(StandardCharsets.UTF_8)
                    jsch.addIdentity("glwarp-vps", keyBytes, null, passphraseBytes)
                }

                val createdSession = jsch.getSession(username, host, request.sshPort)
                session = createdSession
                // Первый деплой на свежий VPS: отключаем строгую проверку host key.
                createdSession.setConfig("StrictHostKeyChecking", "no")
                createdSession.setConfig(
                    "PreferredAuthentications",
                    when (request.authMethod) {
                        VpsAuthMethod.PASSWORD -> "password,keyboard-interactive"
                        VpsAuthMethod.SSH_KEY -> "publickey"
                    }
                )
                if (request.authMethod == VpsAuthMethod.PASSWORD) {
                    createdSession.setPassword(request.password)
                    createdSession.userInfo = PasswordUserInfo(request.password)
                }
                createdSession.setServerAliveInterval(SERVER_ALIVE_INTERVAL_MS)
                createdSession.setServerAliveCountMax(SERVER_ALIVE_COUNT_MAX)

                currentCoroutineContext().ensureActive()
                createdSession.connect(SSH_CONNECT_TIMEOUT_MS)
                currentCoroutineContext().ensureActive()
                appendLog("SSH-сессия установлена.")

                // Загрузка скрипта на VPS: сначала из встроенного в APK актуального скрипта, иначе с GitHub.
                val bundledBytes = bundledScriptLoader?.invoke()?.takeIf { it.isNotEmpty() }
                if (bundledBytes != null) {
                    _state.update {
                        it.copy(
                            phase = VpsDeployPhase.UPLOADING_SCRIPT,
                            statusText = "Передача актуального установщика на VPS…"
                        )
                    }
                    appendLog("Передача встроенного скрипта установки на VPS по SSH...")
                    val uploadResult = uploadBundledScriptOverSsh(
                        session = createdSession,
                        scriptBytes = bundledBytes,
                        onChannelChanged = { activeChannel = it }
                    )
                    if (uploadResult.exitStatus != 0) {
                        cleanupRemoteScript(createdSession) { activeChannel = it }
                        val detail = scrubSecrets(uploadResult.stderrText.trim(), secrets).take(240)
                        val msg = if (detail.isNotEmpty()) {
                            "Не удалось передать скрипт установки на VPS (код ${uploadResult.exitStatus}): $detail"
                        } else {
                            "Не удалось передать скрипт установки на VPS (код ${uploadResult.exitStatus})."
                        }
                        return@withContext fail(scrubSecrets(msg, secrets))
                    }
                    appendLog("Скрипт установки передан на сервер.")
                } else {
                    _state.update {
                        it.copy(
                            phase = VpsDeployPhase.UPLOADING_SCRIPT,
                            statusText = "Загрузка установщика с GitHub на VPS..."
                        )
                    }
                    appendLog("Загрузка скрипта установки с GitHub на VPS...")

                    val downloadResult = execQuickCommand(
                        session = createdSession,
                        command = buildRemoteDownloadCommand(cleanScriptUrl),
                        onChannelChanged = { activeChannel = it }
                    )
                    if (downloadResult.exitStatus != 0) {
                        cleanupRemoteScript(createdSession) { activeChannel = it }
                        val stderrScrubbed = scrubSecrets(downloadResult.stderrText.trim(), secrets)
                        val detail = stderrScrubbed.take(240)
                        val msg = when {
                            stderrScrubbed.contains("Не найдены curl или wget", ignoreCase = true) ->
                                "На сервере не найдены curl или wget для загрузки скрипта установки."
                            detail.isNotEmpty() ->
                                "Не удалось загрузить скрипт установки с GitHub (код ${downloadResult.exitStatus}): $detail"
                            else ->
                                "Не удалось загрузить скрипт установки с GitHub (код ${downloadResult.exitStatus})."
                        }
                        return@withContext fail(scrubSecrets(msg, secrets))
                    }
                    appendLog("Скрипт установки загружен на сервер.")
                }

                currentCoroutineContext().ensureActive()

                val portArg = request.udpPort?.toString() ?: "random"
                val endpointHost = formatEndpointHost(host)

                val installCommand: String
                val sudoStdinBytes: ByteArray?
                if (username == "root") {
                    installCommand = buildInstallCommand(
                        runnerPrefix = "",
                        portArg = portArg,
                        endpointHost = endpointHost,
                        sshPort = request.sshPort,
                        enableAiProxy = request.enableAiProxy,
                        aiProxyCountry = request.aiProxyCountry
                    )
                    sudoStdinBytes = null
                } else {
                    val sudoCheck = execQuickCommand(
                        session = createdSession,
                        command = "if ! command -v sudo >/dev/null 2>&1; then exit 127; fi; sudo -n true",
                        onChannelChanged = { activeChannel = it }
                    )
                    when {
                        sudoCheck.exitStatus == 0 -> {
                            installCommand = buildInstallCommand(
                                runnerPrefix = "sudo -n ",
                                portArg = portArg,
                                endpointHost = endpointHost,
                                sshPort = request.sshPort,
                                enableAiProxy = request.enableAiProxy,
                                aiProxyCountry = request.aiProxyCountry
                            )
                            sudoStdinBytes = null
                        }
                        sudoCheck.exitStatus == 127 -> {
                            cleanupRemoteScript(createdSession) { activeChannel = it }
                            return@withContext fail(
                                "На сервере не установлен sudo. Подключитесь под пользователем root."
                            )
                        }
                        request.password.isNotEmpty() -> {
                            installCommand = buildInstallCommand(
                                runnerPrefix = "sudo -S -p '' ",
                                portArg = portArg,
                                endpointHost = endpointHost,
                                sshPort = request.sshPort,
                                enableAiProxy = request.enableAiProxy,
                                aiProxyCountry = request.aiProxyCountry
                            )
                            sudoStdinBytes = (request.password + "\n").toByteArray(StandardCharsets.UTF_8)
                        }
                        else -> {
                            cleanupRemoteScript(createdSession) { activeChannel = it }
                            return@withContext fail(
                                "У пользователя нет прав sudo без пароля. Подключитесь под root или настройте NOPASSWD sudo."
                            )
                        }
                    }
                }

                _state.update {
                    it.copy(
                        phase = VpsDeployPhase.INSTALLING,
                        statusText = "Установка и настройка AmneziaWG 3.1..."
                    )
                }
                appendLog("Запуск установки AmneziaWG 3.1 (порт UDP: $portArg)...")

                val execResult = execInstallScript(
                    session = createdSession,
                    command = installCommand,
                    stdinBytes = sudoStdinBytes,
                    secrets = secrets,
                    cancelled = cancelled,
                    onChannelChanged = { activeChannel = it }
                )

                if (execResult.exitStatus != 0) {
                    val stderrLower = execResult.stderrTail.lowercase()
                    val message = when {
                        stderrLower.contains("a password is required") ->
                            "У пользователя нет прав sudo без пароля. Подключитесь под root или настройте NOPASSWD sudo."
                        stderrLower.contains("sorry, try again") ||
                            stderrLower.contains("incorrect password") ->
                            "Неверный пароль для sudo."
                        stderrLower.contains("is not in the sudoers file") ->
                            "У пользователя нет прав sudo. Подключитесь под root или настройте sudoers."
                        stderrLower.contains("sudo: command not found") ->
                            "На сервере не установлен sudo. Подключитесь под пользователем root."
                        else -> {
                            val tail = execResult.stderrTail.trim().take(240)
                            if (tail.isNotEmpty()) {
                                "Скрипт установки завершился с кодом ${execResult.exitStatus}: $tail"
                            } else {
                                "Скрипт установки завершился с кодом ${execResult.exitStatus}."
                            }
                        }
                    }
                    return@withContext fail(scrubSecrets(message, secrets))
                }

                currentCoroutineContext().ensureActive()

                _state.update {
                    it.copy(
                        phase = VpsDeployPhase.PARSING_CONFIG,
                        statusText = "Проверка и настройка клиентского конфига..."
                    )
                }

                val rawClientConf = extractConfigFromOutput(execResult.fullStdout)
                val deployedConfig = applyClientMaskAndBuildProfile(
                    rawServerClientConf = rawClientConf,
                    maskOption = request.maskOption,
                    customSniDomain = request.customSniDomain,
                    hostLabel = host,
                    profileName = request.profileName
                )
                val apiCredentials = extractApiCredentialsFromOutput(execResult.fullStdout)
                if (apiCredentials != null && apiCredentials.isConfigured && !cancelled.get()) {
                    val normalizedUrl = runCatching {
                        ServerApiClient.normalizeApiBaseUrl(apiCredentials.apiBaseUrl)
                    }.getOrElse { apiCredentials.apiBaseUrl.trim() }
                    val normalizedPin = runCatching {
                        ServerApiClient.normalizeCertSha256(apiCredentials.certSha256Pin)
                    }.getOrElse { apiCredentials.certSha256Pin.trim() }
                    val normalizedCreds = apiCredentials.copy(
                        apiBaseUrl = normalizedUrl,
                        certSha256Pin = normalizedPin
                    )
                    appendLog("Данные API управления получены.", cancelled)
                    onApiCredentialsExtracted?.invoke(normalizedCreds)
                }

                if (cancelled.get()) {
                    throw CancellationException("Операция прервана")
                }

                appendLog("Профиль ${deployedConfig.fileName} успешно подготовлен.", cancelled)
                _state.update {
                    if (cancelled.get()) {
                        it
                    } else {
                        it.copy(
                            phase = VpsDeployPhase.SUCCESS,
                            currentStep = it.totalSteps,
                            statusText = "Сервер AWG 3.1 успешно развёрнут!",
                            deployedConfig = deployedConfig,
                            errorMessage = null
                        )
                    }
                }
                Result.success(deployedConfig)
            } catch (e: CancellationException) {
                cancelled.set(true)
                safeDisconnect(activeChannel)
                safeDisconnect(session)
                throw e
            } catch (e: Exception) {
                if (cancelled.get()) {
                    throw CancellationException("Операция прервана", e)
                }
                val message = scrubSecrets(mapDeployError(e, request.authMethod), secrets)
                fail(message, e, cancelled = cancelled)
            } finally {
                if (activeDeployCancelled === cancelled) {
                    activeDeployCancelled = null
                }
                safeDisconnect(activeChannel)
                safeDisconnect(session)
                keyBytes?.fill(0)
                passphraseBytes?.fill(0)
            }
        }

    suspend fun updateApiOnly(
        request: ServerApiUpdateRequest,
        onStatus: (String) -> Unit,
        onLog: (String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val deployEquiv = VpsDeployRequest(
            host = request.host,
            sshPort = request.sshPort,
            username = request.username,
            authMethod = request.authMethod,
            password = request.password,
            privateKeyPem = request.privateKeyPem,
            privateKeyPassphrase = request.privateKeyPassphrase
        )
        val validationError = validateRequest(deployEquiv)
        if (validationError != null) {
            return@withContext Result.failure(IllegalArgumentException(validationError))
        }

        val cleanScriptUrl = installScriptUrl.trim()
        if (cleanScriptUrl.isEmpty() ||
            !cleanScriptUrl.startsWith("https://") ||
            cleanScriptUrl.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }
        ) {
            return@withContext Result.failure(
                IllegalStateException("Некорректный URL скрипта обновления (требуется https://).")
            )
        }

        val host = request.host.trim()
        val username = request.username.trim()
        val secrets = listOf(request.password, request.privateKeyPassphrase)
            .filter { it.isNotEmpty() }

        var session: Session? = null
        var activeChannel: ChannelExec? = null
        var keyBytes: ByteArray? = null
        var passphraseBytes: ByteArray? = null
        val cancelled = AtomicBoolean(false)
        val safeOnStatus: (String) -> Unit = { text ->
            if (!cancelled.get()) onStatus(text)
        }
        val safeOnLog: (String) -> Unit = { line ->
            if (!cancelled.get()) onLog(line)
        }

        try {
            safeOnStatus("Подключение по SSH к $host:${request.sshPort}…")
            safeOnLog("Подключение по SSH к $username@$host:${request.sshPort}...")

            val jsch = JSch()
            if (request.authMethod == VpsAuthMethod.SSH_KEY) {
                keyBytes = request.privateKeyPem.trim().toByteArray(StandardCharsets.UTF_8)
                passphraseBytes = request.privateKeyPassphrase
                    .takeIf { it.isNotEmpty() }
                    ?.toByteArray(StandardCharsets.UTF_8)
                jsch.addIdentity("glwarp-api-update", keyBytes, null, passphraseBytes)
            }

            val createdSession = jsch.getSession(username, host, request.sshPort)
            session = createdSession
            createdSession.setConfig("StrictHostKeyChecking", "no")
            createdSession.setConfig(
                "PreferredAuthentications",
                when (request.authMethod) {
                    VpsAuthMethod.PASSWORD -> "password,keyboard-interactive"
                    VpsAuthMethod.SSH_KEY -> "publickey"
                }
            )
            if (request.authMethod == VpsAuthMethod.PASSWORD) {
                createdSession.setPassword(request.password)
                createdSession.userInfo = PasswordUserInfo(request.password)
            }
            createdSession.setServerAliveInterval(SERVER_ALIVE_INTERVAL_MS)
            createdSession.setServerAliveCountMax(SERVER_ALIVE_COUNT_MAX)

            currentCoroutineContext().ensureActive()
            createdSession.connect(SSH_CONNECT_TIMEOUT_MS)
            currentCoroutineContext().ensureActive()
            onLog("SSH-сессия установлена.")

            val bundledBytes = bundledScriptLoader?.invoke()?.takeIf { it.isNotEmpty() }
            if (bundledBytes != null) {
                onStatus("Передача актуального скрипта на VPS…")
                onLog("Передача встроенного скрипта обновления на VPS по SSH...")
                val uploadResult = uploadBundledScriptOverSsh(
                    session = createdSession,
                    scriptBytes = bundledBytes,
                    onChannelChanged = { activeChannel = it }
                )
                if (uploadResult.exitStatus != 0) {
                    cleanupRemoteScript(createdSession) { activeChannel = it }
                    val detail = scrubSecrets(uploadResult.stderrText.trim(), secrets).take(200)
                    val msg = if (detail.isNotEmpty()) {
                        "Не удалось передать скрипт обновления (код ${uploadResult.exitStatus}): $detail"
                    } else {
                        "Не удалось передать скрипт обновления (код ${uploadResult.exitStatus})."
                    }
                    return@withContext Result.failure(IllegalStateException(msg))
                }
            } else {
                onStatus("Загрузка актуального скрипта с GitHub…")
                onLog("Загрузка актуального скрипта с GitHub на VPS...")
                val downloadResult = execQuickCommand(
                    session = createdSession,
                    command = buildRemoteDownloadCommand(cleanScriptUrl),
                    onChannelChanged = { activeChannel = it }
                )
                if (downloadResult.exitStatus != 0) {
                    cleanupRemoteScript(createdSession) { activeChannel = it }
                    val stderrScrubbed = scrubSecrets(downloadResult.stderrText.trim(), secrets)
                    val detail = stderrScrubbed.take(200)
                    val msg = if (detail.isNotEmpty()) {
                        "Не удалось загрузить скрипт обновления (код ${downloadResult.exitStatus}): $detail"
                    } else {
                        "Не удалось загрузить скрипт обновления (код ${downloadResult.exitStatus})."
                    }
                    return@withContext Result.failure(IllegalStateException(msg))
                }
            }

            val updateCommand: String
            val sudoStdinBytes: ByteArray?
            if (username == "root") {
                updateCommand = buildUpdateApiOnlyCommand(runnerPrefix = "")
                sudoStdinBytes = null
            } else {
                val sudoCheck = execQuickCommand(
                    session = createdSession,
                    command = "if ! command -v sudo >/dev/null 2>&1; then exit 127; fi; sudo -n true",
                    onChannelChanged = { activeChannel = it }
                )
                when {
                    sudoCheck.exitStatus == 0 -> {
                        updateCommand = buildUpdateApiOnlyCommand(runnerPrefix = "sudo -n ")
                        sudoStdinBytes = null
                    }
                    sudoCheck.exitStatus == 127 -> {
                        cleanupRemoteScript(createdSession) { activeChannel = it }
                        return@withContext Result.failure(
                            IllegalStateException("На сервере не установлен sudo. Подключитесь под root.")
                        )
                    }
                    request.password.isNotEmpty() -> {
                        updateCommand = buildUpdateApiOnlyCommand(runnerPrefix = "sudo -S -p '' ")
                        sudoStdinBytes = (request.password + "\n").toByteArray(StandardCharsets.UTF_8)
                    }
                    else -> {
                        cleanupRemoteScript(createdSession) { activeChannel = it }
                        return@withContext Result.failure(
                            IllegalStateException("У пользователя нет прав sudo без пароля. Подключитесь под root.")
                        )
                    }
                }
            }

            safeOnStatus("Обновление glwarp-api без сброса VPN…")
            safeOnLog("Запуск безопасного обновления API (--update-api-only)...")

            val execResult = execStreamingCommand(
                session = createdSession,
                command = updateCommand,
                stdinBytes = sudoStdinBytes,
                secrets = secrets,
                cancelled = cancelled,
                onStepLine = { _, _, text -> safeOnStatus(text) },
                onLogLine = safeOnLog,
                onChannelChanged = { activeChannel = it }
            )

            if (execResult.exitStatus != 0) {
                val tail = scrubSecrets(execResult.stderrTail.trim().take(240), secrets)
                val msg = if (tail.isNotEmpty()) {
                    "Обновление API завершилось с ошибкой (${execResult.exitStatus}): $tail"
                } else {
                    "Обновление API завершилось с кодом ${execResult.exitStatus}."
                }
                return@withContext Result.failure(IllegalStateException(msg))
            }

            safeOnStatus("API сервера успешно обновлён!")
            safeOnLog("Обновление API успешно завершено.")
            Result.success(Unit)
        } catch (e: CancellationException) {
            cancelled.set(true)
            safeDisconnect(activeChannel)
            safeDisconnect(session)
            throw e
        } catch (e: Exception) {
            if (cancelled.get()) {
                throw CancellationException("Операция прервана", e)
            }
            val message = scrubSecrets(mapDeployError(e, request.authMethod), secrets)
            safeOnLog("Ошибка: $message")
            Result.failure(IllegalStateException(message, e))
        } finally {
            safeDisconnect(activeChannel)
            safeDisconnect(session)
            keyBytes?.fill(0)
            passphraseBytes?.fill(0)
        }
    }

    private fun fail(
        message: String,
        cause: Throwable? = null,
        cancelled: AtomicBoolean? = null
    ): Result<GeneratedConfig> {
        if (cancelled?.get() != true) {
            appendLog("Ошибка: $message", cancelled)
            _state.update {
                if (cancelled?.get() == true) {
                    it
                } else {
                    it.copy(
                        phase = VpsDeployPhase.ERROR,
                        statusText = message,
                        errorMessage = message
                    )
                }
            }
        }
        return Result.failure(cause ?: IllegalStateException(message))
    }

    private fun appendLog(line: String, cancelled: AtomicBoolean? = null) {
        if (cancelled?.get() == true) return
        val clean = line.trimEnd('\r', '\n')
        if (clean.isEmpty()) return
        _state.update { current ->
            if (cancelled?.get() == true) {
                current
            } else {
                val updated = if (current.logs.size >= MAX_LOG_LINES) {
                    current.logs.drop(current.logs.size - MAX_LOG_LINES + 1) + clean
                } else {
                    current.logs + clean
                }
                current.copy(logs = updated)
            }
        }
    }

    private data class QuickExecResult(
        val exitStatus: Int,
        val stderrText: String
    )

    private data class StreamingExecResult(
        val exitStatus: Int,
        val fullStdout: String,
        val stderrTail: String
    )

    private suspend fun uploadBundledScriptOverSsh(
        session: Session,
        scriptBytes: ByteArray,
        onChannelChanged: (ChannelExec?) -> Unit
    ): QuickExecResult {
        val quotedPath = shellQuote(REMOTE_SCRIPT_PATH)
        val channel = (session.openChannel("exec") as ChannelExec).apply {
            setCommand("rm -f $quotedPath && cat > $quotedPath && chmod 700 $quotedPath")
        }
        onChannelChanged(channel)
        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()
        try {
            val stdout = channel.inputStream
            val stderr = channel.errStream
            channel.connect(SSH_CHANNEL_TIMEOUT_MS)

            val stdoutReader = startDrainThread("glwarp-ssh-up-out", stdout, stdoutBuf, MAX_QUICK_OUTPUT_BYTES)
            val stderrReader = startDrainThread("glwarp-ssh-up-err", stderr, stderrBuf, MAX_QUICK_OUTPUT_BYTES)

            channel.outputStream.use { out ->
                out.write(scriptBytes)
                out.flush()
            }

            waitForChannelClose(channel, stdoutReader, stderrReader)
            return QuickExecResult(
                exitStatus = channel.exitStatus,
                stderrText = stderrBuf.toString(Charsets.UTF_8.name())
            )
        } finally {
            safeDisconnect(channel)
            onChannelChanged(null)
        }
    }

    private suspend fun execQuickCommand(
        session: Session,
        command: String,
        onChannelChanged: (ChannelExec?) -> Unit
    ): QuickExecResult {
        val channel = (session.openChannel("exec") as ChannelExec).apply {
            setCommand(command)
        }
        onChannelChanged(channel)
        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()
        try {
            val stdout = channel.inputStream
            val stderr = channel.errStream
            channel.connect(SSH_CHANNEL_TIMEOUT_MS)

            val stdoutReader = startDrainThread("glwarp-ssh-q-out", stdout, stdoutBuf, MAX_QUICK_OUTPUT_BYTES)
            val stderrReader = startDrainThread("glwarp-ssh-q-err", stderr, stderrBuf, MAX_QUICK_OUTPUT_BYTES)

            waitForChannelClose(channel, stdoutReader, stderrReader)
            return QuickExecResult(
                exitStatus = channel.exitStatus,
                stderrText = stderrBuf.toString(Charsets.UTF_8.name())
            )
        } finally {
            safeDisconnect(channel)
            onChannelChanged(null)
        }
    }

    private suspend fun cleanupRemoteScript(
        session: Session,
        onChannelChanged: (ChannelExec?) -> Unit
    ) {
        runCatching {
            execQuickCommand(session, "rm -f $REMOTE_SCRIPT_PATH", onChannelChanged)
        }
    }

    private suspend fun execStreamingCommand(
        session: Session,
        command: String,
        stdinBytes: ByteArray?,
        secrets: List<String>,
        cancelled: AtomicBoolean,
        onStepLine: (Int, Int, String) -> Unit,
        onLogLine: (String) -> Unit,
        onChannelChanged: (ChannelExec?) -> Unit
    ): StreamingExecResult {
        val channel = (session.openChannel("exec") as ChannelExec).apply {
            setCommand(command)
        }
        onChannelChanged(channel)
        val fullStdout = StringBuilder()
        val stderrTailLines = ArrayDeque<String>()
        try {
            val stdout = channel.inputStream
            val stderr = channel.errStream
            channel.connect(SSH_CHANNEL_TIMEOUT_MS)

            if (stdinBytes != null) {
                try {
                    channel.outputStream.use { out ->
                        out.write(stdinBytes)
                        out.flush()
                    }
                } finally {
                    stdinBytes.fill(0)
                }
            }

            val stdoutDone = AtomicBoolean(false)
            val stderrDone = AtomicBoolean(false)

            val stdoutThread = Thread({
                try {
                    stdout.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (!cancelled.get()) {
                            val line = reader.readLine() ?: break
                            if (cancelled.get()) break
                            fullStdout.append(line).append('\n')
                            parseStepLine(line)?.let { (step, total, text) ->
                                onStepLine(step, total, scrubSecrets(text, secrets))
                            }
                            onLogLine(scrubSecrets(line, secrets))
                        }
                    }
                } catch (_: IOException) {
                } finally {
                    stdoutDone.set(true)
                }
            }, "glwarp-ssh-upd-out").apply { isDaemon = true; start() }

            val stderrThread = Thread({
                try {
                    stderr.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (!cancelled.get()) {
                            val line = reader.readLine() ?: break
                            if (cancelled.get()) break
                            val scrubbed = scrubSecrets(line, secrets)
                            synchronized(stderrTailLines) {
                                if (stderrTailLines.size >= MAX_STDERR_TAIL_LINES) {
                                    stderrTailLines.removeFirst()
                                }
                                stderrTailLines.addLast(scrubbed)
                            }
                            onLogLine(scrubbed)
                        }
                    }
                } catch (_: IOException) {
                } finally {
                    stderrDone.set(true)
                }
            }, "glwarp-ssh-upd-err").apply { isDaemon = true; start() }

            while (!channel.isClosed || !stdoutDone.get() || !stderrDone.get()) {
                currentCoroutineContext().ensureActive()
                try {
                    Thread.sleep(CHANNEL_POLL_INTERVAL_MS)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw CancellationException("Операция прервана", ie)
                }
            }
            stdoutThread.join(1_000)
            stderrThread.join(1_000)

            val tailText = synchronized(stderrTailLines) { stderrTailLines.joinToString("\n") }
            return StreamingExecResult(
                exitStatus = channel.exitStatus,
                fullStdout = fullStdout.toString(),
                stderrTail = tailText
            )
        } finally {
            stdinBytes?.fill(0)
            safeDisconnect(channel)
            onChannelChanged(null)
        }
    }

    private suspend fun execInstallScript(
        session: Session,
        command: String,
        stdinBytes: ByteArray?,
        secrets: List<String>,
        cancelled: AtomicBoolean,
        onChannelChanged: (ChannelExec?) -> Unit
    ): StreamingExecResult {
        val channel = (session.openChannel("exec") as ChannelExec).apply {
            setCommand(command)
        }
        onChannelChanged(channel)
        val fullStdout = StringBuilder()
        val stderrTailLines = ArrayDeque<String>()
        try {
            val stdout = channel.inputStream
            val stderr = channel.errStream
            channel.connect(SSH_CHANNEL_TIMEOUT_MS)

            if (stdinBytes != null) {
                try {
                    channel.outputStream.use { out ->
                        out.write(stdinBytes)
                        out.flush()
                    }
                } finally {
                    stdinBytes.fill(0)
                }
            }

            val stdoutDone = AtomicBoolean(false)
            val stderrDone = AtomicBoolean(false)

            val stdoutThread = Thread({
                var inConfigBlock = false
                var inUriBlock = false
                var inApiBlock = false
                try {
                    stdout.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (!cancelled.get()) {
                            val line = reader.readLine() ?: break
                            if (cancelled.get()) break
                            fullStdout.append(line).append('\n')
                            val trimmed = line.trim()
                            when (trimmed) {
                                CONFIG_BEGIN_MARKER -> {
                                    inConfigBlock = true
                                    appendLog("Конфиг AWG 3.1 получен (скрыт из лога для безопасности)", cancelled)
                                    continue
                                }
                                CONFIG_END_MARKER -> {
                                    inConfigBlock = false
                                    continue
                                }
                                URI_BEGIN_MARKER -> {
                                    inUriBlock = true
                                    continue
                                }
                                URI_END_MARKER -> {
                                    inUriBlock = false
                                    continue
                                }
                                API_BEGIN_MARKER -> {
                                    inApiBlock = true
                                    appendLog("Данные API управления получены (скрыты из лога для безопасности)", cancelled)
                                    continue
                                }
                                API_END_MARKER -> {
                                    inApiBlock = false
                                    continue
                                }
                            }
                            if (inConfigBlock || inUriBlock || inApiBlock) continue

                            parseStepLine(line)?.let { (step, total, text) ->
                                val scrubbedStatus = scrubSecrets(text, secrets)
                                _state.update {
                                    if (cancelled.get()) {
                                        it
                                    } else {
                                        it.copy(
                                            currentStep = step,
                                            totalSteps = total,
                                            statusText = scrubbedStatus
                                        )
                                    }
                                }
                            }
                            appendLog(scrubSecrets(line, secrets), cancelled)
                        }
                    }
                } catch (_: IOException) {
                    // Канал мог быть закрыт при отмене.
                } finally {
                    stdoutDone.set(true)
                }
            }, "glwarp-ssh-install-out").apply { isDaemon = true; start() }

            val stderrThread = Thread({
                try {
                    stderr.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (!cancelled.get()) {
                            val line = reader.readLine() ?: break
                            if (cancelled.get()) break
                            val scrubbed = scrubSecrets(line, secrets)
                            synchronized(stderrTailLines) {
                                if (stderrTailLines.size >= MAX_STDERR_TAIL_LINES) {
                                    stderrTailLines.removeFirst()
                                }
                                stderrTailLines.addLast(scrubbed)
                            }
                            appendLog(scrubbed, cancelled)
                        }
                    }
                } catch (_: IOException) {
                    // Канал мог быть закрыт при отмене.
                } finally {
                    stderrDone.set(true)
                }
            }, "glwarp-ssh-install-err").apply { isDaemon = true; start() }

            while (!channel.isClosed || !stdoutDone.get() || !stderrDone.get()) {
                currentCoroutineContext().ensureActive()
                try {
                    Thread.sleep(CHANNEL_POLL_INTERVAL_MS)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw CancellationException("Операция прервана", ie)
                }
            }
            stdoutThread.join(1_000)
            stderrThread.join(1_000)

            val tailText = synchronized(stderrTailLines) { stderrTailLines.joinToString("\n") }
            return StreamingExecResult(
                exitStatus = channel.exitStatus,
                fullStdout = fullStdout.toString(),
                stderrTail = tailText
            )
        } finally {
            stdinBytes?.fill(0)
            safeDisconnect(channel)
            onChannelChanged(null)
        }
    }

    private fun startDrainThread(
        name: String,
        stream: InputStream,
        target: ByteArrayOutputStream,
        maxBytes: Int
    ): Thread = Thread({
        val buf = ByteArray(1024)
        try {
            while (true) {
                val read = stream.read(buf)
                if (read < 0) break
                if (read > 0 && target.size() < maxBytes) {
                    val allowed = minOf(read, maxBytes - target.size())
                    target.write(buf, 0, allowed)
                }
            }
        } catch (_: IOException) {
            // Поток закрыт.
        }
    }, name).apply { isDaemon = true; start() }

    private suspend fun waitForChannelClose(
        channel: ChannelExec,
        stdoutThread: Thread,
        stderrThread: Thread
    ) {
        while (!channel.isClosed || stdoutThread.isAlive || stderrThread.isAlive) {
            currentCoroutineContext().ensureActive()
            try {
                Thread.sleep(CHANNEL_POLL_INTERVAL_MS)
            } catch (ie: InterruptedException) {
                Thread.currentThread().interrupt()
                throw CancellationException("Операция прервана", ie)
            }
        }
    }

    private fun safeDisconnect(channel: ChannelExec?) {
        runCatching {
            if (channel != null && channel.isConnected) {
                channel.disconnect()
            }
        }
    }

    private fun safeDisconnect(session: Session?) {
        runCatching {
            if (session != null && session.isConnected) {
                session.disconnect()
            }
        }
    }

    private class PasswordUserInfo(
        private val sshPassword: String
    ) : UserInfo, UIKeyboardInteractive {
        override fun getPassphrase(): String? = null
        override fun getPassword(): String = sshPassword
        override fun promptPassword(message: String?): Boolean = true
        override fun promptPassphrase(message: String?): Boolean = false
        override fun promptYesNo(message: String?): Boolean = true
        override fun showMessage(message: String?) = Unit

        override fun promptKeyboardInteractive(
            destination: String?,
            name: String?,
            instruction: String?,
            prompt: Array<out String>?,
            echo: BooleanArray?
        ): Array<String>? {
            if (prompt.isNullOrEmpty()) return emptyArray()
            return Array(prompt.size) { idx ->
                val text = prompt[idx].orEmpty()
                val isHidden = echo?.getOrNull(idx) == false
                val looksLikePassword = text.contains("password", ignoreCase = true) ||
                    text.contains("пароль", ignoreCase = true)
                if (isHidden || looksLikePassword) sshPassword else ""
            }
        }
    }

    companion object {
        const val CONFIG_BEGIN_MARKER = "---GLWARP-CONFIG-BEGIN---"
        const val CONFIG_END_MARKER = "---GLWARP-CONFIG-END---"
        const val URI_BEGIN_MARKER = "---GLWARP-URI-BEGIN---"
        const val URI_END_MARKER = "---GLWARP-URI-END---"
        const val API_BEGIN_MARKER = "---GLWARP-API-BEGIN---"
        const val API_END_MARKER = "---GLWARP-API-END---"
        const val DEFAULT_INSTALL_SCRIPT_URL =
            "https://raw.githubusercontent.com/skywhyzer/GLWARP/master/scripts/install-awg31.sh"

        private const val BUNDLED_INSTALL_SCRIPT_ASSET = "install-awg31.sh"
        private const val REMOTE_SCRIPT_PATH = "/tmp/glwarp-install-awg31.sh"

        private fun createAssetScriptLoader(appContext: Context): () -> ByteArray? = {
            runCatching {
                appContext.assets.open(BUNDLED_INSTALL_SCRIPT_ASSET).use { it.readBytes() }
            }.getOrNull()
        }
        private const val SSH_CONNECT_TIMEOUT_MS = 20_000
        private const val SSH_CHANNEL_TIMEOUT_MS = 15_000
        private const val SERVER_ALIVE_INTERVAL_MS = 15_000
        private const val SERVER_ALIVE_COUNT_MAX = 4
        private const val CHANNEL_POLL_INTERVAL_MS = 50L
        private const val MAX_LOG_LINES = 300
        private const val MAX_STDERR_TAIL_LINES = 8
        private const val MAX_QUICK_OUTPUT_BYTES = 16 * 1024

        private val STEP_LINE_REGEX = Regex("""^\[GLWARP-STEP\s+(\d+)/(\d+)]\s*(.+)$""")
        private val CUSTOM_SNI_DOMAIN_REGEX =
            Regex("""^(?=.{1,253}$)(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\.)+[A-Za-z0-9-]{2,63}$""")
        private val FORBIDDEN_HOST_CHARS = setOf(
            ';', '&', '|', '$', '`', '\'', '"', '(', ')', '<', '>', '\\', '/', '*', '?'
        )
        private val SAFE_FILENAME_CHARS_REGEX = Regex("""[^A-Za-z0-9._-]+""")

        fun extractConfigFromOutput(rawOutput: String): String {
            val extracted = extractBetweenMarkers(
                rawOutput = rawOutput,
                beginMarker = CONFIG_BEGIN_MARKER,
                endMarker = CONFIG_END_MARKER
            ) ?: throw IllegalStateException(
                "В ответе сервера не найден блок клиентского конфига AWG 3.1."
            )
            if (extracted.isBlank()) {
                throw IllegalStateException("Сервер вернул пустой клиентский конфиг AWG 3.1.")
            }
            return extracted
        }

        fun extractUriFromOutput(rawOutput: String): String? =
            extractBetweenMarkers(
                rawOutput = rawOutput,
                beginMarker = URI_BEGIN_MARKER,
                endMarker = URI_END_MARKER
            )?.takeIf { it.isNotBlank() }

        fun extractApiCredentialsFromOutput(rawOutput: String): SelfHostedServerConfig? {
            val raw = extractBetweenMarkers(
                rawOutput = rawOutput,
                beginMarker = API_BEGIN_MARKER,
                endMarker = API_END_MARKER
            )?.takeIf { it.isNotBlank() } ?: return null
            return try {
                val obj = JSONObject(raw)
                val apiBaseUrl = if (obj.has("api_base_url") && !obj.isNull("api_base_url")) {
                    obj.optString("api_base_url", "").trim()
                } else {
                    ""
                }
                val apiToken = if (obj.has("api_token") && !obj.isNull("api_token")) {
                    obj.optString("api_token", "").trim()
                } else {
                    ""
                }
                val certSha256 = if (obj.has("cert_sha256") && !obj.isNull("cert_sha256")) {
                    obj.optString("cert_sha256", "").trim()
                } else {
                    ""
                }
                if (apiBaseUrl.isBlank() || apiToken.isBlank()) {
                    null
                } else {
                    SelfHostedServerConfig(
                        apiBaseUrl = apiBaseUrl,
                        apiToken = apiToken,
                        certSha256Pin = certSha256
                    )
                }
            } catch (_: Exception) {
                null
            }
        }

        fun scrubSecrets(line: String, secrets: Collection<String>): String {
            if (line.isEmpty() || secrets.isEmpty()) return line
            var result = line
            val sortedSecrets = secrets
                .filter { it.isNotEmpty() }
                .distinct()
                .sortedByDescending { it.length }
            for (secret in sortedSecrets) {
                if (result.contains(secret)) {
                    result = result.replace(secret, "***")
                }
            }
            return result
        }

        fun parseStepLine(line: String): Triple<Int, Int, String>? {
            val match = STEP_LINE_REGEX.matchEntire(line.trim()) ?: return null
            val step = match.groupValues[1].toIntOrNull() ?: return null
            val total = match.groupValues[2].toIntOrNull() ?: return null
            val text = match.groupValues[3].trim()
            if (total <= 0 || step < 0 || text.isEmpty()) return null
            return Triple(step, total, text)
        }

        fun applyClientMaskAndBuildProfile(
            rawServerClientConf: String,
            maskOption: VpsMaskOption,
            customSniDomain: String?,
            hostLabel: String,
            profileName: String?
        ): GeneratedConfig {
            val normalizedConf = normalizeLineEndings(rawServerClientConf).trim()
            val (finalConf, usedSni) = when (maskOption) {
                VpsMaskOption.QUIC -> {
                    val sni = customSniDomain?.trim()?.takeIf { it.isNotBlank() }
                        ?: ConfigGenerator.neutralRuDomains.random()
                    val padTo = QuicMaskGenerator.safePadToForConfig(normalizedConf)
                    val i1Line = QuicMaskGenerator.generateI1Line(sni, padTo = padTo)
                    AwgConfigSanitizer.replaceOrAddI1Line(normalizedConf, i1Line) to sni
                }
                VpsMaskOption.STUN -> {
                    val cleaned = AwgConfigSanitizer.removeExtraIPackets(normalizedConf)
                    val i1Line = ProtocolMaskGenerator.generateStunI1Line()
                    AwgConfigSanitizer.replaceOrAddI1Line(cleaned, i1Line) to null
                }
                VpsMaskOption.DNS -> {
                    val cleaned = AwgConfigSanitizer.removeExtraIPackets(normalizedConf)
                    val i1Line = ProtocolMaskGenerator.generateDnsI1Line()
                    AwgConfigSanitizer.replaceOrAddI1Line(cleaned, i1Line) to null
                }
                VpsMaskOption.NONE -> normalizedConf to null
            }

            AwgConfigValidator.validateOrThrow(finalConf)
            Config.parse(BufferedReader(StringReader(finalConf)))

            val target = when (maskOption) {
                VpsMaskOption.QUIC -> GeneratorTarget.AWG_V2
                VpsMaskOption.STUN -> GeneratorTarget.AWG_V5
                VpsMaskOption.DNS -> GeneratorTarget.AWG_V6
                VpsMaskOption.NONE -> GeneratorTarget.IMPORTED
            }

            val endpoint = AwgConfigSanitizer.extractEndpoint(finalConf)
            val port = AwgConfigSanitizer.extractEndpointPort(finalConf)
            val cleanHost = hostLabel.trim()
                .ifEmpty { endpoint.substringBeforeLast(':').trim().ifEmpty { "vps" } }
            val safeHostForFile = cleanHost
                .replace(SAFE_FILENAME_CHARS_REGEX, "_")
                .trim('_')
                .ifEmpty { "vps" }
            val safeFileName = if (port != null) {
                "VPS_${safeHostForFile}_${port}.conf"
            } else {
                "VPS_${safeHostForFile}.conf"
            }

            val summaryEndpoint = endpoint.ifEmpty { cleanHost }
            return GeneratedConfig(
                id = UUID.randomUUID().toString(),
                fileName = safeFileName,
                content = finalConf.trim(),
                target = target,
                createdAtMillis = System.currentTimeMillis(),
                summary = "Свой сервер • AWG 3.1 • $summaryEndpoint",
                usedSniDomain = usedSni,
                provider = VpnProvider.SELF_HOSTED,
                serverName = cleanHost,
                customTitle = profileName?.trim()?.takeIf { it.isNotBlank() }
            )
        }

        fun buildManualInstallCommand(udpPort: Int? = 443): String =
            "curl -fsSL $DEFAULT_INSTALL_SCRIPT_URL | sudo bash -s -- --port ${udpPort?.toString() ?: "random"}"

        internal fun buildInstallCommand(
            runnerPrefix: String,
            portArg: String,
            endpointHost: String,
            sshPort: Int,
            enableAiProxy: Boolean = false,
            aiProxyCountry: String = DEFAULT_AI_PROXY_COUNTRY
        ): String {
            val baseArgs = "--non-interactive --port $portArg --endpoint ${shellQuote(endpointHost)}"
            val safeCountry = aiProxyCountry.trim().uppercase().takeIf { it.matches(Regex("^[A-Z]{2}$")) }
                ?: DEFAULT_AI_PROXY_COUNTRY
            val aiProxyPart = if (enableAiProxy) {
                "grep -q -- '--enable-ai-proxy' $REMOTE_SCRIPT_PATH 2>/dev/null && extra_args=\"\$extra_args --enable-ai-proxy --ai-proxy-country $safeCountry\"; "
            } else {
                ""
            }
            val sshPortPrefix =
                "extra_args=''; grep -q -- '--ssh-port' $REMOTE_SCRIPT_PATH 2>/dev/null && extra_args='--ssh-port $sshPort'; $aiProxyPart"
            return "${sshPortPrefix}${runnerPrefix}bash $REMOTE_SCRIPT_PATH $baseArgs \$extra_args; rc=\$?; rm -f $REMOTE_SCRIPT_PATH; exit \$rc"
        }

        internal fun buildUpdateApiOnlyCommand(
            runnerPrefix: String
        ): String =
            "${runnerPrefix}bash $REMOTE_SCRIPT_PATH --non-interactive --update-api-only; rc=\$?; rm -f $REMOTE_SCRIPT_PATH; exit \$rc"

        internal fun buildRemoteDownloadCommand(
            scriptUrl: String = DEFAULT_INSTALL_SCRIPT_URL
        ): String {
            val quotedUrl = shellQuote(scriptUrl.trim())
            val quotedPath = shellQuote(REMOTE_SCRIPT_PATH)
            return "rm -f $quotedPath && " +
                "if command -v curl >/dev/null 2>&1; then " +
                "curl -fsSL $quotedUrl -o $quotedPath; " +
                "elif command -v wget >/dev/null 2>&1; then " +
                "wget -qO $quotedPath $quotedUrl; " +
                "else " +
                "echo 'Не найдены curl или wget' >&2; exit 1; " +
                "fi && chmod 700 $quotedPath"
        }

        internal fun shellQuote(value: String): String =
            "'${value.replace("'", "'\"'\"'")}'"

        private fun normalizeLineEndings(text: String): String =
            text.replace("\r\n", "\n").replace("\r", "\n")

        private fun extractBetweenMarkers(
            rawOutput: String,
            beginMarker: String,
            endMarker: String
        ): String? {
            val lines = normalizeLineEndings(rawOutput).split('\n')
            val beginIdx = lines.indexOfFirst { it.trim() == beginMarker }
            if (beginIdx < 0) return null
            val endIdx = (beginIdx + 1 until lines.size)
                .firstOrNull { lines[it].trim() == endMarker }
                ?: return null
            return lines.subList(beginIdx + 1, endIdx)
                .joinToString("\n")
                .trim()
        }

        private fun formatEndpointHost(host: String): String {
            val unbracketed = host.removePrefix("[").removeSuffix("]")
            return if (unbracketed.contains(':')) "[$unbracketed]" else unbracketed
        }

        private fun validateRequest(request: VpsDeployRequest): String? {
            val host = request.host.trim()
            if (host.isEmpty()) {
                return "Укажите IP-адрес или домен сервера."
            }
            if (host.startsWith("-") ||
                host.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F || it in FORBIDDEN_HOST_CHARS }
            ) {
                return "Некорректный адрес сервера: уберите пробелы и недопустимые символы."
            }
            if (request.sshPort !in 1..65535) {
                return "SSH-порт должен быть в диапазоне 1–65535."
            }
            val username = request.username.trim()
            if (username.isEmpty()) {
                return "Укажите имя пользователя SSH."
            }
            if (username.startsWith("-") ||
                username.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F || it in FORBIDDEN_HOST_CHARS }
            ) {
                return "Некорректное имя пользователя SSH: уберите пробелы и недопустимые символы."
            }
            when (request.authMethod) {
                VpsAuthMethod.PASSWORD -> {
                    if (request.password.isEmpty()) {
                        return "Введите пароль SSH."
                    }
                }
                VpsAuthMethod.SSH_KEY -> {
                    if (request.privateKeyPem.isBlank()) {
                        return "Вставьте приватный SSH-ключ."
                    }
                }
            }
            if (request.udpPort != null && request.udpPort !in 1..65535) {
                return "UDP-порт сервера должен быть в диапазоне 1–65535 или случайным."
            }
            val customSni = request.customSniDomain.trim()
            if (customSni.isNotEmpty() && !CUSTOM_SNI_DOMAIN_REGEX.matches(customSni)) {
                return "Некорректный SNI-домен: используйте только латинские буквы, цифры, точки и дефис."
            }
            return null
        }

        private fun mapDeployError(error: Throwable, authMethod: VpsAuthMethod): String {
            val rawMessage = error.message.orEmpty()
            val lower = rawMessage.lowercase()
            return when {
                error is UnknownHostException || lower.contains("unknownhostexception") ->
                    "Хост не найден. Проверьте IP-адрес или домен сервера."
                error is SocketTimeoutException || lower.contains("timeout") || lower.contains("timed out") ->
                    "Таймаут подключения к серверу. Проверьте адрес, SSH-порт и доступность VPS."
                error is ConnectException || lower.contains("connection refused") ->
                    "Сервер отклонил подключение. Проверьте SSH-порт и работу службы sshd."
                error is NoRouteToHostException || lower.contains("network is unreachable") ->
                    "Нет маршрута до сервера. Проверьте интернет-соединение."
                error is JSchException && (
                    lower.contains("auth fail") ||
                        lower.contains("auth cancel") ||
                        lower.contains("exhausted available authentication methods")
                    ) -> when (authMethod) {
                    VpsAuthMethod.PASSWORD -> "Неверный логин или пароль SSH."
                    VpsAuthMethod.SSH_KEY -> "Сервер отклонил SSH-ключ. Проверьте ключ, пользователя и права."
                }
                error is JSchException && (
                    lower.contains("invalid privatekey") ||
                        lower.contains("userauth fail") ||
                        lower.contains("decrypt")
                    ) -> "Не удалось прочитать SSH-ключ. Проверьте формат PEM/OpenSSH и passphrase."
                error is JSchException && lower.contains("connection reset") ->
                    "Соединение с сервером было разорвано."
                error is IllegalStateException || error is IllegalArgumentException ->
                    rawMessage.ifBlank { "Не удалось обработать конфигурацию сервера." }
                error is IOException ->
                    "Ошибка сетевого обмена с сервером: ${rawMessage.ifBlank { "соединение прервано" }}"
                else ->
                    rawMessage.ifBlank { "Неизвестная ошибка развёртывания VPS." }
            }
        }
    }
}

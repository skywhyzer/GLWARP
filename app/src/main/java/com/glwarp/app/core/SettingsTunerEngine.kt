package com.glwarp.app.core

import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.CarrierHint
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.NetworkIdentity
import com.glwarp.app.model.SavedNetworkRecipe
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.TunerGoal
import com.glwarp.app.model.TunerMode
import com.glwarp.app.model.TunerPhase
import com.glwarp.app.model.TunerRecipe
import com.glwarp.app.model.TunerStepLog
import com.glwarp.app.model.TunerStepStatus
import com.glwarp.app.model.TunerUiState
import com.glwarp.app.model.TunerWinner
import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.model.WarpScanResult
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.resolveSniDomain
import com.glwarp.app.vpn.AwgConfigSanitizer
import java.util.Locale

/**
 * Adaptive multi-strategy VPN settings tuner that checks the current profile first (Step 0),
 * probes a quality-first ladder of AWG/WARP recipes, branches on observed symptoms (no handshake vs.
 * MTU/16KB stall vs. Telegram block), ranks working candidates, and remembers the winning recipe.
 */
class SettingsTunerEngine(
    private val configGenerator: ConfigGenerator,
    private val clock: () -> Long = System::currentTimeMillis
) {

    interface Environment {
        suspend fun runWhitelistPreflight(): DiagnosticsEngine.WhitelistProbeResult
        suspend fun fetchCredentials(): WarpCredentials
        fun getEndpointMemory(bucket: NetworkBucket): EndpointMemorySnapshot
        fun recordEndpointSuccess(endpoint: String, latencyMs: Long?, bucket: NetworkBucket)
        fun recordEndpointFailure(endpoint: String, bucket: NetworkBucket)
        fun recordSniSuccess(sni: String, bucket: NetworkBucket)
        fun recordSniFailure(sni: String, bucket: NetworkBucket)
        suspend fun disconnectVpn()
        suspend fun connectVpn(
            config: GeneratedConfig,
            splitMode: AppSplitMode,
            splitPackages: Set<String>
        ): Result<Unit>
        suspend fun awaitHandshake(timeoutMs: Long): Boolean
        suspend fun verifyTunnelTraffic(requireTelegram: Boolean): DiagnosticsEngine.TunnelTrafficCheckResult
        suspend fun saveConfigToHistory(config: GeneratedConfig)
        fun selectConfigId(configId: String)
        fun saveNetworkRecipe(recipe: SavedNetworkRecipe)
        val supportsEndpointPreflightScan: Boolean
            get() = false
        suspend fun runEndpointPreflightScan(
            credentials: WarpCredentials,
            baseSettings: GeneratorSettings,
            bucket: NetworkBucket
        ): List<WarpScanResult> = emptyList()
    }

    suspend fun run(
        env: Environment,
        identity: NetworkIdentity,
        baseSettings: GeneratorSettings,
        goal: TunerGoal,
        mode: TunerMode,
        savedRecipe: SavedNetworkRecipe?,
        existingCredentials: WarpCredentials?,
        ignoreWhitelist: Boolean,
        currentConfig: GeneratedConfig? = null,
        onState: (TunerUiState) -> Unit
    ): TunerUiState {
        val ladder = buildStrategyLadder(
            identity = identity,
            savedRecipe = savedRecipe
        )
        val initialLogs = buildList {
            if (currentConfig != null) {
                add(
                    TunerStepLog(
                        id = CURRENT_PROFILE_STEP_ID,
                        title = "Проверка текущего профиля",
                        subtitle = currentConfig.fileName,
                        status = TunerStepStatus.PENDING
                    )
                )
            }
            ladder.forEach { recipe ->
                add(
                    TunerStepLog(
                        id = recipe.id,
                        title = recipe.name,
                        subtitle = formatRecipeSubtitle(recipe),
                        status = TunerStepStatus.PENDING
                    )
                )
            }
        }.toMutableList()

        val totalSteps = initialLogs.size
        var state = TunerUiState(
            phase = TunerPhase.PREFLIGHT,
            networkIdentity = identity,
            selectedGoal = goal,
            selectedMode = mode,
            savedRecipeForNetwork = savedRecipe,
            currentStepIndex = 0,
            totalPlannedSteps = totalSteps,
            statusMessage = "Проверка сети и режима белых списков…",
            steps = initialLogs.toList()
        )
        onState(state)

        fun emitState(updated: TunerUiState) {
            state = updated
            onState(updated)
        }

        fun updateStep(stepId: String, transform: (TunerStepLog) -> TunerStepLog) {
            val idx = initialLogs.indexOfFirst { it.id == stepId }
            if (idx >= 0) {
                initialLogs[idx] = transform(initialLogs[idx])
                emitState(state.copy(steps = initialLogs.toList()))
            }
        }

        fun insertAfterStep(afterId: String, newLog: TunerStepLog) {
            val existingIdx = initialLogs.indexOfFirst { it.id == newLog.id }
            if (existingIdx >= 0) {
                initialLogs[existingIdx] = newLog
            } else {
                val afterIdx = initialLogs.indexOfFirst { it.id == afterId }
                if (afterIdx >= 0) {
                    initialLogs.add(afterIdx + 1, newLog)
                } else {
                    initialLogs.add(newLog)
                }
            }
            emitState(state.copy(steps = initialLogs.toList()))
        }

        // Disconnect any running VPN before preflight so probes hit the raw operator network.
        env.disconnectVpn()

        if (!ignoreWhitelist) {
            val whitelist = env.runWhitelistPreflight()
            if (whitelist.suspected) {
                val blockedState = state.copy(
                    phase = TunerPhase.WHITELIST_BLOCKED,
                    whitelistSuspected = true,
                    statusMessage = "Обнаружен режим белых списков (БС)",
                    errorMessage = whitelist.detail
                )
                onState(blockedState)
                return blockedState
            }
        }

        emitState(
            state.copy(
                phase = TunerPhase.RUNNING,
                statusMessage = "Подготовка к проверке…"
            )
        )

        // In INCLUDE mode, the app itself is excluded from VPN unless we probe with ALL first.
        val probeSplitMode = if (baseSettings.appSplitMode == AppSplitMode.INCLUDE) {
            AppSplitMode.ALL
        } else {
            baseSettings.appSplitMode
        }
        val probeSplitPackages = if (baseSettings.appSplitMode == AppSplitMode.INCLUDE) {
            emptySet()
        } else {
            baseSettings.splitAppPackages
        }

        val triedEndpoints = LinkedHashSet<String>()
        val failedSnis = LinkedHashSet<String>()
        val winners = mutableListOf<TunerWinner>()
        var partialFallback: TunerWinner? = null
        var lastConnectedConfigId: String? = null
        var stepCounter = 0

        suspend fun attemptConnectAndVerify(
            config: GeneratedConfig,
            handshakeTimeoutMs: Long,
            requireTelegram: Boolean
        ): ProbeOutcome {
            val endpoint = config.extractEndpoint().orEmpty()
            val sni = config.resolveSniDomain()
            if (endpoint.isNotBlank()) triedEndpoints.add(endpoint)

            val connectResult = env.connectVpn(config, probeSplitMode, probeSplitPackages)
            if (connectResult.isFailure) {
                if (endpoint.isNotBlank()) env.recordEndpointFailure(endpoint, identity.bucket)
                return ProbeOutcome(
                    connected = false,
                    handshakeOk = false,
                    traffic = null,
                    connectError = connectResult.exceptionOrNull()?.localizedMessage ?: "Ошибка запуска туннеля"
                )
            }
            lastConnectedConfigId = config.id

            val handshakeOk = env.awaitHandshake(handshakeTimeoutMs)
            if (!handshakeOk) {
                if (endpoint.isNotBlank()) env.recordEndpointFailure(endpoint, identity.bucket)
                if (!sni.isNullOrBlank()) {
                    failedSnis.add(sni)
                    env.recordSniFailure(sni, identity.bucket)
                }
                return ProbeOutcome(
                    connected = true,
                    handshakeOk = false,
                    traffic = null
                )
            }

            val traffic = env.verifyTunnelTraffic(requireTelegram)
            if (traffic.matchesGoal(goal)) {
                if (endpoint.isNotBlank()) {
                    env.recordEndpointSuccess(endpoint, traffic.latencyMs.takeIf { it > 0L }, identity.bucket)
                }
                if (!sni.isNullOrBlank()) {
                    env.recordSniSuccess(sni, identity.bucket)
                }
            } else {
                if (!traffic.httpsOk && endpoint.isNotBlank()) {
                    env.recordEndpointFailure(endpoint, identity.bucket)
                }
                if (!sni.isNullOrBlank() && (!traffic.payload48kOk || !traffic.telegramOk)) {
                    failedSnis.add(sni)
                    env.recordSniFailure(sni, identity.bucket)
                }
            }

            return ProbeOutcome(
                connected = true,
                handshakeOk = true,
                traffic = traffic
            )
        }

        fun toWinner(
            recipe: TunerRecipe,
            config: GeneratedConfig,
            traffic: DiagnosticsEngine.TunnelTrafficCheckResult,
            isCurrentProfile: Boolean = false
        ): TunerWinner = TunerWinner(
            recipe = recipe,
            config = config,
            endpoint = config.extractEndpoint().orEmpty(),
            sni = config.resolveSniDomain(),
            latencyMs = traffic.latencyMs,
            speedKbps = traffic.speedKbps,
            exitColo = traffic.exitColo,
            isCurrentProfile = isCurrentProfile
        )

        // Step 0: Check existing active/selected profile before trying alternatives.
        if (currentConfig != null) {
            stepCounter++
            emitState(
                state.copy(
                    currentStepIndex = stepCounter,
                    statusMessage = "Проверка текущего профиля: ${currentConfig.fileName}"
                )
            )
            updateStep(CURRENT_PROFILE_STEP_ID) {
                it.copy(
                    status = TunerStepStatus.RUNNING,
                    detail = "Проверка текущего профиля…"
                )
            }
            val currentRecipe = buildRecipeForExistingConfig(currentConfig, baseSettings)
            val currentOutcome = attemptConnectAndVerify(
                config = currentConfig,
                handshakeTimeoutMs = HANDSHAKE_TIMEOUT_MS,
                requireTelegram = goal == TunerGoal.TELEGRAM_AND_WEB
            )
            val currentTraffic = currentOutcome.traffic
            if (currentOutcome.handshakeOk && currentTraffic != null && currentTraffic.matchesGoal(goal)) {
                val currentWinner = toWinner(
                    recipe = currentRecipe,
                    config = currentConfig,
                    traffic = currentTraffic,
                    isCurrentProfile = true
                )
                winners.add(currentWinner)
                updateStep(CURRENT_PROFILE_STEP_ID) {
                    it.copy(
                        status = TunerStepStatus.SUCCESS,
                        handshakeOk = true,
                        payload48kOk = currentTraffic.payload48kOk,
                        telegramOk = if (goal == TunerGoal.TELEGRAM_AND_WEB) currentTraffic.telegramOk else null,
                        latencyMs = currentTraffic.latencyMs.takeIf { ms -> ms > 0L },
                        speedKbps = currentTraffic.speedKbps.takeIf { kbps -> kbps > 0 },
                        detail = buildSuccessDetail(currentWinner, goal)
                    )
                }

                if (mode == TunerMode.FAST) {
                    if (baseSettings.appSplitMode == AppSplitMode.INCLUDE) {
                        env.connectVpn(
                            config = currentConfig,
                            splitMode = baseSettings.appSplitMode,
                            splitPackages = baseSettings.splitAppPackages
                        )
                    }
                    val alreadyWorkingState = state.copy(
                        phase = TunerPhase.COMPLETED,
                        statusMessage = "Текущий профиль уже работает — замена не требуется",
                        winner = currentWinner,
                        workingCandidates = listOf(currentWinner),
                        currentProfileAlreadyWorking = true,
                        partialFallback = null,
                        errorMessage = null
                    )
                    onState(alreadyWorkingState)
                    return alreadyWorkingState
                }
            } else {
                if (currentOutcome.handshakeOk && currentTraffic != null && currentTraffic.httpsOk && currentTraffic.payload48kOk) {
                    partialFallback = toWinner(currentRecipe, currentConfig, currentTraffic, isCurrentProfile = true)
                }
                val failDetail = when {
                    !currentOutcome.handshakeOk ->
                        currentOutcome.connectError ?: "Нет Handshake — ищем рабочий рецепт"
                    currentTraffic?.payload48kOk == false ->
                        "Handshake есть, но 128 КБ поток застрял — подбираем оптимальный профиль"
                    else ->
                        "Интернет есть, но Telegram не ответил — ищем профиль с доступом к Telegram"
                }
                updateStep(CURRENT_PROFILE_STEP_ID) {
                    it.copy(
                        status = if (currentTraffic?.payload48kOk == true) TunerStepStatus.PARTIAL else TunerStepStatus.FAILED,
                        handshakeOk = currentOutcome.handshakeOk,
                        payload48kOk = currentTraffic?.payload48kOk,
                        telegramOk = if (goal == TunerGoal.TELEGRAM_AND_WEB) currentTraffic?.telegramOk else null,
                        detail = failDetail
                    )
                }
            }
        }

        val credentials = existingCredentials ?: env.fetchCredentials()

        if (env.supportsEndpointPreflightScan && baseSettings.customEndpoint.isBlank()) {
            val preflightStepId = WARP_PREFLIGHT_SCAN_STEP_ID
            val preflightLog = TunerStepLog(
                id = preflightStepId,
                title = "Быстрый скан WARP-узлов",
                subtitle = "Поиск живых IP:Port для ускорения подбора",
                status = TunerStepStatus.RUNNING,
                detail = "UDP-проверка эндпоинтов…"
            )
            if (currentConfig != null) {
                insertAfterStep(CURRENT_PROFILE_STEP_ID, preflightLog)
            } else {
                initialLogs.add(0, preflightLog)
                emitState(state.copy(steps = initialLogs.toList()))
            }
            emitState(
                state.copy(
                    statusMessage = "Быстрый скан WARP-узлов…"
                )
            )
            env.disconnectVpn()
            val scannedHits = runCatching {
                env.runEndpointPreflightScan(
                    credentials = credentials,
                    baseSettings = baseSettings,
                    bucket = identity.bucket
                )
            }.getOrDefault(emptyList())

            if (scannedHits.isNotEmpty()) {
                val topHits = scannedHits.take(PREFLIGHT_MAX_RECORDED_ENDPOINTS)
                // Record in reverse order so the fastest endpoint gets the freshest timestamp.
                topHits.asReversed().forEach { hit ->
                    env.recordEndpointSuccess(hit.endpoint, hit.avgRttMs, identity.bucket)
                }
                val best = topHits.first()
                updateStep(preflightStepId) {
                    it.copy(
                        status = TunerStepStatus.SUCCESS,
                        latencyMs = best.avgRttMs,
                        detail = "Найдено ${topHits.size} живых IP • лучший ${best.endpoint} (${best.avgRttMs} мс)"
                    )
                }
            } else {
                updateStep(preflightStepId) {
                    it.copy(
                        status = TunerStepStatus.SKIPPED,
                        detail = "Живые IP не ответили за префлайт — пробуем стандартный пул"
                    )
                }
            }
        }

        fun shouldStopSearch(): Boolean =
            (mode == TunerMode.FAST && winners.any { !it.isCurrentProfile }) ||
                winners.size >= DEEP_MODE_MAX_WINNERS

        for (recipe in ladder) {
            stepCounter++
            emitState(
                state.copy(
                    currentStepIndex = stepCounter,
                    totalPlannedSteps = totalSteps,
                    statusMessage = "Шаг $stepCounter/$totalSteps: ${recipe.name}"
                )
            )
            updateStep(recipe.id) {
                it.copy(
                    status = TunerStepStatus.RUNNING,
                    detail = "Подключение…"
                )
            }

            var candidateConfig = buildCandidateConfig(
                recipe = recipe,
                baseSettings = baseSettings,
                creds = credentials,
                memory = env.getEndpointMemory(identity.bucket),
                triedEndpoints = triedEndpoints,
                failedSnis = failedSnis
            )

            var outcome = attemptConnectAndVerify(
                config = candidateConfig,
                handshakeTimeoutMs = HANDSHAKE_TIMEOUT_MS,
                requireTelegram = goal == TunerGoal.TELEGRAM_AND_WEB
            )

            // Branch A: No Handshake -> 1 resilient port retry when enabled for this strategy.
            if (!outcome.handshakeOk && recipe.allowPortRetry) {
                val memory = env.getEndpointMemory(identity.bucket)
                val retrySettings = recipe.toGeneratorSettings(baseSettings)
                val altEndpoint = if (retrySettings.server == ServerOption.DEFAULT && retrySettings.customEndpoint.isBlank()) {
                    configGenerator.generateResilientEndpoint(
                        settings = retrySettings,
                        endpointMemory = memory,
                        excludeEndpoints = triedEndpoints
                    )
                } else {
                    configGenerator.generateEndpoint(
                        settings = retrySettings,
                        endpointMemory = memory,
                        excludeEndpoints = triedEndpoints
                    )
                }
                if (altEndpoint != null && altEndpoint.isNotBlank() && altEndpoint !in triedEndpoints) {
                    updateStep(recipe.id) {
                        it.copy(detail = "Нет Handshake — повтор на порту $altEndpoint…")
                    }
                    candidateConfig = configGenerator.replaceEndpoint(candidateConfig, altEndpoint)
                    outcome = attemptConnectAndVerify(
                        config = candidateConfig,
                        handshakeTimeoutMs = PORT_RETRY_HANDSHAKE_TIMEOUT_MS,
                        requireTelegram = goal == TunerGoal.TELEGRAM_AND_WEB
                    )
                }
            }

            if (!outcome.handshakeOk) {
                val reason = outcome.connectError ?: "Нет Handshake (порт или обфускация заблокированы)"
                updateStep(recipe.id) {
                    it.copy(
                        status = TunerStepStatus.FAILED,
                        handshakeOk = false,
                        detail = reason
                    )
                }
                continue
            }

            val traffic = outcome.traffic!!
            if (traffic.matchesGoal(goal)) {
                val winner = toWinner(recipe, candidateConfig, traffic)
                winners.add(winner)
                updateStep(recipe.id) {
                    it.copy(
                        status = TunerStepStatus.SUCCESS,
                        handshakeOk = true,
                        payload48kOk = traffic.payload48kOk,
                        telegramOk = if (goal == TunerGoal.TELEGRAM_AND_WEB) traffic.telegramOk else null,
                        latencyMs = traffic.latencyMs.takeIf { ms -> ms > 0L },
                        speedKbps = traffic.speedKbps.takeIf { kbps -> kbps > 0 },
                        detail = buildSuccessDetail(winner, goal)
                    )
                }
                if (shouldStopSearch()) break
                continue
            }

            // Branch B2: Handshake OK, but payload / HTTPS stalled -> MTU 1160 + AWG 2.0 + IPv4 micro-fix.
            if (!traffic.payload48kOk) {
                updateStep(recipe.id) {
                    it.copy(
                        status = TunerStepStatus.PARTIAL,
                        handshakeOk = true,
                        payload48kOk = false,
                        telegramOk = if (goal == TunerGoal.TELEGRAM_AND_WEB) traffic.telegramOk else null,
                        detail = "Handshake есть, но поток застрял (MTU/шейпер) — пробую MTU 1160 и AWG 2.0…"
                    )
                }
                val workingEndpoint = candidateConfig.extractEndpoint().orEmpty()
                val fixRecipe = recipe.copy(
                    id = "${recipe.id}_mtu_fix",
                    name = "${recipe.name} • микрофикс MTU/AWG 2.0",
                    awg3Mode = Awg3Mode.OFF,
                    mtu = "1160",
                    ipv6Enabled = false,
                    dns = DnsOption.TRANSIT,
                    pinnedEndpoint = workingEndpoint.takeIf { it.isNotBlank() },
                    pinnedSni = null,
                    allowPortRetry = false
                )
                val fixStep = TunerStepLog(
                    id = fixRecipe.id,
                    title = fixRecipe.name,
                    subtitle = formatRecipeSubtitle(fixRecipe),
                    status = TunerStepStatus.RUNNING,
                    detail = "Проверка MTU 1160 + AWG 2.0 на $workingEndpoint…"
                )
                insertAfterStep(recipe.id, fixStep)

                val fixConfig = buildCandidateConfig(
                    recipe = fixRecipe,
                    baseSettings = baseSettings,
                    creds = credentials,
                    memory = env.getEndpointMemory(identity.bucket),
                    triedEndpoints = emptySet(),
                    failedSnis = failedSnis,
                    allowPinnedEndpoint = true
                )
                val fixOutcome = attemptConnectAndVerify(
                    config = fixConfig,
                    handshakeTimeoutMs = HANDSHAKE_TIMEOUT_MS,
                    requireTelegram = goal == TunerGoal.TELEGRAM_AND_WEB
                )
                val fixTraffic = fixOutcome.traffic
                if (fixOutcome.handshakeOk && fixTraffic != null && fixTraffic.matchesGoal(goal)) {
                    val winner = toWinner(fixRecipe, fixConfig, fixTraffic)
                    winners.add(winner)
                    updateStep(fixRecipe.id) {
                        it.copy(
                            status = TunerStepStatus.SUCCESS,
                            handshakeOk = true,
                            payload48kOk = true,
                            telegramOk = if (goal == TunerGoal.TELEGRAM_AND_WEB) fixTraffic.telegramOk else null,
                            latencyMs = fixTraffic.latencyMs.takeIf { ms -> ms > 0L },
                            speedKbps = fixTraffic.speedKbps.takeIf { kbps -> kbps > 0 },
                            detail = buildSuccessDetail(winner, goal)
                        )
                    }
                    if (shouldStopSearch()) break
                } else {
                    if (fixOutcome.handshakeOk && fixTraffic != null && fixTraffic.httpsOk && fixTraffic.payload48kOk && partialFallback == null) {
                        partialFallback = toWinner(fixRecipe, fixConfig, fixTraffic)
                    }
                    updateStep(fixRecipe.id) {
                        it.copy(
                            status = if (fixTraffic?.payload48kOk == true) TunerStepStatus.PARTIAL else TunerStepStatus.FAILED,
                            handshakeOk = fixOutcome.handshakeOk,
                            payload48kOk = fixTraffic?.payload48kOk,
                            telegramOk = if (goal == TunerGoal.TELEGRAM_AND_WEB) fixTraffic?.telegramOk else null,
                            detail = if (!fixOutcome.handshakeOk) {
                                "Микрофикс не получил Handshake"
                            } else if (fixTraffic?.payload48kOk == true) {
                                "Интернет прошёл, но Telegram не ответил"
                            } else {
                                "Поток всё ещё не проходит — переходим к следующему рецепту"
                            }
                        )
                    }
                }
                continue
            }

            // Branch B3: Web & payload OK, Telegram failed -> record partialFallback and run SNI/DNS micro-fix.
            if (partialFallback == null) {
                partialFallback = toWinner(recipe, candidateConfig, traffic)
            }
            updateStep(recipe.id) {
                it.copy(
                    status = TunerStepStatus.PARTIAL,
                    handshakeOk = true,
                    payload48kOk = true,
                    telegramOk = false,
                    latencyMs = traffic.latencyMs.takeIf { ms -> ms > 0L },
                    speedKbps = traffic.speedKbps.takeIf { kbps -> kbps > 0 },
                    detail = "Интернет работает, но Telegram не отвечает — пробую другой .ru SNI и DNS 8.8.8.8…"
                )
            }

            val workingEndpoint = candidateConfig.extractEndpoint().orEmpty()
            val tgFixRecipe = recipe.copy(
                id = "${recipe.id}_tg_fix",
                name = "${recipe.name} • микрофикс SNI/DNS",
                dns = DnsOption.GOOGLE,
                pinnedEndpoint = workingEndpoint.takeIf { it.isNotBlank() },
                pinnedSni = null,
                allowPortRetry = false
            )
            val tgFixStep = TunerStepLog(
                id = tgFixRecipe.id,
                title = tgFixRecipe.name,
                subtitle = formatRecipeSubtitle(tgFixRecipe),
                status = TunerStepStatus.RUNNING,
                detail = "Смена SNI и DNS 8.8.8.8 на $workingEndpoint…"
            )
            insertAfterStep(recipe.id, tgFixStep)

            val tgFixConfig = buildCandidateConfig(
                recipe = tgFixRecipe,
                baseSettings = baseSettings,
                creds = credentials,
                memory = env.getEndpointMemory(identity.bucket),
                triedEndpoints = emptySet(),
                failedSnis = failedSnis,
                allowPinnedEndpoint = true,
                preferFreshSni = true
            )
            val tgFixOutcome = attemptConnectAndVerify(
                config = tgFixConfig,
                handshakeTimeoutMs = HANDSHAKE_TIMEOUT_MS,
                requireTelegram = true
            )
            val tgFixTraffic = tgFixOutcome.traffic
            if (tgFixOutcome.handshakeOk && tgFixTraffic != null && tgFixTraffic.matchesGoal(goal)) {
                val winner = toWinner(tgFixRecipe, tgFixConfig, tgFixTraffic)
                winners.add(winner)
                updateStep(tgFixRecipe.id) {
                    it.copy(
                        status = TunerStepStatus.SUCCESS,
                        handshakeOk = true,
                        payload48kOk = tgFixTraffic.payload48kOk,
                        telegramOk = tgFixTraffic.telegramOk,
                        latencyMs = tgFixTraffic.latencyMs.takeIf { ms -> ms > 0L },
                        speedKbps = tgFixTraffic.speedKbps.takeIf { kbps -> kbps > 0 },
                        detail = buildSuccessDetail(winner, goal)
                    )
                }
                if (shouldStopSearch()) break
            } else {
                updateStep(tgFixRecipe.id) {
                    it.copy(
                        status = if (tgFixTraffic?.payload48kOk == true) TunerStepStatus.PARTIAL else TunerStepStatus.FAILED,
                        handshakeOk = tgFixOutcome.handshakeOk,
                        payload48kOk = tgFixTraffic?.payload48kOk,
                        telegramOk = tgFixTraffic?.telegramOk,
                        detail = "Telegram всё ещё недоступен — пробуем следующую стратегию"
                    )
                }
            }
        }

        val rankedWinners = rankCandidates(winners)
        val bestWinner = rankedWinners.firstOrNull()

        if (bestWinner != null) {
            if (baseSettings.appSplitMode == AppSplitMode.INCLUDE ||
                lastConnectedConfigId != bestWinner.config.id
            ) {
                env.connectVpn(
                    config = bestWinner.config,
                    splitMode = baseSettings.appSplitMode,
                    splitPackages = baseSettings.splitAppPackages
                )
            }
            if (!bestWinner.isCurrentProfile) {
                env.saveConfigToHistory(bestWinner.config)
                env.selectConfigId(bestWinner.config.id)
                env.saveNetworkRecipe(
                    SavedNetworkRecipe(
                        profileKey = identity.profileKey,
                        networkLabel = identity.displayLabel,
                        recipeName = bestWinner.recipe.name,
                        variant = bestWinner.recipe.variant,
                        junkPresetId = bestWinner.recipe.junkPreset.id,
                        awg3ModeId = bestWinner.recipe.awg3Mode.id,
                        mtu = bestWinner.recipe.mtu,
                        ipv6Enabled = bestWinner.recipe.ipv6Enabled,
                        keepaliveEnabled = bestWinner.recipe.keepaliveEnabled,
                        keepaliveSeconds = bestWinner.recipe.keepaliveSeconds,
                        serverId = bestWinner.recipe.server.id,
                        dnsId = (bestWinner.recipe.dns ?: baseSettings.dns).id,
                        endpoint = bestWinner.endpoint,
                        sni = bestWinner.sni,
                        latencyMs = bestWinner.latencyMs,
                        savedAtMillis = clock()
                    )
                )
            }
            val completedMsg = if (bestWinner.isCurrentProfile) {
                "Текущий профиль остался лучшим (${bestWinner.latencyMs} мс)"
            } else {
                "Найдена рабочая связка: ${bestWinner.recipe.name}"
            }
            val completed = state.copy(
                phase = TunerPhase.COMPLETED,
                statusMessage = completedMsg,
                winner = bestWinner,
                workingCandidates = rankedWinners,
                currentProfileAlreadyWorking = bestWinner.isCurrentProfile,
                partialFallback = null,
                errorMessage = null
            )
            onState(completed)
            return completed
        }

        if (partialFallback != null) {
            if (baseSettings.appSplitMode == AppSplitMode.INCLUDE ||
                lastConnectedConfigId != partialFallback.config.id
            ) {
                env.connectVpn(
                    config = partialFallback.config,
                    splitMode = baseSettings.appSplitMode,
                    splitPackages = baseSettings.splitAppPackages
                )
            }
            if (!partialFallback.isCurrentProfile) {
                env.saveConfigToHistory(partialFallback.config)
                env.selectConfigId(partialFallback.config.id)
            }
            val partialState = state.copy(
                phase = TunerPhase.COMPLETED,
                statusMessage = "Интернет работает, но Telegram не подтвердился",
                winner = null,
                workingCandidates = emptyList(),
                currentProfileAlreadyWorking = false,
                partialFallback = partialFallback,
                errorMessage = "Сайты и поток проходят, но Telegram не ответил. Можно оставить этот профиль или попробовать «Сменить SNI»."
            )
            onState(partialState)
            return partialState
        }

        env.disconnectVpn()
        val failedState = state.copy(
            phase = TunerPhase.FAILED,
            statusMessage = "Не удалось подобрать рабочую связку",
            winner = null,
            workingCandidates = emptyList(),
            currentProfileAlreadyWorking = false,
            partialFallback = null,
            errorMessage = "Ни одна стратегия не прошла проверку. Убедитесь, что у оператора не активен режим белых списков, или попробуйте позже."
        )
        onState(failedState)
        return failedState
    }

    private data class ProbeOutcome(
        val connected: Boolean,
        val handshakeOk: Boolean,
        val traffic: DiagnosticsEngine.TunnelTrafficCheckResult?,
        val connectError: String? = null
    )

    internal fun buildCandidateConfig(
        recipe: TunerRecipe,
        baseSettings: GeneratorSettings,
        creds: WarpCredentials,
        memory: EndpointMemorySnapshot,
        triedEndpoints: Set<String>,
        failedSnis: Set<String>,
        allowPinnedEndpoint: Boolean = false,
        preferFreshSni: Boolean = false
    ): GeneratedConfig {
        val recipeSettings = recipe.toGeneratorSettings(baseSettings)
        val failedLower = failedSnis.mapTo(HashSet()) { it.lowercase(Locale.US) }
        val pinnedSni = recipe.pinnedSni?.takeIf {
            it.isNotBlank() && it.lowercase(Locale.US) !in failedLower
        }
        val adjustedMemory = memory.copy(
            preferredSni = if (preferFreshSni) null else (pinnedSni ?: memory.preferredSni),
            recentlyFailedSni = memory.recentlyFailedSni + failedLower,
            recentlyFailedEndpoints = memory.recentlyFailedEndpoints + triedEndpoints,
            networkBucket = if (memory.networkBucket == NetworkBucket.OTHER) NetworkBucket.MOBILE else memory.networkBucket
        )

        val generated = configGenerator.generateAmneziaWg(
            variant = recipe.variant,
            settings = recipeSettings,
            creds = creds,
            endpointMemory = adjustedMemory,
            preferFreshSni = preferFreshSni || pinnedSni == null
        )

        val pinnedEp = recipe.pinnedEndpoint?.takeIf {
            it.isNotBlank() && (allowPinnedEndpoint || it !in triedEndpoints)
        }
        val desiredEndpoint = when {
            pinnedEp != null -> pinnedEp
            recipe.preferredSubnets.isNotEmpty() -> configGenerator.generateEndpointForSubnets(
                settings = recipeSettings,
                preferredSubnets = recipe.preferredSubnets,
                endpointMemory = adjustedMemory,
                excludeEndpoints = triedEndpoints
            )
            else -> configGenerator.generateEndpoint(
                settings = recipeSettings,
                endpointMemory = adjustedMemory,
                excludeEndpoints = triedEndpoints
            )
        }
        return if (desiredEndpoint != null &&
            desiredEndpoint.isNotBlank() &&
            desiredEndpoint != generated.extractEndpoint()
        ) {
            configGenerator.replaceEndpoint(generated, desiredEndpoint)
        } else {
            generated
        }
    }

    private fun buildRecipeForExistingConfig(
        config: GeneratedConfig,
        baseSettings: GeneratorSettings
    ): TunerRecipe {
        val variant = when (config.target) {
            GeneratorTarget.AWG_V1 -> 1
            GeneratorTarget.AWG_V2 -> 2
            GeneratorTarget.AWG_V3 -> 3
            GeneratorTarget.AWG_V4 -> 4
            GeneratorTarget.AWG_V5 -> 5
            GeneratorTarget.AWG_V6 -> 6
            GeneratorTarget.IMPORTED -> baseSettings.quickConnectVariant.coerceIn(1, 6)
        }
        val endpoint = config.extractEndpoint().orEmpty()
        val host = endpoint.substringBeforeLast(':').trim('[', ']')
        val server = ServerOption.entries.firstOrNull {
            it.host != null && it.host.equals(host, ignoreCase = true)
        } ?: ServerOption.DEFAULT
        val mtu = extractConfigParam(config.content, "MTU") ?: baseSettings.mtu.ifBlank { "1280" }
        val ipv6Enabled = extractConfigParam(config.content, "AllowedIPs")?.contains("::")
            ?: baseSettings.ipv6Enabled
        val awg3Mode = if (AwgConfigSanitizer.hasAwg3Parameters(config.content)) {
            Awg3Mode.STANDARD
        } else {
            Awg3Mode.OFF
        }
        val jcVal = extractConfigParam(config.content, "Jc")?.toIntOrNull()
        val junkPreset = JunkPreset.entries.firstOrNull { it != JunkPreset.CUSTOM && it.jc == jcVal }
            ?: baseSettings.junkPreset

        return TunerRecipe(
            id = CURRENT_PROFILE_STEP_ID,
            name = "Текущий профиль (${config.fileName})",
            shortNote = "Уже настроенный конфиг",
            variant = variant,
            junkPreset = junkPreset,
            awg3Mode = awg3Mode,
            mtu = mtu,
            ipv6Enabled = ipv6Enabled,
            keepaliveEnabled = extractConfigParam(config.content, "PersistentKeepalive") != null,
            keepaliveSeconds = extractConfigParam(config.content, "PersistentKeepalive").orEmpty(),
            server = server,
            pinnedEndpoint = endpoint.takeIf { it.isNotBlank() },
            pinnedSni = config.resolveSniDomain()
        )
    }

    private fun extractConfigParam(content: String, keyName: String): String? {
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue
            val key = line.substring(0, eqIdx).trim()
            if (key.equals(keyName, ignoreCase = true)) {
                return line.substring(eqIdx + 1).trim()
            }
        }
        return null
    }

    private fun buildSuccessDetail(winner: TunerWinner, goal: TunerGoal): String {
        val parts = buildList {
            add("Handshake ✓")
            add("Поток ✓")
            if (goal == TunerGoal.TELEGRAM_AND_WEB) add("Telegram ✓")
            if (winner.latencyMs > 0L) add("${winner.latencyMs} мс")
            if (winner.speedKbps > 0) add(formatSpeed(winner.speedKbps))
            if (!winner.exitColo.isNullOrBlank()) add("узел ${winner.exitColo}")
        }
        return parts.joinToString(" • ")
    }

    companion object {
        internal const val CURRENT_PROFILE_STEP_ID = "current_profile"
        internal const val WARP_PREFLIGHT_SCAN_STEP_ID = "warp_preflight_scan"
        private const val PREFLIGHT_MAX_RECORDED_ENDPOINTS = 5
        internal const val HANDSHAKE_TIMEOUT_MS = 4500L
        internal const val PORT_RETRY_HANDSHAKE_TIMEOUT_MS = 4000L
        internal const val DEEP_MODE_MAX_WINNERS = 4

        fun formatSpeed(speedKbps: Int): String = if (speedKbps >= 1000) {
            String.format(Locale.US, "%.1f Мбит/с", speedKbps / 1000.0)
        } else {
            "$speedKbps Кбит/с"
        }

        fun formatRecipeSubtitle(recipe: TunerRecipe): String {
            val awgLabel = when (recipe.awg3Mode) {
                Awg3Mode.OFF -> "AWG 2.0"
                Awg3Mode.AUTO -> "Авто 3.1"
                Awg3Mode.STANDARD -> "AWG 3.1"
                Awg3Mode.ENHANCED -> "AWG 3.1+"
                Awg3Mode.CUSTOM -> "AWG 3.1*"
            }
            val mtuPart = if (recipe.mtu.isNotBlank()) "MTU ${recipe.mtu}" else "MTU 1280"
            val ipPart = if (recipe.ipv6Enabled) "IPv4+6" else "IPv4"
            val srvPart = if (recipe.server == ServerOption.DEFAULT) "" else " • ${recipe.server.label}"
            return "V${recipe.variant} • ${recipe.junkPreset.label} • $awgLabel • $mtuPart • $ipPart$srvPart"
        }

        /**
         * Ranks working candidates best-first: direct WARP before LTE relays, full MTU (>= 1280)
         * before reduced MTU, lower latency, higher throughput, and current profile on ties.
         */
        fun rankCandidates(winners: List<TunerWinner>): List<TunerWinner> {
            return winners.sortedWith(
                compareBy<TunerWinner> { it.recipe.server != ServerOption.DEFAULT }
                    .thenBy { (it.recipe.mtu.trim().toIntOrNull() ?: 1280) < 1280 }
                    .thenBy { if (it.latencyMs > 0L) it.latencyMs else Long.MAX_VALUE }
                    .thenByDescending { it.speedKbps }
                    .thenBy { !it.isCurrentProfile }
            )
        }

        /**
         * Builds the quality-first strategy ladder for [identity], using direct Cloudflare WARP
         * with QUIC, STUN, DNS, and dynamic SIP masks.
         */
        fun buildStrategyLadder(
            identity: NetworkIdentity,
            savedRecipe: SavedNetworkRecipe?
        ): List<TunerRecipe> {
            val isWifiLike = identity.bucket != NetworkBucket.MOBILE

            val mtsLight = TunerRecipe(
                id = "mts_light",
                name = "МТС / МГТС (QUIC + лёгкий мусор)",
                shortNote = "Лёгкий мусор 5/40/70, полный MTU 1280, IPv4-only",
                variant = 2,
                junkPreset = JunkPreset.LIGHT,
                awg3Mode = Awg3Mode.STANDARD,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT,
                allowPortRetry = true
            )
            val lteBalanced = TunerRecipe(
                id = "lte_balanced",
                name = if (isWifiLike) "Стандартный QUIC (баланс)" else "Мобильный QUIC (баланс)",
                shortNote = "Базовый QUIC, стандартный мусор 6/10/50, MTU 1280",
                variant = 2,
                junkPreset = JunkPreset.STANDARD,
                awg3Mode = Awg3Mode.STANDARD,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = !isWifiLike,
                keepaliveSeconds = if (isWifiLike) "" else "20",
                server = ServerOption.DEFAULT,
                allowPortRetry = true
            )
            val comboEnhanced = TunerRecipe(
                id = "combo_enhanced",
                name = "Комби I1–I3 (усиленный AWG 3.1)",
                shortNote = "Тройная маска I1–I3, плавающие тайминги, MTU 1280",
                variant = 4,
                junkPreset = JunkPreset.BALANCED,
                awg3Mode = Awg3Mode.ENHANCED,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT,
                allowPortRetry = true
            )
            val direct8x = TunerRecipe(
                id = "direct_8x",
                name = "Прямой WARP • подсети 8.x.x.x",
                shortNote = "Неблокируемые IP 8.34–8.47.*, лёгкий мусор, MTU 1280",
                variant = 2,
                junkPreset = JunkPreset.LIGHT,
                awg3Mode = Awg3Mode.STANDARD,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT,
                preferredSubnets = listOf("8.34.", "8.35.", "8.39.", "8.47.", "8.6."),
                allowPortRetry = true
            )
            val noJunkQuic = TunerRecipe(
                id = "no_junk_quic",
                name = "Только QUIC I1 без мусора (Jc=0)",
                shortNote = "Чистый QUIC I1 без burst мусорных пакетов, MTU 1280",
                variant = 2,
                junkPreset = JunkPreset.NONE,
                awg3Mode = Awg3Mode.STANDARD,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT,
                allowPortRetry = true
            )
            val stunBypass = TunerRecipe(
                id = "stun_bypass",
                name = "STUN-маскировка (обход блока QUIC)",
                shortNote = "Маска под WebRTC/STUN Binding Request, лёгкий мусор",
                variant = 5,
                junkPreset = JunkPreset.LIGHT,
                awg3Mode = Awg3Mode.STANDARD,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT
            )
            val dnsBypass = TunerRecipe(
                id = "dns_bypass",
                name = "DNS-маскировка (обход блока QUIC)",
                shortNote = "Маска под DNS-запрос (EDNS0) с чистым RU-доменом",
                variant = 6,
                junkPreset = JunkPreset.LIGHT,
                awg3Mode = Awg3Mode.STANDARD,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT
            )
            val alt188Minimal = TunerRecipe(
                id = "alt_188_minimal",
                name = "Подсети 188.114.* + мин. мусор",
                shortNote = "Пул 188.114.* и минимальный мусор 3/1/3",
                variant = 2,
                junkPreset = JunkPreset.MINIMAL,
                awg3Mode = Awg3Mode.ENHANCED,
                mtu = "1240",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT,
                preferredSubnets = listOf("188.114.")
            )
            val sipBypass = TunerRecipe(
                id = "sip_bypass",
                name = "SIP-маскировка (обход блока QUIC)",
                shortNote = "Динамическая маска под VoIP/SIP OPTIONS, лёгкий мусор",
                variant = 3,
                junkPreset = JunkPreset.LIGHT,
                awg3Mode = Awg3Mode.STANDARD,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT
            )
            val awg2Classic = TunerRecipe(
                id = "awg2_classic",
                name = "Классика AWG 2.0 (без 3.1 padding)",
                shortNote = "Отключает padding 3.1, снижает риск срыва по MTU",
                variant = 2,
                junkPreset = JunkPreset.BALANCED,
                awg3Mode = Awg3Mode.OFF,
                mtu = "1240",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "20",
                server = ServerOption.DEFAULT
            )
            val staticHeavy = TunerRecipe(
                id = "static_heavy",
                name = "Статическая I1 + плотный мусор",
                shortNote = "Тяжёлый мусор 120/25/1000 и статическая маска V1",
                variant = 1,
                junkPreset = JunkPreset.HEAVY,
                awg3Mode = Awg3Mode.STANDARD,
                mtu = "1280",
                ipv6Enabled = false,
                keepaliveEnabled = true,
                keepaliveSeconds = "25",
                server = ServerOption.DEFAULT
            )

            val ordered = when {
                identity.carrierHint == CarrierHint.MTS -> listOf(
                    mtsLight,
                    lteBalanced,
                    comboEnhanced,
                    direct8x,
                    noJunkQuic,
                    stunBypass,
                    dnsBypass,
                    alt188Minimal,
                    sipBypass,
                    awg2Classic,
                    staticHeavy
                )
                identity.bucket == NetworkBucket.MOBILE -> listOf(
                    lteBalanced,
                    mtsLight,
                    comboEnhanced,
                    direct8x,
                    noJunkQuic,
                    stunBypass,
                    dnsBypass,
                    alt188Minimal,
                    sipBypass,
                    awg2Classic,
                    staticHeavy
                )
                else -> listOf(
                    lteBalanced,
                    comboEnhanced,
                    mtsLight,
                    direct8x,
                    noJunkQuic,
                    stunBypass,
                    dnsBypass,
                    awg2Classic,
                    sipBypass,
                    alt188Minimal,
                    staticHeavy
                )
            }

            return if (savedRecipe != null) {
                listOf(savedRecipe.toTunerRecipe()) + ordered
            } else {
                ordered
            }
        }
    }
}

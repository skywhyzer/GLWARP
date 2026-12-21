package com.glwarp.app.core

import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.CarrierHint
import com.glwarp.app.model.DiagnosticCheckStatus
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.NetworkIdentity
import com.glwarp.app.model.SavedNetworkRecipe
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.TunerGoal
import com.glwarp.app.model.TunerMode
import com.glwarp.app.model.TunerPhase
import com.glwarp.app.model.TunerStepStatus
import com.glwarp.app.model.TunerUiState
import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.model.extractEndpoint
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SettingsTunerEngineTest {

    private class FakeSplitTunnelProvider : SplitTunnelProvider {
        override fun getExcludeLanCidrs(): String = "1.0.0.0/8"
        override fun getSiteCidrs(site: SplitTunnelSite): String = "149.154.160.0/20"
    }

    private val generator = ConfigGenerator(FakeSplitTunnelProvider(), Random(7))
    private val engine = SettingsTunerEngine(generator) { 123_456L }
    private val creds = WarpCredentials(
        privKey = "priv=",
        peerPub = "pub=",
        clientIpv4 = "172.16.0.2",
        clientIpv6 = "2606:4700:110::2"
    )

    private inner class FakeEnv(
        var whitelistSuspected: Boolean = false,
        val onHandshake: (GeneratedConfig) -> Boolean = { true },
        val onTraffic: (GeneratedConfig, Boolean) -> DiagnosticsEngine.TunnelTrafficCheckResult = { _, _ ->
            DiagnosticsEngine.TunnelTrafficCheckResult(
                httpsOk = true,
                telegramOk = true,
                warpActive = true,
                payload48kOk = true,
                dnsOk = true,
                latencyMs = 95L,
                exitColo = "HEL"
            )
        }
    ) : SettingsTunerEngine.Environment {
        val connectedCalls = mutableListOf<Triple<GeneratedConfig, AppSplitMode, Set<String>>>()
        val savedConfigs = mutableListOf<GeneratedConfig>()
        var selectedId: String? = null
        var savedRecipe: SavedNetworkRecipe? = null
        var disconnectCount = 0

        override suspend fun runWhitelistPreflight(): DiagnosticsEngine.WhitelistProbeResult {
            return DiagnosticsEngine.WhitelistProbeResult(
                status = if (whitelistSuspected) DiagnosticCheckStatus.WARNING else DiagnosticCheckStatus.OK,
                detail = if (whitelistSuspected) "БС активен" else "ОК",
                suspected = whitelistSuspected
            )
        }

        override suspend fun fetchCredentials(): WarpCredentials = creds

        override fun getEndpointMemory(bucket: NetworkBucket): EndpointMemorySnapshot =
            EndpointMemorySnapshot(networkBucket = bucket)

        override fun recordEndpointSuccess(endpoint: String, latencyMs: Long?, bucket: NetworkBucket) = Unit
        override fun recordEndpointFailure(endpoint: String, bucket: NetworkBucket) = Unit
        override fun recordSniSuccess(sni: String, bucket: NetworkBucket) = Unit
        override fun recordSniFailure(sni: String, bucket: NetworkBucket) = Unit

        override suspend fun disconnectVpn() {
            disconnectCount++
        }

        override suspend fun connectVpn(
            config: GeneratedConfig,
            splitMode: AppSplitMode,
            splitPackages: Set<String>
        ): Result<Unit> {
            connectedCalls += Triple(config, splitMode, splitPackages)
            return Result.success(Unit)
        }

        override suspend fun awaitHandshake(timeoutMs: Long): Boolean {
            val lastConfig = connectedCalls.last().first
            return onHandshake(lastConfig)
        }

        override suspend fun verifyTunnelTraffic(requireTelegram: Boolean): DiagnosticsEngine.TunnelTrafficCheckResult {
            val lastConfig = connectedCalls.last().first
            return onTraffic(lastConfig, requireTelegram)
        }

        override suspend fun saveConfigToHistory(config: GeneratedConfig) {
            savedConfigs += config
        }

        override fun selectConfigId(configId: String) {
            selectedId = configId
        }

        override fun saveNetworkRecipe(recipe: SavedNetworkRecipe) {
            savedRecipe = recipe
        }
    }

    @Test
    fun `classifyCarrier detects MTS, Megafon, Beeline, T2, and unknown`() {
        assertEquals(CarrierHint.MTS, NetworkBucketResolver.classifyCarrier("25001", "Random"))
        assertEquals(CarrierHint.MTS, NetworkBucketResolver.classifyCarrier("", "МТС"))
        assertEquals(CarrierHint.MTS, NetworkBucketResolver.classifyCarrier(null, "MGTS"))
        assertEquals(CarrierHint.MEGAFON, NetworkBucketResolver.classifyCarrier("25002", null))
        assertEquals(CarrierHint.MEGAFON, NetworkBucketResolver.classifyCarrier(null, "Yota"))
        assertEquals(CarrierHint.BEELINE, NetworkBucketResolver.classifyCarrier("25099", null))
        assertEquals(CarrierHint.BEELINE, NetworkBucketResolver.classifyCarrier(null, "Билайн"))
        assertEquals(CarrierHint.T2, NetworkBucketResolver.classifyCarrier("25020", null))
        assertEquals(CarrierHint.T2, NetworkBucketResolver.classifyCarrier(null, "t2"))
        assertEquals(CarrierHint.UNKNOWN, NetworkBucketResolver.classifyCarrier("99999", "UnknownNet"))
        assertEquals(CarrierHint.UNKNOWN, NetworkBucketResolver.classifyCarrier(null, "fast2host"))
    }

    @Test
    fun `buildStrategyLadder prioritizes MTS and prepends saved recipe`() {
        val mtsIdentity = NetworkIdentity(
            bucket = NetworkBucket.MOBILE,
            profileKey = "mobile:mts",
            displayLabel = "Мобильная сеть • МТС / МГТС",
            carrierHint = CarrierHint.MTS
        )
        val mtsLadder = SettingsTunerEngine.buildStrategyLadder(mtsIdentity, null)
        assertEquals("mts_light", mtsLadder.first().id)
        assertEquals("1280", mtsLadder.first().mtu)
        assertTrue(mtsLadder.any { it.id == "direct_8x" })
        assertTrue(mtsLadder.any { it.id == "no_junk_quic" })
        assertTrue(mtsLadder.any { it.id == "stun_bypass" && it.variant == 5 })
        assertTrue(mtsLadder.any { it.id == "dns_bypass" && it.variant == 6 })
        assertFalse(mtsLadder.any { it.server != ServerOption.DEFAULT })

        // STUN & DNS come after QUIC recipes
        val lastQuicIndex = mtsLadder.indexOfLast { it.variant == 2 || it.variant == 4 }
        val stunIndex = mtsLadder.indexOfFirst { it.id == "stun_bypass" }
        val dnsIndex = mtsLadder.indexOfFirst { it.id == "dns_bypass" }
        assertTrue(stunIndex > mtsLadder.indexOfFirst { it.id == "no_junk_quic" })
        assertTrue(dnsIndex > stunIndex)
        assertTrue(lastQuicIndex >= 0)

        val wifiIdentity = NetworkIdentity(
            bucket = NetworkBucket.WIFI,
            profileKey = "wifi",
            displayLabel = "Wi-Fi",
            carrierHint = CarrierHint.UNKNOWN
        )
        val wifiLadder = SettingsTunerEngine.buildStrategyLadder(wifiIdentity, null)
        assertEquals("lte_balanced", wifiLadder.first().id)
        assertEquals("1280", wifiLadder.first().mtu)
        assertTrue(wifiLadder.any { it.id == "stun_bypass" })
        assertTrue(wifiLadder.any { it.id == "dns_bypass" })

        val saved = SavedNetworkRecipe(
            profileKey = "mobile:mts",
            networkLabel = "МТС",
            recipeName = "SIP-маскировка",
            variant = 3,
            junkPresetId = JunkPreset.LIGHT.id,
            awg3ModeId = Awg3Mode.STANDARD.id,
            mtu = "1200",
            ipv6Enabled = false,
            keepaliveEnabled = true,
            keepaliveSeconds = "20",
            serverId = ServerOption.DEFAULT.id,
            dnsId = DnsOption.CLOUDFLARE.id,
            endpoint = "162.159.192.1:2408",
            sni = null,
            latencyMs = 110L,
            savedAtMillis = 1_000L
        )
        val withSaved = SettingsTunerEngine.buildStrategyLadder(mtsIdentity, saved)
        assertEquals("saved_mobile:mts", withSaved.first().id)
        assertEquals("mts_light", withSaved[1].id)

        // Legacy saved serverId safely falls back to ServerOption.DEFAULT
        val savedLegacy = saved.copy(serverId = "lteFL")
        assertEquals(ServerOption.DEFAULT, savedLegacy.toTunerRecipe().server)
    }

    @Test
    fun `run aborts on whitelist unless ignoreWhitelist is true`() = runTest {
        val identity = NetworkIdentity(NetworkBucket.MOBILE, "mobile:mts", "МТС", CarrierHint.MTS)
        val env = FakeEnv(whitelistSuspected = true)
        val states = mutableListOf<TunerUiState>()

        val blocked = engine.run(
            env = env,
            identity = identity,
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.FAST,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = false,
            onState = { states += it }
        )
        assertEquals(TunerPhase.WHITELIST_BLOCKED, blocked.phase)
        assertTrue(blocked.whitelistSuspected)
        assertTrue(env.connectedCalls.isEmpty())

        val forced = engine.run(
            env = env,
            identity = identity,
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.FAST,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = true,
            onState = { states += it }
        )
        assertEquals(TunerPhase.COMPLETED, forced.phase)
        assertNotNull(forced.winner)
    }

    @Test
    fun `handshake failure triggers port retry then advances to next strategy`() = runTest {
        val identity = NetworkIdentity(NetworkBucket.MOBILE, "mobile:mts", "МТС", CarrierHint.MTS)
        var attempts = 0
        val env = FakeEnv(
            onHandshake = {
                attempts++
                // Fail initial attempt + port retry for mts_light (attempts 1 and 2), succeed on combo_enhanced (attempt 3).
                attempts >= 3
            }
        )

        val result = engine.run(
            env = env,
            identity = identity,
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.FAST,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = true,
            onState = {}
        )

        assertEquals(TunerPhase.COMPLETED, result.phase)
        assertEquals(3, attempts)
        assertEquals("lte_balanced", result.winner?.recipe?.id)
        assertEquals(TunerStepStatus.FAILED, result.steps[0].status)
        assertEquals(TunerStepStatus.SUCCESS, result.steps[1].status)
    }

    @Test
    fun `48KB payload stall triggers MTU 1160 AWG 2_0 micro-fix on same endpoint`() = runTest {
        val identity = NetworkIdentity(NetworkBucket.MOBILE, "mobile:mts", "МТС", CarrierHint.MTS)
        var firstEndpoint: String? = null
        var microFixEndpoint: String? = null

        val env = FakeEnv(
            onTraffic = { config, _ ->
                val isAwg2MicroFix = !config.content.contains("ContentPaddingAddition") &&
                    config.content.contains("MTU = 1160")
                if (!isAwg2MicroFix) {
                    firstEndpoint = config.extractEndpoint()
                    DiagnosticsEngine.TunnelTrafficCheckResult(
                        httpsOk = false,
                        telegramOk = false,
                        warpActive = false,
                        payload48kOk = false,
                        dnsOk = false,
                        latencyMs = 0L
                    )
                } else {
                    microFixEndpoint = config.extractEndpoint()
                    DiagnosticsEngine.TunnelTrafficCheckResult(
                        httpsOk = true,
                        telegramOk = true,
                        warpActive = true,
                        payload48kOk = true,
                        dnsOk = true,
                        latencyMs = 88L
                    )
                }
            }
        )

        val result = engine.run(
            env = env,
            identity = identity,
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.FAST,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = true,
            onState = {}
        )

        assertEquals(TunerPhase.COMPLETED, result.phase)
        assertEquals("mts_light_mtu_fix", result.winner?.recipe?.id)
        assertEquals(firstEndpoint, microFixEndpoint)
        assertEquals(Awg3Mode.OFF, result.winner?.recipe?.awg3Mode)
        assertEquals("1160", result.winner?.recipe?.mtu)
    }

    @Test
    fun `telegram-only failure triggers SNI DNS micro-fix or returns partialFallback`() = runTest {
        val identity = NetworkIdentity(NetworkBucket.MOBILE, "mobile:other", "Мобильная сеть", CarrierHint.UNKNOWN)
        val envFixed = FakeEnv(
            onTraffic = { config, _ ->
                val hasGoogleDns = config.content.contains("8.8.8.8")
                DiagnosticsEngine.TunnelTrafficCheckResult(
                    httpsOk = true,
                    telegramOk = hasGoogleDns,
                    warpActive = true,
                    payload48kOk = true,
                    dnsOk = true,
                    latencyMs = 75L
                )
            }
        )

        val fixedResult = engine.run(
            env = envFixed,
            identity = identity,
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.FAST,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = true,
            onState = {}
        )
        assertEquals(TunerPhase.COMPLETED, fixedResult.phase)
        assertNotNull(fixedResult.winner)
        assertEquals("lte_balanced_tg_fix", fixedResult.winner?.recipe?.id)

        val envAlwaysNoTg = FakeEnv(
            onTraffic = { _, _ ->
                DiagnosticsEngine.TunnelTrafficCheckResult(
                    httpsOk = true,
                    telegramOk = false,
                    warpActive = true,
                    payload48kOk = true,
                    dnsOk = true,
                    latencyMs = 70L
                )
            }
        )
        val partialResult = engine.run(
            env = envAlwaysNoTg,
            identity = identity,
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.FAST,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = true,
            onState = {}
        )
        assertEquals(TunerPhase.COMPLETED, partialResult.phase)
        assertNull(partialResult.winner)
        assertNotNull(partialResult.partialFallback)
    }

    @Test
    fun `DEEP mode picks lowest latency winner and restores INCLUDE split tunneling`() = runTest {
        val identity = NetworkIdentity(NetworkBucket.MOBILE, "mobile:mts", "МТС", CarrierHint.MTS)
        var stepCounter = 0
        val latencies = listOf(180L, 65L, 120L, 150L)
        val env = FakeEnv(
            onTraffic = { _, _ ->
                val ms = latencies[stepCounter % latencies.size]
                stepCounter++
                DiagnosticsEngine.TunnelTrafficCheckResult(
                    httpsOk = true,
                    telegramOk = true,
                    warpActive = true,
                    payload48kOk = true,
                    dnsOk = true,
                    latencyMs = ms
                )
            }
        )

        val baseSettings = GeneratorSettings(
            appSplitMode = AppSplitMode.INCLUDE,
            splitAppPackages = setOf("org.telegram.messenger")
        )

        val result = engine.run(
            env = env,
            identity = identity,
            baseSettings = baseSettings,
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.DEEP,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = true,
            onState = {}
        )

        assertEquals(TunerPhase.COMPLETED, result.phase)
        assertEquals(65L, result.winner?.latencyMs)
        assertEquals("lte_balanced", result.winner?.recipe?.id)

        // All probe connections used ALL; final reconnect restored INCLUDE with user packages.
        val probeCalls = env.connectedCalls.dropLast(1)
        assertTrue(probeCalls.all { it.second == AppSplitMode.ALL && it.third.isEmpty() })
        val finalCall = env.connectedCalls.last()
        assertEquals(AppSplitMode.INCLUDE, finalCall.second)
        assertEquals(setOf("org.telegram.messenger"), finalCall.third)
        assertEquals("lte_balanced", result.winner?.recipe?.id)
        assertNotNull(env.savedRecipe)
    }

    @Test
    fun `Step 0 stops immediately in FAST mode when current profile already works`() = runTest {
        val identity = NetworkIdentity(NetworkBucket.MOBILE, "mobile:mts", "МТС", CarrierHint.MTS)
        val existingConfig = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(),
            creds = creds
        )
        val env = FakeEnv(
            onTraffic = { _, _ ->
                DiagnosticsEngine.TunnelTrafficCheckResult(
                    httpsOk = true,
                    telegramOk = true,
                    warpActive = true,
                    payload48kOk = true,
                    dnsOk = true,
                    latencyMs = 72L,
                    speedKbps = 4500
                )
            }
        )

        val result = engine.run(
            env = env,
            identity = identity,
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.FAST,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = true,
            currentConfig = existingConfig,
            onState = {}
        )

        assertEquals(TunerPhase.COMPLETED, result.phase)
        assertTrue(result.currentProfileAlreadyWorking)
        assertTrue(result.winner?.isCurrentProfile == true)
        assertEquals(1, env.connectedCalls.size)
        assertTrue(env.savedConfigs.isEmpty())
        assertNull(env.savedRecipe)
        assertEquals(1, result.workingCandidates.size)
    }

    @Test
    fun `Step 0 keeps current profile in DEEP mode and ranks direct WARP MTU 1280 above relay`() = runTest {
        val identity = NetworkIdentity(NetworkBucket.MOBILE, "mobile:mts", "МТС", CarrierHint.MTS)
        val currentDirect = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(mtu = "1280"),
            creds = creds
        )
        var callIdx = 0
        val env = FakeEnv(
            onTraffic = { _, _ ->
                val latency = when (callIdx++) {
                    0 -> 90L   // currentDirect (Direct WARP, MTU 1280)
                    1 -> 140L  // mts_light
                    2 -> 110L  // lte_balanced
                    else -> 80L
                }
                DiagnosticsEngine.TunnelTrafficCheckResult(
                    httpsOk = true,
                    telegramOk = true,
                    warpActive = true,
                    payload48kOk = true,
                    dnsOk = true,
                    latencyMs = latency,
                    speedKbps = 5000
                )
            }
        )

        val result = engine.run(
            env = env,
            identity = identity,
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.TELEGRAM_AND_WEB,
            mode = TunerMode.DEEP,
            savedRecipe = null,
            existingCredentials = creds,
            ignoreWhitelist = true,
            currentConfig = currentDirect,
            onState = {}
        )

        assertEquals(TunerPhase.COMPLETED, result.phase)
        assertEquals(4, result.workingCandidates.size)
        // Lowest latency direct WARP with MTU 1280 (80ms combo_enhanced) ranked #1, currentDirect also preserved in list.
        assertEquals(80L, result.winner?.latencyMs)
        assertTrue(result.workingCandidates.any { it.isCurrentProfile })

        // Verify rankCandidates explicitly prefers full MTU 1280 over reduced MTU 1200.
        val reducedMtuFast = result.workingCandidates.first().copy(
            recipe = result.workingCandidates.first().recipe.copy(mtu = "1200"),
            latencyMs = 20L
        )
        val fullMtuNormal = result.workingCandidates.first().copy(
            recipe = result.workingCandidates.first().recipe.copy(mtu = "1280"),
            latencyMs = 95L
        )
        val ranked = SettingsTunerEngine.rankCandidates(listOf(reducedMtuFast, fullMtuNormal))
        assertEquals("1280", ranked.first().recipe.mtu)
    }
}

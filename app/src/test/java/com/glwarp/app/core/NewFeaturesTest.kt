package com.glwarp.app.core

import com.glwarp.app.data.HistoryRepository
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.DiagnosticCheckStatus
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.NetworkIdentity
import com.glwarp.app.model.SavedNetworkRecipe
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.TunerGoal
import com.glwarp.app.model.TunerMode
import com.glwarp.app.model.TunerPhase
import com.glwarp.app.model.TunerStepStatus
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.model.WarpScanResult
import com.glwarp.app.model.displayTitle
import com.glwarp.app.model.v2LocationCardTitle
import com.glwarp.app.vpn.AwgConfigSanitizer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NewFeaturesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun customDnsSanitizationValidatesIpv4AndIpv6() {
        assertEquals(
            "94.140.14.14, 94.140.15.15",
            GeneratorSettings.sanitizeCustomDns("94.140.14.14, 94.140.15.15", ipv6Enabled = true)
        )
        assertEquals(
            "94.140.14.14, 2a10:50c0::ad1:ff",
            GeneratorSettings.sanitizeCustomDns("94.140.14.14; 2a10:50c0::ad1:ff", ipv6Enabled = true)
        )
        assertEquals(
            "94.140.14.14",
            GeneratorSettings.sanitizeCustomDns("94.140.14.14, 2a10:50c0::ad1:ff", ipv6Enabled = false)
        )
        assertNull(GeneratorSettings.sanitizeCustomDns("999.1.1.1", ipv6Enabled = true))
        assertNull(GeneratorSettings.sanitizeCustomDns("dns.adguard.com", ipv6Enabled = true))
        assertNull(GeneratorSettings.sanitizeCustomDns("   ", ipv6Enabled = true))
    }

    @Test
    fun configGeneratorUsesCustomDnsAndFallsBackToCloudflare() {
        val generator = ConfigGenerator(splitTunnelProvider = object : SplitTunnelProvider {
            override fun getExcludeLanCidrs(): String = ""
            override fun getSiteCidrs(site: SplitTunnelSite): String = ""
        })

        val customSettings = GeneratorSettings(
            dns = DnsOption.CUSTOM,
            customDns = "94.140.14.14, 94.140.15.15",
            ipv6Enabled = true
        )
        assertEquals("94.140.14.14, 94.140.15.15", generator.resolveEffectiveDns(customSettings))

        val invalidCustom = GeneratorSettings(
            dns = DnsOption.CUSTOM,
            customDns = "invalid-dns",
            ipv6Enabled = false
        )
        assertEquals("1.1.1.1, 1.0.0.1", generator.resolveEffectiveDns(invalidCustom))
    }

    @Test
    fun replaceDnsUpdatesOrInsertsInterfaceDnsLine() {
        val withDns = """
            [Interface]
            PrivateKey = abc
            DNS = 1.1.1.1

            [Peer]
            Endpoint = 162.159.192.1:2408
        """.trimIndent()
        val updated = AwgConfigSanitizer.replaceDns(withDns, "94.140.14.14, 94.140.15.15")
        assertTrue(updated.contains("DNS = 94.140.14.14, 94.140.15.15"))
        assertTrue(!updated.contains("DNS = 1.1.1.1"))

        val withoutDns = """
            [Interface]
            PrivateKey = abc

            [Peer]
            Endpoint = 162.159.192.1:2408
        """.trimIndent()
        val inserted = AwgConfigSanitizer.replaceDns(withoutDns, "9.9.9.9")
        assertTrue(inserted.contains("DNS = 9.9.9.9"))
    }

    @Test
    fun profileRenameOverridesTitlesAndPersistsInHistory() = runTest {
        val base = GeneratedConfig(
            id = "cfg-1",
            fileName = "Proton_NL_1.conf",
            content = "[Interface]\nPrivateKey = x\n[Peer]\nEndpoint = 1.2.3.4:51820",
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 1_700_000_000_000L,
            summary = "AWG 3.1 • NL",
            provider = VpnProvider.PROTON_VPN,
            serverName = "NL-FREE#1",
            countryCode = "NL"
        )
        val renamed = base.copy(customTitle = "Дом Wi-Fi Нидерланды")
        assertEquals("Дом Wi-Fi Нидерланды", renamed.displayTitle())
        assertEquals("Дом Wi-Fi Нидерланды", renamed.v2LocationCardTitle())
        assertTrue(base.displayTitle().contains("Нидерланды"))

        val historyFile = File(tempFolder.root, "history.json")
        val repo1 = HistoryRepository(historyFile)
        repo1.awaitLoaded()
        repo1.add(renamed)
        repo1.awaitIdleForTest()

        val repo2 = HistoryRepository(historyFile)
        repo2.awaitLoaded()
        assertEquals("Дом Wi-Fi Нидерланды", repo2.history.value.firstOrNull()?.customTitle)
    }

    @Test
    fun settingsTunerRunsEndpointPreflightAndRecordsScannedHits() = runTest {
        val generator = ConfigGenerator(splitTunnelProvider = object : SplitTunnelProvider {
            override fun getExcludeLanCidrs(): String = ""
            override fun getSiteCidrs(site: SplitTunnelSite): String = ""
        })
        val engine = SettingsTunerEngine(generator)
        val recordedEndpoints = mutableListOf<String>()

        val env = object : SettingsTunerEngine.Environment {
            override suspend fun runWhitelistPreflight(): DiagnosticsEngine.WhitelistProbeResult =
                DiagnosticsEngine.WhitelistProbeResult(
                    status = DiagnosticCheckStatus.OK,
                    detail = "OK",
                    suspected = false
                )

            override suspend fun fetchCredentials(): WarpCredentials = WarpCredentials(
                privKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                peerPub = WireGuardHandshakeBuilder.CLOUDFLARE_WARP_PUBLIC_KEY,
                clientIpv4 = "172.16.0.2/32",
                clientIpv6 = "2606:4700:110::2/128"
            )

            override fun getEndpointMemory(bucket: NetworkBucket): EndpointMemorySnapshot =
                EndpointMemorySnapshot(verifiedEndpoints = recordedEndpoints.toList())

            override fun recordEndpointSuccess(endpoint: String, latencyMs: Long?, bucket: NetworkBucket) {
                recordedEndpoints.remove(endpoint)
                recordedEndpoints.add(0, endpoint)
            }

            override fun recordEndpointFailure(endpoint: String, bucket: NetworkBucket) {}
            override fun recordSniSuccess(sni: String, bucket: NetworkBucket) {}
            override fun recordSniFailure(sni: String, bucket: NetworkBucket) {}
            override suspend fun disconnectVpn() {}

            override suspend fun connectVpn(
                config: GeneratedConfig,
                splitMode: AppSplitMode,
                splitPackages: Set<String>
            ): Result<Unit> = Result.success(Unit)

            override suspend fun awaitHandshake(timeoutMs: Long): Boolean = true

            override suspend fun verifyTunnelTraffic(requireTelegram: Boolean): DiagnosticsEngine.TunnelTrafficCheckResult =
                DiagnosticsEngine.TunnelTrafficCheckResult(
                    httpsOk = true,
                    telegramOk = true,
                    warpActive = true,
                    payload48kOk = true,
                    latencyMs = 45L,
                    speedKbps = 15_000,
                    exitColo = "FRA"
                )

            override suspend fun saveConfigToHistory(config: GeneratedConfig) {}
            override fun selectConfigId(configId: String) {}
            override fun saveNetworkRecipe(recipe: SavedNetworkRecipe) {}

            override val supportsEndpointPreflightScan: Boolean = true

            override suspend fun runEndpointPreflightScan(
                credentials: WarpCredentials,
                baseSettings: GeneratorSettings,
                bucket: NetworkBucket
            ): List<WarpScanResult> = listOf(
                WarpScanResult("188.114.97.42:878", "188.114.97.42", 878, avgRttMs = 34, minRttMs = 34, lossPercent = 0, responses = 1, probesSent = 1),
                WarpScanResult("162.159.192.11:2408", "162.159.192.11", 2408, avgRttMs = 52, minRttMs = 52, lossPercent = 0, responses = 1, probesSent = 1)
            )
        }

        val finalState = engine.run(
            env = env,
            identity = NetworkIdentity(bucket = NetworkBucket.WIFI, profileKey = "wifi", displayLabel = "Wi-Fi"),
            baseSettings = GeneratorSettings(),
            goal = TunerGoal.WEB_ONLY,
            mode = TunerMode.FAST,
            savedRecipe = null,
            existingCredentials = null,
            ignoreWhitelist = true,
            currentConfig = null,
            onState = {}
        )

        assertEquals(TunerPhase.COMPLETED, finalState.phase)
        val preflightStep = finalState.steps.firstOrNull {
            it.id == SettingsTunerEngine.WARP_PREFLIGHT_SCAN_STEP_ID
        }
        assertTrue(preflightStep != null && preflightStep.status == TunerStepStatus.SUCCESS)
        assertTrue(recordedEndpoints.contains("188.114.97.42:878"))
        assertEquals("188.114.97.42:878", finalState.winner?.endpoint)
    }
}

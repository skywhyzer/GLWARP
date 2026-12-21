package com.glwarp.app.viewmodel

import com.glwarp.app.core.ConfigGenerator
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.core.SplitTunnelProvider
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.ProtonStoredCredentials
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.vpn.AwgConfigSanitizer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class GlwarpViewModelFallbackTest {

    private fun cfg(
        id: String,
        name: String,
        endpoint: String,
        createdAt: Long = 0L,
        provider: VpnProvider = VpnProvider.PROTON_VPN
    ) = GeneratedConfig(
        id = id,
        fileName = name,
        content = "[Interface]\nPrivateKey = a\n[Peer]\nPublicKey = b\nEndpoint = $endpoint",
        target = GeneratorTarget.AWG_V2,
        createdAtMillis = createdAt,
        summary = name,
        provider = provider
    )

    private fun server(country: String, load: Int) = ProtonServer(
        id = "$country-$load",
        name = "$country-FREE#$load",
        exitCountry = country,
        load = load,
        entryIp = "203.0.113.1",
        publicKey = "key"
    )

    @Test
    fun `buildFallbackConfigs excludes the primary config by id even with another endpoint`() {
        val primary = cfg("p", "primary", "10.0.0.1:500")
        val sameIdOtherEndpoint = cfg("p", "primary-copy", "10.0.0.9:443", createdAt = 999L)
        val other = cfg("o", "other", "10.0.0.2:500")

        val result = GlwarpViewModel.buildFallbackConfigs(
            primary = primary,
            history = listOf(sameIdOtherEndpoint, other),
            memory = EndpointMemorySnapshot(),
            maxFallbacks = 5
        )

        assertEquals(listOf("o"), result.map { it.id })
    }

    @Test
    fun `buildFallbackConfigs never exceeds maxFallbacks`() {
        val primary = cfg("p", "primary", "10.0.0.1:500")
        val history = (1..5).map { cfg("c$it", "c$it", "10.0.0.${it + 1}:500") }

        assertEquals(2, GlwarpViewModel.buildFallbackConfigs(primary, history, EndpointMemorySnapshot(), 2).size)
        assertEquals(1, GlwarpViewModel.buildFallbackConfigs(primary, history, EndpointMemorySnapshot(), 1).size)
        assertEquals(5, GlwarpViewModel.buildFallbackConfigs(primary, history, EndpointMemorySnapshot(), 10).size)
    }

    @Test
    fun `buildFallbackConfigs deduplicates by host preferring the verified endpoint`() {
        val primary = cfg("p", "primary", "10.0.0.1:500")
        val verified = cfg("v", "same-host-443", "10.0.0.7:443")
        val newerUnverified = cfg("u", "same-host-500", "10.0.0.7:500", createdAt = 999L)
        val memory = EndpointMemorySnapshot(verifiedEndpoints = listOf("10.0.0.7:443"))

        val result = GlwarpViewModel.buildFallbackConfigs(
            primary = primary,
            history = listOf(newerUnverified, verified),
            memory = memory,
            maxFallbacks = 5
        )

        assertEquals(listOf("v"), result.map { it.id })
    }

    @Test
    fun `buildFallbackConfigs deduplicates hosts case-insensitively`() {
        val primary = cfg("p", "primary", "10.0.0.1:500")
        val upper = cfg("a", "upper", "EXAMPLE.COM:500")
        val lower = cfg("b", "lower", "example.com:443")

        val result = GlwarpViewModel.buildFallbackConfigs(
            primary = primary,
            history = listOf(upper, lower),
            memory = EndpointMemorySnapshot(),
            maxFallbacks = 5
        )

        assertEquals(listOf("a"), result.map { it.id })
    }

    @Test
    fun `buildFallbackConfigs puts recently failed endpoints last`() {
        val primary = cfg("p", "primary", "10.0.0.1:500")
        val healthyOlder = cfg("h", "healthy", "10.0.0.2:500", createdAt = 100L)
        val failedNewer = cfg("f", "failed", "10.0.0.3:500", createdAt = 900L)
        val memory = EndpointMemorySnapshot(recentlyFailedEndpoints = setOf("10.0.0.3:500"))

        // Without the failure penalty the newer config would rank first by createdAt
        val result = GlwarpViewModel.buildFallbackConfigs(
            primary = primary,
            history = listOf(failedNewer, healthyOlder),
            memory = memory,
            maxFallbacks = 5
        )

        assertEquals(listOf("h", "f"), result.map { it.id })
    }

    @Test
    fun `buildFallbackConfigs skips configs without endpoint and handles empty history`() {
        val primary = cfg("p", "primary", "10.0.0.1:500")
        val noEndpoint = GeneratedConfig(
            id = "n",
            fileName = "no-endpoint",
            content = "[Interface]\nPrivateKey = a",
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 1L,
            summary = "no-endpoint"
        )

        assertTrue(GlwarpViewModel.buildFallbackConfigs(primary, listOf(noEndpoint), EndpointMemorySnapshot(), 5).isEmpty())
        assertTrue(GlwarpViewModel.buildFallbackConfigs(primary, emptyList(), EndpointMemorySnapshot(), 5).isEmpty())
    }

    @Test
    fun `buildFallbackConfigs excludes WARP profiles for a Proton primary`() {
        val protonPrimary = cfg("p", "proton", "185.107.56.28:500")
        val protonFallback = cfg("p2", "proton2", "149.34.244.154:500")
        val warpFallback = cfg("w", "warp", "8.47.69.3:894", provider = VpnProvider.CLOUDFLARE_WARP)

        val result = GlwarpViewModel.buildFallbackConfigs(
            primary = protonPrimary,
            history = listOf(warpFallback, protonFallback),
            memory = EndpointMemorySnapshot()
        )

        assertEquals(listOf("p2"), result.map { it.id })
        assertEquals(listOf(VpnProvider.PROTON_VPN), result.map { it.provider })
    }

    @Test
    fun `applyProtonPrivateKey rewrites key and preserves Proton metadata AWG 3_1 and endpoint`() {
        val content = """
            [Interface]
            PrivateKey = oldKey
            Address = 10.2.0.2/32
            DNS = 1.1.1.1, 1.0.0.1
            MTU = 1280
            Jc = 120
            Jmin = 25
            Jmax = 1000
            I1 = <b 0xc50000000101e100002d4a1975e409ed631c0bbd15481c9b66f00e17ede90a93ee87b77792423dcf3691b376750177e7e747e6f3d4c3c3>
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140
            KeepaliveTimeout = 8-14

            [Peer]
            PublicKey = peerKey
            Endpoint = 185.107.56.28:500
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()
        val config = GeneratedConfig(
            id = "p",
            fileName = "Proton_NL_123_500.conf",
            content = content,
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 100L,
            summary = "Proton VPN • AWG 3.1",
            usedSniDomain = "ivi.ru",
            provider = VpnProvider.PROTON_VPN,
            serverName = "NL-FREE#123"
        )
        val creds = ProtonStoredCredentials(
            sessionJson = "",
            sessionExpiresAtMillis = 0L,
            wgPrivateKeyBase64 = "newKey",
            certificateRegistered = true
        )

        val synced = GlwarpViewModel.applyProtonPrivateKey(config, creds)

        assertTrue(synced.content.contains("PrivateKey = newKey"))
        assertFalse(synced.content.contains("PrivateKey = oldKey"))
        assertTrue(synced.content.contains("Jc = 120"))
        assertTrue(synced.content.contains("Jmin = 25"))
        assertTrue(synced.content.contains("Jmax = 1000"))
        assertTrue(synced.content.contains("MTU = 1280"))
        assertTrue(synced.content.contains("ContentPaddingAddition = 16-64"))
        assertTrue(synced.content.contains("RekeyAfterTime = 110-140"))
        assertTrue(synced.content.contains("KeepaliveTimeout = 8-14"))
        assertTrue(synced.content.contains("Endpoint = 185.107.56.28:500"))
        assertEquals("ivi.ru", synced.usedSniDomain)
        assertEquals(VpnProvider.PROTON_VPN, synced.provider)
        assertEquals("Proton_NL_123_500.conf", synced.fileName)
        assertEquals("NL-FREE#123", synced.serverName)
        assertEquals("p", synced.id)
    }

    @Test
    fun `applyProtonPrivateKey leaves configs untouched without certificate or for WARP`() {
        val proton = cfg("p", "proton", "185.107.56.28:500")
        val warp = cfg("w", "warp", "8.47.69.3:894", provider = VpnProvider.CLOUDFLARE_WARP)
        val noCert = ProtonStoredCredentials(wgPrivateKeyBase64 = "newKey", certificateRegistered = false)
        val blankKey = ProtonStoredCredentials(wgPrivateKeyBase64 = "", certificateRegistered = true)
        val registered = ProtonStoredCredentials(wgPrivateKeyBase64 = "newKey", certificateRegistered = true)

        assertEquals(proton, GlwarpViewModel.applyProtonPrivateKey(proton, noCert))
        assertEquals(proton, GlwarpViewModel.applyProtonPrivateKey(proton, blankKey))
        assertEquals(warp, GlwarpViewModel.applyProtonPrivateKey(warp, registered))
    }

    private fun quicProtonConfig(
        sni: String = "kopilkaurokov.ru",
        listenPort: Int? = 30_000,
        customI1Enabled: Boolean = false,
        customI1Domain: String = ""
    ): GeneratedConfig {
        val i1 = QuicMaskGenerator.generateI1Line(sni)
        val portLine = if (listenPort != null) "ListenPort = $listenPort\n" else ""
        val content = """
            [Interface]
            PrivateKey = oldKey
            Address = 10.2.0.2/32
            DNS = 1.1.1.1, 1.0.0.1
            MTU = 1280
            S1 = 0
            S2 = 0
            S3 = 0
            S4 = 0
            Jc = 120
            Jmin = 25
            Jmax = 1000
            H1 = 1
            H2 = 2
            H3 = 3
            H4 = 4
            $portLine$i1
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140
            KeepaliveTimeout = 8-14

            [Peer]
            PublicKey = peerKey
            Endpoint = 185.107.56.28:500
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()
        return GeneratedConfig(
            id = "p",
            fileName = "Proton_NL_123_500.conf",
            content = content,
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 100L,
            summary = "Proton VPN • AWG 3.1",
            usedSniDomain = sni,
            provider = VpnProvider.PROTON_VPN,
            serverName = "NL-FREE#123"
        )
    }

    @Test
    fun `prepareProtonConfigForConnect applies remembered RU SNI and rotates local ListenPort while preserving tunnel params`() {
        val config = quicProtonConfig(sni = "kopilkaurokov.ru", listenPort = 30_000)
        val memory = EndpointMemorySnapshot(preferredSni = "dnevnik.ru")
        val prepared = GlwarpViewModel.prepareProtonConfigForConnect(
            config = config,
            memory = memory,
            settings = GeneratorSettings()
        )

        assertEquals(config.id, prepared.id)
        assertEquals("dnevnik.ru", prepared.usedSniDomain)
        val i1Line = prepared.content.lines().first { it.startsWith("I1 = ") }
        assertEquals("dnevnik.ru", QuicMaskGenerator.extractSniFromI1(i1Line))
        assertNotEquals(30_000, AwgConfigSanitizer.extractListenPort(prepared.content))
        assertTrue(AwgConfigSanitizer.extractListenPort(prepared.content) in 20_000..60_000)
        assertTrue(prepared.content.contains("Jc = 120"))
        assertTrue(prepared.content.contains("Jmin = 25"))
        assertTrue(prepared.content.contains("Jmax = 1000"))
        assertTrue(prepared.content.contains("MTU = 1280"))
        assertTrue(prepared.content.contains("H1 = 1"))
        assertTrue(prepared.content.contains("H2 = 2"))
        assertTrue(prepared.content.contains("H3 = 3"))
        assertTrue(prepared.content.contains("H4 = 4"))
        assertTrue(prepared.content.contains("S1 = 0"))
        assertTrue(prepared.content.contains("ContentPaddingAddition = 16-64"))
        assertEquals("185.107.56.28:500", AwgConfigSanitizer.extractEndpoint(prepared.content))
    }

    @Test
    fun `prepareProtonConfigForConnect ignores failed or non-neutral remembered SNI and keeps custom I1`() {
        val config = quicProtonConfig(sni = "ivi.ru", listenPort = null)
        val failedPreferred = GlwarpViewModel.prepareProtonConfigForConnect(
            config = config,
            memory = EndpointMemorySnapshot(
                preferredSni = "dnevnik.ru",
                recentlyFailedSni = setOf("dnevnik.ru")
            ),
            settings = GeneratorSettings()
        )
        assertEquals("ivi.ru", failedPreferred.usedSniDomain)

        val nonNeutralPreferred = GlwarpViewModel.prepareProtonConfigForConnect(
            config = config,
            memory = EndpointMemorySnapshot(preferredSni = "example.com"),
            settings = GeneratorSettings()
        )
        assertEquals("ivi.ru", nonNeutralPreferred.usedSniDomain)

        val customConfig = quicProtonConfig(sni = "example.org", listenPort = null)
        val customPrepared = GlwarpViewModel.prepareProtonConfigForConnect(
            config = customConfig,
            memory = EndpointMemorySnapshot(preferredSni = "dnevnik.ru"),
            settings = GeneratorSettings(customI1Enabled = true, customI1Domain = "example.org")
        )
        assertEquals("example.org", customPrepared.usedSniDomain)
    }

    @Test
    fun `prepareProtonConfigForConnect leaves WARP profiles untouched`() {
        val warp = cfg("w", "warp", "8.47.69.3:894", provider = VpnProvider.CLOUDFLARE_WARP)
        val prepared = GlwarpViewModel.prepareProtonConfigForConnect(
            config = warp,
            memory = EndpointMemorySnapshot(preferredSni = "dnevnik.ru"),
            settings = GeneratorSettings()
        )
        assertEquals(warp, prepared)
    }

    @Test
    fun `collectKnownWarpEndpoints combines WARP history and endpoint memory but skips Proton`() {
        val warp = cfg("w", "warp", "162.159.192.9:2408", provider = VpnProvider.CLOUDFLARE_WARP)
        val proton = cfg("p", "proton", "185.107.56.28:500", provider = VpnProvider.PROTON_VPN)
        val memory = EndpointMemorySnapshot(
            verifiedEndpoints = listOf("8.39.214.3:4177"),
            recentlyFailedEndpoints = setOf("188.114.96.4:854")
        )

        val result = GlwarpViewModel.collectKnownWarpEndpoints(listOf(warp, proton), memory)

        assertEquals(
            setOf("162.159.192.9:2408", "8.39.214.3:4177", "188.114.96.4:854"),
            result
        )
    }

    @Test
    fun `needsFreshWarpConfig recreates only forced missing or recently failed WARP profiles`() {
        val warp = cfg("w", "warp", "162.159.192.9:2408", provider = VpnProvider.CLOUDFLARE_WARP)
        val proton = cfg("p", "proton", "185.107.56.28:500", provider = VpnProvider.PROTON_VPN)
        val failedMemory = EndpointMemorySnapshot(
            recentlyFailedEndpoints = setOf("162.159.192.9:2408")
        )

        assertTrue(GlwarpViewModel.needsFreshWarpConfig(null, false, EndpointMemorySnapshot()))
        assertTrue(GlwarpViewModel.needsFreshWarpConfig(warp, true, EndpointMemorySnapshot()))
        assertFalse(GlwarpViewModel.needsFreshWarpConfig(warp, false, EndpointMemorySnapshot()))
        assertTrue(GlwarpViewModel.needsFreshWarpConfig(warp, false, failedMemory))
        assertFalse(GlwarpViewModel.needsFreshWarpConfig(proton, false, failedMemory))
        assertTrue(
            GlwarpViewModel.needsFreshWarpConfig(
                warp.copy(content = "[Interface]\nPrivateKey = a\n[Peer]\nPublicKey = b"),
                false,
                EndpointMemorySnapshot()
            )
        )
    }

    @Test
    fun `protonServerRegionTier prefers low-load european servers`() {
        assertEquals(0, GlwarpViewModel.protonServerRegionTier(server("NL", 50)))
        // Country is trimmed and case-insensitive, load just below the limit is still preferred
        assertEquals(0, GlwarpViewModel.protonServerRegionTier(server(" nl ", 84)))
        // Load at or above the limit pushes the server to the second tier
        assertEquals(1, GlwarpViewModel.protonServerRegionTier(server("NL", 85)))
        assertEquals(1, GlwarpViewModel.protonServerRegionTier(server("NL", 99)))
        // Non-European or unknown countries are always second tier
        assertEquals(1, GlwarpViewModel.protonServerRegionTier(server("US", 10)))
        assertEquals(1, GlwarpViewModel.protonServerRegionTier(server("", 0)))
    }

    private class FakeSplitTunnelProvider : SplitTunnelProvider {
        override fun getExcludeLanCidrs(): String = "1.0.0.0/8, 128.0.0.0/3, ::/1"

        override fun getSiteCidrs(site: SplitTunnelSite): String = "10.0.${site.ordinal}.0/24"
    }

    private val realGenerator = ConfigGenerator(FakeSplitTunnelProvider())

    private fun warpConf(
        privateKey: String,
        address: String = "172.16.0.2/32",
        publicKey: String = "peerPub=",
        endpoint: String = "162.159.192.1:2408"
    ): String = """
        [Interface]
        PrivateKey = $privateKey
        Address = $address

        [Peer]
        PublicKey = $publicKey
        Endpoint = $endpoint
    """.trimIndent()

    private val extractPrivateKey: (String) -> WarpCredentials? = { content ->
        content.lineSequence()
            .firstOrNull { it.trim().startsWith("PrivateKey") }
            ?.substringAfter('=')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                WarpCredentials(
                    privKey = it,
                    peerPub = "pub",
                    clientIpv4 = "1.1.1.1/32",
                    clientIpv6 = ""
                )
            }
    }

    @Test
    fun `findLocalWarpCredentials prefers the selected WARP profile`() {
        val older = cfg("a", "a", "10.0.0.1:500", createdAt = 100L, provider = VpnProvider.CLOUDFLARE_WARP)
            .copy(content = warpConf("keyA"))
        val selected = cfg("b", "b", "10.0.0.2:500", createdAt = 200L, provider = VpnProvider.CLOUDFLARE_WARP)
            .copy(content = warpConf("keyB"))

        val creds = GlwarpViewModel.findLocalWarpCredentials(
            history = listOf(older, selected),
            selectedConfigId = selected.id,
            activeConfig = null,
            extractCredentials = extractPrivateKey
        )

        assertEquals("keyB", creds?.privKey)
    }

    @Test
    fun `findLocalWarpCredentials ignores Proton profiles even when selected`() {
        val proton = cfg("p", "proton", "185.107.56.28:500", provider = VpnProvider.PROTON_VPN)
            .copy(content = warpConf("protonKey"))
        val warp = cfg("w", "warp", "162.159.192.9:2408", provider = VpnProvider.CLOUDFLARE_WARP)
            .copy(content = warpConf("warpKey"))

        val fromProtonSelection = GlwarpViewModel.findLocalWarpCredentials(
            history = listOf(proton, warp),
            selectedConfigId = proton.id,
            activeConfig = null,
            extractCredentials = extractPrivateKey
        )
        assertEquals("warpKey", fromProtonSelection?.privKey)

        val onlyProton = GlwarpViewModel.findLocalWarpCredentials(
            history = listOf(proton),
            selectedConfigId = proton.id,
            activeConfig = null,
            extractCredentials = extractPrivateKey
        )
        assertNull(onlyProton)
    }

    @Test
    fun `findLocalWarpCredentials uses active or another saved WARP profile when selection is absent`() {
        val first = cfg("a", "a", "10.0.0.1:500", provider = VpnProvider.CLOUDFLARE_WARP)
            .copy(content = warpConf("keyA"))
        val activeSaved = cfg("live", "live", "10.0.0.9:500", provider = VpnProvider.CLOUDFLARE_WARP)
            .copy(content = warpConf("keyLive"))

        // Active profile is also in history: it must win over the older history entry.
        val withActive = GlwarpViewModel.findLocalWarpCredentials(
            history = listOf(first, activeSaved),
            selectedConfigId = "missing",
            activeConfig = activeSaved,
            extractCredentials = extractPrivateKey
        )
        assertEquals("keyLive", withActive?.privKey)

        val historyOnly = GlwarpViewModel.findLocalWarpCredentials(
            history = listOf(first),
            selectedConfigId = null,
            activeConfig = null,
            extractCredentials = extractPrivateKey
        )
        assertEquals("keyA", historyOnly?.privKey)
    }

    @Test
    fun `findLocalWarpCredentials returns null when no WARP profile has usable credentials`() {
        val proton = cfg("p", "proton", "185.107.56.28:500", provider = VpnProvider.PROTON_VPN)
        assertNull(
            GlwarpViewModel.findLocalWarpCredentials(
                history = emptyList(),
                selectedConfigId = null,
                activeConfig = null,
                extractCredentials = extractPrivateKey
            )
        )
        assertNull(
            GlwarpViewModel.findLocalWarpCredentials(
                history = listOf(proton),
                selectedConfigId = null,
                activeConfig = null,
                extractCredentials = extractPrivateKey
            )
        )
        val noAddress = cfg("w", "warp", "162.159.192.9:2408", provider = VpnProvider.CLOUDFLARE_WARP)
            .copy(content = "[Interface]\nPrivateKey = only_priv=\n[Peer]\nPublicKey = pub=")
        assertNull(
            GlwarpViewModel.findLocalWarpCredentials(
                history = listOf(noAddress),
                selectedConfigId = noAddress.id,
                activeConfig = null,
                extractCredentials = realGenerator::extractWarpCredentials
            )
        )
    }

    @Test
    fun `findLocalWarpCredentials extracts IPv4 and IPv6 from a saved WARP profile with a real generator`() {
        val proton = GeneratedConfig(
            id = "p",
            fileName = "Proton_NL.conf",
            content = warpConf("protonPriv", address = "10.2.0.2/32", publicKey = "protonPub="),
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 2L,
            summary = "Proton",
            provider = VpnProvider.PROTON_VPN
        )
        val warp = GeneratedConfig(
            id = "w",
            fileName = "WARPv2_42.conf",
            content = warpConf(
                privateKey = "warpPriv=",
                address = "172.16.0.2/32, 2606:4700:110::2/128",
                publicKey = "warpPub="
            ),
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 1L,
            summary = "WARP",
            provider = VpnProvider.CLOUDFLARE_WARP
        )

        val creds = GlwarpViewModel.findLocalWarpCredentials(
            history = listOf(proton, warp),
            selectedConfigId = proton.id,
            activeConfig = null,
            extractCredentials = realGenerator::extractWarpCredentials
        )

        assertNotNull(creds)
        assertEquals("warpPriv=", creds!!.privKey)
        assertEquals("warpPub=", creds.peerPub)
        assertEquals("172.16.0.2/32", creds.clientIpv4)
        assertEquals("2606:4700:110::2/128", creds.clientIpv6)
    }

    @Test
    fun `findLocalWarpCredentials skips WARP profiles without usable credentials`() {
        val broken = cfg("broken", "broken", "162.159.192.9:2408", provider = VpnProvider.CLOUDFLARE_WARP)
            .copy(content = "[Interface]\nPrivateKey = broken=\n[Peer]\nPublicKey = pub=")
        val good = cfg("good", "good", "162.159.192.10:2408", provider = VpnProvider.CLOUDFLARE_WARP)
            .copy(content = warpConf("goodKey"))

        val creds = GlwarpViewModel.findLocalWarpCredentials(
            history = listOf(broken, good),
            selectedConfigId = broken.id,
            activeConfig = null,
            extractCredentials = realGenerator::extractWarpCredentials
        )

        assertEquals("goodKey", creds?.privKey)
    }

    @Test
    fun `cleanVerifiedConfigForPersistence strips split tunneling and keeps endpoint SNI AWG keys and CRLF`() {
        val content = listOf(
            "[Interface]",
            "PrivateKey = priv",
            "Address = 172.16.0.2/32",
            "Jc = 120",
            "I1 = <b 0xabc>",
            "IncludedApplications = com.example",
            "ExcludedApplications = org.other",
            "",
            "[Peer]",
            "PublicKey = pub",
            "Endpoint = 162.159.192.1:2408"
        ).joinToString("\r\n")
        val config = GeneratedConfig(
            id = "w",
            fileName = "WARPv2_42.conf",
            content = content,
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 1L,
            summary = "AWG 2.0",
            usedSniDomain = "ivi.ru",
            provider = VpnProvider.CLOUDFLARE_WARP
        )

        val cleaned = GlwarpViewModel.cleanVerifiedConfigForPersistence(config)

        assertFalse(cleaned.content.contains("IncludedApplications"))
        assertFalse(cleaned.content.contains("ExcludedApplications"))
        assertTrue(cleaned.content.contains("Endpoint = 162.159.192.1:2408"))
        assertTrue(cleaned.content.contains("Jc = 120"))
        assertTrue(cleaned.content.contains("I1 = <b 0xabc>"))
        assertTrue(cleaned.content.contains("\r\n"))
        assertEquals(config.id, cleaned.id)
        assertEquals(config.fileName, cleaned.fileName)
        assertEquals(config.summary, cleaned.summary)
        assertEquals(config.usedSniDomain, cleaned.usedSniDomain)
        assertEquals(VpnProvider.CLOUDFLARE_WARP, cleaned.provider)
    }

    @Test
    fun `resolveWarpCredentialsForGeneration uses saved WARP keys locally without network call`() = runTest {
        val localCreds = WarpCredentials("localPriv=", "localPub=", "172.16.0.2", "2606::2")
        var remoteCalls = 0

        val resolved = GlwarpViewModel.resolveWarpCredentialsForGeneration(
            hasCachedKeys = false,
            forceFreshKeys = false,
            localCredentials = { localCreds },
            fetchRemote = {
                remoteCalls++
                error("Network must not be called when saved WARP keys exist")
            }
        )

        assertEquals(localCreds, resolved.credentials)
        assertFalse(resolved.usedOfflineFallbackAfterApiFailure)
        assertEquals(0, remoteCalls)
    }

    @Test
    fun `resolveWarpCredentialsForGeneration falls back to saved keys if forced refresh API fails`() = runTest {
        val localCreds = WarpCredentials("localPriv=", "localPub=", "172.16.0.2", "2606::2")
        var remoteCalls = 0
        var receivedForceRefresh: Boolean? = null

        val resolved = GlwarpViewModel.resolveWarpCredentialsForGeneration(
            hasCachedKeys = false,
            forceFreshKeys = true,
            localCredentials = { localCreds },
            fetchRemote = { forceRefresh ->
                remoteCalls++
                receivedForceRefresh = forceRefresh
                throw IOException("TSPU blocked all endpoints")
            }
        )

        assertEquals(localCreds, resolved.credentials)
        assertTrue(resolved.usedOfflineFallbackAfterApiFailure)
        assertEquals(1, remoteCalls)
        assertEquals(true, receivedForceRefresh)
    }

    @Test
    fun `resolveWarpCredentialsForGeneration calls remote API when no saved WARP keys exist`() = runTest {
        val remoteCreds = WarpCredentials("remotePriv=", "remotePub=", "172.16.0.3", "2606::3")
        var remoteCalls = 0

        val resolved = GlwarpViewModel.resolveWarpCredentialsForGeneration(
            hasCachedKeys = false,
            forceFreshKeys = false,
            localCredentials = { null },
            fetchRemote = {
                remoteCalls++
                remoteCreds
            }
        )

        assertEquals(remoteCreds, resolved.credentials)
        assertFalse(resolved.usedOfflineFallbackAfterApiFailure)
        assertEquals(1, remoteCalls)
    }

    @Test
    fun `resolveWarpCredentialsForGeneration propagates error when remote fails and no local keys exist`() = runTest {
        try {
            GlwarpViewModel.resolveWarpCredentialsForGeneration(
                hasCachedKeys = false,
                forceFreshKeys = false,
                localCredentials = { null },
                fetchRemote = { throw IOException("offline") }
            )
            fail("Expected IOException")
        } catch (e: IOException) {
            assertEquals("offline", e.message)
        }
    }
}

package com.glwarp.app.viewmodel

import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.ProtonStoredCredentials
import com.glwarp.app.model.VpnProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}

package com.glwarp.app.vpn

import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.VpnProvider
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class GlwarpVpnManagerTest {

    private val clientKeyPair = KeyPair()
    private val peerKeyPair = KeyPair()

    private fun protonConfig(endpoint: String = "185.107.56.28:500"): String = """
        [Interface]
        PrivateKey = ${clientKeyPair.privateKey.toBase64()}
        Address = 10.2.0.2/32
        DNS = 1.1.1.1, 1.0.0.1
        MTU = 1280
        S1 = 0
        S2 = 0
        S3 = 0
        S4 = 0
        Jc = 6
        Jmin = 10
        Jmax = 50
        H1 = 1
        H2 = 2
        H3 = 3
        H4 = 4
        I1 = <b 0xc50000000101e100002d4a1975e409ed631c0bbd15481c9b66f00e17ede90a93ee87b77792423dcf3691b376750177e7e747e6f3d4c3c3>
        ContentPaddingAddition = 16-64
        RekeyAfterTime = 110-140
        KeepaliveTimeout = 8-14

        [Peer]
        PublicKey = ${peerKeyPair.publicKey.toBase64()}
        Endpoint = $endpoint
        AllowedIPs = 0.0.0.0/0
        PersistentKeepalive = 20
    """.trimIndent()

    @Test
    fun `shouldTrustTunnelTraffic requires handshake and growing RX threshold`() {
        assertFalse(GlwarpVpnManager.shouldTrustTunnelTraffic(0L, 8192L))
        assertFalse(GlwarpVpnManager.shouldTrustTunnelTraffic(1_000L, 1024L))
        assertTrue(GlwarpVpnManager.shouldTrustTunnelTraffic(1_000L, 2048L))
        assertTrue(GlwarpVpnManager.shouldTrustTunnelTraffic(1_000L, 4096L))
    }

    @Test
    fun `in-app verification probe is only used when own app is routed through VPN`() {
        assertTrue(GlwarpVpnManager.canProbeTunnelFromApp(AppSplitMode.ALL))
        assertTrue(GlwarpVpnManager.canProbeTunnelFromApp(AppSplitMode.EXCLUDE))
        assertFalse(GlwarpVpnManager.canProbeTunnelFromApp(AppSplitMode.INCLUDE))
    }

    @Test
    fun `shouldTriggerVerificationRecovery never kills Proton with handshake and rising RX`() {
        assertFalse(
            GlwarpVpnManager.shouldTriggerVerificationRecovery(
                provider = VpnProvider.PROTON_VPN,
                verificationSucceeded = false,
                lastHandshakeMillis = 1_000L,
                rxBytes = 4096L,
                autoRecovery = true,
                networkAvailable = true,
                currentAttempt = 0,
                maxRecoveries = 4
            )
        )
        assertTrue(
            GlwarpVpnManager.shouldTriggerVerificationRecovery(
                provider = VpnProvider.PROTON_VPN,
                verificationSucceeded = false,
                lastHandshakeMillis = 0L,
                rxBytes = 0L,
                autoRecovery = true,
                networkAvailable = true,
                currentAttempt = 0,
                maxRecoveries = 4
            )
        )
        assertFalse(
            GlwarpVpnManager.shouldTriggerVerificationRecovery(
                provider = VpnProvider.PROTON_VPN,
                verificationSucceeded = false,
                lastHandshakeMillis = 0L,
                rxBytes = 0L,
                autoRecovery = false,
                networkAvailable = true,
                currentAttempt = 0,
                maxRecoveries = 4
            )
        )
        assertFalse(
            GlwarpVpnManager.shouldTriggerVerificationRecovery(
                provider = VpnProvider.PROTON_VPN,
                verificationSucceeded = false,
                lastHandshakeMillis = 0L,
                rxBytes = 0L,
                autoRecovery = true,
                networkAvailable = true,
                currentAttempt = 4,
                maxRecoveries = 4
            )
        )
        assertFalse(
            GlwarpVpnManager.shouldTriggerVerificationRecovery(
                provider = VpnProvider.PROTON_VPN,
                verificationSucceeded = true,
                lastHandshakeMillis = 0L,
                rxBytes = 0L,
                autoRecovery = true,
                networkAvailable = true,
                currentAttempt = 0,
                maxRecoveries = 4
            )
        )
    }

    @Test
    fun `max recoveries and stall timeouts are conservative for Proton`() {
        assertEquals(5, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.PROTON_VPN, 2))
        assertEquals(5, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.PROTON_VPN, 1))
        assertEquals(
            GlwarpVpnManager.SAME_SERVER_MAX_ROTATIONS + 1,
            GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.CLOUDFLARE_WARP, 1)
        )
        assertEquals(8_000L, GlwarpVpnManager.handshakeStallTimeoutMsForProvider(VpnProvider.PROTON_VPN))
        assertEquals(7_000L, GlwarpVpnManager.handshakeStallTimeoutMsForProvider(VpnProvider.CLOUDFLARE_WARP))
        assertEquals(30_000L, GlwarpVpnManager.rxStallTimeoutMsForProvider(VpnProvider.PROTON_VPN))
        assertEquals(15_000L, GlwarpVpnManager.rxStallTimeoutMsForProvider(VpnProvider.CLOUDFLARE_WARP))
    }

    @Test
    fun `proton recovery SNI selection prefers reliable RU SNI and avoids current and failed`() {
        // Flaky domains such as ivi.ru/kopilkaurokov.ru must not be picked ahead of dnevnik.ru.
        assertEquals("dnevnik.ru", GlwarpVpnManager.selectProtonRecoverySni("kopilkaurokov.ru", 1))
        assertEquals("dnevnik.ru", GlwarpVpnManager.selectProtonRecoverySni("ivi.ru", 1))
        assertEquals("ozon.ru", GlwarpVpnManager.selectProtonRecoverySni("dnevnik.ru", 1))

        assertEquals(
            "dnevnik.ru",
            GlwarpVpnManager.selectProtonRecoverySni(
                currentSni = "ivi.ru",
                attempt = 1,
                preferredSni = "dnevnik.ru"
            )
        )
        assertEquals(
            "ozon.ru",
            GlwarpVpnManager.selectProtonRecoverySni(
                currentSni = "kopilkaurokov.ru",
                attempt = 2,
                recentlyFailedSni = setOf("dnevnik.ru"),
                preferredSni = "dnevnik.ru"
            )
        )

        val picked = GlwarpVpnManager.selectProtonRecoverySni(
            currentSni = "ivi.ru",
            attempt = 3,
            recentlyFailedSni = setOf("kopilkaurokov.ru", "gosuslugi.ru", "dnevnik.ru")
        )
        assertNotEquals("ivi.ru", picked)
        assertNotEquals("kopilkaurokov.ru", picked)
        assertNotEquals("gosuslugi.ru", picked)
        assertNotEquals("dnevnik.ru", picked)
        assertTrue(picked in GlwarpVpnManager.PROTON_RECOVERY_SNI_DOMAINS)
    }

    @Test
    fun `proton recovery mutation keeps endpoint port and AWG 3_1 keys but rotates local port and I1`() {
        val base = protonConfig("185.107.56.28:500")
        val mutation = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = "ivi.ru",
            attempt = 1,
            currentLocalPort = null
        )

        assertEquals("185.107.56.28:500", AwgConfigSanitizer.extractEndpoint(mutation.configText))
        assertEquals(500, AwgConfigSanitizer.extractEndpointPort(mutation.configText))
        assertTrue(mutation.sni in GlwarpVpnManager.PROTON_RECOVERY_SNI_DOMAINS)
        assertTrue(mutation.localPort in 20_000..60_000)
        assertEquals(mutation.localPort, AwgConfigSanitizer.extractListenPort(mutation.configText))
        assertFalse(mutation.configText.contains(base.lines().first { it.startsWith("I1 = ") }))
        assertTrue(mutation.configText.contains("I1 = <b 0x"))
        assertTrue(mutation.configText.contains("ContentPaddingAddition = 16-64"))
        assertTrue(mutation.configText.contains("RekeyAfterTime = 110-140"))
        assertTrue(mutation.configText.contains("KeepaliveTimeout = 8-14"))
        assertTrue(mutation.configText.contains("Jc = 6"))
        assertTrue(mutation.configText.contains("MTU = 1280"))

        val parsed = Config.parse(BufferedReader(StringReader(mutation.configText)))
        assertEquals(mutation.localPort, parsed.`interface`.listenPort.orElse(null))
        assertEquals(500, parsed.peers[0].endpoint.orElse(null)?.port)

        val second = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = mutation.sni,
            attempt = 2,
            currentLocalPort = mutation.localPort
        )
        assertEquals("185.107.56.28:500", AwgConfigSanitizer.extractEndpoint(second.configText))
        assertNotEquals(mutation.localPort, second.localPort)
        assertNotEquals(mutation.sni, second.sni)
        assertEquals("ozon.ru", second.sni)
        assertTrue(second.configText.contains("ContentPaddingAddition = 16-64"))
        assertTrue(second.configText.contains("RekeyAfterTime = 110-140"))
        assertTrue(second.configText.contains("KeepaliveTimeout = 8-14"))
    }

    @Test
    fun `proton recovery uses remembered working SNI as first fallback`() {
        val base = protonConfig("185.107.56.28:500")
        val mutation = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = "kopilkaurokov.ru",
            attempt = 1,
            currentLocalPort = null,
            preferredSni = "dnevnik.ru"
        )

        assertEquals("dnevnik.ru", mutation.sni)
        assertEquals("185.107.56.28:500", AwgConfigSanitizer.extractEndpoint(mutation.configText))
        assertEquals(
            "dnevnik.ru",
            QuicMaskGenerator.extractSniFromI1(
                mutation.configText.lines().first { it.startsWith("I1 = ") }
            )
        )
    }

    @Test
    fun `nextProtonLocalPort is always in ephemeral range and differs from current`() {
        val first = GlwarpVpnManager.nextProtonLocalPort(null, 1)
        val second = GlwarpVpnManager.nextProtonLocalPort(first, 2)
        assertTrue(first in 20_000..60_000)
        assertTrue(second in 20_000..60_000)
        assertNotEquals(first, second)
        assertNotEquals(first, GlwarpVpnManager.nextProtonLocalPort(first, 1))
    }

    @Test
    fun `WARP recovery rotates local ListenPort first and only then rotates SNI`() {
        val base = protonConfig("188.114.97.8:2408")
            .replace("ContentPaddingAddition = 16-64\n", "")
        val seenPorts = mutableSetOf<Int>()
        var currentPort: Int? = null
        for (attempt in 1..GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS) {
            val mutation = GlwarpVpnManager.buildWarpRecoveryMutation(
                baseConfigText = base,
                currentSni = "dnevnik.ru",
                currentLocalPort = currentPort,
                attempt = attempt
            )
            assertFalse(mutation.rotatedSni)
            assertEquals("dnevnik.ru", mutation.sni)
            assertTrue(mutation.localPort in 20_000..60_000)
            assertTrue(mutation.localPort !in seenPorts)
            seenPorts += mutation.localPort
            currentPort = mutation.localPort
            assertEquals(mutation.localPort, AwgConfigSanitizer.extractListenPort(mutation.configText))
            assertEquals("188.114.97.8:2408", AwgConfigSanitizer.extractEndpoint(mutation.configText))
        }

        val sniMutation = GlwarpVpnManager.buildWarpRecoveryMutation(
            baseConfigText = base,
            currentSni = "dnevnik.ru",
            currentLocalPort = currentPort,
            attempt = GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS + 1
        )
        assertTrue(sniMutation.rotatedSni)
        assertNotEquals("dnevnik.ru", sniMutation.sni)
        assertTrue(sniMutation.sni in GlwarpVpnManager.RECOVERY_SNI_DOMAINS)
        assertEquals("188.114.97.8:2408", AwgConfigSanitizer.extractEndpoint(sniMutation.configText))
        assertTrue(sniMutation.localPort in 20_000..60_000)
        assertTrue(sniMutation.localPort !in seenPorts)
        assertEquals(sniMutation.localPort, AwgConfigSanitizer.extractListenPort(sniMutation.configText))
        Config.parse(BufferedReader(StringReader(sniMutation.configText)))
    }
}

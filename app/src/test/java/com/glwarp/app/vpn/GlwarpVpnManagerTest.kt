package com.glwarp.app.vpn

import com.glwarp.app.core.AwgConfigValidator
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.VpnProvider
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
        assertEquals(3, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.PROTON_VPN, 0))
        assertEquals(7, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.PROTON_VPN, 1))
        assertEquals(11, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.PROTON_VPN, 2))
        assertEquals(5, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.CLOUDFLARE_WARP, 0))
        assertEquals(11, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.CLOUDFLARE_WARP, 1))
        assertEquals(17, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.CLOUDFLARE_WARP, 2))
        assertEquals(8_000L, GlwarpVpnManager.handshakeStallTimeoutMsForProvider(VpnProvider.PROTON_VPN))
        assertEquals(7_000L, GlwarpVpnManager.handshakeStallTimeoutMsForProvider(VpnProvider.CLOUDFLARE_WARP))
        assertEquals(30_000L, GlwarpVpnManager.rxStallTimeoutMsForProvider(VpnProvider.PROTON_VPN))
        assertEquals(15_000L, GlwarpVpnManager.rxStallTimeoutMsForProvider(VpnProvider.CLOUDFLARE_WARP))
    }

    @Test
    fun `currentAttemptFor matches provider sameServerMax and fallback multiplier`() {
        assertEquals(2, GlwarpVpnManager.currentAttemptFor(VpnProvider.CLOUDFLARE_WARP, fallbackIndex = 0, serverAttempt = 2))
        assertEquals(6, GlwarpVpnManager.currentAttemptFor(VpnProvider.CLOUDFLARE_WARP, fallbackIndex = 1, serverAttempt = 0))
        assertEquals(9, GlwarpVpnManager.currentAttemptFor(VpnProvider.CLOUDFLARE_WARP, fallbackIndex = 1, serverAttempt = 3))

        assertEquals(2, GlwarpVpnManager.currentAttemptFor(VpnProvider.SELF_HOSTED, fallbackIndex = 0, serverAttempt = 2))
        assertEquals(5, GlwarpVpnManager.currentAttemptFor(VpnProvider.SELF_HOSTED, fallbackIndex = 1, serverAttempt = 0))
        assertEquals(9, GlwarpVpnManager.currentAttemptFor(VpnProvider.SELF_HOSTED, fallbackIndex = 1, serverAttempt = 4))

        assertEquals(3, GlwarpVpnManager.currentAttemptFor(VpnProvider.PROTON_VPN, fallbackIndex = 0, serverAttempt = 3))
        assertEquals(4, GlwarpVpnManager.currentAttemptFor(VpnProvider.PROTON_VPN, fallbackIndex = 1, serverAttempt = 0))
        assertEquals(9, GlwarpVpnManager.currentAttemptFor(VpnProvider.PROTON_VPN, fallbackIndex = 2, serverAttempt = 1))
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
    fun `proton recovery mutation rotates remote port, local port, I1 and falls back to AWG 2_0 on final attempt`() {
        val base = protonConfig("185.107.56.28:51820")
        val mutation = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = "ivi.ru",
            attempt = 1,
            currentLocalPort = null,
            currentRemotePort = 51820
        )

        assertEquals("185.107.56.28:443", AwgConfigSanitizer.extractEndpoint(mutation.configText))
        assertEquals(443, AwgConfigSanitizer.extractEndpointPort(mutation.configText))
        assertEquals(443, mutation.remotePort)
        assertEquals(RecoveryMaskProtocol.QUIC, mutation.maskProtocol)
        assertFalse(mutation.downgradedToAwg2)
        assertTrue(mutation.sni != null && mutation.sni in GlwarpVpnManager.PROTON_RECOVERY_SNI_DOMAINS)
        val firstI1 = mutation.configText.lines().first { it.startsWith("I1 = ") }
        assertEquals(mutation.sni, QuicMaskGenerator.extractSniFromI1(firstI1))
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
        assertEquals(443, parsed.peers[0].endpoint.orElse(null)?.port)

        val second = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = mutation.sni,
            attempt = 2,
            currentLocalPort = mutation.localPort,
            currentRemotePort = 51820
        )
        assertEquals("185.107.56.28:4500", AwgConfigSanitizer.extractEndpoint(second.configText))
        assertEquals(4500, second.remotePort)
        assertEquals(RecoveryMaskProtocol.STUN, second.maskProtocol)
        assertNull(second.sni)
        assertFalse(second.downgradedToAwg2)
        assertNotEquals(mutation.localPort, second.localPort)
        val secondI1 = second.configText.lines().first { it.startsWith("I1 = ") }
        assertTrue(secondI1.lowercase().contains("2112a442"))
        assertNull(QuicMaskGenerator.extractSniFromI1(secondI1))
        assertTrue(second.configText.contains("ContentPaddingAddition = 16-64"))
        Config.parse(BufferedReader(StringReader(second.configText)))

        val third = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = second.sni,
            attempt = GlwarpVpnManager.PROTON_MAX_SAME_SERVER_RETRIES,
            currentLocalPort = second.localPort,
            currentRemotePort = 51820
        )
        assertEquals("185.107.56.28:500", AwgConfigSanitizer.extractEndpoint(third.configText))
        assertEquals(500, third.remotePort)
        assertEquals(RecoveryMaskProtocol.DNS, third.maskProtocol)
        assertNull(third.sni)
        assertTrue(third.downgradedToAwg2)
        assertFalse(AwgConfigSanitizer.hasAwg3Parameters(third.configText))
        val thirdI1 = third.configText.lines().first { it.startsWith("I1 = ") }
        assertTrue(thirdI1.lowercase().contains("0120"))
        assertNull(QuicMaskGenerator.extractSniFromI1(thirdI1))
        Config.parse(BufferedReader(StringReader(third.configText)))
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
        assertEquals("185.107.56.28:443", AwgConfigSanitizer.extractEndpoint(mutation.configText))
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
    fun `WARP recovery rotates remote endpoint and local port first then also SNI`() {
        val base = protonConfig("188.114.97.8:2408")
            .replace("ContentPaddingAddition = 16-64\n", "")
            .replace(
                "KeepaliveTimeout = 8-14\n",
                "KeepaliveTimeout = 8-14\nExcludedApplications = org.telegram.messenger\n"
            )
        val seenPorts = mutableSetOf<Int>()
        var currentPort: Int? = null
        var currentEndpoint: String? = null
        var previousEndpoint = "188.114.97.8:2408"
        for (attempt in 1..GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS) {
            val mutation = GlwarpVpnManager.buildWarpRecoveryMutation(
                baseConfigText = base,
                currentSni = "dnevnik.ru",
                currentLocalPort = currentPort,
                attempt = attempt,
                currentEndpoint = currentEndpoint ?: previousEndpoint,
                excludedEndpoints = setOf(previousEndpoint)
            )
            assertFalse(mutation.rotatedSni)
            assertEquals("dnevnik.ru", mutation.sni)
            assertTrue(mutation.localPort in 20_000..60_000)
            assertTrue(mutation.localPort !in seenPorts)
            seenPorts += mutation.localPort
            currentPort = mutation.localPort
            currentEndpoint = AwgConfigSanitizer.extractEndpoint(mutation.configText)
            assertTrue(mutation.endpoint != null)
            assertNotEquals(previousEndpoint, currentEndpoint)
            assertFalse(currentEndpoint!!.startsWith("188.114.97."))
            assertEquals(mutation.endpoint, currentEndpoint)
            assertEquals(mutation.localPort, AwgConfigSanitizer.extractListenPort(mutation.configText))
            assertTrue(mutation.configText.contains("ExcludedApplications = org.telegram.messenger"))
            assertTrue(mutation.configText.contains("RekeyAfterTime = 110-140"))
            assertTrue(mutation.configText.contains("KeepaliveTimeout = 8-14"))
            assertTrue(mutation.configText.contains("MTU = 1280"))
            assertTrue(mutation.configText.contains("Jc = 6"))
            previousEndpoint = currentEndpoint!!
        }

        val sniMutation = GlwarpVpnManager.buildWarpRecoveryMutation(
            baseConfigText = base,
            currentSni = "dnevnik.ru",
            currentLocalPort = currentPort,
            attempt = GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS + 1,
            currentEndpoint = currentEndpoint,
            excludedEndpoints = setOf(previousEndpoint)
        )
        assertTrue(sniMutation.rotatedSni)
        assertNotEquals("dnevnik.ru", sniMutation.sni)
        assertTrue(sniMutation.sni in GlwarpVpnManager.RECOVERY_SNI_DOMAINS)
        val sniEndpoint = AwgConfigSanitizer.extractEndpoint(sniMutation.configText)
        assertNotEquals(previousEndpoint, sniEndpoint)
        assertEquals(sniMutation.endpoint, sniEndpoint)
        assertTrue(sniMutation.localPort in 20_000..60_000)
        assertTrue(sniMutation.localPort !in seenPorts)
        assertEquals(sniMutation.localPort, AwgConfigSanitizer.extractListenPort(sniMutation.configText))
        assertTrue(sniMutation.configText.contains("ExcludedApplications = org.telegram.messenger"))
        assertTrue(sniMutation.configText.contains("RekeyAfterTime = 110-140"))
        Config.parse(BufferedReader(StringReader(sniMutation.configText)))

        val awg2FallbackMutation = GlwarpVpnManager.buildWarpRecoveryMutation(
            baseConfigText = base,
            currentSni = sniMutation.sni,
            currentLocalPort = sniMutation.localPort,
            attempt = GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS + 2,
            currentEndpoint = sniEndpoint,
            excludedEndpoints = setOf(previousEndpoint, sniEndpoint)
        )
        assertTrue(awg2FallbackMutation.rotatedSni)
        assertFalse(AwgConfigSanitizer.hasAwg3Parameters(awg2FallbackMutation.configText))
        Config.parse(BufferedReader(StringReader(awg2FallbackMutation.configText)))
    }

    @Test
    fun `nextWarpEndpoint avoids current subnet and excluded endpoints`() {
        val current = "8.39.214.3:4177"
        val excluded = setOf("162.159.204.1:500", "188.114.98.2:854")
        val next = GlwarpVpnManager.nextWarpEndpoint(
            currentEndpoint = current,
            attempt = 1,
            excludedEndpoints = excluded
        )
        assertTrue(next != null)
        assertNotEquals(current, next)
        assertFalse(next!! in excluded)
        assertFalse(next.startsWith("8.39.214."))
        assertTrue(next.substringAfterLast(':').toIntOrNull() in 1..65535)
    }

    @Test
    fun `nextWarpEndpoint prioritizes resilient 188_114 and 162_159 subnets and LTE ports on early attempts`() {
        val from162 = GlwarpVpnManager.nextWarpEndpoint(
            currentEndpoint = "162.159.193.5:894",
            attempt = 1
        )
        assertTrue(from162 != null)
        assertTrue("Expected 188.114.x cross-family failover, got $from162", from162!!.startsWith("188.114."))
        assertTrue(
            "Expected resilient LTE port, got $from162",
            from162.substringAfterLast(':').toInt() in com.glwarp.app.core.ConfigGenerator.resilientLtePorts
        )

        val from188 = GlwarpVpnManager.nextWarpEndpoint(
            currentEndpoint = "188.114.96.4:2408",
            attempt = 1
        )
        assertTrue(from188 != null)
        assertTrue("Expected 162.159.x cross-family failover, got $from188", from188!!.startsWith("162.159."))
        assertTrue(
            "Expected resilient LTE port, got $from188",
            from188.substringAfterLast(':').toInt() in com.glwarp.app.core.ConfigGenerator.resilientLtePorts
        )
    }

    private fun enhancedComboConfig(endpoint: String): String = """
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
        I1 = <b 0xc50000000101e100002d>
        I2 = <b 0x2222>
        I3 = <b 0x3333>
        ContentPaddingAddition = 27-97
        RekeyAfterTime = 95-130
        RekeyTimeout = 4-7
        RejectAfterTime = 165-195
        KeepaliveTimeout = 8-15
        MaxHandshakeAttempts = 18-24

        [Peer]
        PublicKey = ${peerKeyPair.publicKey.toBase64()}
        Endpoint = $endpoint
        AllowedIPs = 0.0.0.0/0
        PersistentKeepalive = 20
    """.trimIndent()

    @Test
    fun `WARP recovery switches protocol mask from QUIC SNI to STUN then DNS and strips I2 I3`() {
        val base = enhancedComboConfig("188.114.97.8:2408")

        val attempt3 = GlwarpVpnManager.buildWarpRecoveryMutation(
            baseConfigText = base,
            currentSni = "dnevnik.ru",
            currentLocalPort = 25000,
            attempt = GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS + 1,
            currentEndpoint = "162.159.193.5:500"
        )
        assertEquals(RecoveryMaskProtocol.QUIC, attempt3.maskProtocol)
        assertTrue(attempt3.rotatedSni)
        assertTrue(attempt3.sni != null && attempt3.sni in GlwarpVpnManager.RECOVERY_SNI_DOMAINS)
        assertTrue(attempt3.configText.contains("ContentPaddingAddition = 16-64"))
        assertTrue(attempt3.configText.contains("RekeyAfterTime = 110-140"))
        assertFalse(attempt3.configText.contains("RekeyTimeout"))
        assertTrue(attempt3.configText.contains("I2 = <b 0x2222>"))
        assertTrue(attempt3.configText.contains("I3 = <b 0x3333>"))
        assertTrue(AwgConfigValidator.validate(attempt3.configText).valid)
        Config.parse(BufferedReader(StringReader(attempt3.configText)))

        val attempt4 = GlwarpVpnManager.buildWarpRecoveryMutation(
            baseConfigText = base,
            currentSni = attempt3.sni,
            currentLocalPort = attempt3.localPort,
            attempt = GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS + 2,
            currentEndpoint = attempt3.endpoint
        )
        assertEquals(RecoveryMaskProtocol.STUN, attempt4.maskProtocol)
        assertTrue(attempt4.rotatedSni)
        assertNull(attempt4.sni)
        assertFalse(attempt4.configText.contains("I2 ="))
        assertFalse(attempt4.configText.contains("I3 ="))
        assertFalse(AwgConfigSanitizer.hasAwg3Parameters(attempt4.configText))
        val attempt4I1 = attempt4.configText.lines().first { it.startsWith("I1 = ") }
        assertTrue(attempt4I1.lowercase().contains("2112a442"))
        assertNull(QuicMaskGenerator.extractSniFromI1(attempt4I1))
        assertTrue(AwgConfigValidator.validate(attempt4.configText).valid)
        Config.parse(BufferedReader(StringReader(attempt4.configText)))

        val attempt5 = GlwarpVpnManager.buildWarpRecoveryMutation(
            baseConfigText = base,
            currentSni = attempt4.sni,
            currentLocalPort = attempt4.localPort,
            attempt = GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS + 3,
            currentEndpoint = attempt4.endpoint
        )
        assertEquals(RecoveryMaskProtocol.DNS, attempt5.maskProtocol)
        assertTrue(attempt5.rotatedSni)
        assertNull(attempt5.sni)
        assertFalse(attempt5.configText.contains("I2 ="))
        assertFalse(attempt5.configText.contains("I3 ="))
        assertFalse(AwgConfigSanitizer.hasAwg3Parameters(attempt5.configText))
        val attempt5I1 = attempt5.configText.lines().first { it.startsWith("I1 = ") }
        assertTrue(attempt5I1.lowercase().contains("0120"))
        assertNull(QuicMaskGenerator.extractSniFromI1(attempt5I1))
        assertTrue(AwgConfigValidator.validate(attempt5.configText).valid)
        Config.parse(BufferedReader(StringReader(attempt5.configText)))
    }

    @Test
    fun `Proton recovery switches protocol mask from QUIC to STUN then DNS and strips I2 I3`() {
        val base = enhancedComboConfig("185.107.56.28:51820")

        val attempt1 = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = "ivi.ru",
            attempt = 1,
            currentLocalPort = null,
            currentRemotePort = 51820
        )
        assertEquals(RecoveryMaskProtocol.QUIC, attempt1.maskProtocol)
        assertFalse(attempt1.downgradedToAwg2)
        assertTrue(attempt1.sni != null && attempt1.sni in GlwarpVpnManager.PROTON_RECOVERY_SNI_DOMAINS)
        assertTrue(attempt1.configText.contains("I2 = <b 0x2222>"))
        assertTrue(attempt1.configText.contains("I3 = <b 0x3333>"))
        assertTrue(attempt1.configText.contains("ContentPaddingAddition = 27-97"))
        assertTrue(AwgConfigValidator.validate(attempt1.configText).valid)
        Config.parse(BufferedReader(StringReader(attempt1.configText)))

        val attempt2 = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = attempt1.sni,
            attempt = 2,
            currentLocalPort = attempt1.localPort,
            currentRemotePort = 51820
        )
        assertEquals(RecoveryMaskProtocol.STUN, attempt2.maskProtocol)
        assertNull(attempt2.sni)
        assertFalse(attempt2.downgradedToAwg2)
        assertFalse(attempt2.configText.contains("I2 ="))
        assertFalse(attempt2.configText.contains("I3 ="))
        assertTrue(attempt2.configText.contains("ContentPaddingAddition = 16-64"))
        assertTrue(attempt2.configText.contains("RekeyAfterTime = 110-140"))
        assertFalse(attempt2.configText.contains("RekeyTimeout"))
        val attempt2I1 = attempt2.configText.lines().first { it.startsWith("I1 = ") }
        assertTrue(attempt2I1.lowercase().contains("2112a442"))
        assertNull(QuicMaskGenerator.extractSniFromI1(attempt2I1))
        assertTrue(AwgConfigValidator.validate(attempt2.configText).valid)
        Config.parse(BufferedReader(StringReader(attempt2.configText)))

        val attempt3 = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = attempt2.sni,
            attempt = GlwarpVpnManager.PROTON_MAX_SAME_SERVER_RETRIES,
            currentLocalPort = attempt2.localPort,
            currentRemotePort = 51820
        )
        assertEquals(RecoveryMaskProtocol.DNS, attempt3.maskProtocol)
        assertNull(attempt3.sni)
        assertTrue(attempt3.downgradedToAwg2)
        assertFalse(attempt3.configText.contains("I2 ="))
        assertFalse(attempt3.configText.contains("I3 ="))
        assertFalse(AwgConfigSanitizer.hasAwg3Parameters(attempt3.configText))
        val attempt3I1 = attempt3.configText.lines().first { it.startsWith("I1 = ") }
        assertTrue(attempt3I1.lowercase().contains("0120"))
        assertNull(QuicMaskGenerator.extractSniFromI1(attempt3I1))
        assertTrue(AwgConfigValidator.validate(attempt3.configText).valid)
        Config.parse(BufferedReader(StringReader(attempt3.configText)))
    }

    @Test
    fun `recovery mutations insert I1 when base config has no I1 line`() {
        val baseNoI1 = protonConfig("188.114.97.8:2408")
            .lineSequence()
            .filterNot { it.trim().startsWith("I1 =") }
            .joinToString("\n")
        assertFalse(baseNoI1.contains("I1 ="))

        for (attempt in (GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS + 1)..(GlwarpVpnManager.WARP_MAX_LOCAL_PORT_ATTEMPTS + 3)) {
            val mutation = GlwarpVpnManager.buildWarpRecoveryMutation(
                baseConfigText = baseNoI1,
                currentSni = "dnevnik.ru",
                currentLocalPort = 25000 + attempt,
                attempt = attempt,
                currentEndpoint = "188.114.97.8:2408"
            )
            val iface = mutation.configText.substringBefore("[Peer]")
            assertEquals(1, iface.lines().count { it.trim().startsWith("I1 =") })
            assertTrue(AwgConfigValidator.validate(mutation.configText).valid)
            Config.parse(BufferedReader(StringReader(mutation.configText)))
        }

        for (attempt in 1..GlwarpVpnManager.PROTON_MAX_SAME_SERVER_RETRIES) {
            val mutation = GlwarpVpnManager.buildProtonRecoveryMutation(
                baseConfigText = baseNoI1,
                currentSni = "ivi.ru",
                attempt = attempt,
                currentLocalPort = 30000 + attempt,
                currentRemotePort = 51820
            )
            val iface = mutation.configText.substringBefore("[Peer]")
            assertEquals(1, iface.lines().count { it.trim().startsWith("I1 =") })
            assertTrue(AwgConfigValidator.validate(mutation.configText).valid)
            Config.parse(BufferedReader(StringReader(mutation.configText)))
        }
    }

    private fun selfHostedAwg31Config(
        endpoint: String = "203.0.113.10:443",
        headerProtectionKey: String = KeyPair().publicKey.toBase64()
    ): String = """
        [Interface]
        PrivateKey = ${clientKeyPair.privateKey.toBase64()}
        Address = 10.66.66.2/32
        DNS = 1.1.1.1, 1.0.0.1
        MTU = 1280
        ExcludedApplications = ru.rostel, com.sberbank.online
        S1 = 24
        S2 = 42
        S3 = 18
        S4 = 16
        H1 = 123456789
        H2 = 623456789
        H3 = 1123456789
        H4 = 1623456789
        Jc = 6
        Jmin = 20
        Jmax = 70
        I1 = <b 0xc00000000108><r 32><t><r 24>
        HeaderProtectionKey = $headerProtectionKey
        RandomTrailers = 1
        ContentPaddingAddition = 16-64
        RekeyAfterTime = 110-140
        RekeyTimeout = 4-7
        RejectAfterTime = 165-195
        KeepaliveTimeout = 8-14
        MaxHandshakeAttempts = 18-24

        [Peer]
        PublicKey = ${peerKeyPair.publicKey.toBase64()}
        Endpoint = $endpoint
        AllowedIPs = 0.0.0.0/0, ::/0
        PersistentKeepalive = 25
    """.trimIndent()

    @Test
    fun `self-hosted recovery keeps endpoint and all AWG 3_1 server params across attempts 1 to 4`() {
        val hpk = KeyPair().publicKey.toBase64()
        val endpoint = "203.0.113.10:443"
        val base = selfHostedAwg31Config(endpoint = endpoint, headerProtectionKey = hpk)
        val originalI1 = "I1 = <b 0xc00000000108><r 32><t><r 24>"

        fun assertServerParamsPreserved(configText: String) {
            assertEquals(endpoint, AwgConfigSanitizer.extractEndpoint(configText))
            val lines = configText.lines().map { it.trim() }
            assertTrue(lines.contains("HeaderProtectionKey = $hpk"))
            assertTrue(lines.contains("RandomTrailers = 1"))
            assertTrue(lines.contains("S1 = 24"))
            assertTrue(lines.contains("S2 = 42"))
            assertTrue(lines.contains("S3 = 18"))
            assertTrue(lines.contains("S4 = 16"))
            assertTrue(lines.contains("H1 = 123456789"))
            assertTrue(lines.contains("H2 = 623456789"))
            assertTrue(lines.contains("H3 = 1123456789"))
            assertTrue(lines.contains("H4 = 1623456789"))
            assertTrue(lines.contains("ContentPaddingAddition = 16-64"))
            assertTrue(lines.contains("RekeyAfterTime = 110-140"))
            assertTrue(lines.contains("RekeyTimeout = 4-7"))
            assertTrue(lines.contains("RejectAfterTime = 165-195"))
            assertTrue(lines.contains("KeepaliveTimeout = 8-14"))
            assertTrue(lines.contains("MaxHandshakeAttempts = 18-24"))
            assertTrue(lines.contains("ExcludedApplications = ru.rostel, com.sberbank.online"))
            assertTrue(AwgConfigValidator.validate(configText).valid)
            Config.parse(BufferedReader(StringReader(configText)))
        }

        // Attempt 1: local port rotation only, original I1 preserved
        val attempt1 = GlwarpVpnManager.buildSelfHostedRecoveryMutation(
            baseConfigText = base,
            currentSni = null,
            attempt = 1,
            currentLocalPort = null
        )
        assertFalse(attempt1.rotatedMask)
        assertTrue(attempt1.localPort in 20_000..60_000)
        assertEquals(attempt1.localPort, AwgConfigSanitizer.extractListenPort(attempt1.configText))
        assertTrue(attempt1.configText.contains(originalI1))
        assertServerParamsPreserved(attempt1.configText)

        // Attempt 2: rotate I1 to QUIC SNI
        val attempt2 = GlwarpVpnManager.buildSelfHostedRecoveryMutation(
            baseConfigText = base,
            currentSni = attempt1.sni,
            attempt = 2,
            currentLocalPort = attempt1.localPort
        )
        assertTrue(attempt2.rotatedMask)
        assertEquals(RecoveryMaskProtocol.QUIC, attempt2.maskProtocol)
        assertTrue(attempt2.sni != null && attempt2.sni in GlwarpVpnManager.PROTON_RECOVERY_SNI_DOMAINS)
        assertTrue(attempt2.localPort in 20_000..60_000)
        assertNotEquals(attempt1.localPort, attempt2.localPort)
        assertEquals(attempt2.localPort, AwgConfigSanitizer.extractListenPort(attempt2.configText))
        assertEquals(attempt2.sni, QuicMaskGenerator.extractSniFromConfig(attempt2.configText))
        assertServerParamsPreserved(attempt2.configText)

        // Attempt 3: rotate I1 to STUN
        val attempt3 = GlwarpVpnManager.buildSelfHostedRecoveryMutation(
            baseConfigText = base,
            currentSni = attempt2.sni,
            attempt = 3,
            currentLocalPort = attempt2.localPort
        )
        assertTrue(attempt3.rotatedMask)
        assertEquals(RecoveryMaskProtocol.STUN, attempt3.maskProtocol)
        assertNull(attempt3.sni)
        assertTrue(attempt3.localPort in 20_000..60_000)
        assertNotEquals(attempt2.localPort, attempt3.localPort)
        val attempt3I1 = attempt3.configText.lines().first { it.trim().startsWith("I1 =") }
        assertTrue(attempt3I1.lowercase().contains("2112a442"))
        assertServerParamsPreserved(attempt3.configText)

        // Attempt 4: rotate I1 to DNS
        val attempt4 = GlwarpVpnManager.buildSelfHostedRecoveryMutation(
            baseConfigText = base,
            currentSni = attempt3.sni,
            attempt = 4,
            currentLocalPort = attempt3.localPort
        )
        assertTrue(attempt4.rotatedMask)
        assertEquals(RecoveryMaskProtocol.DNS, attempt4.maskProtocol)
        assertNull(attempt4.sni)
        assertTrue(attempt4.localPort in 20_000..60_000)
        assertNotEquals(attempt3.localPort, attempt4.localPort)
        val attempt4I1 = attempt4.configText.lines().first { it.trim().startsWith("I1 =") }
        assertTrue(attempt4I1.lowercase().contains("0120"))
        assertServerParamsPreserved(attempt4.configText)
    }

    @Test
    fun `max recoveries and stall timeouts for SELF_HOSTED are conservative`() {
        assertEquals(4, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.SELF_HOSTED, 0))
        assertEquals(9, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.SELF_HOSTED, 1))
        assertEquals(14, GlwarpVpnManager.maxRecoveriesForProvider(VpnProvider.SELF_HOSTED, 2))
        assertEquals(8_000L, GlwarpVpnManager.handshakeStallTimeoutMsForProvider(VpnProvider.SELF_HOSTED))
        assertEquals(30_000L, GlwarpVpnManager.rxStallTimeoutMsForProvider(VpnProvider.SELF_HOSTED))
    }
}

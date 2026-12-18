package com.glwarp.app.vpn

import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.viewmodel.GlwarpViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TunnelHealthTrackerTest {

    @Test
    fun `triggers handshake timeout recovery when no handshake after timeout`() {
        val tracker = TunnelHealthTracker(connectStartedAtMillis = 1_000L)

        assertEquals(
            TunnelHealthDecision.HEALTHY,
            tracker.onTick(
                nowMillis = 6_500L,
                rxBytes = 0L,
                txBytes = 512L,
                latestHandshakeMillis = 0L,
                hasUnderlyingNetwork = true
            )
        )
        assertEquals(
            TunnelHealthDecision.RECOVER_HANDSHAKE_TIMEOUT,
            tracker.onTick(
                nowMillis = 8_500L,
                rxBytes = 0L,
                txBytes = 1024L,
                latestHandshakeMillis = 0L,
                hasUnderlyingNetwork = true
            )
        )
        assertEquals(1, tracker.consecutiveRecoveries)
    }

    @Test
    fun `triggers rx stall recovery when tx grows while rx stays frozen`() {
        val tracker = TunnelHealthTracker(connectStartedAtMillis = 1_000L)

        // Initial healthy traffic
        assertEquals(
            TunnelHealthDecision.HEALTHY,
            tracker.onTick(
                nowMillis = 2_000L,
                rxBytes = 4_096L,
                txBytes = 2_048L,
                latestHandshakeMillis = 1_500L,
                hasUnderlyingNetwork = true
            )
        )

        // Idle tunnel (no TX delta) should NOT trigger recovery even after 30s
        assertEquals(
            TunnelHealthDecision.HEALTHY,
            tracker.onTick(
                nowMillis = 32_000L,
                rxBytes = 4_096L,
                txBytes = 2_500L,
                latestHandshakeMillis = 1_500L,
                hasUnderlyingNetwork = true
            )
        )

        // Active TX growth (+4KB) with frozen RX should trigger stall recovery
        assertEquals(
            TunnelHealthDecision.RECOVER_RX_STALL,
            tracker.onTick(
                nowMillis = 33_000L,
                rxBytes = 4_096L,
                txBytes = 6_500L,
                latestHandshakeMillis = 1_500L,
                hasUnderlyingNetwork = true
            )
        )
    }

    @Test
    fun `does not trigger recovery when offline or during cooldown or past max attempts`() {
        val tracker = TunnelHealthTracker(
            connectStartedAtMillis = 0L,
            maxConsecutiveRecoveries = 2,
            recoveryCooldownMs = 20_000L
        )

        // Offline -> no recovery
        assertEquals(
            TunnelHealthDecision.HEALTHY,
            tracker.onTick(
                nowMillis = 15_000L,
                rxBytes = 0L,
                txBytes = 4_096L,
                latestHandshakeMillis = 0L,
                hasUnderlyingNetwork = false
            )
        )

        // First recovery at 15s
        assertEquals(
            TunnelHealthDecision.RECOVER_HANDSHAKE_TIMEOUT,
            tracker.onTick(
                nowMillis = 15_000L,
                rxBytes = 0L,
                txBytes = 4_096L,
                latestHandshakeMillis = 0L,
                hasUnderlyingNetwork = true
            )
        )

        // During 8s handshake cooldown -> suppressed
        assertEquals(
            TunnelHealthDecision.HEALTHY,
            tracker.onTick(
                nowMillis = 20_000L,
                rxBytes = 0L,
                txBytes = 8_192L,
                latestHandshakeMillis = 0L,
                hasUnderlyingNetwork = true
            )
        )

        // Second recovery after 8s cooldown at 24s
        assertEquals(
            TunnelHealthDecision.RECOVER_HANDSHAKE_TIMEOUT,
            tracker.onTick(
                nowMillis = 24_000L,
                rxBytes = 0L,
                txBytes = 8_192L,
                latestHandshakeMillis = 0L,
                hasUnderlyingNetwork = true
            )
        )

        // Third attempt blocked by maxConsecutiveRecoveries = 2
        assertEquals(
            TunnelHealthDecision.HEALTHY,
            tracker.onTick(
                nowMillis = 100_000L,
                rxBytes = 0L,
                txBytes = 16_384L,
                latestHandshakeMillis = 0L,
                hasUnderlyingNetwork = true
            )
        )
    }

    @Test
    fun `resets consecutive recoveries once rx progresses with valid handshake`() {
        val tracker = TunnelHealthTracker(
            connectStartedAtMillis = 0L,
            initialConsecutiveRecoveries = 2
        )

        assertEquals(
            TunnelHealthDecision.HEALTHY,
            tracker.onTick(
                nowMillis = 2_000L,
                rxBytes = 1_024L,
                txBytes = 1_024L,
                latestHandshakeMillis = 1_500L,
                hasUnderlyingNetwork = true
            )
        )
        assertEquals(0, tracker.consecutiveRecoveries)
    }

    @Test
    fun `auto recovery backoff uses 15 30 60 120 seconds then pauses for 10 to 15 minutes and resets`() {
        val backoff = AutoRecoveryBackoff()
        assertEquals(15_000L, (backoff.nextDecision(nowMillis = 1_000L) as AutoRecoveryDecision.Delay).delayMs)
        assertEquals(30_000L, (backoff.nextDecision(nowMillis = 1_000L) as AutoRecoveryDecision.Delay).delayMs)
        assertEquals(60_000L, (backoff.nextDecision(nowMillis = 1_000L) as AutoRecoveryDecision.Delay).delayMs)
        assertEquals(120_000L, (backoff.nextDecision(nowMillis = 1_000L) as AutoRecoveryDecision.Delay).delayMs)

        val paused = backoff.nextDecision(nowMillis = 1_000L) as AutoRecoveryDecision.Paused
        assertTrue(paused.justStarted)
        assertTrue(backoff.pauseDurationMs in (10 * 60_000L)..(15 * 60_000L))
        assertEquals(1_000L + backoff.pauseDurationMs, paused.pauseUntilMillis)
        assertTrue(backoff.isPausedAt(2_000L))

        val stillPaused = backoff.nextDecision(nowMillis = 2_000L) as AutoRecoveryDecision.Paused
        assertTrue(!stillPaused.justStarted)

        // After the pause expires the ladder starts over from 15s.
        val afterPause = backoff.nextDecision(
            nowMillis = paused.pauseUntilMillis + 1L
        ) as AutoRecoveryDecision.Delay
        assertEquals(15_000L, afterPause.delayMs)

        // Manual connect / network change resets the ladder immediately.
        backoff.reset()
        val afterReset = backoff.nextDecision(nowMillis = 3_000L) as AutoRecoveryDecision.Delay
        assertEquals(15_000L, afterReset.delayMs)
        assertEquals(1, afterReset.attemptNumber)

        backoff.reset()
        assertEquals("15s first after manual reset", 15_000L, backoff.delayForAttempt(1))
        assertEquals(120_000L, backoff.delayForAttempt(4))
        assertEquals(null, backoff.delayForAttempt(5))
    }

    @Test
    fun `proton server comparator prefers nearby european servers over low-load us servers`() {
        val usLowLoad = ProtonServer(
            id = "us1",
            name = "US-FREE#75",
            exitCountry = "US",
            city = "Secaucus",
            load = 25,
            entryIp = "151.243.141.163",
            publicKey = "k1"
        )
        val nlMediumLoad = ProtonServer(
            id = "nl1",
            name = "NL-FREE#117",
            exitCountry = "NL",
            city = "Amsterdam",
            load = 62,
            entryIp = "149.34.244.154",
            publicKey = "k2"
        )
        val nlOverloaded = ProtonServer(
            id = "nl2",
            name = "NL-FREE#99",
            exitCountry = "NL",
            city = "Amsterdam",
            load = 92,
            entryIp = "149.34.244.155",
            publicKey = "k3"
        )

        val sorted = listOf(usLowLoad, nlOverloaded, nlMediumLoad)
            .sortedWith(GlwarpViewModel.PROTON_SERVER_COMPARATOR)

        assertEquals(listOf("NL-FREE#117", "US-FREE#75", "NL-FREE#99"), sorted.map { it.name })
    }

    @Test
    fun `sanitizer replaces endpoint port and I1 line cleanly`() {
        val raw = """
            [Interface]
            PrivateKey = abc
            I1 = <b 0x1111>

            [Peer]
            PublicKey = def
            Endpoint = 149.34.244.154:500
        """.trimIndent()

        assertEquals(500, AwgConfigSanitizer.extractEndpointPort(raw))
        val rotatedPort = AwgConfigSanitizer.replaceEndpointPort(raw, 4500)
        assertEquals("149.34.244.154:4500", AwgConfigSanitizer.extractEndpoint(rotatedPort))
        val rotatedI1 = AwgConfigSanitizer.replaceI1Line(rotatedPort, "I1 = <b 0x2222>")
        assertEquals(true, rotatedI1.contains("I1 = <b 0x2222>"))
        assertEquals(false, rotatedI1.contains("I1 = <b 0x1111>"))
    }

    @Test
    fun `proton recovery keeps configured endpoint and port instead of rotating remote ports`() {
        val base = """
            [Interface]
            PrivateKey = abc
            I1 = <b 0x1111>
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140
            KeepaliveTimeout = 8-14

            [Peer]
            PublicKey = def
            Endpoint = 185.107.56.28:500
        """.trimIndent()

        val mutation = GlwarpVpnManager.buildProtonRecoveryMutation(
            baseConfigText = base,
            currentSni = "ivi.ru",
            attempt = 1,
            currentLocalPort = null
        )

        assertEquals("185.107.56.28:500", AwgConfigSanitizer.extractEndpoint(mutation.configText))
        assertEquals(500, AwgConfigSanitizer.extractEndpointPort(mutation.configText))
        assertTrue(mutation.configText.contains("ContentPaddingAddition = 16-64"))
        assertTrue(mutation.configText.contains("RekeyAfterTime = 110-140"))
        assertTrue(mutation.configText.contains("KeepaliveTimeout = 8-14"))
        assertTrue(mutation.configText.contains("ListenPort = ${mutation.localPort}"))
    }

    @Test
    fun `buildFallbackConfigs excludes primary host, deduplicates hosts, and prioritizes verified endpoints`() {
        fun cfg(id: String, name: String, ep: String, created: Long, provider: VpnProvider) = GeneratedConfig(
            id = id,
            fileName = name,
            content = "[Interface]\nPrivateKey = a\n[Peer]\nPublicKey = b\nEndpoint = $ep",
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = created,
            summary = name,
            provider = provider
        )

        val primary = cfg("p", "nl117", "149.34.244.154:500", 100L, VpnProvider.PROTON_VPN)
        val sameHostDiffPort = cfg("p2", "nl117_443", "149.34.244.154:443", 200L, VpnProvider.PROTON_VPN)
        val failedNl = cfg("f1", "nl123_a", "185.107.56.28:500", 500L, VpnProvider.PROTON_VPN)
        val dupFailedNl = cfg("f2", "nl123_b", "185.107.56.28:500", 400L, VpnProvider.PROTON_VPN)
        val verifiedWarp = cfg("w1", "warp96", "8.47.69.3:894", 300L, VpnProvider.CLOUDFLARE_WARP)
        val verifiedUs = cfg("u1", "us75", "151.243.141.163:500", 600L, VpnProvider.PROTON_VPN)
        val unverifiedCh = cfg("c1", "ch3", "194.126.177.2:51820", 700L, VpnProvider.PROTON_VPN)

        val memory = EndpointMemorySnapshot(
            verifiedEndpoints = listOf("8.47.69.3:894", "151.243.141.163:500"),
            recentlyFailedEndpoints = setOf("185.107.56.28:500")
        )

        val result = GlwarpViewModel.buildFallbackConfigs(
            primary = primary,
            history = listOf(primary, sameHostDiffPort, failedNl, dupFailedNl, verifiedWarp, verifiedUs, unverifiedCh),
            memory = memory,
            maxFallbacks = 3
        )

        // WARP fallback is excluded for a Proton primary so provider/label/endpoint never mix.
        assertEquals(listOf("u1", "c1", "f1"), result.map { it.id })
        assertEquals(setOf(VpnProvider.PROTON_VPN), result.map { it.provider }.toSet())
    }
}

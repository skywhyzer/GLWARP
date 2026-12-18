package com.glwarp.app.vpn

import com.glwarp.app.model.AppSplitMode
import org.amnezia.awg.backend.BackendException
import org.amnezia.awg.backend.GoBackend
import org.amnezia.awg.config.InetNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AwgConfigSanitizerTest {

    @Test
    fun `awg 2_0 config remains unchanged and strippedAwg3Keys is false`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32, 2606:4700:110::2/128
            DNS = 1.1.1.1, 1.0.0.1
            MTU = 1280
            Jc = 6
            Jmin = 10
            Jmax = 50
            S1 = 15
            S2 = 25
            S3 = 12
            S4 = 8
            H1 = 1001-1005
            H2 = 2001-2005
            H3 = 3001-3005
            H4 = 4001-4005
            I1 = <b 0xc0>
            I2 = <r 16>

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = 162.159.192.1:2408
            PersistentKeepalive = 25
        """.trimIndent()

        val result = AwgConfigSanitizer.sanitizeForAwg2Backend(raw)

        assertFalse(result.strippedAwg3Keys)
        assertEquals(raw, result.sanitizedConfig)
    }

    @Test
    fun `awg 3_0 and 3_1 keys are preserved for native awg 3_1 backend and detected by hasAwg3Parameters`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32
            DNS = 1.1.1.1
            MTU = 1280
            Jc = 16
            Jmin = 40
            Jmax = 70
            S1 = 15
            S2 = 25
            S3 = 10
            S4 = 20
            H1 = 123
            H2 = 456
            H3 = 789
            H4 = 999
            I1 = <b 0x12>
            I2 = <c>
            HeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            ContentPaddingAddition = 27-97
            RekeyAfterTime = 120
            rekeytimeout = 7
            RejectAfterTime = 180
            KeepaliveTimeout = 12
            MaxHandshakeAttempts = 20
            RandomTrailers = 1
            disablecookies = 1

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0
            Endpoint = fi.llimonix.pw:2408
        """.trimIndent()

        val result = AwgConfigSanitizer.sanitizeForAwg2Backend(raw)

        assertFalse(result.strippedAwg3Keys)
        assertEquals(raw, result.sanitizedConfig)
        assertTrue(AwgConfigSanitizer.hasAwg3Parameters(raw))
        assertFalse(AwgConfigSanitizer.hasAwg3Parameters("[Interface]\nPrivateKey = abc\nJc = 6\n"))
    }

    @Test
    fun `extractEndpoint parses standard and whitespace padded lines`() {
        val standard = """
            [Peer]
            Endpoint = 162.159.192.1:2408
        """.trimIndent()
        assertEquals("162.159.192.1:2408", AwgConfigSanitizer.extractEndpoint(standard))

        val padded = """
            [Peer]
               endpoint   =   tel.fi.llimonix.pw:2408   
        """.trimIndent()
        assertEquals("tel.fi.llimonix.pw:2408", AwgConfigSanitizer.extractEndpoint(padded))

        val missing = """
            [Interface]
            PrivateKey = abc
        """.trimIndent()
        assertEquals("", AwgConfigSanitizer.extractEndpoint(missing))
    }

    @Test
    fun `applyAppSplitTunneling adds ExcludedApplications in EXCLUDE mode`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val result = AwgConfigSanitizer.applyAppSplitTunneling(
            rawConfig = raw,
            mode = AppSplitMode.EXCLUDE,
            packages = setOf(" ru.rostel ", "com.sberbank.online", "")
        )

        assertTrue(result.contains("ExcludedApplications = com.sberbank.online, ru.rostel"))
        assertFalse(result.contains("IncludedApplications"))
    }

    @Test
    fun `applyAppSplitTunneling adds IncludedApplications in INCLUDE mode`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val result = AwgConfigSanitizer.applyAppSplitTunneling(
            rawConfig = raw,
            mode = AppSplitMode.INCLUDE,
            packages = setOf("org.telegram.messenger", "com.discord")
        )

        assertTrue(result.contains("IncludedApplications = com.discord, org.telegram.messenger"))
        assertFalse(result.contains("ExcludedApplications"))
    }

    @Test
    fun `applyAppSplitTunneling removes split keys in ALL mode`() {
        val raw = """
            [Interface]
            ExcludedApplications = ru.rostel
            IncludedApplications = com.discord
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val result = AwgConfigSanitizer.applyAppSplitTunneling(
            rawConfig = raw,
            mode = AppSplitMode.ALL,
            packages = setOf("ru.rostel")
        )

        assertFalse(result.contains("ExcludedApplications", ignoreCase = true))
        assertFalse(result.contains("IncludedApplications", ignoreCase = true))
        assertTrue(result.contains("PrivateKey = "))
    }

    @Test
    fun `applyAppSplitTunneling replaces pre-existing ExcludedApplications and IncludedApplications`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            excludedapplications = old.app.one
            IncludedApplications = old.app.two
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val switchedToInclude = AwgConfigSanitizer.applyAppSplitTunneling(
            rawConfig = raw,
            mode = AppSplitMode.INCLUDE,
            packages = setOf("com.google.android.youtube")
        )

        assertFalse(switchedToInclude.contains("old.app.one"))
        assertFalse(switchedToInclude.contains("old.app.two"))
        assertFalse(switchedToInclude.contains("ExcludedApplications", ignoreCase = true))
        assertTrue(switchedToInclude.contains("IncludedApplications = com.google.android.youtube"))
        assertEquals(1, Regex("IncludedApplications", RegexOption.IGNORE_CASE).findAll(switchedToInclude).count())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `applyAppSplitTunneling rejects empty package set in INCLUDE mode`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        AwgConfigSanitizer.applyAppSplitTunneling(
            rawConfig = raw,
            mode = AppSplitMode.INCLUDE,
            packages = emptySet()
        )
    }

    @Test
    fun `shouldRecordEndpointFailure skips config, permission, and state errors`() {
        assertFalse(GlwarpVpnManager.shouldRecordEndpointFailure(IllegalArgumentException("bad")))
        assertFalse(GlwarpVpnManager.shouldRecordEndpointFailure(IllegalStateException("stopped")))
        assertFalse(GlwarpVpnManager.shouldRecordEndpointFailure(SecurityException("denied")))
        assertFalse(
            GlwarpVpnManager.shouldRecordEndpointFailure(
                BackendException(BackendException.Reason.VPN_NOT_AUTHORIZED)
            )
        )
        assertTrue(
            GlwarpVpnManager.shouldRecordEndpointFailure(
                BackendException(BackendException.Reason.DNS_RESOLUTION_FAILURE)
            )
        )
        assertTrue(GlwarpVpnManager.shouldRecordEndpointFailure(IOException("timeout")))
    }

    @Test
    fun `GoBackend usesExcludeLanSplitRoutes matches excludeLan CIDRs and rejects default or site-only routes`() {
        val excludeLanCidrs = (
            "1.0.0.0/8, 2.0.0.0/7, 4.0.0.0/6, 8.0.0.0/7, 11.0.0.0/8, 12.0.0.0/6, 16.0.0.0/4, " +
                "32.0.0.0/3, 64.0.0.0/3, 96.0.0.0/4, 112.0.0.0/5, 120.0.0.0/6, 124.0.0.0/7, " +
                "126.0.0.0/8, 128.0.0.0/3, 160.0.0.0/5, 168.0.0.0/8, 169.0.0.0/9, 169.128.0.0/10, " +
                "169.192.0.0/11, 169.224.0.0/12, 169.240.0.0/13, 169.248.0.0/14, 169.252.0.0/15, " +
                "169.255.0.0/16, 170.0.0.0/7, 172.0.0.0/12, 172.32.0.0/11, 172.64.0.0/10, " +
                "172.128.0.0/9, 173.0.0.0/8, 174.0.0.0/7, 176.0.0.0/4, 192.0.0.0/9, 192.128.0.0/11, " +
                "192.160.0.0/13, 192.169.0.0/16, 192.170.0.0/15, 192.172.0.0/14, 192.176.0.0/12, " +
                "192.192.0.0/10, 193.0.0.0/8, 194.0.0.0/7, 196.0.0.0/6, 200.0.0.0/5, 208.0.0.0/4, " +
                "224.0.0.0/4, ::/1, 8000::/2, c000::/3, e000::/4, f000::/5, f800::/6, fe00::/9, " +
                "fec0::/10, ff00::/8"
            ).split(",").map { InetNetwork.parse(it.trim()) }.toSet()

        assertTrue(GoBackend.usesExcludeLanSplitRoutes(excludeLanCidrs))

        val defaultRoutes = setOf(InetNetwork.parse("0.0.0.0/0"), InetNetwork.parse("::/0"))
        assertFalse(GoBackend.usesExcludeLanSplitRoutes(defaultRoutes))

        val telegramOnly = setOf(InetNetwork.parse("149.154.160.0/20"), InetNetwork.parse("91.108.56.0/22"))
        assertFalse(GoBackend.usesExcludeLanSplitRoutes(telegramOnly))
    }
}

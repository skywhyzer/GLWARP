package com.glwarp.app.vpn

import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.VpnProvider
import org.amnezia.awg.backend.BackendException
import org.amnezia.awg.backend.GoBackend
import org.amnezia.awg.config.InetNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
            Endpoint = relay.example.com:2408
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
               endpoint   =   relay.example.com:2408   
        """.trimIndent()
        assertEquals("relay.example.com:2408", AwgConfigSanitizer.extractEndpoint(padded))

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

    @Test
    fun `extractEndpointPort parses ipv4 and ipv6 endpoints and rejects malformed ones`() {
        assertEquals(2408, AwgConfigSanitizer.extractEndpointPort("[Peer]\nEndpoint = 162.159.192.1:2408"))
        assertEquals(2408, AwgConfigSanitizer.extractEndpointPort("[Peer]\nEndpoint = [2606:4700:110::1]:2408"))
        assertEquals(2408, AwgConfigSanitizer.extractEndpointPort("[Peer]\n   endpoint   =   relay.example.com:2408   "))
        assertNull(AwgConfigSanitizer.extractEndpointPort("[Interface]\nPrivateKey = abc"))
        assertNull(AwgConfigSanitizer.extractEndpointPort("[Peer]\nEndpoint = 162.159.192.1"))
        assertNull(AwgConfigSanitizer.extractEndpointPort("[Peer]\nEndpoint = 162.159.192.1:"))
        assertNull(AwgConfigSanitizer.extractEndpointPort("[Peer]\nEndpoint = :2408"))
        assertNull(AwgConfigSanitizer.extractEndpointPort("[Peer]\nEndpoint = host:port"))
    }

    @Test
    fun `replaceEndpoint rewrites only endpoint and preserves CRLF AWG 3_1 MTU and split tunneling`() {
        val raw = "[Interface]\r\nPrivateKey = abc\r\nMTU = 1280\r\nExcludedApplications = org.example\r\nJc = 6\r\nI1 = <b 0x11>\r\nContentPaddingAddition = 16-64\r\nRekeyAfterTime = 110-140\r\n\r\n[Peer]\r\nPublicKey = def\r\nEndpoint = 188.114.97.8:2408\r\nAllowedIPs = 0.0.0.0/0\r\n"

        val result = AwgConfigSanitizer.replaceEndpoint(raw, "162.159.193.5:500")

        assertEquals("162.159.193.5:500", AwgConfigSanitizer.extractEndpoint(result))
        assertFalse(result.contains("188.114.97.8:2408"))
        assertTrue(result.contains("MTU = 1280"))
        assertTrue(result.contains("ExcludedApplications = org.example"))
        assertTrue(result.contains("ContentPaddingAddition = 16-64"))
        assertTrue(result.contains("RekeyAfterTime = 110-140"))
        assertTrue(result.contains("Jc = 6"))
        assertTrue(result.contains("\r\n"))
        assertFalse(result.replace("\r\n", "").contains("\n"))
    }

    @Test
    fun `replaceEndpointPort rewrites only the endpoint line and preserves CRLF`() {
        val raw = "[Interface]\r\nPrivateKey = abc\r\nDNS = 1.1.1.1, 8.8.8.8\r\n\r\n[Peer]\r\nEndpoint = 149.34.244.154:500\r\nAllowedIPs = 0.0.0.0/0\r\n"

        val result = AwgConfigSanitizer.replaceEndpointPort(raw, 443)

        assertEquals(443, AwgConfigSanitizer.extractEndpointPort(result))
        assertTrue(result.contains("Endpoint = 149.34.244.154:443"))
        assertFalse(result.contains(":500"))
        assertTrue(result.contains("DNS = 1.1.1.1, 8.8.8.8"))
        assertTrue(result.contains("AllowedIPs = 0.0.0.0/0"))
        assertTrue(result.contains("\r\n"))
        assertFalse(result.replace("\r\n", "").contains("\n"))
    }

    @Test
    fun `replaceEndpointPort rewrites only the first endpoint and keeps configs without port intact`() {
        val twoEndpoints = "[Peer]\nEndpoint = 1.2.3.4:500\nEndpoint = 5.6.7.8:600"

        val result = AwgConfigSanitizer.replaceEndpointPort(twoEndpoints, 443)

        assertTrue(result.contains("Endpoint = 1.2.3.4:443"))
        assertTrue(result.contains("Endpoint = 5.6.7.8:600"))

        val noPort = "[Peer]\nEndpoint = example.com\n"
        assertEquals(noPort, AwgConfigSanitizer.replaceEndpointPort(noPort, 443))

        val noEndpoint = "[Interface]\nPrivateKey = abc\n"
        assertEquals(noEndpoint, AwgConfigSanitizer.replaceEndpointPort(noEndpoint, 443))
    }

    @Test
    fun `replaceI1Line replaces I1 in interface once and leaves peer section untouched`() {
        val raw = "[Interface]\nPrivateKey = abc\nI1 = <b 0x1111>\nJc = 6\n\n[Peer]\nPublicKey = def\nI1 = <b 0x9999>\nEndpoint = 1.2.3.4:500"

        val result = AwgConfigSanitizer.replaceI1Line(raw, "I1 = <b 0x2222>")

        assertTrue(result.contains("I1 = <b 0x2222>"))
        assertFalse(result.contains("I1 = <b 0x1111>"))
        assertTrue(result.contains("I1 = <b 0x9999>"))
        val interfaceSection = result.substringBefore("[Peer]")
        assertEquals(1, interfaceSection.lines().count { it.trim().startsWith("I1") })
        assertTrue(result.contains("Jc = 6"))
    }

    @Test
    fun `replaceI1Line does not add I1 when absent and preserves CRLF when replacing`() {
        val withoutI1 = "[Interface]\r\nPrivateKey = abc\r\n\r\n[Peer]\r\nEndpoint = 1.2.3.4:500\r\n"
        assertEquals(withoutI1, AwgConfigSanitizer.replaceI1Line(withoutI1, "I1 = <b 0x2222>"))

        val withI1 = "[Interface]\r\nI1 = <b 0x1111>\r\nJc = 6\r\n"
        val result = AwgConfigSanitizer.replaceI1Line(withI1, "I1 = <b 0x2222>")
        assertTrue(result.contains("I1 = <b 0x2222>\r\n"))
        assertFalse(result.contains("I1 = <b 0x1111>"))
        assertEquals(1, result.lines().count { it.trim().startsWith("I1") })
        assertFalse(result.replace("\r\n", "").contains("\n"))
    }

    @Test
    fun `prepareTunnelConfigForProvider preserves proton AWG 3_1 keys heavy junk MTU I1 and endpoint`() {
        val raw = """
            [Interface]
            PrivateKey = 4Hleb+73PbFG1qnhrsf9+uc9lS0c1LGWHgn0sM5eyXU=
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
            I1 = <b 0xc300000001013300002d06e19b4098bb0846f15f1752f3436f18eb92c13fcd0cebbf4bc7f49e2dd797b98d5080f8e00b2f23f0e0b74e67>
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140
            KeepaliveTimeout = 8-14

            [Peer]
            # Server: NL-FREE#136
            PublicKey = 8xx8LqTpTHCEWou3Wu43p2CaEqnO9kcKQrLb+C8fZw8=
            Endpoint = 169.150.218.70:500
            AllowedIPs = 0.0.0.0/0
            PersistentKeepalive = 20
        """.trimIndent()

        val result = AwgConfigSanitizer.prepareTunnelConfigForProvider(
            rawConfig = raw,
            provider = com.glwarp.app.model.VpnProvider.PROTON_VPN,
            appSplitMode = AppSplitMode.ALL,
            packages = emptySet()
        )

        assertFalse(result.strippedAwg3Keys)
        assertEquals(raw, result.sanitizedConfig)
        assertTrue(result.sanitizedConfig.contains("Jc = 120"))
        assertTrue(result.sanitizedConfig.contains("Jmin = 25"))
        assertTrue(result.sanitizedConfig.contains("Jmax = 1000"))
        assertTrue(result.sanitizedConfig.contains("ContentPaddingAddition = 16-64"))
        assertTrue(result.sanitizedConfig.contains("RekeyAfterTime = 110-140"))
        assertTrue(result.sanitizedConfig.contains("KeepaliveTimeout = 8-14"))
        assertTrue(result.sanitizedConfig.contains("MTU = 1280"))
        assertTrue(result.sanitizedConfig.contains("Endpoint = 169.150.218.70:500"))
        assertTrue(result.sanitizedConfig.contains("I1 = <b 0xc300000001013300002d06e19b4098bb0846f15f1752f3436f18eb92c13fcd0cebbf4bc7f49e2dd797b98d5080f8e00b2f23f0e0b74e67>"))
    }

    @Test
    fun `prepareTunnelConfigForProvider applies split tunneling without touching proton parameters`() {
        val raw = """
            [Interface]
            PrivateKey = 4Hleb+73PbFG1qnhrsf9+uc9lS0c1LGWHgn0sM5eyXU=
            MTU = 1280
            Jc = 120
            Jmin = 25
            Jmax = 1000
            I1 = <b 0xc300>
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140
            KeepaliveTimeout = 8-14

            [Peer]
            PublicKey = 8xx8LqTpTHCEWou3Wu43p2CaEqnO9kcKQrLb+C8fZw8=
            Endpoint = 185.107.56.28:500
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()

        val result = AwgConfigSanitizer.prepareTunnelConfigForProvider(
            rawConfig = raw,
            provider = com.glwarp.app.model.VpnProvider.PROTON_VPN,
            appSplitMode = AppSplitMode.EXCLUDE,
            packages = setOf("com.example.app")
        )

        assertFalse(result.strippedAwg3Keys)
        assertTrue(result.sanitizedConfig.contains("ExcludedApplications = com.example.app"))
        assertTrue(result.sanitizedConfig.contains("Jc = 120"))
        assertTrue(result.sanitizedConfig.contains("Jmin = 25"))
        assertTrue(result.sanitizedConfig.contains("Jmax = 1000"))
        assertTrue(result.sanitizedConfig.contains("ContentPaddingAddition = 16-64"))
        assertTrue(result.sanitizedConfig.contains("RekeyAfterTime = 110-140"))
        assertTrue(result.sanitizedConfig.contains("KeepaliveTimeout = 8-14"))
        assertTrue(result.sanitizedConfig.contains("MTU = 1280"))
        assertTrue(result.sanitizedConfig.contains("I1 = <b 0xc300>"))
        assertTrue(result.sanitizedConfig.contains("Endpoint = 185.107.56.28:500"))
    }

    @Test
    fun `replaceOrAddListenPort adds or updates ListenPort and preserves endpoint and AWG keys`() {
        val raw = """
            [Interface]
            PrivateKey = abc
            MTU = 1280
            Jc = 6
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140
            KeepaliveTimeout = 8-14
            I1 = <b 0x1111>

            [Peer]
            PublicKey = def
            Endpoint = 185.107.56.28:500
        """.trimIndent()

        val added = AwgConfigSanitizer.replaceOrAddListenPort(raw, 23456)
        assertEquals(23456, AwgConfigSanitizer.extractListenPort(added))
        assertTrue(added.contains("ListenPort = 23456"))
        assertTrue(added.contains("Endpoint = 185.107.56.28:500"))
        assertTrue(added.contains("ContentPaddingAddition = 16-64"))
        assertTrue(added.contains("RekeyAfterTime = 110-140"))
        assertTrue(added.contains("KeepaliveTimeout = 8-14"))

        val updated = AwgConfigSanitizer.replaceOrAddListenPort(added, 34567)
        assertEquals(34567, AwgConfigSanitizer.extractListenPort(updated))
        assertEquals(1, Regex("(?m)^ListenPort\\s*=").findAll(updated).count())
        assertFalse(updated.contains("23456"))
        assertTrue(updated.contains("Endpoint = 185.107.56.28:500"))
    }

    @Test
    fun `randomLocalListenPort avoids excluded port`() {
        repeat(20) {
            val port = AwgConfigSanitizer.randomLocalListenPort(exclude = 25000)
            assertTrue(port in 20_000..60_000)
            assertFalse(port == 25000)
        }
    }

    @Test
    fun `applyJunkParameters rewrites junk lines in place and preserves endpoint SNI and AWG 3_1`() {
        val raw = """
            [Interface]
            PrivateKey = 4Hleb+73PbFG1qnhrsf9+uc9lS0c1LGWHgn0sM5eyXU=
            Address = 10.2.0.2/32
            MTU = 1280
            S1 = 0
            Jc = 16
            Jmin = 40
            Jmax = 70
            I1 = <b 0xc300000001013300>
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140

            [Peer]
            PublicKey = 8xx8LqTpTHCEWou3Wu43p2CaEqnO9kcKQrLb+C8fZw8=
            Endpoint = 169.150.218.70:500
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()

        val updated = AwgConfigSanitizer.applyJunkParameters(raw, jc = 3, jmin = 8, jmax = 30)

        assertTrue(updated.contains("Jc = 3"))
        assertTrue(updated.contains("Jmin = 8"))
        assertTrue(updated.contains("Jmax = 30"))
        assertFalse(updated.contains("Jc = 16"))
        assertTrue(updated.contains("I1 = <b 0xc300000001013300>"))
        assertTrue(updated.contains("ContentPaddingAddition = 16-64"))
        assertTrue(updated.contains("Endpoint = 169.150.218.70:500"))
        assertEquals(1, updated.lines().count { it.trim().startsWith("Jc =") })
        assertEquals(1, updated.lines().count { it.trim().startsWith("Jmin =") })
        assertEquals(1, updated.lines().count { it.trim().startsWith("Jmax =") })
    }

    @Test
    fun `applyJunkParameters inserts missing junk keys and preserves CRLF`() {
        val raw = "[Interface]\r\nPrivateKey = abc\r\nMTU = 1280\r\n\r\n[Peer]\r\nEndpoint = 1.2.3.4:500\r\n"
        val updated = AwgConfigSanitizer.applyJunkParameters(raw, jc = 5, jmin = 40, jmax = 70)

        assertTrue(updated.contains("Jc = 5\r\n"))
        assertTrue(updated.contains("Jmin = 40\r\n"))
        assertTrue(updated.contains("Jmax = 70\r\n"))
        assertTrue(updated.contains("PrivateKey = abc"))
        assertFalse(updated.replace("\r\n", "").contains("\n"))
    }

    @Test
    fun `replacePrivateKey updates Interface PrivateKey only`() {
        val raw = """
            [Interface]
            PrivateKey = oldKey123
            Address = 10.2.0.2/32

            [Peer]
            PublicKey = peerPub456
            Endpoint = 149.34.244.154:500
        """.trimIndent()

        val updated = AwgConfigSanitizer.replacePrivateKey(raw, "newKey789")
        assertTrue(updated.contains("PrivateKey = newKey789"))
        assertFalse(updated.contains("PrivateKey = oldKey123"))
        assertTrue(updated.contains("PublicKey = peerPub456"))
    }

    @Test
    fun `prepareTunnelConfigForProvider strips forbidden keys and normalizes H and S for Proton`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 10.2.0.2/32
            DNS = 1.1.1.1
            MTU = 1280
            S1 = 15
            S2 = 25
            S3 = 10
            S4 = 20
            H1 = 1001
            H2 = 2002
            H3 = 3003
            H4 = 4004
            Jc = 6
            Jmin = 10
            Jmax = 50
            I1 = <b 0xc300000001013300>
            HeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            RandomTrailers = 1
            DisableCookies = 1
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 185.159.157.1:51820
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()

        val result = AwgConfigSanitizer.prepareTunnelConfigForProvider(
            rawConfig = raw,
            provider = com.glwarp.app.model.VpnProvider.PROTON_VPN,
            appSplitMode = AppSplitMode.ALL,
            packages = emptySet()
        )

        assertTrue(result.strippedAwg3Keys)
        val out = result.sanitizedConfig
        assertFalse(out.contains("HeaderProtectionKey", ignoreCase = true))
        assertFalse(out.contains("RandomTrailers", ignoreCase = true))
        assertFalse(out.contains("DisableCookies", ignoreCase = true))
        assertTrue(out.lines().contains("S1 = 0"))
        assertTrue(out.lines().contains("S2 = 0"))
        assertTrue(out.lines().contains("S3 = 0"))
        assertTrue(out.lines().contains("S4 = 0"))
        assertTrue(out.lines().contains("H1 = 1"))
        assertTrue(out.lines().contains("H2 = 2"))
        assertTrue(out.lines().contains("H3 = 3"))
        assertTrue(out.lines().contains("H4 = 4"))
        assertTrue(out.lines().contains("Jc = 6"))
        assertTrue(out.lines().contains("I1 = <b 0xc300000001013300>"))
        assertTrue(out.lines().contains("ContentPaddingAddition = 16-64"))
        assertTrue(out.lines().contains("RekeyAfterTime = 110-140"))
    }

    @Test
    fun `downgradeAwg3Preset steps from Enhanced 3_1 to Standard 3_1 to AWG 2_0`() {
        val enhanced = """
            [Interface]
            PrivateKey = abc
            Jc = 6
            ContentPaddingAddition = 27-97
            RekeyAfterTime = 95-130
            RekeyTimeout = 4-7
            RejectAfterTime = 165-195
            KeepaliveTimeout = 8-15
            MaxHandshakeAttempts = 18-24

            [Peer]
            PublicKey = def
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val (step1, label1) = AwgConfigSanitizer.downgradeAwg3Preset(enhanced)
        assertEquals("Стандарт 3.1", label1)
        assertTrue(step1.contains("ContentPaddingAddition = 16-64"))
        assertTrue(step1.contains("RekeyAfterTime = 110-140"))
        assertTrue(step1.contains("KeepaliveTimeout = 8-14"))
        assertFalse(step1.contains("RekeyTimeout"))
        assertFalse(step1.contains("RejectAfterTime"))
        assertFalse(step1.contains("MaxHandshakeAttempts"))

        val (step2, label2) = AwgConfigSanitizer.downgradeAwg3Preset(step1)
        assertEquals("AWG 2.0", label2)
        assertFalse(AwgConfigSanitizer.hasAwg3Parameters(step2))
        assertTrue(step2.contains("Jc = 6"))

        val (step3, label3) = AwgConfigSanitizer.downgradeAwg3Preset(step2)
        assertNull(label3)
        assertEquals(step2, step3)
    }

    @Test
    fun `replaceOrAddI1Line replaces existing I1 in interface only and preserves CRLF`() {
        val raw = "[Interface]\r\nPrivateKey = abc\r\ni1 = <b 0x1111>\r\nI1 = <b 0x3333>\r\nJc = 6\r\n\r\n[Peer]\r\nPublicKey = def\r\nI1 = <b 0x9999>\r\nEndpoint = 1.2.3.4:500\r\n"

        val result = AwgConfigSanitizer.replaceOrAddI1Line(raw, "I1 = <b 0x2222>")

        assertTrue(result.contains("I1 = <b 0x2222>\r\n"))
        assertFalse(result.contains("0x1111"))
        assertTrue(result.contains("I1 = <b 0x3333>\r\n"))
        assertTrue(result.contains("I1 = <b 0x9999>\r\n"))
        assertFalse(result.replace("\r\n", "").contains("\n"))
    }

    @Test
    fun `replaceOrAddI1Line inserts I1 before Peer or at end of Interface when absent`() {
        val withPeer = "[Interface]\nPrivateKey = abc\nJc = 6\n\n[Peer]\nPublicKey = def\nEndpoint = 1.2.3.4:500"
        val insertedBeforePeer = AwgConfigSanitizer.replaceOrAddI1Line(withPeer, "I1 = <b 0xaaaa>")
        val ifaceBeforePeer = insertedBeforePeer.substringBefore("[Peer]")
        assertTrue(ifaceBeforePeer.contains("I1 = <b 0xaaaa>"))
        assertEquals(1, ifaceBeforePeer.lines().count { it.trim().startsWith("I1 =") })
        assertTrue(insertedBeforePeer.contains("\n\n[Peer]\n"))
        assertFalse(insertedBeforePeer.substringAfter("[Peer]").contains("I1 ="))

        val withPeerNoBlank = "[Interface]\r\nPrivateKey = abc\r\n[Peer]\r\nEndpoint = 1.2.3.4:500\r\n"
        val insertedNoBlank = AwgConfigSanitizer.replaceOrAddI1Line(withPeerNoBlank, "I1 = <b 0xbbbb>")
        assertTrue(insertedNoBlank.contains("PrivateKey = abc\r\nI1 = <b 0xbbbb>\r\n[Peer]\r\n"))
        assertFalse(insertedNoBlank.replace("\r\n", "").contains("\n"))

        val interfaceOnly = "[Interface]\nPrivateKey = abc\nJc = 6\n"
        val insertedAtEnd = AwgConfigSanitizer.replaceOrAddI1Line(interfaceOnly, "I1 = <b 0xcccc>")
        assertEquals("[Interface]\nPrivateKey = abc\nJc = 6\nI1 = <b 0xcccc>\n", insertedAtEnd)
    }

    @Test
    fun `removeExtraIPackets removes I2 through I5 from interface only and keeps I1`() {
        val raw = """
            [Interface]
            PrivateKey = abc
            I1 = <b 0x1111>
            I2 = <b 0x2222>
            i3 = <b 0x3333>
            I4 = <b 0x4444>
            I5 = <b 0x5555>
            # I2 = comment
            Jc = 6

            [Peer]
            PublicKey = def
            I2 = <b 0x9999>
            Endpoint = 1.2.3.4:500
        """.trimIndent()

        val result = AwgConfigSanitizer.removeExtraIPackets(raw)
        val iface = result.substringBefore("[Peer]")
        val peer = result.substringAfter("[Peer]")

        assertTrue(iface.contains("I1 = <b 0x1111>"))
        assertFalse(iface.contains("I2 = <b 0x2222>"))
        assertFalse(iface.contains("i3 = <b 0x3333>"))
        assertFalse(iface.contains("I4 = <b 0x4444>"))
        assertFalse(iface.contains("I5 = <b 0x5555>"))
        assertTrue(iface.contains("# I2 = comment"))
        assertTrue(iface.contains("Jc = 6"))
        assertTrue(peer.contains("I2 = <b 0x9999>"))
    }

    @Test
    fun `prepareTunnelConfigForProvider preserves full AWG 3_1 server params for SELF_HOSTED`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 10.66.66.2/32
            DNS = 1.1.1.1, 1.0.0.1
            MTU = 1280
            Jc = 6
            Jmin = 20
            Jmax = 70
            S1 = 24
            S2 = 42
            S3 = 18
            S4 = 16
            H1 = 123456789
            H2 = 623456789
            H3 = 1123456789
            H4 = 1623456789
            I1 = <b 0xc00000000108><r 32><t><r 24>
            I2 = <b 0xc00000000108><r 24>
            I3 = <r 48>
            I4 = <r 32>
            I5 = <r 16>
            HeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            RandomTrailers = 1
            DisableCookies = 1
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140
            RekeyTimeout = 4-7
            RejectAfterTime = 165-195
            KeepaliveTimeout = 8-14
            MaxHandshakeAttempts = 18-24

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = 203.0.113.10:443
            PersistentKeepalive = 25
        """.trimIndent()

        val result = AwgConfigSanitizer.prepareTunnelConfigForProvider(
            rawConfig = raw,
            provider = VpnProvider.SELF_HOSTED,
            appSplitMode = AppSplitMode.ALL,
            packages = emptySet()
        )

        assertFalse(result.strippedAwg3Keys)
        assertEquals(raw, result.sanitizedConfig)

        val excluded = AwgConfigSanitizer.prepareTunnelConfigForProvider(
            rawConfig = raw,
            provider = VpnProvider.SELF_HOSTED,
            appSplitMode = AppSplitMode.EXCLUDE,
            packages = setOf("ru.rostel", "com.sberbank.online")
        )
        assertFalse(excluded.strippedAwg3Keys)
        assertTrue(excluded.sanitizedConfig.contains("ExcludedApplications = com.sberbank.online, ru.rostel"))
        assertTrue(excluded.sanitizedConfig.contains("HeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ="))
        assertTrue(excluded.sanitizedConfig.contains("RandomTrailers = 1"))
        assertTrue(excluded.sanitizedConfig.contains("DisableCookies = 1"))
        assertTrue(excluded.sanitizedConfig.contains("S1 = 24"))
        assertTrue(excluded.sanitizedConfig.contains("H1 = 123456789"))
        assertTrue(excluded.sanitizedConfig.contains("I5 = <r 16>"))
        assertTrue(excluded.sanitizedConfig.contains("Endpoint = 203.0.113.10:443"))

        val included = AwgConfigSanitizer.prepareTunnelConfigForProvider(
            rawConfig = raw,
            provider = VpnProvider.SELF_HOSTED,
            appSplitMode = AppSplitMode.INCLUDE,
            packages = setOf("org.telegram.messenger")
        )
        assertFalse(included.strippedAwg3Keys)
        assertTrue(included.sanitizedConfig.contains("IncludedApplications = org.telegram.messenger"))
        assertFalse(included.sanitizedConfig.contains("ExcludedApplications"))
        assertTrue(included.sanitizedConfig.contains("HeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ="))
        assertTrue(included.sanitizedConfig.contains("RandomTrailers = 1"))
        assertTrue(included.sanitizedConfig.contains("ContentPaddingAddition = 16-64"))
        assertTrue(included.sanitizedConfig.contains("MaxHandshakeAttempts = 18-24"))
    }

    @Test
    fun `hasServerSideAwgKeys distinguishes server-side AWG 3_1 keys from standard WARP`() {
        assertTrue(
            AwgConfigSanitizer.hasServerSideAwgKeys(
                "[Interface]\nHeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=\n"
            )
        )
        assertTrue(
            AwgConfigSanitizer.hasServerSideAwgKeys(
                "[Interface]\nRandomTrailers = 1\n"
            )
        )
        assertTrue(
            AwgConfigSanitizer.hasServerSideAwgKeys(
                "[Interface]\nS1 = 24\nS2 = 0\nS3 = 0\nS4 = 0\n"
            )
        )
        assertTrue(
            AwgConfigSanitizer.hasServerSideAwgKeys(
                "[Interface]\nH1 = 123456789\nH2 = 2\nH3 = 3\nH4 = 4\n"
            )
        )

        val standardWarp = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            S1 = 0
            S2 = 0
            S3 = 0
            S4 = 0
            H1 = 1
            H2 = 2
            H3 = 3
            H4 = 4
            Jc = 6
            Jmin = 10
            Jmax = 50
            ContentPaddingAddition = 16-64
            RekeyAfterTime = 110-140
            KeepaliveTimeout = 8-14
        """.trimIndent()
        assertFalse(AwgConfigSanitizer.hasServerSideAwgKeys(standardWarp))
    }

    @Test
    fun `extractInterfacePrivateKey extractInterfaceAddressIp and derivePublicKeyPrefix work accurately`() {
        val kp = org.amnezia.awg.crypto.KeyPair()
        val priv = kp.privateKey.toBase64()
        val expectedPrefix = kp.publicKey.toBase64().take(8)
        val raw = """
            [Interface]
            PrivateKey = $priv
            Address = 10.66.66.2/32, fd00::2/128
            DNS = 1.1.1.1

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 203.0.113.10:443
        """.trimIndent()

        assertEquals(priv, AwgConfigSanitizer.extractInterfacePrivateKey(raw))
        assertEquals("10.66.66.2", AwgConfigSanitizer.extractInterfaceAddressIp(raw))
        assertEquals(expectedPrefix, AwgConfigSanitizer.derivePublicKeyPrefix(raw, length = 8))

        val ipv6First = "[Interface]\nAddress = fd00::2/128, 10.66.66.5/24\n"
        assertEquals("10.66.66.5", AwgConfigSanitizer.extractInterfaceAddressIp(ipv6First))

        val ipv6Only = "[Interface]\nAddress = fd00::2/128\n"
        assertEquals("fd00::2", AwgConfigSanitizer.extractInterfaceAddressIp(ipv6Only))

        assertNull(AwgConfigSanitizer.derivePublicKeyPrefix("[Interface]\nPrivateKey = not-a-key\n"))
        assertNull(AwgConfigSanitizer.derivePublicKeyPrefix("[Interface]\nAddress = 10.0.0.2/32\n"))
    }

    @Test
    fun `unbracketed IPv6 endpoint is not split as port and Peer section boundary is respected`() {
        val unbracketedIpv6 = "[Peer]\nEndpoint = 2001:db8::1\n"
        assertNull(AwgConfigSanitizer.extractEndpointPort(unbracketedIpv6))
        assertEquals(unbracketedIpv6, AwgConfigSanitizer.replaceEndpointPort(unbracketedIpv6, 443))

        val bracketedIpv6 = "[Peer]\nEndpoint = [2001:db8::1]:51820\n"
        assertEquals(51820, AwgConfigSanitizer.extractEndpointPort(bracketedIpv6))
        assertEquals("[Peer]\nEndpoint = [2001:db8::1]:443\n", AwgConfigSanitizer.replaceEndpointPort(bracketedIpv6, 443))

        val endpointOutsidePeer = """
            [Interface]
            Endpoint = 1.1.1.1:9999
            PrivateKey = abc

            [Peer]
            Endpoint = 203.0.113.10:443
        """.trimIndent()
        assertEquals("203.0.113.10:443", AwgConfigSanitizer.extractEndpoint(endpointOutsidePeer))
        assertEquals(443, AwgConfigSanitizer.extractEndpointPort(endpointOutsidePeer))

        val replaced = AwgConfigSanitizer.replaceEndpoint(endpointOutsidePeer, "198.51.100.7:500")
        assertTrue(replaced.substringBefore("[Peer]").contains("Endpoint = 1.1.1.1:9999"))
        assertTrue(replaced.substringAfter("[Peer]").contains("Endpoint = 198.51.100.7:500"))
    }

    @Test
    fun `replaceDns replaces first DNS line and removes duplicates in Interface`() {
        val raw = """
            [Interface]
            PrivateKey = abc
            DNS = 1.1.1.1
            MTU = 1280
            DNS = 8.8.8.8
            dns = 9.9.9.9

            [Peer]
            PublicKey = def
            DNS = 77.88.8.8
            Endpoint = 203.0.113.10:443
        """.trimIndent()

        val updated = AwgConfigSanitizer.replaceDns(raw, "1.0.0.1, 8.8.4.4")
        val iface = updated.substringBefore("[Peer]")
        val peer = updated.substringAfter("[Peer]")

        assertEquals(1, iface.lines().count { it.trim().startsWith("DNS", ignoreCase = true) })
        assertTrue(iface.contains("DNS = 1.0.0.1, 8.8.4.4"))
        assertFalse(iface.contains("8.8.8.8"))
        assertFalse(iface.contains("9.9.9.9"))
        assertTrue(peer.contains("DNS = 77.88.8.8"))
    }
}

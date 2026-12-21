package com.glwarp.app.core

import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.VpnProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigImporterTest {

    @Test
    fun `imports valid AWG conf`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32, 2606:4700:110::2/128
            DNS = 1.1.1.1
            MTU = 1280
            Jc = 6
            Jmin = 10
            Jmax = 50
            S1 = 15
            S2 = 25

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val result = ConfigImporter.importFromRaw(raw, preferredFileName = "my_awg.conf")

        assertTrue(result.isSuccess)
        val config = result.getOrThrow()
        assertEquals(GeneratorTarget.IMPORTED, config.target)
        assertEquals("my_awg.conf", config.fileName)
        assertTrue(config.summary.contains("AWG"))
        assertTrue(config.summary.contains("162.159.192.1:2408"))
        assertEquals(raw, config.content)
    }

    @Test
    fun `imports valid plain WireGuard conf`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 10.0.0.2/32
            DNS = 8.8.8.8

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0
            Endpoint = vpn.example.com:51820
        """.trimIndent()

        val result = ConfigImporter.importFromRaw(raw)

        assertTrue(result.isSuccess)
        val config = result.getOrThrow()
        assertEquals(GeneratorTarget.IMPORTED, config.target)
        assertTrue(config.summary.contains("WireGuard"))
        assertTrue(config.summary.contains("vpn.example.com:51820"))
        assertFalse(config.summary.contains("AWG"))
        assertTrue(config.fileName.endsWith(".conf"))
    }

    @Test
    fun `imports valid wg URI with fragment name and AWG params`() {
        val uri = "wg://162.159.192.1:2408" +
            "?private_key=cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ%3D" +
            "&public_key=bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ%3D" +
            "&local_address=172.16.0.2%2F32" +
            "&dns=1.1.1.1" +
            "&mtu=1280" +
            "&jc=6&jmin=10&jmax=50&s1=15&s2=25&i1=%3Cc%3E" +
            "#My%20WARP%20Profile"

        val result = ConfigImporter.importFromRaw(uri)

        assertTrue(result.isSuccess)
        val config = result.getOrThrow()
        assertEquals(GeneratorTarget.IMPORTED, config.target)
        assertEquals("My_WARP_Profile.conf", config.fileName)
        assertTrue(config.summary.contains("AWG"))
        assertTrue(config.summary.contains("162.159.192.1:2408"))
        assertTrue(config.content.contains("[Interface]"))
        assertTrue(config.content.contains("PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ="))
        assertTrue(config.content.contains("Jc = 6"))
        assertTrue(config.content.contains("Jmin = 10"))
        assertTrue(config.content.contains("Jmax = 50"))
        assertTrue(config.content.contains("S1 = 15"))
        assertTrue(config.content.contains("S2 = 25"))
        assertTrue(config.content.contains("I1 = <c>"))
        assertTrue(config.content.contains("[Peer]"))
        assertTrue(config.content.contains("PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ="))
        assertTrue(config.content.contains("Endpoint = 162.159.192.1:2408"))
    }

    @Test
    fun `fails when Peer section is missing`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32
        """.trimIndent()

        val result = ConfigImporter.importFromRaw(raw)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("[Peer]"))
    }

    @Test
    fun `fails when PrivateKey is missing`() {
        val raw = """
            [Interface]
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val result = ConfigImporter.importFromRaw(raw)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("PrivateKey"))
    }

    @Test
    fun `fails on empty or blank input`() {
        assertTrue(ConfigImporter.importFromRaw("").isFailure)
        assertTrue(ConfigImporter.importFromRaw("   \n\t  ").isFailure)
    }

    @Test
    fun `sanitizes preferred and fallback filenames`() {
        val validConf = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val fromUnixPath = ConfigImporter.importFromRaw(
            validConf,
            preferredFileName = "/storage/emulated/0/Download/name (1)!!.conf"
        ).getOrThrow()
        assertEquals("name__1.conf", fromUnixPath.fileName)

        val fromWindowsPath = ConfigImporter.importFromRaw(
            validConf,
            preferredFileName = "C:\\Users\\test\\my config@home.conf"
        ).getOrThrow()
        assertEquals("my_config_home.conf", fromWindowsPath.fileName)

        val longName = "a".repeat(80) + ".conf"
        val truncated = ConfigImporter.importFromRaw(validConf, preferredFileName = longName).getOrThrow()
        assertEquals("a".repeat(48) + ".conf", truncated.fileName)

        val onlySymbols = ConfigImporter.importFromRaw(validConf, preferredFileName = "___...___").getOrThrow()
        assertTrue(onlySymbols.fileName.matches(Regex("imported_\\d{4}\\.conf")))
    }

    @Test
    fun `imports conf with leading UTF-8 BOM`() {
        val rawWithBom = "\uFEFF" + """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val result = ConfigImporter.importFromRaw(rawWithBom, preferredFileName = "bom.conf")
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().content.startsWith("[Interface]"))
    }

    @Test
    fun `rejects configs that violate AWG validation rules`() {
        val invalidJmin = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32
            MTU = 1280
            Jc = 6
            Jmin = 1
            Jmax = 50

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val result = ConfigImporter.importFromRaw(invalidJmin)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Jmin"))
    }

    @Test
    fun `imports AWG 3_1 conf with HeaderProtectionKey and RandomTrailers`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32
            DNS = 1.1.1.1
            S1 = 15
            S2 = 25
            S3 = 12
            S4 = 20
            HeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            ContentPaddingAddition = 27-97
            RekeyAfterTime = 110-140
            RandomTrailers = 1
            DisableCookies = 1

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val result = ConfigImporter.importFromRaw(raw, preferredFileName = "my_awg31.conf")
        assertTrue(result.isSuccess)
        val config = result.getOrThrow()
        assertTrue(config.summary.contains("AWG 3.1"))
        assertTrue(config.content.contains("HeaderProtectionKey = "))
        assertTrue(config.content.contains("RandomTrailers = 1"))
    }

    @Test
    fun `detects SELF_HOSTED for external VPS endpoints`() {
        val ipVps = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 10.66.66.2/32
            DNS = 1.1.1.1

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0
            Endpoint = 203.0.113.10:443
        """.trimIndent()
        val ipConfig = ConfigImporter.importFromRaw(ipVps).getOrThrow()
        assertEquals(VpnProvider.SELF_HOSTED, ipConfig.provider)

        val domainVps = ipVps.replace("203.0.113.10:443", "vpn.example.com:51820")
        val domainConfig = ConfigImporter.importFromRaw(domainVps).getOrThrow()
        assertEquals(VpnProvider.SELF_HOSTED, domainConfig.provider)
    }

    @Test
    fun `detects SELF_HOSTED when server-side AWG 3_1 keys are present`() {
        val baseWarpEndpoint = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32
            DNS = 1.1.1.1
            %EXTRA%

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val withHpk = baseWarpEndpoint.replace(
            "%EXTRA%",
            "HeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ="
        )
        assertEquals(VpnProvider.SELF_HOSTED, ConfigImporter.importFromRaw(withHpk).getOrThrow().provider)

        val withRandomTrailers = baseWarpEndpoint.replace("%EXTRA%", "RandomTrailers = 1")
        assertEquals(VpnProvider.SELF_HOSTED, ConfigImporter.importFromRaw(withRandomTrailers).getOrThrow().provider)

        val withNonZeroS = baseWarpEndpoint.replace("%EXTRA%", "S1 = 24\nS2 = 42\nS3 = 18\nS4 = 16")
        assertEquals(VpnProvider.SELF_HOSTED, ConfigImporter.importFromRaw(withNonZeroS).getOrThrow().provider)

        val withCustomH = baseWarpEndpoint.replace(
            "%EXTRA%",
            "H1 = 123456789\nH2 = 623456789\nH3 = 1123456789\nH4 = 1623456789"
        )
        assertEquals(VpnProvider.SELF_HOSTED, ConfigImporter.importFromRaw(withCustomH).getOrThrow().provider)
    }

    @Test
    fun `detects CLOUDFLARE_WARP for standard WARP config`() {
        val warpConf = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32
            DNS = 1.1.1.1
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

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0
            Endpoint = 162.159.192.1:2408
        """.trimIndent()

        val config = ConfigImporter.importFromRaw(warpConf).getOrThrow()
        assertEquals(VpnProvider.CLOUDFLARE_WARP, config.provider)
    }

    @Test
    fun `detects PROTON_VPN for standard Proton config`() {
        val protonConf = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 10.2.0.2/32
            DNS = 10.2.0.1
            S1 = 0
            S2 = 0
            S3 = 0
            S4 = 0
            H1 = 1
            H2 = 2
            H3 = 3
            H4 = 4

            [Peer]
            # Server: NL-FREE#1
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            AllowedIPs = 0.0.0.0/0
            Endpoint = 185.107.56.28:51820
        """.trimIndent()

        val config = ConfigImporter.importFromRaw(protonConf).getOrThrow()
        assertEquals(VpnProvider.PROTON_VPN, config.provider)
    }
}

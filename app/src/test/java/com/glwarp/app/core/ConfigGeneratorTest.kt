package com.glwarp.app.core

import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.WarpCredentials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ConfigGeneratorTest {

    private class FakeSplitTunnelProvider : SplitTunnelProvider {
        override fun getExcludeLanCidrs(): String = "1.0.0.0/8, 128.0.0.0/3, ::/1"

        override fun getSiteCidrs(site: SplitTunnelSite): String = when (site) {
            SplitTunnelSite.YOUTUBE -> "142.250.0.0/16, 172.217.0.0/19"
            SplitTunnelSite.TELEGRAM -> "149.154.160.0/20"
            SplitTunnelSite.DISCORD -> "66.22.192.0/18"
            else -> "10.0.${site.ordinal}.0/24"
        }
    }

    private val warpCreds = WarpCredentials(
        privKey = "test_warp_priv_key=",
        peerPub = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
        clientIpv4 = "172.16.0.2",
        clientIpv6 = "2606:4700:110:8a36:df8f:3b7f:214c:1234"
    )

    private val generator = ConfigGenerator(
        splitTunnelProvider = FakeSplitTunnelProvider(),
        random = Random(42)
    )

    @Test
    fun `generateAmneziaWg variant 1 uses static I1 and valid WireGuard sections`() {
        val result = generator.generateAmneziaWg(1, GeneratorSettings(), warpCreds)

        assertEquals(GeneratorTarget.AWG_V1, result.target)
        assertTrue(result.fileName.matches(Regex("^WARPv1_\\d{2}\\.conf$")))
        assertTrue(result.content.contains("[Interface]"))
        assertTrue(result.content.contains("PrivateKey = ${warpCreds.privKey}"))
        assertTrue(result.content.contains("Address = ${warpCreds.clientIpv4}, ${warpCreds.clientIpv6}"))
        assertTrue(result.content.contains("MTU = 1280"))
        assertTrue(result.content.contains(ConfigGenerator.AWG_V1_I1))
        assertTrue(result.content.contains("[Peer]"))
        assertTrue(result.content.contains("PublicKey = ${warpCreds.peerPub}"))
        assertTrue(result.content.contains("AllowedIPs = 0.0.0.0/0, ::/0"))
        assertFalse(result.content.contains("PersistentKeepalive"))
    }

    @Test
    fun `generateAmneziaWg variant 2 generates dynamic QUIC I1 mask`() {
        val result = generator.generateAmneziaWg(2, GeneratorSettings(), warpCreds)

        assertEquals(GeneratorTarget.AWG_V2, result.target)
        assertTrue(result.fileName.matches(Regex("^WARPv2_\\d{2}\\.conf$")))
        val i1Line = result.content.lines().first { it.startsWith("I1 = ") }
        assertTrue(i1Line.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
    }

    @Test
    fun `generateAmneziaWg variant 3 includes SIP I1 and I2 headers`() {
        val result = generator.generateAmneziaWg(3, GeneratorSettings(), warpCreds)

        assertEquals(GeneratorTarget.AWG_V3, result.target)
        assertTrue(result.fileName.matches(Regex("^WARPv3_\\d{2}\\.conf$")))
        assertTrue(result.content.contains(ConfigGenerator.AWG_V3_I1))
        assertTrue(result.content.contains(ConfigGenerator.AWG_V3_I2))
    }

    @Test
    fun `generateAmneziaWg respects customI1Domain and customI1Override`() {
        val settings = GeneratorSettings(
            customI1Enabled = true,
            customI1Domain = "custom.example.org"
        )
        val overridden = generator.generateAmneziaWg(
            variant = 1,
            settings = settings,
            creds = warpCreds,
            customI1Override = "I1 = <b 0xdeadbeef>"
        )
        assertTrue(overridden.content.contains("I1 = <b 0xdeadbeef>"))
        assertFalse(overridden.content.contains(ConfigGenerator.AWG_V1_I1))

        val generated = generator.generateAmneziaWg(
            variant = 1,
            settings = settings,
            creds = warpCreds
        )
        val i1Line = generated.content.lines().first { it.startsWith("I1 = ") }
        assertTrue(i1Line.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
        assertFalse(generated.content.contains(ConfigGenerator.AWG_V1_I1))
    }

    @Test
    fun `generateAmneziaWg handles IPv6 disabled, keepalive, custom MTU, and server endpoint`() {
        val settings = GeneratorSettings(
            dns = DnsOption.CLOUDFLARE,
            server = ServerOption.FI,
            ipv6Enabled = false,
            mtu = "1420",
            keepaliveEnabled = true,
            keepaliveSeconds = "15"
        )
        val result = generator.generateAmneziaWg(1, settings, warpCreds)

        assertTrue(result.fileName.startsWith("flWARPv1_"))
        assertTrue(result.content.contains("Address = ${warpCreds.clientIpv4}\n"))
        assertTrue(result.content.contains("DNS = 1.1.1.1, 1.0.0.1\n"))
        assertFalse(result.content.contains("2606:4700"))
        assertTrue(result.content.contains("MTU = 1420"))
        assertTrue(result.content.contains("AllowedIPs = 0.0.0.0/0\n"))
        assertTrue(result.content.contains("Endpoint = fi.llimonix.pw:"))
        assertTrue(result.content.endsWith("\nPersistentKeepalive = 15"))
    }

    @Test
    fun `generateAmneziaWg keepalive defaults to 25 when seconds are blank`() {
        val settings = GeneratorSettings(keepaliveEnabled = true, keepaliveSeconds = "")
        val result = generator.generateAmneziaWg(1, settings, warpCreds)
        assertTrue(result.content.endsWith("\nPersistentKeepalive = 25"))
    }

    @Test
    fun `generateAmneziaWg split tunneling prioritizes excludeLan and joins selected sites`() {
        val excludeLanSettings = GeneratorSettings(
            excludeLan = true,
            selectedSites = setOf(SplitTunnelSite.YOUTUBE)
        )
        val excludeResult = generator.generateAmneziaWg(1, excludeLanSettings, warpCreds)
        assertTrue(excludeResult.content.contains("AllowedIPs = 1.0.0.0/8, 128.0.0.0/3, ::/1"))

        val siteSettings = GeneratorSettings(
            excludeLan = false,
            selectedSites = setOf(SplitTunnelSite.YOUTUBE, SplitTunnelSite.TELEGRAM)
        )
        val siteResult = generator.generateAmneziaWg(1, siteSettings, warpCreds)
        assertTrue(
            siteResult.content.contains(
                "AllowedIPs = 142.250.0.0/16, 172.217.0.0/19, 149.154.160.0/20"
            )
        )
    }

    @Test
    fun `buildConfigPrefix and buildConfigFilename combine server and DNS prefixes accurately`() {
        assertEquals("", generator.buildConfigPrefix(GeneratorSettings(DnsOption.CLOUDFLARE, ServerOption.DEFAULT)))
        assertEquals("", generator.buildConfigPrefix(GeneratorSettings(DnsOption.GOOGLE, ServerOption.DEFAULT)))
        assertEquals("mlw", generator.buildConfigPrefix(GeneratorSettings(DnsOption.MALW, ServerOption.DEFAULT)))
        assertEquals("pl", generator.buildConfigPrefix(GeneratorSettings(DnsOption.CLOUDFLARE, ServerOption.PL)))
        assertEquals("LTEfgdm", generator.buildConfigPrefix(GeneratorSettings(DnsOption.GEODEMA, ServerOption.LTE_FI)))

        assertEquals(
            "LTEfgdmWARPv2_55.conf",
            generator.buildConfigFilename(
                "WARPv2",
                55,
                GeneratorSettings(DnsOption.GEODEMA, ServerOption.LTE_FI)
            )
        )
    }

    @Test
    fun `JunkPreset and CUSTOM junk values apply to AmneziaWG configs`() {
        val balancedSettings = GeneratorSettings(junkPreset = JunkPreset.BALANCED)
        val awgBalanced = generator.generateAmneziaWg(1, balancedSettings, warpCreds)
        assertTrue(awgBalanced.content.contains("Jc = 16"))
        assertTrue(awgBalanced.content.contains("Jmin = 40"))
        assertTrue(awgBalanced.content.contains("Jmax = 70"))

        val customSettings = GeneratorSettings(
            junkPreset = JunkPreset.CUSTOM,
            customJc = "22",
            customJmin = "35",
            customJmax = "95"
        )
        val awgCustom = generator.generateAmneziaWg(1, customSettings, warpCreds)
        assertTrue(awgCustom.content.contains("Jc = 22"))
        assertTrue(awgCustom.content.contains("Jmin = 35"))
        assertTrue(awgCustom.content.contains("Jmax = 95"))
    }

    @Test
    fun `customEndpoint supports both host-with-port and host-without-port`() {
        val withPortSettings = GeneratorSettings(customEndpoint = "162.159.193.5:2408")
        val withPortResult = generator.generateAmneziaWg(1, withPortSettings, warpCreds)
        assertTrue(withPortResult.content.contains("Endpoint = 162.159.193.5:2408"))

        val withoutPortSettings = GeneratorSettings(customEndpoint = "162.159.193.5")
        val withoutPortResult = generator.generateAmneziaWg(1, withoutPortSettings, warpCreds)
        val endpointLine = withoutPortResult.content.lines().first { it.startsWith("Endpoint = ") }
        assertTrue(endpointLine.matches(Regex("^Endpoint = 162\\.159\\.193\\.5:\\d+$")))
        val port = endpointLine.substringAfter(":").toInt()
        assertTrue(port in ConfigGenerator.ports)
    }

    @Test
    fun `DnsOption TRANSIT sets transit DNS servers and tr filename prefix`() {
        val settings = GeneratorSettings(dns = DnsOption.TRANSIT)
        val result = generator.generateAmneziaWg(1, settings, warpCreds)

        assertTrue(result.fileName.startsWith("trWARPv1_"))
        assertFalse(result.fileName.endsWith("-"))
        assertTrue(result.content.contains("DNS = 4.2.2.1, 4.2.2.2, 64.6.64.6, 64.6.65.6"))
    }

    @Test
    fun `rerollEndpoint updates Endpoint while preserving PrivateKey, I1, and PersistentKeepalive`() {
        val settings = GeneratorSettings(
            keepaliveEnabled = true,
            keepaliveSeconds = "25",
            customEndpoint = "162.159.192.10:2408"
        )
        val original = generator.generateAmneziaWg(1, settings, warpCreds)
        val rerolled = generator.rerollEndpoint(original, settings)

        assertNotEquals(original.id, rerolled.id)
        val oldEndpoint = original.content.lines().first { it.startsWith("Endpoint = ") }
        val newEndpoint = rerolled.content.lines().first { it.startsWith("Endpoint = ") }
        assertEquals("Endpoint = 162.159.192.10:2408", oldEndpoint)
        assertNotEquals(oldEndpoint, newEndpoint)
        assertTrue(newEndpoint.startsWith("Endpoint = 162.159.192.10:"))
        val newPort = newEndpoint.substringAfter(":").toInt()
        assertTrue(newPort in ConfigGenerator.ports)

        assertTrue(rerolled.content.contains("PrivateKey = ${warpCreds.privKey}"))
        assertTrue(rerolled.content.contains(ConfigGenerator.AWG_V1_I1))
        assertTrue(rerolled.content.endsWith("\nPersistentKeepalive = 25"))
    }

    @Test
    fun `toWgUri encodes AmneziaWG config accurately`() {
        val awgConfig = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(keepaliveEnabled = true, keepaliveSeconds = "25"),
            creds = warpCreds
        )
        val uri = generator.toWgUri(awgConfig)
        assertNotNull(uri)
        val nonNullUri = uri!!
        val endpoint = awgConfig.content.lines().first { it.startsWith("Endpoint = ") }.substringAfter("Endpoint = ").trim()

        assertTrue(nonNullUri.startsWith("wg://$endpoint?"))
        assertTrue(nonNullUri.contains("private_key="))
        assertTrue(nonNullUri.contains("local_address="))
        assertTrue(nonNullUri.contains("mtu=1280"))
        assertTrue(nonNullUri.contains("enable_amnezia=true"))
        assertTrue(nonNullUri.contains("jc=6"))
        assertTrue(nonNullUri.contains("jmin=10"))
        assertTrue(nonNullUri.contains("jmax=50"))
        assertTrue(nonNullUri.contains("h1=1"))
        assertTrue(nonNullUri.contains("h2=2"))
        assertTrue(nonNullUri.contains("h3=3"))
        assertTrue(nonNullUri.contains("h4=4"))
        assertTrue(nonNullUri.contains("i1=%3Cb%200x"))
        assertTrue(nonNullUri.contains("public_key="))
        assertTrue(nonNullUri.contains("persistent_keepalive_interval=25"))
        assertTrue(nonNullUri.endsWith("#${awgConfig.fileName.substringBeforeLast(".")}"))
    }
}

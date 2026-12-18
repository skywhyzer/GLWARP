package com.glwarp.app.core

import com.glwarp.app.model.Awg3Params
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.WarpCredentials
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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

    private val masqueCreds = WarpCredentials(
        privKey = "test_masque_priv_key=",
        peerPub = "masque_peer_pub_key=",
        clientIpv4 = "172.16.0.3",
        clientIpv6 = "2606:4700:110:8a36:df8f:3b7f:214c:5678"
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
    fun `generateAmneziaWg AWG 3_0 uses placeholders, skips zero, and AWG 3_1 emits flags`() {
        val settings = GeneratorSettings(
            awg3Enabled = true,
            awg3Params = Awg3Params(
                contentPaddingAddition = "0",
                maxHandshakeAttempts = "12-20",
                keepaliveTimeout = "",
                rejectAfterTime = "0",
                rekeyAfterTime = "100-120",
                rekeyTimeout = ""
            ),
            awg31Enabled = true,
            awg31RandomTrailers = true,
            awg31DisableCookies = false
        )
        val result = generator.generateAmneziaWg(1, settings, warpCreds)

        assertFalse(result.content.contains("ContentPaddingAddition"))
        assertFalse(result.content.contains("RejectAfterTime"))
        assertTrue(result.content.contains("MaxHandshakeAttempts = 12-20"))
        assertTrue(result.content.contains("KeepaliveTimeout = ${Awg3Params.PLACEHOLDER_KT}"))
        assertTrue(result.content.contains("RekeyAfterTime = 100-120"))
        assertTrue(result.content.contains("RekeyTimeout = ${Awg3Params.PLACEHOLDER_RT}"))
        assertTrue(result.content.contains("RandomTrailers = on"))
        assertFalse(result.content.contains("DisableCookies"))
    }

    @Test
    fun `generateClashAwg supports combined MASQUE, foreign servers, and AWG 3_0 plus 3_1`() {
        val settings = GeneratorSettings(
            clashForeignServers = true,
            clashCombineMasque = true,
            clashMtu = "1380",
            clashAwg3Enabled = true,
            clashAwg3Params = Awg3Params(contentPaddingAddition = "10-50"),
            clashAwg31Enabled = true,
            clashAwg31RandomTrailers = true,
            clashAwg31DisableCookies = true
        )
        val result = generator.generateClashAwg(settings, warpCreds, masqueCreds)

        assertEquals(GeneratorTarget.CLASH_AWG, result.target)
        assertTrue(result.fileName.matches(Regex("^ClashWARP_\\d{2}\\.yaml$")))
        assertTrue(result.content.contains("mtu: 1380"))
        assertTrue(result.content.contains("msq: &msq"))
        assertTrue(result.content.contains("private-key: ${masqueCreds.privKey}"))
        assertTrue(result.content.contains("awg: &awg"))
        assertTrue(result.content.contains("i1: ${ConfigGenerator.AWGC_I1}"))
        assertTrue(result.content.contains("content-padding-addition: 10-50"))
        assertTrue(result.content.contains("random-trailers: true"))
        assertTrue(result.content.contains("disable-cookies: true"))
        assertTrue(result.content.contains("- \"Стандартный 1\""))
        assertTrue(result.content.contains("- \"Стандартный 2\""))
        assertTrue(result.content.contains("- \"Стандартный 3\""))
        assertTrue(result.content.contains("- \"MASQUE\""))
        assertTrue(result.content.contains("- \"MASQUE h2\""))
        assertTrue(result.content.contains("- \"🇵🇱 PL\""))
        assertTrue(result.content.contains("- MATCH,WARP + llimonix"))
    }

    @Test
    fun `generateClashMasque handles standalone and foreign servers modes`() {
        val standalone = generator.generateClashMasque(GeneratorSettings(), masqueCreds)
        assertEquals(GeneratorTarget.CLASH_MASQUE, standalone.target)
        assertTrue(standalone.fileName.matches(Regex("^ClashWARP_\\d{2}\\.yaml$")))
        assertTrue(standalone.content.contains("msq: &msq"))
        assertTrue(standalone.content.contains("- name: \"MASQUE\""))
        assertTrue(standalone.content.contains("- name: \"MASQUE h2\""))
        assertTrue(standalone.content.contains("- MATCH,WARP"))
        assertFalse(standalone.content.contains("warp-common: &warp-common"))

        val withForeign = generator.generateClashMasque(
            settings = GeneratorSettings(
                clashForeignServers = true,
                clashMtu = "1340",
                clashAwg31Enabled = true
            ),
            masqueCreds = masqueCreds,
            warpCreds = warpCreds
        )
        assertTrue(withForeign.content.contains("warp-common: &warp-common"))
        assertTrue(withForeign.content.contains("mtu: 1340"))
        assertTrue(withForeign.content.contains("random-trailers: true"))
        assertTrue(withForeign.content.contains("- \"🇵🇱 PL\""))
        assertTrue(withForeign.content.contains("- MATCH,WARP + llimonix"))
    }

    @Test
    fun `generateWireSock produces expected WireSock protocol masking directives`() {
        val settings = GeneratorSettings(
            customI1Enabled = true,
            customI1Domain = "wikipedia.org",
            keepaliveEnabled = true
        )
        val result = generator.generateWireSock(settings, warpCreds)

        assertEquals(GeneratorTarget.WIRESOCK, result.target)
        assertTrue(result.fileName.matches(Regex("^WARPw_\\d{2}\\.conf$")))
        assertTrue(result.content.contains("Jc = 6"))
        assertTrue(result.content.contains("Jmin = 10"))
        assertTrue(result.content.contains("Jmax = 50"))
        assertTrue(result.content.contains("Id = wikipedia.org"))
        assertTrue(result.content.contains("Ip = quic"))
        assertTrue(result.content.contains("Ib = curl"))
        assertTrue(result.content.endsWith("\nPersistentKeepalive = 25"))
    }

    @Test
    fun `generateXray produces valid JSON with IPv6 toggle, keepalive, and custom SNI hex`() {
        val settings = GeneratorSettings(
            dns = DnsOption.CLOUDFLARE,
            server = ServerOption.PL,
            ipv6Enabled = false,
            mtu = "1400",
            keepaliveEnabled = true,
            keepaliveSeconds = "30",
            customI1Enabled = true,
            customI1Domain = "example.com"
        )
        val result = generator.generateXray(settings, warpCreds)

        assertEquals(GeneratorTarget.XRAY, result.target)
        assertTrue(result.fileName.matches(Regex("^plXrayWARP_\\d{2}\\.json$")))

        val json = JSONObject(result.content)
        assertEquals("plWARP", json.getString("remarks"))

        val dnsServers = json.getJSONObject("dns").getJSONArray("servers")
        assertEquals(2, dnsServers.length())
        assertEquals("1.1.1.1", dnsServers.getString(0))
        assertEquals("1.0.0.1", dnsServers.getString(1))

        val outbounds = json.getJSONArray("outbounds")
        val wgOutbound = outbounds.getJSONObject(0)
        assertEquals("wireguard", wgOutbound.getString("protocol"))
        val wgSettings = wgOutbound.getJSONObject("settings")
        assertEquals(1400, wgSettings.getInt("mtu"))
        assertEquals(1, wgSettings.getJSONArray("address").length())
        val peer = wgSettings.getJSONArray("peers").getJSONObject(0)
        assertEquals(1, peer.getJSONArray("allowedIPs").length())
        assertEquals(30, peer.getInt("keepAlive"))
        assertTrue(peer.getString("endpoint").startsWith("pl.llimonix.pw:"))

        val noiseOutbound = outbounds.getJSONObject(1)
        val firstNoise = noiseOutbound.getJSONObject("settings").getJSONArray("noises").getJSONObject(0)
        assertEquals("hex", firstNoise.getString("type"))
        assertTrue(firstNoise.getString("packet").matches(Regex("^[0-9a-f]+$")))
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
    fun `randomizeAwg3Params stays strictly within script_js bounds`() {
        val rangeRegex = Regex("^(\\d+)-(\\d+)$")
        repeat(100) {
            val params = generator.randomizeAwg3Params()

            fun assertBounds(value: String, minLow: Int, minHigh: Int, maxLow: Int, maxHigh: Int) {
                val match = rangeRegex.matchEntire(value)
                assertTrue("Expected min-max format, got $value", match != null)
                val min = match!!.groupValues[1].toInt()
                val max = match.groupValues[2].toInt()
                assertTrue("min $min not in $minLow..$minHigh", min in minLow..minHigh)
                assertTrue("max $max not in $maxLow..$maxHigh", max in maxLow..maxHigh)
            }

            assertBounds(params.contentPaddingAddition, 5, 49, 50, 110)
            assertBounds(params.maxHandshakeAttempts, 5, 24, 25, 40)
            assertBounds(params.keepaliveTimeout, 5, 10, 11, 25)
            assertBounds(params.rejectAfterTime, 50, 99, 100, 200)
            assertBounds(params.rekeyAfterTime, 50, 99, 100, 150)
            assertBounds(params.rekeyTimeout, 3, 9, 10, 15)
        }
    }

    @Test
    fun `JunkPreset and CUSTOM junk values apply to AWG, WireSock, and Clash configs`() {
        val balancedSettings = GeneratorSettings(junkPreset = JunkPreset.BALANCED)
        val awgBalanced = generator.generateAmneziaWg(1, balancedSettings, warpCreds)
        assertTrue(awgBalanced.content.contains("Jc = 16"))
        assertTrue(awgBalanced.content.contains("Jmin = 40"))
        assertTrue(awgBalanced.content.contains("Jmax = 70"))

        val wireSockBalanced = generator.generateWireSock(balancedSettings, warpCreds)
        assertTrue(wireSockBalanced.content.contains("Jc = 16"))
        assertTrue(wireSockBalanced.content.contains("Jmin = 40"))
        assertTrue(wireSockBalanced.content.contains("Jmax = 70"))

        val customSettings = GeneratorSettings(
            junkPreset = JunkPreset.CUSTOM,
            customJc = "22",
            customJmin = "35",
            customJmax = "95",
            clashForeignServers = true
        )
        val awgCustom = generator.generateAmneziaWg(1, customSettings, warpCreds)
        assertTrue(awgCustom.content.contains("Jc = 22"))
        assertTrue(awgCustom.content.contains("Jmin = 35"))
        assertTrue(awgCustom.content.contains("Jmax = 95"))

        val clashAwgCustom = generator.generateClashAwg(customSettings, warpCreds)
        assertTrue(clashAwgCustom.content.contains("jc: 22"))
        assertTrue(clashAwgCustom.content.contains("jmin: 35"))
        assertTrue(clashAwgCustom.content.contains("jmax: 95"))

        val clashMasqueCustom = generator.generateClashMasque(customSettings, masqueCreds, warpCreds)
        assertTrue(clashMasqueCustom.content.contains("jc: 22"))
        assertTrue(clashMasqueCustom.content.contains("jmin: 35"))
        assertTrue(clashMasqueCustom.content.contains("jmax: 95"))
    }

    @Test
    fun `customEndpoint supports both host-with-port and host-without-port`() {
        val withPortSettings = GeneratorSettings(customEndpoint = "162.159.193.5:2408")
        val withPortResult = generator.generateAmneziaWg(1, withPortSettings, warpCreds)
        assertTrue(withPortResult.content.contains("Endpoint = 162.159.193.5:2408"))

        val withoutPortSettings = GeneratorSettings(customEndpoint = "162.159.193.5")
        val withoutPortResult = generator.generateWireSock(withoutPortSettings, warpCreds)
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
    fun `chatRecommendedAwg3Params returns expected chat-recommended values`() {
        val params = generator.chatRecommendedAwg3Params()

        assertEquals("10-100", params.contentPaddingAddition)
        assertEquals("15-20", params.maxHandshakeAttempts)
        assertEquals("7-13", params.keepaliveTimeout)
        assertEquals("150-180", params.rejectAfterTime)
        assertEquals("100-120", params.rekeyAfterTime)
        assertEquals("3-8", params.rekeyTimeout)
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
}

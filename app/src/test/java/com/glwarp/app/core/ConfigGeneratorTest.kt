package com.glwarp.app.core

import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.WarpCredentials
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader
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
        assertFalse(GeneratorSettings().ipv6Enabled)

        val ipv4Default = generator.generateAmneziaWg(1, GeneratorSettings(), warpCreds)
        assertTrue(ipv4Default.content.contains("Address = ${warpCreds.clientIpv4}\n"))
        assertTrue(ipv4Default.content.contains("AllowedIPs = 0.0.0.0/0\n"))
        assertFalse(ipv4Default.content.contains("::/0"))

        val result = generator.generateAmneziaWg(1, GeneratorSettings(ipv6Enabled = true), warpCreds)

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
    fun `generateAmneziaWg variant 3 generates dynamic SIP OPTIONS I1 without static bob@biloxi`() {
        val first = generator.generateAmneziaWg(3, GeneratorSettings(), warpCreds)
        val second = generator.generateAmneziaWg(3, GeneratorSettings(), warpCreds)

        assertEquals(GeneratorTarget.AWG_V3, first.target)
        assertTrue(first.fileName.matches(Regex("^WARPv3_\\d{2}\\.conf$")))
        val i1First = first.content.lines().first { it.startsWith("I1 = ") }
        val i1Second = second.content.lines().first { it.startsWith("I1 = ") }
        assertTrue(i1First.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
        assertNotEquals(i1First, i1Second)
        assertFalse(first.content.contains("I2 = "))
    }

    @Test
    fun `generateAmneziaWg variant 5 generates STUN I1 and variant 6 generates DNS I1`() {
        val stun = generator.generateAmneziaWg(5, GeneratorSettings(), warpCreds)
        assertEquals(GeneratorTarget.AWG_V5, stun.target)
        assertTrue(stun.fileName.matches(Regex("^WARPv5_\\d{2}\\.conf$")))
        val stunI1 = stun.content.lines().first { it.startsWith("I1 = ") }
        assertTrue(stunI1.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))

        val dns = generator.generateAmneziaWg(6, GeneratorSettings(), warpCreds)
        assertEquals(GeneratorTarget.AWG_V6, dns.target)
        assertTrue(dns.fileName.matches(Regex("^WARPv6_\\d{2}\\.conf$")))
        val dnsI1 = dns.content.lines().first { it.startsWith("I1 = ") }
        assertTrue(dnsI1.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
        assertNotNull(dns.usedSniDomain)
        assertTrue(dns.usedSniDomain in ConfigGenerator.neutralRuDomains)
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
    fun `generateAmneziaWg handles IPv6 disabled, keepalive, custom MTU, and custom endpoint`() {
        val settings = GeneratorSettings(
            dns = DnsOption.CLOUDFLARE,
            customEndpoint = "relay.example.com:2408",
            ipv6Enabled = false,
            mtu = "1420",
            keepaliveEnabled = true,
            keepaliveSeconds = "15"
        )
        val result = generator.generateAmneziaWg(1, settings, warpCreds)

        assertTrue(result.fileName.startsWith("WARPv1_"))
        assertTrue(result.content.contains("Address = ${warpCreds.clientIpv4}\n"))
        assertTrue(result.content.contains("DNS = 1.1.1.1, 1.0.0.1\n"))
        assertFalse(result.content.contains("2606:4700"))
        assertTrue(result.content.contains("MTU = 1420"))
        assertTrue(result.content.contains("AllowedIPs = 0.0.0.0/0\n"))
        assertTrue(result.content.contains("Endpoint = relay.example.com:2408"))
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
            ipv6Enabled = true,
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
        assertEquals("gdm", generator.buildConfigPrefix(GeneratorSettings(DnsOption.GEODEMA, ServerOption.DEFAULT)))

        assertEquals(
            "gdmWARPv2_55.conf",
            generator.buildConfigFilename(
                "WARPv2",
                55,
                GeneratorSettings(DnsOption.GEODEMA, ServerOption.DEFAULT)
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
        assertTrue(result.content.contains("DNS = 4.2.2.1, 4.2.2.2, 74.82.42.42, 129.250.35.250, 64.6.64.6"))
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

        assertEquals(original.id, rerolled.id)
        assertEquals(original.createdAtMillis, rerolled.createdAtMillis)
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

    @Test
    fun `wiresockDomains excludes blocked domains and combines priority and neutral pools`() {
        val blocked = listOf(
            "youtube.com",
            "chatgpt.com",
            "openai.com",
            "claude.ai",
            "claude.com",
            "grok.com",
            "vimeo.com",
            "hcaptcha.com",
            "deepseek.com",
            "4pda.to"
        )
        blocked.forEach { domain ->
            assertFalse("Blocked domain $domain should not be in wiresockDomains", domain in ConfigGenerator.wiresockDomains)
        }
        assertEquals(
            ConfigGenerator.priorityCloudflareDomains + ConfigGenerator.neutralRuDomains,
            ConfigGenerator.wiresockDomains
        )
    }

    @Test
    fun `preferredSni is prioritized in Variant 2 and 4 and recorded in usedSniDomain`() {
        val memory = EndpointMemorySnapshot(preferredSni = "about.gitlab.com")

        val v2 = generator.generateAmneziaWg(2, GeneratorSettings(), warpCreds, endpointMemory = memory)
        assertEquals("about.gitlab.com", v2.usedSniDomain)

        val v4 = generator.generateAmneziaWg(4, GeneratorSettings(), warpCreds, endpointMemory = memory)
        assertEquals("about.gitlab.com", v4.usedSniDomain)

        val v1 = generator.generateAmneziaWg(1, GeneratorSettings(), warpCreds, endpointMemory = memory)
        assertNull(v1.usedSniDomain)

        val blockedMemory = EndpointMemorySnapshot(preferredSni = "youtube.com")
        val v2Fallback = generator.generateAmneziaWg(2, GeneratorSettings(), warpCreds, endpointMemory = blockedMemory)
        assertNotEquals("youtube.com", v2Fallback.usedSniDomain)
        assertTrue(v2Fallback.usedSniDomain in ConfigGenerator.wiresockDomains)
    }

    @Test
    fun `generateEndpoint and rerollEndpoint prioritize verified seeds and avoid failed endpoints`() {
        val memory = EndpointMemorySnapshot(
            verifiedEndpoints = listOf(
                "162.159.192.9:2408",
                "188.114.96.4:854"
            ),
            recentlyFailedEndpoints = setOf("162.159.192.1:500")
        )
        val defaultSettings = GeneratorSettings(server = ServerOption.DEFAULT)

        assertEquals("162.159.192.9:2408", generator.generateEndpoint(defaultSettings, memory))

        val config = generator.generateAmneziaWg(2, defaultSettings, warpCreds, endpointMemory = memory)
        assertTrue(config.content.contains("Endpoint = 162.159.192.9:2408"))

        val rerolled = generator.rerollEndpoint(config, defaultSettings, memory)
        assertTrue(rerolled.content.contains("Endpoint = 188.114.96.4:854"))
        assertEquals(config.usedSniDomain, rerolled.usedSniDomain)

        val replaced = generator.replaceEndpoint(config, "162.159.195.2:908")
        assertEquals(config.id, replaced.id)
        assertTrue(replaced.content.contains("Endpoint = 162.159.195.2:908"))
        assertEquals(config.usedSniDomain, replaced.usedSniDomain)
        assertTrue(replaced.summary.contains("162.159.195.2:908"))
    }

    @Test
    fun `generateCandidateEndpoints returns diverse subnets and ports while avoiding failed and current`() {
        val memory = EndpointMemorySnapshot(
            verifiedEndpoints = listOf(
                "162.159.192.5:2408",
                "188.114.96.2:854",
                "162.159.195.3:500",
                "relay.example.com:2408"
            ),
            recentlyFailedEndpoints = setOf("188.114.96.2:854")
        )
        val candidates = generator.generateCandidateEndpoints(
            settings = GeneratorSettings(server = ServerOption.DEFAULT),
            count = 6,
            currentEndpoint = "162.159.195.3:500",
            endpointMemory = memory
        )

        assertEquals(6, candidates.size)
        assertEquals(6, candidates.distinct().size)
        assertEquals("162.159.192.5:2408", candidates.first())
        assertFalse("188.114.96.2:854" in candidates)
        assertFalse("162.159.195.3:500" in candidates)
        assertFalse("relay.example.com:2408" in candidates)
        val distinctHosts = candidates.map { it.substringBeforeLast(":") }.distinct()
        assertTrue(distinctHosts.size >= 5)
    }

    @Test
    fun `generateAmneziaWg variant 4 includes I1 I2 I3 and parses cleanly with amneziawg Config`() {
        val clientKeyPair = KeyPair()
        val peerKeyPair = KeyPair()
        val realCreds = WarpCredentials(
            privKey = clientKeyPair.privateKey.toBase64(),
            peerPub = peerKeyPair.publicKey.toBase64(),
            clientIpv4 = "172.16.0.2/32",
            clientIpv6 = "2606:4700:110:8a36:df8f:3b7f:214c:1234/128"
        )
        val result = generator.generateAmneziaWg(
            variant = 4,
            settings = GeneratorSettings(),
            creds = realCreds,
            endpointMemory = EndpointMemorySnapshot(preferredSni = "osu.ppy.sh")
        )

        assertEquals(GeneratorTarget.AWG_V4, result.target)
        assertEquals("osu.ppy.sh", result.usedSniDomain)
        assertTrue(result.fileName.matches(Regex("^WARPv4_\\d{2}\\.conf$")))
        val i2Line = result.content.lines().first { it.startsWith("I2 = ") }
        val i3Line = result.content.lines().first { it.startsWith("I3 = ") }
        val i2Match = Regex("^I2 = <b 0xc00000000108><r (\\d+)>$").matchEntire(i2Line)
        val i3Match = Regex("^I3 = <r (\\d+)>$").matchEntire(i3Line)
        assertNotNull("Unexpected I2 line: $i2Line", i2Match)
        assertNotNull("Unexpected I3 line: $i3Line", i3Match)
        assertTrue(i2Match!!.groupValues[1].toInt() in 16..48)
        assertTrue(i3Match!!.groupValues[1].toInt() in 32..96)

        val parsed = Config.parse(BufferedReader(StringReader(result.content)))
        assertEquals(1, parsed.peers.size)
        assertTrue(parsed.`interface`.keyPair.privateKey.toBase64() == realCreds.privKey)

        val uri = generator.toWgUri(result)
        assertNotNull(uri)
        assertTrue(uri!!.contains("i1="))
        assertTrue(uri.contains("i2="))
        assertTrue(uri.contains("i3="))
    }

    @Test
    fun `customEndpoint supports bare IPv6, bracketed IPv6, IPv6 with port, and rejects invalid input`() {
        // IPv6 outer overhead is 48 bytes, so the 1250-byte static I1 requires MTU > 1298.
        val bareIpv6 = generator.generateAmneziaWg(
            variant = 1,
            settings = GeneratorSettings(customEndpoint = "2001:db8::1", mtu = "1360"),
            creds = warpCreds
        )
        val bareEndpoint = bareIpv6.content.lines().first { it.startsWith("Endpoint = ") }
        assertTrue(bareEndpoint.matches(Regex("^Endpoint = \\[2001:db8::1\\]:\\d+$")))

        val bracketedOnly = generator.generateAmneziaWg(
            variant = 1,
            settings = GeneratorSettings(customEndpoint = "[2001:db8::1]", mtu = "1360"),
            creds = warpCreds
        )
        val bracketedEndpoint = bracketedOnly.content.lines().first { it.startsWith("Endpoint = ") }
        assertTrue(bracketedEndpoint.matches(Regex("^Endpoint = \\[2001:db8::1\\]:\\d+$")))

        val withPort = generator.generateAmneziaWg(
            variant = 1,
            settings = GeneratorSettings(customEndpoint = "[2001:db8::1]:2408", mtu = "1360"),
            creds = warpCreds
        )
        assertTrue(withPort.content.contains("Endpoint = [2001:db8::1]:2408"))

        val rerolled = generator.rerollEndpoint(withPort, GeneratorSettings(customEndpoint = "2001:db8::1"))
        val rerolledLine = rerolled.content.lines().first { it.startsWith("Endpoint = ") }
        assertTrue(rerolledLine.matches(Regex("^Endpoint = \\[2001:db8::1\\]:\\d+$")))
        assertNotEquals("Endpoint = [2001:db8::1]:2408", rerolledLine)

        val invalidResult = runCatching {
            generator.generateAmneziaWg(
                variant = 1,
                settings = GeneratorSettings(customEndpoint = "162.159.192.1:99999"),
                creds = warpCreds
            )
        }
        assertTrue(invalidResult.isFailure)
    }

    @Test
    fun `excludeLan filters IPv6 CIDRs from AllowedIPs when ipv6Enabled is false`() {
        val settings = GeneratorSettings(
            excludeLan = true,
            ipv6Enabled = false
        )
        val result = generator.generateAmneziaWg(1, settings, warpCreds)
        assertTrue(result.content.contains("AllowedIPs = 1.0.0.0/8, 128.0.0.0/3\n"))
        assertFalse(result.content.contains("::/1"))
    }

    @Test
    fun `toWgUri and ConfigImporter round-trip preserves DNS, AllowedIPs, S1-S4, PSK, and I1-I3`() {
        val raw = """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32, 2606:4700:110::2/128
            DNS = 4.2.2.1, 4.2.2.2
            MTU = 1360
            S1 = 15
            S2 = 25
            S3 = 10
            S4 = 20
            Jc = 6
            Jmin = 10
            Jmax = 50
            H1 = 1
            H2 = 2
            H3 = 3
            H4 = 4
            I1 = <c>
            I2 = <r 24>
            I3 = <r 53>

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            PresharedKey = cHJlc2hhcmVka2V5MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM=
            AllowedIPs = 142.250.0.0/16, 149.154.160.0/20
            Endpoint = 162.159.192.1:2408
            PersistentKeepalive = 25
        """.trimIndent()

        val imported = ConfigImporter.importFromRaw(raw, "roundtrip.conf").getOrThrow()
        val uri = generator.toWgUri(imported)
        assertNotNull(uri)

        val reimported = ConfigImporter.importFromRaw(uri!!).getOrThrow()
        assertTrue(reimported.content.contains("DNS = 4.2.2.1, 4.2.2.2"))
        assertTrue(reimported.content.contains("S1 = 15"))
        assertTrue(reimported.content.contains("S2 = 25"))
        assertTrue(reimported.content.contains("S3 = 10"))
        assertTrue(reimported.content.contains("S4 = 20"))
        assertTrue(reimported.content.contains("I1 = <c>"))
        assertTrue(reimported.content.contains("I2 = <r 24>"))
        assertTrue(reimported.content.contains("I3 = <r 53>"))
        assertTrue(reimported.content.contains("PresharedKey = cHJlc2hhcmVka2V5MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM="))
        assertTrue(reimported.content.contains("AllowedIPs = 142.250.0.0/16, 149.154.160.0/20"))
        assertTrue(reimported.content.contains("PersistentKeepalive = 25"))
    }

    @Test
    fun `replaceEndpoint replaces lowercase indented endpoint without creating duplicates`() {
        val imported = ConfigImporter.importFromRaw(
            """
            [Interface]
            PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
               endpoint = vpn.example.com:51820
            """.trimIndent()
        ).getOrThrow()

        val updated = generator.replaceEndpoint(imported, "162.159.192.5:2408")
        assertEquals(1, Regex("(?im)^\\s*endpoint\\s*=").findAll(updated.content).count())
        assertTrue(updated.content.contains("Endpoint = 162.159.192.5:2408"))
        assertFalse(updated.content.contains("vpn.example.com:51820"))
    }

    @Test
    fun `Awg3Mode presets emit valid AWG 3_1 parameters parsed cleanly by Config_parse`() {
        val clientKeyPair = KeyPair()
        val peerKeyPair = KeyPair()
        val realCreds = WarpCredentials(
            privKey = clientKeyPair.privateKey.toBase64(),
            peerPub = peerKeyPair.publicKey.toBase64(),
            clientIpv4 = "172.16.0.2/32",
            clientIpv6 = "2606:4700:110::2/128"
        )

        val offConfig = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(awg3Mode = Awg3Mode.OFF),
            creds = realCreds
        )
        assertFalse(offConfig.content.contains("ContentPaddingAddition"))
        assertTrue(offConfig.summary.startsWith("AWG 2.0"))
        Config.parse(BufferedReader(StringReader(offConfig.content)))

        val standardConfig = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(awg3Mode = Awg3Mode.STANDARD),
            creds = realCreds
        )
        assertTrue(standardConfig.content.contains("ContentPaddingAddition = 16-64"))
        assertTrue(standardConfig.content.contains("RekeyAfterTime = 110-140"))
        assertTrue(standardConfig.content.contains("KeepaliveTimeout = 8-14"))
        assertFalse(standardConfig.content.contains("DisableCookies"))
        assertFalse(standardConfig.content.contains("HeaderProtectionKey"))
        assertFalse(standardConfig.content.contains("RandomTrailers"))
        assertTrue(standardConfig.summary.startsWith("AWG 3.1"))
        val parsedStandard = Config.parse(BufferedReader(StringReader(standardConfig.content)))
        assertEquals("16-64", parsedStandard.`interface`.contentPaddingAddition.orElse(null))

        val enhancedConfig = generator.generateAmneziaWg(
            variant = 4,
            settings = GeneratorSettings(
                awg3Mode = Awg3Mode.ENHANCED,
                keepaliveEnabled = true,
                keepaliveSeconds = "20-30"
            ),
            creds = realCreds
        )
        assertTrue(enhancedConfig.content.contains("ContentPaddingAddition = 27-97"))
        assertTrue(enhancedConfig.content.contains("RekeyAfterTime = 95-130"))
        assertTrue(enhancedConfig.content.contains("RekeyTimeout = 4-7"))
        assertTrue(enhancedConfig.content.contains("RejectAfterTime = 165-195"))
        assertTrue(enhancedConfig.content.contains("KeepaliveTimeout = 8-15"))
        assertTrue(enhancedConfig.content.contains("MaxHandshakeAttempts = 18-24"))
        assertFalse(enhancedConfig.content.contains("DisableCookies"))
        assertTrue(enhancedConfig.content.contains("PersistentKeepalive = 20-30"))
        assertFalse(enhancedConfig.content.contains("HeaderProtectionKey"))
        assertFalse(enhancedConfig.content.contains("RandomTrailers"))
        val parsedEnhanced = Config.parse(BufferedReader(StringReader(enhancedConfig.content)))
        assertEquals("20-30", parsedEnhanced.peers[0].persistentKeepalive.orElse(null))

        val customConfig = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(
                awg3Mode = Awg3Mode.CUSTOM,
                customContentPadding = "32-80",
                customRekeyAfterTime = "100",
                customDisableCookies = true
            ),
            creds = realCreds
        )
        assertTrue(customConfig.content.contains("ContentPaddingAddition = 32-80"))
        assertTrue(customConfig.content.contains("RekeyAfterTime = 100"))
        assertTrue(customConfig.content.contains("DisableCookies = 1"))
        Config.parse(BufferedReader(StringReader(customConfig.content)))

        val autoConfig = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(awg3Mode = Awg3Mode.AUTO),
            creds = realCreds
        )
        assertTrue(autoConfig.content.contains("ContentPaddingAddition = 16-64"))
        assertTrue(autoConfig.content.contains("RekeyAfterTime = 110-140"))
        assertTrue(autoConfig.content.contains("KeepaliveTimeout = 8-14"))
        assertFalse(autoConfig.content.contains("DisableCookies"))
        assertFalse(autoConfig.content.contains("HeaderProtectionKey"))
        assertFalse(autoConfig.content.contains("RandomTrailers"))
        Config.parse(BufferedReader(StringReader(autoConfig.content)))
    }

    @Test
    fun `toWgUri and ConfigImporter round-trip preserves all 9 AWG 3_1 parameters`() {
        val clientKeyPair = KeyPair()
        val peerKeyPair = KeyPair()
        val headerKey = KeyPair().publicKey.toBase64()
        val raw = """
            [Interface]
            PrivateKey = ${clientKeyPair.privateKey.toBase64()}
            Address = 172.16.0.2/32
            DNS = 1.1.1.1
            MTU = 1280
            S1 = 15
            S2 = 25
            S3 = 12
            S4 = 20
            Jc = 6
            Jmin = 10
            Jmax = 50
            H1 = 1001
            H2 = 2002
            H3 = 3003
            H4 = 4004
            I1 = <c>
            HeaderProtectionKey = $headerKey
            ContentPaddingAddition = 27-97
            RekeyAfterTime = 110-140
            RekeyTimeout = 4-7
            RejectAfterTime = 165-195
            KeepaliveTimeout = 8-15
            MaxHandshakeAttempts = 18-24
            RandomTrailers = 1
            DisableCookies = 1

            [Peer]
            PublicKey = ${peerKeyPair.publicKey.toBase64()}
            AllowedIPs = 0.0.0.0/0
            Endpoint = 162.159.192.1:2408
            PersistentKeepalive = 20-30
        """.trimIndent()

        val imported = ConfigImporter.importFromRaw(raw, "awg31.conf").getOrThrow()
        assertTrue(imported.summary.contains("AWG 3.1"))

        val uri = generator.toWgUri(imported)
        assertNotNull(uri)

        val reimported = ConfigImporter.importFromRaw(uri!!).getOrThrow()
        assertTrue(reimported.summary.contains("AWG 3.1"))
        val parsed = Config.parse(BufferedReader(StringReader(reimported.content)))
        assertEquals(headerKey, parsed.`interface`.headerProtectionKey.get().toBase64())
        assertEquals("27-97", parsed.`interface`.contentPaddingAddition.get())
        assertEquals("110-140", parsed.`interface`.rekeyAfterTime.get())
        assertEquals("4-7", parsed.`interface`.rekeyTimeout.get())
        assertEquals("165-195", parsed.`interface`.rejectAfterTime.get())
        assertEquals("8-15", parsed.`interface`.keepaliveTimeout.get())
        assertEquals("18-24", parsed.`interface`.maxHandshakeAttempts.get())
        assertEquals("1", parsed.`interface`.randomTrailers.get())
        assertEquals("1", parsed.`interface`.disableCookies.get())
        assertEquals("20-30", parsed.peers[0].persistentKeepalive.get())
    }

    @Test
    fun `rerollSni replaces I1 with fresh RU domain, strips SIP I2, and preserves keys, Endpoint, and AWG 3_1`() {
        val clientKeyPair = KeyPair()
        val peerKeyPair = KeyPair()
        val realCreds = WarpCredentials(
            privKey = clientKeyPair.privateKey.toBase64(),
            peerPub = peerKeyPair.publicKey.toBase64(),
            clientIpv4 = "172.16.0.2/32",
            clientIpv6 = "2606:4700:110::2/128"
        )
        val v3 = generator.generateAmneziaWg(
            variant = 3,
            settings = GeneratorSettings(
                awg3Mode = Awg3Mode.STANDARD,
                keepaliveEnabled = true,
                keepaliveSeconds = "25",
                customEndpoint = "188.114.97.8:1180"
            ),
            creds = realCreds
        )
        assertFalse(v3.content.contains("I2 = "))

        val rerolled = generator.rerollSni(v3)
        assertEquals(v3.id, rerolled.id)
        assertEquals(v3.createdAtMillis, rerolled.createdAtMillis)
        assertNotEquals(v3.content, rerolled.content)
        assertFalse(rerolled.content.contains("I2 = "))
        assertTrue(rerolled.usedSniDomain in ConfigGenerator.neutralRuDomains)
        assertEquals(rerolled.usedSniDomain, QuicMaskGenerator.extractSniFromConfig(rerolled.content))
        assertTrue(rerolled.content.contains("Endpoint = 188.114.97.8:1180"))
        assertTrue(rerolled.content.contains("ContentPaddingAddition = 16-64"))
        assertTrue(rerolled.content.contains("PersistentKeepalive = 25"))
        Config.parse(BufferedReader(StringReader(rerolled.content)))

        val v4 = generator.generateAmneziaWg(
            variant = 4,
            settings = GeneratorSettings(customEndpoint = "188.114.97.8:1180"),
            creds = realCreds,
            endpointMemory = EndpointMemorySnapshot(preferredSni = "cdnjs.cloudflare.com")
        )
        val v4I2Line = v4.content.lines().first { it.startsWith("I2 = ") }
        val v4I3Line = v4.content.lines().first { it.startsWith("I3 = ") }
        val rerolledV4 = generator.rerollSni(v4)
        assertNotEquals("cdnjs.cloudflare.com", rerolledV4.usedSniDomain)
        assertTrue(rerolledV4.usedSniDomain in ConfigGenerator.neutralRuDomains)
        assertTrue(rerolledV4.content.lines().contains(v4I2Line))
        assertTrue(rerolledV4.content.lines().contains(v4I3Line))
        val i2Len = Regex("^I2 = <b 0xc00000000108><r (\\d+)>$").matchEntire(v4I2Line)!!.groupValues[1].toInt()
        val i3Len = Regex("^I3 = <r (\\d+)>$").matchEntire(v4I3Line)!!.groupValues[1].toInt()
        assertTrue(i2Len in 16..48)
        assertTrue(i3Len in 32..96)
    }

    @Test
    fun `generateAmneziaWg variant 4 randomizes I2 and I3 lengths within safe bounds`() {
        val i2Regex = Regex("^I2 = <b 0xc00000000108><r (\\d+)>$")
        val i3Regex = Regex("^I3 = <r (\\d+)>$")
        val i2Lengths = mutableSetOf<Int>()
        val i3Lengths = mutableSetOf<Int>()

        repeat(25) {
            val cfg = generator.generateAmneziaWg(4, GeneratorSettings(), warpCreds)
            val i2Line = cfg.content.lines().first { it.startsWith("I2 = ") }
            val i3Line = cfg.content.lines().first { it.startsWith("I3 = ") }
            val i2Len = i2Regex.matchEntire(i2Line)?.groupValues?.get(1)?.toInt()
            val i3Len = i3Regex.matchEntire(i3Line)?.groupValues?.get(1)?.toInt()
            assertNotNull("Unexpected I2 line: $i2Line", i2Len)
            assertNotNull("Unexpected I3 line: $i3Line", i3Len)
            assertTrue("I2 length out of range: $i2Len", i2Len!! in 16..48)
            assertTrue("I3 length out of range: $i3Len", i3Len!! in 32..96)
            i2Lengths += i2Len
            i3Lengths += i3Len
        }

        assertTrue("Expected varying I2 lengths, got $i2Lengths", i2Lengths.size > 1)
        assertTrue("Expected varying I3 lengths, got $i3Lengths", i3Lengths.size > 1)
    }

    @Test
    fun `mobile bucket prefers RU domains and preferFreshSni skips preferredSni`() {
        val mobileMem = EndpointMemorySnapshot(
            preferredSni = "cdnjs.cloudflare.com",
            networkBucket = NetworkBucket.MOBILE
        )
        val fresh = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(),
            creds = warpCreds,
            endpointMemory = mobileMem,
            preferFreshSni = true
        )
        assertNotEquals("cdnjs.cloudflare.com", fresh.usedSniDomain)
        assertTrue(fresh.usedSniDomain in ConfigGenerator.neutralRuDomains)

        val candidates = generator.generateCandidateSniDomains(
            currentSni = "dnevnik.ru",
            endpointMemory = EndpointMemorySnapshot(
                recentlyFailedSni = setOf("ozon.ru"),
                networkBucket = NetworkBucket.MOBILE
            ),
            count = 5
        )
        assertEquals(5, candidates.size)
        assertFalse("dnevnik.ru" in candidates)
        assertFalse("ozon.ru" in candidates)
        assertTrue(candidates.first() in ConfigGenerator.neutralRuDomains)
    }

    @Test
    fun `extractWarpCredentials parses IPv4 plus IPv6, IPv4-only, and rejects incomplete configs`() {
        val fullConf = """
            [Interface]
            PrivateKey = my_priv_key=
            Address = 172.16.0.2/32, 2606:4700:110::2/128
            MTU = 1280

            [Peer]
            PublicKey = peer_pub_key=
            Endpoint = 162.159.192.1:2408
        """.trimIndent()
        val parsedFull = generator.extractWarpCredentials(fullConf)
        assertNotNull(parsedFull)
        assertEquals("my_priv_key=", parsedFull!!.privKey)
        assertEquals("peer_pub_key=", parsedFull.peerPub)
        assertEquals("172.16.0.2/32", parsedFull.clientIpv4)
        assertEquals("2606:4700:110::2/128", parsedFull.clientIpv6)

        val ipv4OnlyConf = """
            [Interface]
            PrivateKey = my_priv_key=
            Address = 172.16.0.2/32

            [Peer]
            PublicKey = peer_pub_key=
        """.trimIndent()
        val parsedV4 = generator.extractWarpCredentials(ipv4OnlyConf)
        assertNotNull(parsedV4)
        assertEquals("172.16.0.2/32", parsedV4!!.clientIpv4)
        assertEquals("", parsedV4.clientIpv6)

        val regenerated = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(ipv6Enabled = true),
            creds = parsedV4
        )
        assertTrue(regenerated.content.contains("Address = 172.16.0.2/32\n") || regenerated.content.contains("Address = 172.16.0.2/32\r\n"))
        assertFalse(regenerated.content.contains("Address = 172.16.0.2/32, "))

        assertNull(generator.extractWarpCredentials("[Interface]\nPrivateKey = only_priv="))
    }

    @Test
    fun `generateEndpointForSubnets picks from requested subnet prefixes`() {
        val subnets = listOf("188.114.", "8.39.")
        val endpoint = generator.generateEndpointForSubnets(
            settings = GeneratorSettings(),
            preferredSubnets = subnets
        )
        assertNotNull(endpoint)
        assertTrue(
            "Expected endpoint in 188.114.* or 8.39.*, got $endpoint",
            endpoint!!.startsWith("188.114.") || endpoint.startsWith("8.39.")
        )
    }

    @Test
    fun `JunkPreset MINIMAL uses valid Jmin and generates a valid config`() {
        assertEquals(3, JunkPreset.MINIMAL.jc)
        assertTrue(JunkPreset.MINIMAL.jmin >= 8)
        assertEquals(30, JunkPreset.MINIMAL.jmax)
        assertTrue(JunkPreset.MINIMAL.label.contains("3/8/30"))

        val generated = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(junkPreset = JunkPreset.MINIMAL),
            creds = warpCreds
        )
        assertTrue(generated.content.contains("Jc = 3"))
        assertTrue(generated.content.contains("Jmin = 8"))
        assertTrue(generated.content.contains("Jmax = 30"))
    }

    @Test
    fun `selectQuicSniDomain never returns blocked domains and resets exhausted temporary cooldown`() {
        val blocked = listOf(
            "youtube.com",
            "chatgpt.com",
            "openai.com",
            "claude.ai",
            "claude.com",
            "grok.com",
            "vimeo.com",
            "hcaptcha.com",
            "deepseek.com",
            "4pda.to"
        )
        blocked.forEach { domain ->
            val picked = generator.selectQuicSniDomain(preferredSni = domain)
            assertNotNull(picked)
            assertNotEquals(domain, picked)
        }

        // Excluding every clean candidate must clear temporary cooldown instead of returning null
        // or a blocked domain.
        val everyAllowed = (ConfigGenerator.neutralRuDomains + ConfigGenerator.priorityCloudflareDomains).toSet()
        val pickedAfterCooldown = generator.selectQuicSniDomain(excludeDomains = everyAllowed)
        assertNotNull(pickedAfterCooldown)
        assertTrue(
            pickedAfterCooldown in ConfigGenerator.neutralRuDomains ||
                pickedAfterCooldown in ConfigGenerator.priorityCloudflareDomains
        )
        assertFalse(pickedAfterCooldown in blocked)

        // If every pool entry is blocked there is truly no valid candidate.
        assertNull(
            generator.selectQuicSniDomain(
                ruDomains = listOf("youtube.com"),
                cfDomains = listOf("chatgpt.com")
            )
        )

        // A blocked custom I1 domain must not be emitted either.
        val customBlocked = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(
                customI1Enabled = true,
                customI1Domain = "youtube.com"
            ),
            creds = warpCreds
        )
        assertNotEquals("youtube.com", customBlocked.usedSniDomain)
        assertTrue(customBlocked.usedSniDomain in ConfigGenerator.wiresockDomains)
    }

    @Test
    fun `generateEndpoint never returns hard-excluded endpoint and clears temporary failures`() {
        val host = "162.159.192.1"
        val settings = GeneratorSettings(customEndpoint = host)
        val allEndpoints = ConfigGenerator.ports.map { "$host:$it" }.toSet()

        // Temporary failures only: reset cooldown and pick a valid candidate.
        val afterTemp = generator.generateEndpoint(
            settings = settings,
            endpointMemory = EndpointMemorySnapshot(recentlyFailedEndpoints = allEndpoints)
        )
        assertNotNull(afterTemp)
        assertTrue(afterTemp!!.substringAfterLast(':').toInt() in ConfigGenerator.ports)

        // Explicit/hard exclusions: never return them, return null if nothing remains.
        val afterHard = generator.generateEndpoint(
            settings = settings,
            excludeEndpoints = allEndpoints,
            endpointMemory = EndpointMemorySnapshot(recentlyFailedEndpoints = allEndpoints)
        )
        assertNull(afterHard)
    }

    @Test
    fun `generateAmneziaWg fresh endpoint avoids excluded endpoints and verified seeds`() {
        val verified = "162.159.192.9:2408"
        val failed = "188.114.96.4:854"
        val memory = EndpointMemorySnapshot(
            verifiedEndpoints = listOf(verified),
            recentlyFailedEndpoints = setOf(failed)
        )
        val config = generator.generateAmneziaWg(
            variant = 2,
            settings = GeneratorSettings(),
            creds = warpCreds,
            endpointMemory = memory,
            excludeEndpoints = setOf(verified, failed),
            preferFreshEndpoint = true
        )

        val endpoint = config.content.lines()
            .first { it.startsWith("Endpoint = ") }
            .substringAfter("Endpoint = ")
            .trim()
        assertNotEquals(verified, endpoint)
        assertNotEquals(failed, endpoint)
        assertFalse(endpoint.startsWith("162.159.192."))
        assertFalse(endpoint.startsWith("188.114.96."))
        assertTrue(config.content.contains("Endpoint = $endpoint"))
    }

    @Test
    fun `rerollEndpoint preferFreshEndpoint rotates away from current subnet`() {
        val memory = EndpointMemorySnapshot(
            verifiedEndpoints = listOf("162.159.192.9:2408")
        )
        val settings = GeneratorSettings()
        val base = generator.generateAmneziaWg(2, settings, warpCreds, endpointMemory = memory)
        assertTrue(base.content.contains("Endpoint = 162.159.192.9:2408"))

        val rerolled = generator.rerollEndpoint(
            config = base,
            settings = settings,
            endpointMemory = memory,
            excludeEndpoints = setOf("162.159.192.9:2408"),
            preferFreshEndpoint = true
        )
        val endpoint = rerolled.content.lines()
            .first { it.startsWith("Endpoint = ") }
            .substringAfter("Endpoint = ")
            .trim()
        assertNotEquals("162.159.192.9:2408", endpoint)
        assertFalse(endpoint.startsWith("162.159.192."))
        assertEquals(base.usedSniDomain, rerolled.usedSniDomain)
    }

    @Test
    fun `generateCandidateEndpoints respects hard excludeEndpoints`() {
        val memory = EndpointMemorySnapshot(
            verifiedEndpoints = listOf("162.159.192.5:2408")
        )
        val exclude = (ConfigGenerator.ports.take(3)).map { "162.159.192.5:$it" }.toSet() +
            setOf("188.114.96.2:854")
        val candidates = generator.generateCandidateEndpoints(
            settings = GeneratorSettings(),
            count = 6,
            currentEndpoint = "162.159.195.3:500",
            endpointMemory = memory,
            excludeEndpoints = exclude
        )
        assertEquals(6, candidates.size)
        assertTrue(candidates.none { it in exclude })
        assertTrue(candidates.none { it == "162.159.195.3:500" })
    }

    @Test
    fun `JunkPreset NONE generates Jc equals 0 and parses cleanly via Config_parse`() {
        val realCreds = WarpCredentials(
            privKey = KeyPair().privateKey.toBase64(),
            peerPub = KeyPair().publicKey.toBase64(),
            clientIpv4 = "172.16.0.2/32",
            clientIpv6 = "2606:4700:110::2/128"
        )
        val settings = GeneratorSettings(junkPreset = JunkPreset.NONE)
        assertFalse(settings.hasJunkMtuConflict)
        val generated = generator.generateAmneziaWg(
            variant = 2,
            settings = settings,
            creds = realCreds
        )
        assertTrue(generated.content.contains("Jc = 0"))
        assertTrue(generated.content.contains("Jmin = 0"))
        assertTrue(generated.content.contains("Jmax = 0"))
        Config.parse(BufferedReader(StringReader(generated.content)))
    }
}

package com.glwarp.app.core

import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.vpn.AwgConfigSanitizer
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader
import java.net.URLEncoder
import kotlin.random.Random

class ProtonConfigGeneratorTest {

    private class FakeSplitTunnelProvider : SplitTunnelProvider {
        override fun getExcludeLanCidrs(): String = "1.0.0.0/8, 128.0.0.0/3, ::/1"

        override fun getSiteCidrs(site: SplitTunnelSite): String = when (site) {
            SplitTunnelSite.YOUTUBE -> "142.250.0.0/16, 172.217.0.0/19"
            SplitTunnelSite.TELEGRAM -> "149.154.160.0/20"
            SplitTunnelSite.DISCORD -> "66.22.192.0/18"
            else -> "10.0.${site.ordinal}.0/24"
        }
    }

    private val generator = ConfigGenerator(
        splitTunnelProvider = FakeSplitTunnelProvider(),
        random = Random(42)
    )

    private val clientKeyPair = KeyPair()
    private val peerKeyPair = KeyPair()
    private val wgKey = clientKeyPair.privateKey.toBase64()

    private val server = ProtonServer(
        id = "srv-nl-1",
        name = "NL-FREE-1",
        exitCountry = "NL",
        city = "Amsterdam",
        load = 42,
        entryIp = "185.159.157.1",
        publicKey = peerKeyPair.publicKey.toBase64()
    )

    @Test
    fun `generateProton variant 1 emits Proton metadata and exact WireGuard lines`() {
        assertFalse(GeneratorSettings().ipv6Enabled)
        val result = generator.generateProton(1, GeneratorSettings(ipv6Enabled = true), wgKey, server)

        assertEquals(VpnProvider.PROTON_VPN, result.provider)
        assertEquals(GeneratorTarget.AWG_V1, result.target)
        assertEquals("Proton_NL_Amsterdam_1_443.conf", result.fileName)
        assertTrue(result.summary.contains("Proton VPN"))
        assertTrue(result.summary.contains("Amsterdam"))
        assertTrue(result.summary.contains("NL-FREE-1"))
        assertEquals("NL-FREE-1", result.serverName)
        assertEquals("NL", result.countryCode)
        assertEquals("Amsterdam", result.city)
        assertNull(result.usedSniDomain)

        val lines = result.content.lines()
        assertEquals("[Interface]", lines.first())
        assertTrue(lines.contains("PrivateKey = $wgKey"))
        assertTrue(lines.contains("Address = 10.2.0.2/32, 2a07:b944::2:2/128"))
        assertTrue(
            lines.contains(
                "DNS = 1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001"
            )
        )
        assertFalse(result.content.contains("DNS = 10.2.0.1"))
        assertTrue(lines.contains("MTU = 1280"))
        assertTrue(lines.contains("Jc = 6"))
        assertTrue(lines.contains("Jmin = 10"))
        assertTrue(lines.contains("Jmax = 50"))
        assertTrue(lines.contains("H1 = 1"))
        assertTrue(lines.contains("H2 = 2"))
        assertTrue(lines.contains("H3 = 3"))
        assertTrue(lines.contains("H4 = 4"))
        assertTrue(lines.contains(ConfigGenerator.AWG_V1_I1))
        assertTrue(lines.contains("[Peer]"))
        assertTrue(lines.contains("# Server: NL-FREE-1"))
        assertTrue(lines.contains("PublicKey = ${server.publicKey}"))
        assertTrue(lines.contains("Endpoint = 185.159.157.1:443"))
        assertTrue(lines.contains("AllowedIPs = 0.0.0.0/0, ::/0"))
        assertFalse(result.content.contains("PersistentKeepalive"))
    }

    @Test
    fun `generateProton honors custom MTU, keepalive options, and IPv6 toggle`() {
        val customMtu = generator.generateProton(
            1,
            GeneratorSettings(mtu = "1360"),
            wgKey,
            server
        )
        assertTrue(customMtu.content.lines().contains("MTU = 1360"))

        val defaultKeepalive = generator.generateProton(
            1,
            GeneratorSettings(keepaliveEnabled = true, keepaliveSeconds = ""),
            wgKey,
            server
        )
        assertTrue(defaultKeepalive.content.endsWith("\nPersistentKeepalive = 25"))

        val explicitKeepalive = generator.generateProton(
            1,
            GeneratorSettings(keepaliveEnabled = true, keepaliveSeconds = "15"),
            wgKey,
            server
        )
        assertTrue(explicitKeepalive.content.endsWith("\nPersistentKeepalive = 15"))

        val disabledKeepalive = generator.generateProton(
            1,
            GeneratorSettings(keepaliveEnabled = false, keepaliveSeconds = "15"),
            wgKey,
            server
        )
        assertFalse(disabledKeepalive.content.contains("PersistentKeepalive"))

        val ipv4Only = generator.generateProton(
            1,
            GeneratorSettings(ipv6Enabled = false),
            wgKey,
            server
        )
        val lines = ipv4Only.content.lines()
        assertTrue(lines.contains("Address = 10.2.0.2/32"))
        assertTrue(lines.contains("DNS = 1.1.1.1, 1.0.0.1"))
        assertTrue(lines.contains("AllowedIPs = 0.0.0.0/0"))
        assertFalse(ipv4Only.content.contains("2a07:b944"))
        assertFalse(ipv4Only.content.contains("::/0"))
        assertFalse(ipv4Only.content.contains("10.2.0.2/32, "))
    }

    @Test
    fun `generateProton supports all Proton ports and coerces invalid ports to 443`() {
        assertEquals(
            listOf(80, 88, 123, 443, 500, 1194, 1224, 4500, 4569, 5060, 51820),
            ProtonDefaults.PORTS
        )

        for (port in ProtonDefaults.PORTS) {
            val result = generator.generateProton(
                variant = 1,
                settings = GeneratorSettings(),
                wgPrivateKeyBase64 = wgKey,
                server = server,
                port = port
            )
            assertTrue(
                "Expected endpoint with port $port",
                result.content.lines().contains("Endpoint = 185.159.157.1:$port")
            )
            assertTrue(
                "Expected filename to include port $port: ${result.fileName}",
                result.fileName.endsWith("_${port}.conf")
            )
        }

        for (invalidPort in listOf(0, -1, 65536, 70000)) {
            val result = generator.generateProton(
                variant = 1,
                settings = GeneratorSettings(),
                wgPrivateKeyBase64 = wgKey,
                server = server,
                port = invalidPort
            )
            assertTrue(
                "Invalid port $invalidPort should fall back to 443",
                result.content.lines().contains("Endpoint = 185.159.157.1:443")
            )
        }
    }

    @Test
    fun `generateProton variants 1 through 4 emit expected obfuscation and targets`() {
        val v1 = generator.generateProton(1, GeneratorSettings(), wgKey, server)
        assertEquals(GeneratorTarget.AWG_V1, v1.target)
        assertTrue(v1.content.contains(ConfigGenerator.AWG_V1_I1))
        assertFalse(v1.content.contains("I2 = "))
        assertFalse(v1.content.contains("I3 = "))
        assertNull(v1.usedSniDomain)

        val v2 = generator.generateProton(2, GeneratorSettings(), wgKey, server)
        assertEquals(GeneratorTarget.AWG_V2, v2.target)
        val v2I1 = v2.content.lines().first { it.startsWith("I1 = ") }
        assertTrue(v2I1.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
        assertNotNull(v2.usedSniDomain)
        assertTrue(v2.usedSniDomain in ConfigGenerator.wiresockDomains)
        assertFalse(v2.content.contains("I2 = "))
        assertFalse(v2.content.contains("I3 = "))

        val v3 = generator.generateProton(3, GeneratorSettings(), wgKey, server)
        assertEquals(GeneratorTarget.AWG_V3, v3.target)
        val v3I1 = v3.content.lines().first { it.startsWith("I1 = ") }
        assertTrue(v3I1.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
        assertFalse(v3.content.contains("I2 = "))
        assertNull(v3.usedSniDomain)

        val v4 = generator.generateProton(4, GeneratorSettings(), wgKey, server)
        assertEquals(GeneratorTarget.AWG_V4, v4.target)
        val v4I1 = v4.content.lines().first { it.startsWith("I1 = ") }
        assertTrue(v4I1.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
        val v4I2 = v4.content.lines().first { it.startsWith("I2 = ") }
        val v4I3 = v4.content.lines().first { it.startsWith("I3 = ") }
        val i2Match = Regex("^I2 = <b 0xc00000000108><r (\\d+)>$").matchEntire(v4I2)
        val i3Match = Regex("^I3 = <r (\\d+)>$").matchEntire(v4I3)
        assertNotNull("Unexpected I2 line: $v4I2", i2Match)
        assertNotNull("Unexpected I3 line: $v4I3", i3Match)
        assertTrue(i2Match!!.groupValues[1].toInt() in 16..48)
        assertTrue(i3Match!!.groupValues[1].toInt() in 32..96)
        assertNotNull(v4.usedSniDomain)
    }

    @Test
    fun `generateProton applies AWG 3_1 mode presets like WARP`() {
        val off = generator.generateProton(
            2,
            GeneratorSettings(awg3Mode = Awg3Mode.OFF),
            wgKey,
            server
        )
        assertFalse(off.content.contains("ContentPaddingAddition"))
        assertTrue(off.summary.contains("AWG 2.0"))

        val standard = generator.generateProton(
            2,
            GeneratorSettings(awg3Mode = Awg3Mode.STANDARD),
            wgKey,
            server
        )
        assertTrue(standard.summary.contains("AWG 3.1"))
        assertTrue(standard.content.contains("ContentPaddingAddition = 16-64"))
        assertTrue(standard.content.contains("RekeyAfterTime = 110-140"))
        assertTrue(standard.content.contains("KeepaliveTimeout = 8-14"))
        assertFalse(standard.content.contains("DisableCookies"))
        assertFalse(standard.content.contains("RekeyTimeout"))
        assertFalse(standard.content.contains("RejectAfterTime"))
        assertFalse(standard.content.contains("MaxHandshakeAttempts"))

        val enhanced = generator.generateProton(
            4,
            GeneratorSettings(awg3Mode = Awg3Mode.ENHANCED),
            wgKey,
            server
        )
        assertTrue(enhanced.summary.contains("AWG 3.1"))
        assertTrue(enhanced.content.contains("ContentPaddingAddition = 27-97"))
        assertTrue(enhanced.content.contains("RekeyAfterTime = 95-130"))
        assertTrue(enhanced.content.contains("RekeyTimeout = 4-7"))
        assertTrue(enhanced.content.contains("RejectAfterTime = 165-195"))
        assertTrue(enhanced.content.contains("KeepaliveTimeout = 8-15"))
        assertTrue(enhanced.content.contains("MaxHandshakeAttempts = 18-24"))
        assertFalse(enhanced.content.contains("DisableCookies"))
        assertFalse(enhanced.content.contains("HeaderProtectionKey"))
        assertFalse(enhanced.content.contains("RandomTrailers"))

        val custom = generator.generateProton(
            1,
            GeneratorSettings(
                awg3Mode = Awg3Mode.CUSTOM,
                customContentPadding = "32-80",
                customRekeyAfterTime = "100",
                customDisableCookies = true
            ),
            wgKey,
            server
        )
        assertTrue(custom.content.contains("ContentPaddingAddition = 32-80"))
        assertTrue(custom.content.contains("RekeyAfterTime = 100"))
        assertFalse(custom.content.contains("DisableCookies"))
    }

    @Test
    fun `generateProton reflects custom junk preset and split tunneling settings`() {
        val customJunk = generator.generateProton(
            1,
            GeneratorSettings(
                junkPreset = JunkPreset.CUSTOM,
                customJc = "22",
                customJmin = "35",
                customJmax = "95"
            ),
            wgKey,
            server
        )
        val junkLines = customJunk.content.lines()
        assertTrue(junkLines.contains("Jc = 22"))
        assertTrue(junkLines.contains("Jmin = 35"))
        assertTrue(junkLines.contains("Jmax = 95"))

        val excludeLan = generator.generateProton(
            1,
            GeneratorSettings(
                excludeLan = true,
                ipv6Enabled = true,
                selectedSites = setOf(SplitTunnelSite.YOUTUBE)
            ),
            wgKey,
            server
        )
        assertTrue(
            excludeLan.content.lines().contains("AllowedIPs = 1.0.0.0/8, 128.0.0.0/3, ::/1")
        )

        val excludeLanIpv4 = generator.generateProton(
            1,
            GeneratorSettings(
                excludeLan = true,
                ipv6Enabled = false
            ),
            wgKey,
            server
        )
        assertTrue(
            excludeLanIpv4.content.lines().contains("AllowedIPs = 1.0.0.0/8, 128.0.0.0/3")
        )
        assertFalse(excludeLanIpv4.content.contains("::/1"))

        val selectedSites = generator.generateProton(
            1,
            GeneratorSettings(
                excludeLan = false,
                ipv6Enabled = true,
                selectedSites = setOf(SplitTunnelSite.YOUTUBE, SplitTunnelSite.TELEGRAM)
            ),
            wgKey,
            server
        )
        assertTrue(
            selectedSites.content.lines().contains(
                "AllowedIPs = 142.250.0.0/16, 172.217.0.0/19, 149.154.160.0/20, " +
                    "1.1.1.1/32, 1.0.0.1/32, 2606:4700:4700::1111/128, 2606:4700:4700::1001/128"
            )
        )

        val selectedSitesIpv4 = generator.generateProton(
            1,
            GeneratorSettings(
                selectedSites = setOf(SplitTunnelSite.YOUTUBE, SplitTunnelSite.TELEGRAM),
                ipv6Enabled = false
            ),
            wgKey,
            server
        )
        assertTrue(
            selectedSitesIpv4.content.lines().contains(
                "AllowedIPs = 142.250.0.0/16, 172.217.0.0/19, 149.154.160.0/20, " +
                    "1.1.1.1/32, 1.0.0.1/32"
            )
        )
    }

    @Test
    fun `generateProton variant 4 parses with amneziawg Config and builds wg URI`() {
        val result = generator.generateProton(
            variant = 4,
            settings = GeneratorSettings(
                awg3Mode = Awg3Mode.STANDARD,
                ipv6Enabled = true,
                keepaliveEnabled = true,
                keepaliveSeconds = "25"
            ),
            wgPrivateKeyBase64 = wgKey,
            server = server
        )

        assertEquals(GeneratorTarget.AWG_V4, result.target)
        val i2Line = result.content.lines().first { it.startsWith("I2 = ") }
        val i3Line = result.content.lines().first { it.startsWith("I3 = ") }
        val i2Match = Regex("^I2 = <b 0xc00000000108><r (\\d+)>$").matchEntire(i2Line)
        val i3Match = Regex("^I3 = <r (\\d+)>$").matchEntire(i3Line)
        assertNotNull("Unexpected I2 line: $i2Line", i2Match)
        assertNotNull("Unexpected I3 line: $i3Line", i3Match)
        assertTrue(i2Match!!.groupValues[1].toInt() in 16..48)
        assertTrue(i3Match!!.groupValues[1].toInt() in 32..96)

        val sanitized = AwgConfigSanitizer.applyAppSplitTunneling(
            result.content,
            AppSplitMode.EXCLUDE,
            setOf("com.example.app")
        )
        assertTrue(sanitized.contains("ExcludedApplications = com.example.app"))

        val parsed = Config.parse(BufferedReader(StringReader(sanitized)))
        assertEquals(wgKey, parsed.`interface`.keyPair.privateKey.toBase64())
        assertEquals("10.2.0.2/32", parsed.`interface`.addresses.first().toString())
        assertEquals(1, parsed.peers.size)
        val peer = parsed.peers[0]
        assertEquals(server.publicKey, peer.publicKey.toBase64())
        val endpoint = peer.endpoint.orElse(null)
        assertNotNull(endpoint)
        assertEquals("185.159.157.1", endpoint!!.host)
        assertEquals(443, endpoint.port)
        assertEquals("185.159.157.1:443", endpoint.toString())
        assertEquals("25", peer.persistentKeepalive.orElse(null))

        val uri = generator.toWgUri(result)
        assertNotNull(uri)
        val nonNullUri = uri!!
        assertTrue(nonNullUri.startsWith("wg://185.159.157.1:443?"))
        val encodedPrivateKey = URLEncoder.encode(wgKey, "UTF-8").replace("+", "%20")
        val encodedPublicKey = URLEncoder.encode(server.publicKey, "UTF-8").replace("+", "%20")
        assertTrue(nonNullUri.contains("private_key=$encodedPrivateKey"))
        assertTrue(nonNullUri.contains("public_key=$encodedPublicKey"))
        assertTrue(nonNullUri.contains("local_address=10.2.0.2%2F32%2C%202a07%3Ab944%3A%3A2%3A2%2F128"))
        assertTrue(nonNullUri.contains("enable_amnezia=true"))
        assertTrue(nonNullUri.contains("i1="))
        assertTrue(nonNullUri.contains("i2="))
        assertTrue(nonNullUri.contains("i3="))
        assertTrue(nonNullUri.contains("persistent_keepalive_interval=25"))
    }

    @Test
    fun `generateProton heavy junk preset preserves Jc Jmin Jmax MTU and I1`() {
        val result = generator.generateProton(
            variant = 2,
            settings = GeneratorSettings(junkPreset = JunkPreset.HEAVY),
            wgPrivateKeyBase64 = wgKey,
            server = server,
            port = 500
        )

        val lines = result.content.lines()
        assertTrue(lines.contains("Jc = 120"))
        assertTrue(lines.contains("Jmin = 25"))
        assertTrue(lines.contains("Jmax = 1000"))
        assertTrue(lines.contains("MTU = 1280"))
        assertTrue(lines.contains("Endpoint = ${server.entryIp}:500"))
        assertTrue(lines.any { it.startsWith("I1 = <b 0x") })
        assertTrue(lines.contains("ContentPaddingAddition = 16-64"))
        assertTrue(lines.contains("RekeyAfterTime = 110-140"))
        assertTrue(lines.contains("KeepaliveTimeout = 8-14"))
        assertNotNull(result.usedSniDomain)
        assertTrue(result.usedSniDomain in ConfigGenerator.neutralRuDomains)

        val parsed = Config.parse(BufferedReader(StringReader(result.content)))
        assertEquals(120, parsed.`interface`.junkPacketCount.orElse(null))
        assertEquals(25, parsed.`interface`.junkPacketMinSize.orElse(null))
        assertEquals(1000, parsed.`interface`.junkPacketMaxSize.orElse(null))
        assertEquals(1280, parsed.`interface`.mtu.orElse(null))
        assertEquals(500, parsed.peers[0].endpoint.orElse(null)?.port)
    }

    @Test
    fun `generateProton uses remembered SNI and prefers RU SNI for QUIC masks`() {
        val remembered = generator.generateProton(
            variant = 2,
            settings = GeneratorSettings(),
            wgPrivateKeyBase64 = wgKey,
            server = server,
            endpointMemory = com.glwarp.app.model.EndpointMemorySnapshot(preferredSni = "ivi.ru")
        )
        assertEquals("ivi.ru", remembered.usedSniDomain)
        val i1Line = remembered.content.lines().first { it.startsWith("I1 = ") }
        assertEquals("ivi.ru", QuicMaskGenerator.extractSniFromI1(i1Line))

        val preferredDnevnik = generator.generateProton(
            variant = 2,
            settings = GeneratorSettings(),
            wgPrivateKeyBase64 = wgKey,
            server = server,
            endpointMemory = com.glwarp.app.model.EndpointMemorySnapshot(preferredSni = "dnevnik.ru")
        )
        assertEquals("dnevnik.ru", preferredDnevnik.usedSniDomain)

        val fresh = generator.generateProton(
            variant = 4,
            settings = GeneratorSettings(),
            wgPrivateKeyBase64 = wgKey,
            server = server
        )
        assertNotNull(fresh.usedSniDomain)
        assertTrue(fresh.usedSniDomain in ConfigGenerator.neutralRuDomains)
        assertFalse(fresh.usedSniDomain in ConfigGenerator.priorityCloudflareDomains)
    }

    @Test
    fun `generateProton uses RU SNI even with OTHER network bucket`() {
        val mobileMemory = com.glwarp.app.model.EndpointMemorySnapshot(
            networkBucket = com.glwarp.app.model.NetworkBucket.MOBILE
        )
        val config = generator.generateProton(
            variant = 2,
            settings = GeneratorSettings(),
            wgPrivateKeyBase64 = wgKey,
            server = server,
            endpointMemory = mobileMemory
        )
        assertTrue(config.usedSniDomain in ConfigGenerator.neutralRuDomains)
    }

    @Test
    fun `generateProton validates required inputs`() {
        val blankKey = runCatching {
            generator.generateProton(1, GeneratorSettings(), "   ", server)
        }
        assertTrue(blankKey.isFailure)
        assertTrue(blankKey.exceptionOrNull() is IllegalArgumentException)

        val missingEntryIp = runCatching {
            generator.generateProton(1, GeneratorSettings(), wgKey, server.copy(entryIp = " "))
        }
        assertTrue(missingEntryIp.isFailure)
        assertTrue(missingEntryIp.exceptionOrNull() is IllegalArgumentException)

        val missingPublicKey = runCatching {
            generator.generateProton(1, GeneratorSettings(), wgKey, server.copy(publicKey = ""))
        }
        assertTrue(missingPublicKey.isFailure)
        assertTrue(missingPublicKey.exceptionOrNull() is IllegalArgumentException)

        val badVariant = runCatching {
            generator.generateProton(7, GeneratorSettings(), wgKey, server)
        }
        assertTrue(badVariant.isFailure)
        assertTrue(badVariant.exceptionOrNull() is IllegalArgumentException)
    }
}

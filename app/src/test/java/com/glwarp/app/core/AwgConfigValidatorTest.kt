package com.glwarp.app.core

import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class AwgConfigValidatorTest {

    private fun config(
        mtu: Int = 1280,
        jc: Int = 6,
        jmin: Int = 10,
        jmax: Int = 50,
        endpoint: String = "162.159.192.1:2408",
        extraInterface: String = ""
    ): String = buildString {
        appendLine("[Interface]")
        appendLine("PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=")
        appendLine("Address = 172.16.0.2/32")
        appendLine("DNS = 1.1.1.1")
        appendLine("MTU = $mtu")
        appendLine("S1 = 0")
        appendLine("S2 = 0")
        appendLine("S3 = 0")
        appendLine("S4 = 0")
        appendLine("Jc = $jc")
        appendLine("Jmin = $jmin")
        appendLine("Jmax = $jmax")
        appendLine("H1 = 1")
        appendLine("H2 = 2")
        appendLine("H3 = 3")
        appendLine("H4 = 4")
        if (extraInterface.isNotBlank()) appendLine(extraInterface.trim())
        appendLine()
        appendLine("[Peer]")
        appendLine("PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=")
        appendLine("Endpoint = $endpoint")
        appendLine("AllowedIPs = 0.0.0.0/0")
    }

    @Test
    fun `valid working profiles and QUIC I1 pass validation`() {
        val light = config(jc = 5, jmin = 40, jmax = 70)
        assertTrue(AwgConfigValidator.validate(light).valid)

        val standard = config(
            jc = 6,
            jmin = 10,
            jmax = 50,
            extraInterface = QuicMaskGenerator.generateI1Line("dnevnik.ru")
        )
        assertTrue(AwgConfigValidator.validate(standard).valid)

        val maxJunk = config(jc = 120, jmin = 25, jmax = 1000)
        assertTrue(AwgConfigValidator.validate(maxJunk).valid)

        val noJunk = config(jc = 0, jmin = 0, jmax = 0)
        assertTrue(AwgConfigValidator.validate(noJunk).valid)
    }

    @Test
    fun `rejects Jc plus active I packets plus one above 128`() {
        val extra = """
            I1 = <b 0x01>
            I2 = <b 0x02>
            I3 = <b 0x03>
            I4 = <b 0x04>
        """.trimIndent()
        // 123 + 4 + 1 = 128 -> valid; 124 + 4 + 1 = 129 -> invalid.
        assertTrue(AwgConfigValidator.validate(config(jc = 123, extraInterface = extra)).valid)
        val result = AwgConfigValidator.validate(config(jc = 124, extraInterface = extra))
        assertFalse(result.valid)
        assertTrue(result.errors.any { it.contains("Jc") })
    }

    @Test
    fun `rejects Jmin below 8 and Jmin greater than Jmax when Jc is positive`() {
        val lowJmin = AwgConfigValidator.validate(config(jc = 6, jmin = 1, jmax = 50))
        assertFalse(lowJmin.valid)
        assertTrue(lowJmin.errors.any { it.contains("Jmin") })

        val inverted = AwgConfigValidator.validate(config(jc = 6, jmin = 60, jmax = 50))
        assertFalse(inverted.valid)
        assertTrue(inverted.errors.any { it.contains("Jmax") })
    }

    @Test
    fun `rejects Jmax and I packet lengths that overflow MTU with IPv4 and IPv6 overhead`() {
        val ipv4Boundary = AwgConfigValidator.validate(
            config(mtu = 1280, jc = 6, jmin = 10, jmax = 1252, endpoint = "162.159.192.1:2408")
        )
        assertFalse(ipv4Boundary.valid)
        assertTrue(ipv4Boundary.errors.any { it.contains("Jmax") })

        val ipv4Ok = AwgConfigValidator.validate(
            config(mtu = 1280, jc = 6, jmin = 10, jmax = 1251, endpoint = "162.159.192.1:2408")
        )
        assertTrue(ipv4Ok.valid)

        val ipv6Boundary = AwgConfigValidator.validate(
            config(mtu = 1280, jc = 6, jmin = 10, jmax = 1232, endpoint = "[2001:db8::1]:500")
        )
        assertFalse(ipv6Boundary.valid)

        val longI1 = AwgConfigValidator.validate(
            config(mtu = 1280, extraInterface = "I1 = <r 1260>")
        )
        assertFalse(longI1.valid)
        assertTrue(longI1.errors.any { it.contains("I1") })

        // 1250 + 28 = 1278 < 1280 -> valid; 1252 + 28 = 1280 -> invalid.
        val longBytes = "<b 0x${"ab".repeat(1252)}>"
        val longBI1 = AwgConfigValidator.validate(
            config(mtu = 1280, extraInterface = "I1 = $longBytes")
        )
        assertFalse(longBI1.valid)
        assertTrue(longBI1.errors.any { it.contains("I1") })
    }

    @Test
    fun `estimates special junk tag lengths`() {
        assertEquals(18, AwgConfigValidator.estimateSpecialJunkPacketLength("<b 0x0102><r 5><rc 3><rd 4><t>"))
        assertEquals(4, AwgConfigValidator.estimateSpecialJunkPacketLength("<b 0xdeadbeef>"))
        assertEquals(30, AwgConfigValidator.estimateSpecialJunkPacketLength("<b 0xc00000000108><r 24>"))
    }

    @Test
    fun `rejects RejectAfterTime lower than RekeyAfterTime`() {
        val invalid = AwgConfigValidator.validate(
            config(
                extraInterface = """
                    RekeyAfterTime = 110-140
                    RejectAfterTime = 90-100
                """.trimIndent()
            )
        )
        assertFalse(invalid.valid)
        assertTrue(invalid.errors.any { it.contains("RejectAfterTime") })

        val valid = AwgConfigValidator.validate(
            config(
                extraInterface = """
                    RekeyAfterTime = 95-130
                    RejectAfterTime = 165-195
                """.trimIndent()
            )
        )
        assertTrue(valid.valid)
    }

    @Test
    fun `rejects invalid S1 S2 S4 combinations`() {
        val s2EqualsS4Plus4 = AwgConfigValidator.validate(
            config(
                extraInterface = """
                    S1 = 15
                    S2 = 24
                    S3 = 12
                    S4 = 20
                """.trimIndent()
            )
        )
        assertFalse(s2EqualsS4Plus4.valid)
        assertTrue(s2EqualsS4Plus4.errors.any { it.contains("S4") })

        val s1TooBig = AwgConfigValidator.validate(
            config(extraInterface = "S1 = 1200")
        )
        assertFalse(s1TooBig.valid)

        val s2TooBig = AwgConfigValidator.validate(
            config(extraInterface = "S2 = 1200")
        )
        assertFalse(s2TooBig.valid)

        val s1Plus56EqualsS2 = AwgConfigValidator.validate(
            config(extraInterface = "S1 = 10\nS2 = 66")
        )
        assertFalse(s1Plus56EqualsS2.valid)
        assertTrue(s1Plus56EqualsS2.errors.any { it.contains("S1 + 56") })
    }

    @Test
    fun `padded QUIC I1 passes validator at MTU 1280 for IPv4 and IPv6 and parses cleanly`() {
        val quicI1 = QuicMaskGenerator.generateI1Line("ozon.ru")
        val clientKey = KeyPair().privateKey.toBase64()
        val peerKey = KeyPair().publicKey.toBase64()

        fun buildValidConfig(endpoint: String): String = """
            [Interface]
            PrivateKey = $clientKey
            Address = 172.16.0.2/32
            DNS = 1.1.1.1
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
            $quicI1

            [Peer]
            PublicKey = $peerKey
            Endpoint = $endpoint
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()

        val ipv4Config = buildValidConfig("162.159.192.1:2408")
        val ipv6Config = buildValidConfig("[2001:db8::1]:500")

        val ipv4Result = AwgConfigValidator.validate(ipv4Config)
        assertTrue("IPv4 validation failed: ${ipv4Result.errors}", ipv4Result.valid)
        val ipv6Result = AwgConfigValidator.validate(ipv6Config)
        assertTrue("IPv6 validation failed: ${ipv6Result.errors}", ipv6Result.valid)

        Config.parse(BufferedReader(StringReader(ipv4Config)))
        Config.parse(BufferedReader(StringReader(ipv6Config)))
    }

    @Test
    fun `validateOrThrow throws readable Russian error`() {
        val failure = runCatching {
            AwgConfigValidator.validateOrThrow(config(jc = 6, jmin = 1, jmax = 50))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message.orEmpty().contains("Jmin"))
    }
}

package com.glwarp.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `awg 3_0 and 3_1 keys are stripped while keeping awg 2_0 and peer keys`() {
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

        assertTrue(result.strippedAwg3Keys)
        assertFalse(result.sanitizedConfig.contains("ContentPaddingAddition", ignoreCase = true))
        assertFalse(result.sanitizedConfig.contains("RekeyAfterTime", ignoreCase = true))
        assertFalse(result.sanitizedConfig.contains("RekeyTimeout", ignoreCase = true))
        assertFalse(result.sanitizedConfig.contains("RejectAfterTime", ignoreCase = true))
        assertFalse(result.sanitizedConfig.contains("KeepaliveTimeout", ignoreCase = true))
        assertFalse(result.sanitizedConfig.contains("MaxHandshakeAttempts", ignoreCase = true))
        assertFalse(result.sanitizedConfig.contains("RandomTrailers", ignoreCase = true))
        assertFalse(result.sanitizedConfig.contains("DisableCookies", ignoreCase = true))

        listOf(
            "PrivateKey = ",
            "Jc = 16",
            "Jmin = 40",
            "Jmax = 70",
            "S1 = 15",
            "S2 = 25",
            "S3 = 10",
            "S4 = 20",
            "H1 = 123",
            "H2 = 456",
            "H3 = 789",
            "H4 = 999",
            "I1 = <b 0x12>",
            "I2 = <c>",
            "[Peer]",
            "PublicKey = ",
            "Endpoint = fi.llimonix.pw:2408"
        ).forEach { expected ->
            assertTrue("Expected $expected to remain", result.sanitizedConfig.contains(expected))
        }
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
}

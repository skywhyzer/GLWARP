package com.glwarp.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class QuicMaskGeneratorTest {

    @Test
    fun `quicVarint and quicVarintLength encode all four QUIC integer tiers`() {
        assertEquals(1, QuicMaskGenerator.quicVarintLength(0))
        assertEquals(1, QuicMaskGenerator.quicVarintLength(63))
        assertArrayEquals(byteArrayOf(0x25), QuicMaskGenerator.quicVarint(37))

        assertEquals(2, QuicMaskGenerator.quicVarintLength(64))
        assertEquals(2, QuicMaskGenerator.quicVarintLength(16383))
        assertArrayEquals(byteArrayOf(0x7B, 0xBD.toByte()), QuicMaskGenerator.quicVarint(15293))

        assertEquals(4, QuicMaskGenerator.quicVarintLength(16384))
        assertEquals(4, QuicMaskGenerator.quicVarintLength(0x3FFFFFFF))
        assertArrayEquals(
            byteArrayOf(0x9D.toByte(), 0x7F, 0x3E, 0x7D),
            QuicMaskGenerator.quicVarint(494878333)
        )

        assertEquals(8, QuicMaskGenerator.quicVarintLength(0x40000000L))
        assertArrayEquals(
            byteArrayOf(
                0xC2.toByte(), 0x19, 0x7C, 0x5E,
                0xFF.toByte(), 0x14, 0xE8.toByte(), 0x8C.toByte()
            ),
            QuicMaskGenerator.quicVarint(151288809941952652L)
        )
    }

    @Test
    fun `quicStr8 and quicStr16 encode length prefixes as unsigned big-endian`() {
        assertArrayEquals(byteArrayOf(0x00), QuicMaskGenerator.quicStr8(null as ByteArray?))
        assertArrayEquals(byteArrayOf(0x00, 0x00), QuicMaskGenerator.quicStr16(null as String?))

        val str8 = QuicMaskGenerator.quicStr8("abc")
        assertArrayEquals(byteArrayOf(0x03, 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte()), str8)

        val longBytes = ByteArray(260) { 0x2A }
        val str16 = QuicMaskGenerator.quicStr16(longBytes)
        assertEquals(262, str16.size)
        assertEquals(0x01, str16[0].toInt() and 0xFF)
        assertEquals(0x04, str16[1].toInt() and 0xFF)
    }

    @Test
    fun `generateRawHex is deterministic for fixed dcid and randomBytes`() {
        val dcid1 = byteArrayOf(0x42)
        val dcid8 = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08)
        val random = ByteArray(32) { it.toByte() }

        val hex1 = QuicMaskGenerator.generateRawHex("cloudflare.com", level = 3, dcid = dcid1, randomBytes = random)
        val hex2 = QuicMaskGenerator.generateRawHex("cloudflare.com", level = 3, dcid = dcid1, randomBytes = random)
        assertEquals(hex1, hex2)
        assertTrue(hex1.matches(Regex("^[0-9a-f]+$")))
        assertEquals(0, hex1.length % 2)

        val hex8a = QuicMaskGenerator.generateRawHex("cloudflare.com", level = 3, dcid = dcid8, randomBytes = random)
        val hex8b = QuicMaskGenerator.generateRawHex("cloudflare.com", level = 3, dcid = dcid8, randomBytes = random)
        assertEquals(hex8a, hex8b)
        assertEquals(QuicMaskGenerator.DEFAULT_PAD_TO, hex8a.length / 2)
        assertEquals(8, hex8a.substring(10, 12).toInt(16))

        val shortHex = QuicMaskGenerator.generateRawHex("cloudflare.com", level = 3, dcid = dcid1, randomBytes = random, padTo = 0)
        assertTrue("Expected short packet (<200 bytes), got ${shortHex.length / 2}", shortHex.length / 2 < 200)
    }

    @Test
    fun `generateRawHex defaults to 8-byte DCID and 1200-byte RFC 9000 padding`() {
        val hex = QuicMaskGenerator.generateRawHex("ozon.ru")
        val packetSize = hex.length / 2
        val dcidLen = hex.substring(10, 12).toInt(16)

        assertEquals(QuicMaskGenerator.DEFAULT_DCID_LENGTH, dcidLen)
        assertEquals(8, dcidLen)
        assertTrue("Expected packet >= 1200 bytes, got $packetSize", packetSize >= QuicMaskGenerator.DEFAULT_PAD_TO)
        assertEquals(QuicMaskGenerator.DEFAULT_PAD_TO, packetSize)
    }

    @Test
    fun `generateRawHex changes output when sni dcid or randomBytes change`() {
        val dcidA = byteArrayOf(0x01)
        val dcidB = byteArrayOf(0x02)
        val randomA = ByteArray(32) { 0x11 }
        val randomB = ByteArray(32) { 0x22 }

        val base = QuicMaskGenerator.generateRawHex("example.com", level = 3, dcid = dcidA, randomBytes = randomA)
        val diffSni = QuicMaskGenerator.generateRawHex("google.com", level = 3, dcid = dcidA, randomBytes = randomA)
        val diffDcid = QuicMaskGenerator.generateRawHex("example.com", level = 3, dcid = dcidB, randomBytes = randomA)

        // Level 0 includes the 32-byte ClientHello random; level 3 omits bytes 1..37 by design.
        val baseL0 = QuicMaskGenerator.generateRawHex("example.com", level = 0, dcid = dcidA, randomBytes = randomA)
        val diffRandL0 = QuicMaskGenerator.generateRawHex("example.com", level = 0, dcid = dcidA, randomBytes = randomB)

        assertNotEquals(base, diffSni)
        assertNotEquals(base, diffDcid)
        assertNotEquals(baseL0, diffRandL0)
    }

    @Test
    fun `generateI1Line and generateI1Tag produce valid AmneziaWG syntax for all levels`() {
        for (level in 0..4) {
            val line = QuicMaskGenerator.generateI1Line("youtube.com", level = level)
            val tag = QuicMaskGenerator.generateI1Tag("youtube.com", level = level)

            assertTrue("Level $level line mismatch: $line", line.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
            assertTrue("Level $level tag mismatch: $tag", tag.matches(Regex("^<b 0x[0-9a-f]+>$")))
        }
    }

    @Test
    fun `quicMeasureLengths enforces minimum 20 byte tail for header protection sampling`() {
        val lengths = QuicMaskGenerator.quicMeasureLengths(
            dcidLength = 1,
            scidLength = 0,
            tokenLength = 0,
            pknLength = 1,
            payloadLength = 1,
            padto = 0
        )
        // pkn(1) + payload(1) + padding + tag(16) >= 20 => padding >= 2
        assertTrue(lengths.padding >= 2)
    }

    @Test
    fun `concurrent generateI1Line calls are thread-safe`() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..24).map { idx ->
                Callable {
                    QuicMaskGenerator.generateI1Line("domain$idx.example.com")
                }
            }
            val results = pool.invokeAll(tasks).map { it.get() }
            assertEquals(24, results.size)
            results.forEach { line ->
                assertTrue(line.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `extractSniFromI1 round-trips generated packets across all levels and decodes real phone configs`() {
        for (level in 0..4) {
            val line = QuicMaskGenerator.generateI1Line("dnevnik.ru", level = level)
            assertEquals("dnevnik.ru", QuicMaskGenerator.extractSniFromI1(line))

            val paddedHex = QuicMaskGenerator.generateRawHex("ozon.ru", level = level, padTo = 1200)
            assertEquals(8, paddedHex.substring(10, 12).toInt(16))
            assertEquals("ozon.ru", QuicMaskGenerator.extractSniFromI1("I1 = <b 0x$paddedHex>"))

            val shortHex = QuicMaskGenerator.generateRawHex("ozon.ru", level = level, dcid = byteArrayOf(0x42), padTo = 0)
            assertTrue(shortHex.length / 2 < 200)
            assertEquals("ozon.ru", QuicMaskGenerator.extractSniFromI1("I1 = <b 0x$shortHex>"))
        }

        val withTrailingBytes = QuicMaskGenerator.generateRawHex("dnevnik.ru", level = 3, padTo = 1200) + "deadbeefcafebabe"
        assertEquals("dnevnik.ru", QuicMaskGenerator.extractSniFromI1("I1 = <b 0x$withTrailingBytes>"))

        val v297Hex = "I1 = <b 0xcf000000010160000031c590d54766108209719c4f08a1bbdf5099956cb0caa7e57d26a29929bf37bfcdf5dbc1be9c4e35be4b4e9f1a9f9480723a>"
        val v299Hex = "I1 = <b 0xca0000000101c000003bf557703bf3ce291074f9e6094ea97842f8172724324b811fcb9b40507c8b4fa22f8d0ced88fa4843963e0e4b9019091794c7d1ea416f2428ba97b9>"
        assertEquals("dnevnik.ru", QuicMaskGenerator.extractSniFromI1(v297Hex))
        assertEquals("cdnjs.cloudflare.com", QuicMaskGenerator.extractSniFromI1(v299Hex))

        val conf = """
            [Interface]
            PrivateKey = test
            $v297Hex
            [Peer]
            Endpoint = 188.114.97.8:1180
        """.trimIndent()
        assertEquals("dnevnik.ru", QuicMaskGenerator.extractSniFromConfig(conf))
    }

    @Test
    fun `extractSniFromI1 decodes AWG_V1_I1 and returns null for non-QUIC I1 payloads`() {
        assertEquals("ozon.ru", QuicMaskGenerator.extractSniFromI1(ConfigGenerator.AWG_V1_I1))
        assertEquals(null, QuicMaskGenerator.extractSniFromI1(ProtocolMaskGenerator.generateSipI1Line()))
        assertEquals(null, QuicMaskGenerator.extractSniFromI1(ProtocolMaskGenerator.generateStunI1Line()))
        assertEquals(null, QuicMaskGenerator.extractSniFromI1(ProtocolMaskGenerator.generateDnsI1Line()))
        assertEquals(null, QuicMaskGenerator.extractSniFromI1("I1 = <r 32>"))
        assertEquals(null, QuicMaskGenerator.extractSniFromI1("I1 = <b 0xdeadbeef>"))
    }

    @Test
    fun `safePadToForMtu and safePadToForConfig cap QUIC padding for low MTU configs`() {
        assertEquals(1200, QuicMaskGenerator.safePadToForMtu(mtu = 1280, ipv6Enabled = false))
        assertEquals(1200, QuicMaskGenerator.safePadToForMtu(mtu = 1280, ipv6Enabled = true))
        assertEquals(1130, QuicMaskGenerator.safePadToForMtu(mtu = 1160, ipv6Enabled = false))
        assertEquals(1190, QuicMaskGenerator.safePadToForMtu(mtu = 1240, ipv6Enabled = true))

        val lowMtuConfig = """
            [Interface]
            PrivateKey = test
            Address = 172.16.0.2/32
            MTU = 1160
            Jc = 6
            Jmin = 10
            Jmax = 50
            [Peer]
            PublicKey = test
            Endpoint = 188.114.97.8:2408
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()
        val padTo = QuicMaskGenerator.safePadToForConfig(lowMtuConfig)
        assertEquals(1130, padTo)
        val i1Line = QuicMaskGenerator.generateI1Line("ozon.ru", padTo = padTo)
        assertEquals("ozon.ru", QuicMaskGenerator.extractSniFromI1(i1Line))
        val withI1 = lowMtuConfig.replace("MTU = 1160", "MTU = 1160\n$i1Line")
        assertTrue(AwgConfigValidator.validate(withI1).valid)

        val ipv6Config = """
            [Interface]
            PrivateKey = test
            Address = 172.16.0.2/32, fd01::2/128
            MTU = 1240
            [Peer]
            PublicKey = test
            Endpoint = 188.114.97.8:2408
            AllowedIPs = 0.0.0.0/0, ::/0
        """.trimIndent()
        assertEquals(1190, QuicMaskGenerator.safePadToForConfig(ipv6Config))
    }
}

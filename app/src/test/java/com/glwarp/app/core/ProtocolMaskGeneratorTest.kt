package com.glwarp.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.zip.CRC32

class ProtocolMaskGeneratorTest {

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun readU32(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    @Test
    fun `stun binding request has valid header, HMAC-SHA1 integrity, and CRC-32 fingerprint`() {
        val icePwd = "testSecretIcePassword12"
        val packet = ProtocolMaskGenerator.generateStunBytes(
            random = SecureRandom(),
            localUfrag = "abcd",
            remoteUfrag = "wxyz",
            icePwd = icePwd
        )

        assertTrue(packet.size >= 20 + 24 + 8)
        assertEquals(0x0001, readU16(packet, 0)) // Binding Request
        val msgLen = readU16(packet, 2)
        assertEquals(packet.size - 20, msgLen)
        assertEquals(ProtocolMaskGenerator.STUN_MAGIC_COOKIE, readU32(packet, 4))

        // Walk TLV attributes to verify MESSAGE-INTEGRITY and FINGERPRINT
        var offset = 20
        var sawUsername = false
        var sawIceControlling = false
        var sawPriority = false
        var integrityOffset = -1
        var fingerprintOffset = -1

        while (offset < packet.size) {
            val type = readU16(packet, offset)
            val len = readU16(packet, offset + 2)
            val valueStart = offset + 4
            when (type) {
                ProtocolMaskGenerator.STUN_ATTR_USERNAME -> {
                    sawUsername = true
                    val username = String(packet, valueStart, len, StandardCharsets.UTF_8)
                    assertEquals("wxyz:abcd", username)
                }
                ProtocolMaskGenerator.STUN_ATTR_ICE_CONTROLLING -> {
                    sawIceControlling = true
                    assertEquals(8, len)
                }
                ProtocolMaskGenerator.STUN_ATTR_PRIORITY -> {
                    sawPriority = true
                    assertEquals(4, len)
                }
                ProtocolMaskGenerator.STUN_ATTR_MESSAGE_INTEGRITY -> {
                    assertEquals(20, len)
                    integrityOffset = offset
                }
                ProtocolMaskGenerator.STUN_ATTR_FINGERPRINT -> {
                    assertEquals(4, len)
                    fingerprintOffset = offset
                }
            }
            val padded = len + ((4 - (len % 4)) % 4)
            offset = valueStart + padded
        }

        assertEquals(packet.size, offset)
        assertTrue(sawUsername)
        assertTrue(sawIceControlling)
        assertTrue(sawPriority)
        assertTrue(integrityOffset > 20)
        assertEquals(packet.size - 8, fingerprintOffset)

        // Verify MESSAGE-INTEGRITY (RFC 5389 §15.4)
        val integrityInput = packet.copyOfRange(0, integrityOffset)
        val lenUpToIntegrity = (integrityOffset - 20) + 24
        integrityInput[2] = ((lenUpToIntegrity ushr 8) and 0xFF).toByte()
        integrityInput[3] = (lenUpToIntegrity and 0xFF).toByte()
        val expectedHmac = ProtocolMaskGenerator.computeHmacSha1(
            icePwd.toByteArray(StandardCharsets.UTF_8),
            integrityInput
        )
        val actualHmac = packet.copyOfRange(integrityOffset + 4, integrityOffset + 24)
        assertArrayEquals(expectedHmac, actualHmac)

        // Verify FINGERPRINT (RFC 5389 §15.5)
        val crc = CRC32().apply { update(packet, 0, fingerprintOffset) }.value.toInt()
        val expectedFp = crc xor ProtocolMaskGenerator.STUN_FINGERPRINT_XOR
        val actualFp = readU32(packet, fingerprintOffset + 4)
        assertEquals(expectedFp, actualFp)

        val i1Line = ProtocolMaskGenerator.generateStunI1Line()
        assertTrue(i1Line.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
    }

    @Test
    fun `dns query has valid header flags, wire domain, qtype, and EDNS0 OPT 1232`() {
        val packetA = ProtocolMaskGenerator.generateDnsBytes(
            domain = "ozon.ru",
            qtype = ProtocolMaskGenerator.DNS_QTYPE_A
        )
        assertEquals(ProtocolMaskGenerator.DNS_FLAGS_RD_AD, readU16(packetA, 2))
        assertEquals(1, readU16(packetA, 4)) // QDCOUNT
        assertEquals(0, readU16(packetA, 6)) // ANCOUNT
        assertEquals(0, readU16(packetA, 8)) // NSCOUNT
        assertEquals(1, readU16(packetA, 10)) // ARCOUNT

        // Parse QNAME
        var off = 12
        val labels = mutableListOf<String>()
        while (packetA[off] != 0.toByte()) {
            val len = packetA[off].toInt() and 0xFF
            off++
            labels += String(packetA, off, len, StandardCharsets.US_ASCII)
            off += len
        }
        off++ // skip null terminator
        assertEquals(listOf("ozon", "ru"), labels)
        assertEquals(ProtocolMaskGenerator.DNS_QTYPE_A, readU16(packetA, off))
        assertEquals(1, readU16(packetA, off + 2)) // IN
        off += 4

        // EDNS0 OPT additional record
        assertEquals(0x00, packetA[off].toInt() and 0xFF)
        assertEquals(ProtocolMaskGenerator.DNS_EDNS0_TYPE_OPT, readU16(packetA, off + 1))
        assertEquals(ProtocolMaskGenerator.DNS_EDNS0_UDP_SIZE, readU16(packetA, off + 3))
        assertEquals(0, readU32(packetA, off + 5))
        assertEquals(0, readU16(packetA, off + 9))
        assertEquals(packetA.size, off + 11)

        // HTTPS (65) query
        val packetHttps = ProtocolMaskGenerator.generateDnsBytes(
            domain = "yandex.ru",
            qtype = ProtocolMaskGenerator.DNS_QTYPE_HTTPS
        )
        assertEquals(ProtocolMaskGenerator.DNS_QTYPE_HTTPS, readU16(packetHttps, packetHttps.size - 15))

        val i1Line = ProtocolMaskGenerator.generateDnsI1Line()
        assertTrue(i1Line.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
    }

    @Test
    fun `dynamic SIP OPTIONS packets are valid RFC 3261 and unique`() {
        val first = String(ProtocolMaskGenerator.generateSipBytes(), StandardCharsets.US_ASCII)
        val second = String(ProtocolMaskGenerator.generateSipBytes(), StandardCharsets.US_ASCII)

        assertNotEquals(first, second)
        assertTrue(first.startsWith("OPTIONS sip:"))
        assertTrue(first.contains(" SIP/2.0\r\n"))
        assertTrue(first.contains("Via: SIP/2.0/UDP "))
        assertTrue(first.contains(";branch=z9hG4bK"))
        assertTrue(first.contains("Call-ID: "))
        assertTrue(first.contains("CSeq: "))
        assertTrue(first.contains(" OPTIONS\r\n"))
        assertTrue(first.contains("From: <sip:"))
        assertTrue(first.contains(";tag="))
        assertTrue(first.endsWith("Content-Length: 0\r\n\r\n"))
        assertFalse(first.contains("bob@biloxi.com"))
        assertFalse(first.contains("alice@atlanta.com"))

        val i1Line = ProtocolMaskGenerator.generateSipI1Line()
        assertTrue(i1Line.matches(Regex("^I1 = <b 0x[0-9a-f]+>$")))
    }

    @Test
    fun `dynamic SIP OPTIONS uses realistic neutral user agents and local domains`() {
        val uaRegex = Regex("^User-Agent: (.+)$", RegexOption.MULTILINE)
        val domainRegex = Regex("^OPTIONS sip:([^\\s]+) SIP/2\\.0$", RegexOption.MULTILINE)
        val toDomainRegex = Regex("^To: <sip:([^>]+)>$", RegexOption.MULTILINE)
        val fromDomainRegex = Regex("^From: <sip:[^@]+@([^>]+)>;tag=", RegexOption.MULTILINE)
        val callIdDomainRegex = Regex("^Call-ID: [^@]+@(.+)$", RegexOption.MULTILINE)

        repeat(30) {
            val packet = String(ProtocolMaskGenerator.generateSipBytes(), StandardCharsets.US_ASCII)
            assertFalse("Unexpected GLWARP marker in SIP packet:\n$packet", packet.contains("GLWARP", ignoreCase = true))
            assertFalse("Unexpected example. domain in SIP packet:\n$packet", packet.contains("example.", ignoreCase = true))

            val normalized = packet.replace("\r\n", "\n")
            val userAgent = uaRegex.find(normalized)?.groupValues?.get(1)
            assertTrue("User-Agent '$userAgent' not in SIP_USER_AGENTS", userAgent in ProtocolMaskGenerator.SIP_USER_AGENTS)

            val requestDomain = domainRegex.find(normalized)?.groupValues?.get(1)
            val toDomain = toDomainRegex.find(normalized)?.groupValues?.get(1)
            val fromDomain = fromDomainRegex.find(normalized)?.groupValues?.get(1)
            val callIdDomain = callIdDomainRegex.find(normalized)?.groupValues?.get(1)

            assertTrue("Domain '$requestDomain' not in SIP_DOMAINS", requestDomain in ProtocolMaskGenerator.SIP_DOMAINS)
            assertEquals(requestDomain, toDomain)
            assertEquals(requestDomain, fromDomain)
            assertEquals(requestDomain, callIdDomain)
        }
    }
}

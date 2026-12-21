package com.glwarp.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TlsSplitSocketFactoryTest {

    private fun buildClientHelloRecord(sniHost: String?): ByteArray {
        val extensions = ByteArrayOutputStream()
        if (sniHost != null) {
            val hostBytes = sniHost.toByteArray(StandardCharsets.US_ASCII)
            val sniListLen = hostBytes.size + 3
            val extLen = sniListLen + 2
            // Extension type: server_name (0x0000)
            extensions.write(0x00)
            extensions.write(0x00)
            // Extension length
            extensions.write((extLen ushr 8) and 0xFF)
            extensions.write(extLen and 0xFF)
            // Server Name List length
            extensions.write((sniListLen ushr 8) and 0xFF)
            extensions.write(sniListLen and 0xFF)
            // Name type: host_name (0x00)
            extensions.write(0x00)
            // Name length
            extensions.write((hostBytes.size ushr 8) and 0xFF)
            extensions.write(hostBytes.size and 0xFF)
            extensions.write(hostBytes)
        }
        // Dummy extension (signature_algorithms = 0x000d)
        extensions.write(byteArrayOf(0x00, 0x0d, 0x00, 0x04, 0x00, 0x02, 0x04, 0x03))
        val extBytes = extensions.toByteArray()

        val body = ByteArrayOutputStream()
        // Legacy version TLS 1.2
        body.write(byteArrayOf(0x03, 0x03))
        // Random (32 bytes)
        body.write(ByteArray(32) { it.toByte() })
        // Session ID length = 0
        body.write(0x00)
        // Cipher suites (2 bytes len + 1 suite)
        body.write(byteArrayOf(0x00, 0x02, 0x13, 0x01))
        // Compression methods (1 byte len + null)
        body.write(byteArrayOf(0x01, 0x00))
        // Extensions length + data
        body.write((extBytes.size ushr 8) and 0xFF)
        body.write(extBytes.size and 0xFF)
        body.write(extBytes)
        val bodyBytes = body.toByteArray()

        val handshake = ByteArrayOutputStream()
        handshake.write(0x01) // ClientHello
        handshake.write((bodyBytes.size ushr 16) and 0xFF)
        handshake.write((bodyBytes.size ushr 8) and 0xFF)
        handshake.write(bodyBytes.size and 0xFF)
        handshake.write(bodyBytes)
        val handshakeBytes = handshake.toByteArray()

        val record = ByteArrayOutputStream()
        record.write(0x16) // Handshake
        record.write(0x03)
        record.write(0x01) // TLS 1.0 record version
        record.write((handshakeBytes.size ushr 8) and 0xFF)
        record.write(handshakeBytes.size and 0xFF)
        record.write(handshakeBytes)
        return record.toByteArray()
    }

    private fun readU16(bytes: ByteArray, index: Int): Int =
        ((bytes[index].toInt() and 0xFF) shl 8) or (bytes[index + 1].toInt() and 0xFF)

    @Test
    fun `splits valid ClientHello inside SNI host name into two valid TLS records`() {
        val host = "api.cloudflareclient.com"
        val original = buildClientHelloRecord(host)
        val origPayload = original.copyOfRange(5, original.size)

        val split = TlsSplitSocketFactory.splitTlsClientHelloRecord(original)
        assertNotNull(split)
        val (first, second) = split!!

        // Valid TLS Handshake headers
        assertEquals(0x16, first[0].toInt() and 0xFF)
        assertEquals(0x03, first[1].toInt() and 0xFF)
        assertEquals(0x01, first[2].toInt() and 0xFF)
        assertEquals(0x16, second[0].toInt() and 0xFF)
        assertEquals(0x03, second[1].toInt() and 0xFF)
        assertEquals(0x01, second[2].toInt() and 0xFF)

        val firstLen = readU16(first, 3)
        val secondLen = readU16(second, 3)
        assertEquals(first.size - 5, firstLen)
        assertEquals(second.size - 5, secondLen)
        assertEquals(origPayload.size, firstLen + secondLen)

        // Reassembled payload matches original byte-for-byte
        val reassembled = first.copyOfRange(5, first.size) + second.copyOfRange(5, second.size)
        assertArrayEquals(origPayload, reassembled)

        // SNI string is cut across the two records
        val firstAscii = String(first, 5, firstLen, StandardCharsets.ISO_8859_1)
        val secondAscii = String(second, 5, secondLen, StandardCharsets.ISO_8859_1)
        assertTrue(firstAscii.contains(host.substring(0, host.length / 2)))
        assertTrue(secondAscii.contains(host.substring(host.length / 2)))
        assertTrue(!firstAscii.contains(host))
        assertTrue(!secondAscii.contains(host))
    }

    @Test
    fun `splits valid ClientHello without SNI in half`() {
        val original = buildClientHelloRecord(sniHost = null)
        val origPayload = original.copyOfRange(5, original.size)

        val split = TlsSplitSocketFactory.splitTlsClientHelloRecord(original)
        assertNotNull(split)
        val (first, second) = split!!

        val firstLen = readU16(first, 3)
        val secondLen = readU16(second, 3)
        assertEquals(origPayload.size / 2, firstLen)
        assertEquals(origPayload.size - firstLen, secondLen)

        val reassembled = first.copyOfRange(5, first.size) + second.copyOfRange(5, second.size)
        assertArrayEquals(origPayload, reassembled)
    }

    @Test
    fun `preserves trailing bytes in second record`() {
        val original = buildClientHelloRecord("api.cloudflareclient.com")
        val trailing = byteArrayOf(0x14, 0x03, 0x03, 0x00, 0x01, 0x01)
        val combined = original + trailing

        val split = TlsSplitSocketFactory.splitTlsClientHelloRecord(combined)
        assertNotNull(split)
        val (first, second) = split!!

        val secondTlsLen = readU16(second, 3)
        assertEquals(second.size - 5 - trailing.size, secondTlsLen)
        val extractedTrailing = second.copyOfRange(5 + secondTlsLen, second.size)
        assertArrayEquals(trailing, extractedTrailing)
        assertEquals(original.size - 5, readU16(first, 3) + secondTlsLen)
    }

    @Test
    fun `returns null for short buffers and non-TLS or non-ClientHello records`() {
        assertNull(TlsSplitSocketFactory.splitTlsClientHelloRecord(byteArrayOf()))
        assertNull(TlsSplitSocketFactory.splitTlsClientHelloRecord(byteArrayOf(0x16, 0x03, 0x01)))
        // HTTP GET request
        val http = "GET / HTTP/1.1\r\nHost: example.com\r\n\r\n".toByteArray(StandardCharsets.US_ASCII)
        assertNull(TlsSplitSocketFactory.splitTlsClientHelloRecord(http))
        // TLS Application Data (0x17)
        val appData = buildClientHelloRecord("example.com").also { it[0] = 0x17 }
        assertNull(TlsSplitSocketFactory.splitTlsClientHelloRecord(appData))
        // TLS ServerHello (0x02)
        val serverHello = buildClientHelloRecord("example.com").also { it[5] = 0x02 }
        assertNull(TlsSplitSocketFactory.splitTlsClientHelloRecord(serverHello))
        // Declared record length exceeds available bytes
        val truncated = buildClientHelloRecord("example.com").copyOfRange(0, 20)
        assertNull(TlsSplitSocketFactory.splitTlsClientHelloRecord(truncated))
    }

    @Test
    fun `loopback socket delivers split ClientHello as two valid TLS Handshake records`() {
        val host = "api.cloudflareclient.com"
        val original = buildClientHelloRecord(host)
        val origPayload = original.copyOfRange(5, original.size)
        val received = ByteArrayOutputStream()
        val executor = Executors.newSingleThreadExecutor()

        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val future = executor.submit {
                server.accept().use { accepted ->
                    accepted.soTimeout = 3_000
                    val buf = ByteArray(4096)
                    val input = accepted.getInputStream()
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        received.write(buf, 0, read)
                        if (received.size() >= origPayload.size + 10) break
                    }
                }
            }

            val factory = TlsSplitSocketFactory(splitDelayMs = 0L)
            factory.createSocket().use { socket ->
                socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), server.localPort), 3_000)
                val out = socket.getOutputStream()
                out.write(original)
                out.flush()
            }
            future.get(5, TimeUnit.SECONDS)
        }
        executor.shutdownNow()

        val stream = received.toByteArray()
        assertEquals(origPayload.size + 10, stream.size)
        // Parse two consecutive TLS Handshake records
        assertEquals(0x16, stream[0].toInt() and 0xFF)
        val rec1Len = readU16(stream, 3)
        val rec2Start = 5 + rec1Len
        assertEquals(0x16, stream[rec2Start].toInt() and 0xFF)
        val rec2Len = readU16(stream, rec2Start + 3)
        assertEquals(stream.size, rec2Start + 5 + rec2Len)

        val reassembled = stream.copyOfRange(5, rec2Start) + stream.copyOfRange(rec2Start + 5, stream.size)
        assertArrayEquals(origPayload, reassembled)
    }
}

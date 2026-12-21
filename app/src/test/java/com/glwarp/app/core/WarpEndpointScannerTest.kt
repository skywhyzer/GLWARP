package com.glwarp.app.core

import com.glwarp.app.model.WarpScanMode
import com.glwarp.app.model.WarpScanResult
import kotlinx.coroutines.test.runTest
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import kotlin.random.Random

class WarpEndpointScannerTest {

    @Test
    fun blake2s256MatchesRfc7693Vectors() {
        val emptyHash = WireGuardHandshakeBuilder.blake2s(ByteArray(0), outLen = 32)
        assertEquals(
            "69217a3079908094e11121d042354a7c1f55b6482ca1a51e1b250dfd1ed0eef9",
            emptyHash.toHex()
        )

        val abcHash = WireGuardHandshakeBuilder.blake2s(
            "abc".toByteArray(StandardCharsets.US_ASCII),
            outLen = 32
        )
        assertEquals(
            "508c5e8c327c14e2e1a72ba34eeb452f37458b209ed63a294d999b4c86675982",
            abcHash.toHex()
        )
    }

    @Test
    fun chacha20Poly1305MatchesRfc8439Section282Vector() {
        val key = WarpEndpointScanner.hexToBytes(
            "808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f"
        )
        val nonce = WarpEndpointScanner.hexToBytes("070000004041424344454647")
        val aad = WarpEndpointScanner.hexToBytes("50515253c0c1c2c3c4c5c6c7")
        val plaintext = ("Ladies and Gentlemen of the class of '99: " +
            "If I could offer you only one tip for the future, sunscreen would be it.")
            .toByteArray(StandardCharsets.US_ASCII)

        val expectedCiphertextAndTag = WarpEndpointScanner.hexToBytes(
            "d31a8d34648e60db7b86afbc53ef7ec2a4aded51296e08fea9e2b5a736ee62d6" +
                "3dbea45e8ca9671282fafb69da92728b1a71de0a9e060b2905d6a5b67ecd3b36" +
                "92ddbd7f2d778b8c9803aee328091b58fab324e4fad675945585808b4831d7bc" +
                "3ff4def08e4b7a9de576d26586cec64b6116" +
                "1ae10b594f09e26a7e902ecbd0600691"
        )

        val actual = WireGuardHandshakeBuilder.chacha20Poly1305Encrypt(
            key = key,
            nonce = nonce,
            plaintext = plaintext,
            aad = aad
        )

        assertArrayEquals(expectedCiphertextAndTag, actual)
    }

    @Test
    fun handshakeInitiationPacketHasValidStructure() {
        val staticPair = KeyPair()
        val peerPair = KeyPair()
        val ephPair = KeyPair()
        val senderIndex = 0x12345678
        val fixedTai64n = ByteArray(12) { (it + 1).toByte() }

        val packet = WireGuardHandshakeBuilder.buildHandshakeInitiation(
            staticPrivateKey = staticPair.privateKey.bytes,
            peerPublicKey = peerPair.publicKey.bytes,
            senderIndex = senderIndex,
            ephemeralPrivateKey = ephPair.privateKey.bytes,
            tai64nOverride = fixedTai64n
        )

        assertEquals(WireGuardHandshakeBuilder.HANDSHAKE_INITIATION_SIZE, packet.size)
        assertEquals(0x01.toByte(), packet[0])
        assertEquals(0x00.toByte(), packet[1])
        assertEquals(0x00.toByte(), packet[2])
        assertEquals(0x00.toByte(), packet[3])
        // Little-endian senderIndex 0x12345678 -> 78 56 34 12
        assertEquals(0x78.toByte(), packet[4])
        assertEquals(0x56.toByte(), packet[5])
        assertEquals(0x34.toByte(), packet[6])
        assertEquals(0x12.toByte(), packet[7])
        // Unencrypted ephemeral public key at bytes 8..39
        assertArrayEquals(ephPair.publicKey.bytes, packet.copyOfRange(8, 40))
        // MAC1 non-zero, MAC2 all zeros
        assertTrue(packet.copyOfRange(116, 132).any { it != 0.toByte() })
        assertTrue(packet.copyOfRange(132, 148).all { it == 0.toByte() })
    }

    @Test
    fun matchResponseRecognizesHandshakeResponseAndCookieReply() {
        val senderIdx = 0x0A0B0C0D

        val handshakeResp = ByteArray(WireGuardHandshakeBuilder.HANDSHAKE_RESPONSE_SIZE)
        handshakeResp[0] = 0x02
        handshakeResp[8] = 0x0D
        handshakeResp[9] = 0x0C
        handshakeResp[10] = 0x0B
        handshakeResp[11] = 0x0A
        assertEquals(
            WireGuardHandshakeBuilder.ResponseMatch.HANDSHAKE_RESPONSE,
            WireGuardHandshakeBuilder.matchResponse(handshakeResp, handshakeResp.size, senderIdx)
        )
        assertEquals(
            WireGuardHandshakeBuilder.ResponseMatch.NONE,
            WireGuardHandshakeBuilder.matchResponse(handshakeResp, handshakeResp.size, senderIdx + 1)
        )

        val cookieReply = ByteArray(WireGuardHandshakeBuilder.COOKIE_REPLY_SIZE)
        cookieReply[0] = 0x03
        cookieReply[4] = 0x0D
        cookieReply[5] = 0x0C
        cookieReply[6] = 0x0B
        cookieReply[7] = 0x0A
        assertEquals(
            WireGuardHandshakeBuilder.ResponseMatch.COOKIE_REPLY,
            WireGuardHandshakeBuilder.matchResponse(cookieReply, cookieReply.size, senderIdx)
        )
    }

    @Test
    fun buildCandidatesSeedsValidEndpointsAndDeduplicates() {
        val scanner = WarpEndpointScanner(random = Random(42))
        val candidates = scanner.buildCandidates(
            mode = WarpScanMode.QUICK,
            seedEndpoints = listOf(
                "162.159.192.1:2408",
                "162.159.192.1:2408", // duplicate
                "engage.cloudflareclient.com:2408", // hostname ignored
                "999.1.1.1:2408", // invalid IP ignored
                "188.114.97.5:878"
            )
        )

        assertEquals(WarpScanMode.QUICK.candidateCount, candidates.size)
        assertEquals(candidates.size, candidates.map { it.endpoint }.toSet().size)
        assertEquals("162.159.192.1:2408", candidates[0].endpoint)
        assertEquals("188.114.97.5:878", candidates[1].endpoint)

        assertNotNull(WarpEndpointScanner.parseIpv4Endpoint("188.114.96.10:500"))
        assertNull(WarpEndpointScanner.parseIpv4Endpoint("188.114.96.10:70000"))
        assertNull(WarpEndpointScanner.parseIpv4Endpoint("bad"))
    }

    @Test
    fun scanSortsResultsByLossThenAverageRtt() = runTest {
        val fakeResults = mapOf(
            "162.159.192.1:2408" to WarpScanResult("162.159.192.1:2408", "162.159.192.1", 2408, avgRttMs = 95, minRttMs = 90, lossPercent = 0, responses = 2, probesSent = 2),
            "188.114.96.2:500" to WarpScanResult("188.114.96.2:500", "188.114.96.2", 500, avgRttMs = 30, minRttMs = 28, lossPercent = 50, responses = 1, probesSent = 2),
            "188.114.97.3:878" to WarpScanResult("188.114.97.3:878", "188.114.97.3", 878, avgRttMs = 42, minRttMs = 40, lossPercent = 0, responses = 2, probesSent = 2)
        )

        val scanner = WarpEndpointScanner(
            probeRunner = { candidate, _ -> fakeResults[candidate.endpoint] }
        )
        val candidates = listOf(
            WarpEndpointScanner.Candidate("162.159.192.1", 2408),
            WarpEndpointScanner.Candidate("188.114.96.2", 500),
            WarpEndpointScanner.Candidate("188.114.97.3", 878),
            WarpEndpointScanner.Candidate("162.159.193.9", 4500) // dead
        )
        val dummyKey = KeyPair().privateKey.toBase64()
        var lastScanned = 0
        val sorted = scanner.scan(
            candidates = candidates,
            config = WarpEndpointScanner.ProbeConfig(staticPrivateKeyBase64 = dummyKey),
            concurrency = 4,
            onProgress = { lastScanned = it.scannedCount }
        )

        assertEquals(4, lastScanned)
        assertEquals(3, sorted.size)
        assertEquals("188.114.97.3:878", sorted[0].endpoint)
        assertEquals("162.159.192.1:2408", sorted[1].endpoint)
        assertEquals("188.114.96.2:500", sorted[2].endpoint)
    }

    private fun ByteArray.toHex(): String =
        joinToString(separator = "") { "%02x".format(it.toInt() and 0xFF) }
}

package com.glwarp.app.core

import org.amnezia.awg.crypto.Curve25519
import org.amnezia.awg.crypto.Key
import org.amnezia.awg.crypto.KeyPair
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure-Kotlin WireGuard (`Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s`) Handshake Initiation builder
 * and response validator for active WARP UDP endpoint scanning.
 *
 * Uses [Curve25519] from the `:tunnel` module plus RFC 7693 BLAKE2s and RFC 8439 ChaCha20-Poly1305
 * so it works identically on Android API 26–35 and JVM unit tests without external dependencies.
 */
object WireGuardHandshakeBuilder {

    const val HANDSHAKE_INITIATION_SIZE = 148
    const val HANDSHAKE_RESPONSE_SIZE = 92
    const val COOKIE_REPLY_SIZE = 64

    const val CLOUDFLARE_WARP_PUBLIC_KEY = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="

    private val CONSTRUCTION = "Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s".toByteArray(StandardCharsets.US_ASCII)
    private val IDENTIFIER = "WireGuard v1 zx2c4 Jason@zx2c4.com".toByteArray(StandardCharsets.US_ASCII)
    private val LABEL_MAC1 = "mac1----".toByteArray(StandardCharsets.US_ASCII)

    private val INITIAL_CHAINING_KEY: ByteArray by lazy { blake2s(CONSTRUCTION, outLen = 32) }
    private val INITIAL_HASH: ByteArray by lazy { blake2s(INITIAL_CHAINING_KEY + IDENTIFIER, outLen = 32) }

    private val ZERO_NONCE = ByteArray(12)
    private val secureRandom = SecureRandom()
    private val lastTai64nEpochNanos = AtomicLong(0L)

    enum class ResponseMatch {
        NONE,
        HANDSHAKE_RESPONSE,
        COOKIE_REPLY
    }

    /**
     * Builds a spec-compliant 148-byte WireGuard Handshake Initiation packet.
     */
    fun buildHandshakeInitiation(
        staticPrivateKeyBase64: String,
        peerPublicKeyBase64: String = CLOUDFLARE_WARP_PUBLIC_KEY,
        senderIndex: Int = nextSenderIndex()
    ): ByteArray {
        val staticPriv = Key.fromBase64(staticPrivateKeyBase64).bytes
        val peerPub = Key.fromBase64(peerPublicKeyBase64).bytes
        return buildHandshakeInitiation(
            staticPrivateKey = staticPriv,
            peerPublicKey = peerPub,
            senderIndex = senderIndex
        )
    }

    /**
     * Builds a spec-compliant 148-byte WireGuard Handshake Initiation packet from raw 32-byte keys.
     */
    fun buildHandshakeInitiation(
        staticPrivateKey: ByteArray,
        peerPublicKey: ByteArray,
        senderIndex: Int,
        ephemeralPrivateKey: ByteArray? = null,
        tai64nOverride: ByteArray? = null
    ): ByteArray {
        require(staticPrivateKey.size == 32) { "Static private key must be 32 bytes" }
        require(peerPublicKey.size == 32) { "Peer public key must be 32 bytes" }

        val staticPub = ByteArray(32)
        Curve25519.eval(staticPub, 0, staticPrivateKey, null)

        val ephPriv: ByteArray
        val ephPub: ByteArray
        if (ephemeralPrivateKey != null) {
            require(ephemeralPrivateKey.size == 32) { "Ephemeral private key must be 32 bytes" }
            ephPriv = ephemeralPrivateKey
            ephPub = ByteArray(32)
            Curve25519.eval(ephPub, 0, ephPriv, null)
        } else {
            val pair = KeyPair()
            ephPriv = pair.privateKey.bytes
            ephPub = pair.publicKey.bytes
        }

        // 1. C = Hash(Construction), H = Hash(Hash(C || Identifier) || S_r_pub)
        var c = INITIAL_CHAINING_KEY
        var h = blake2s(INITIAL_HASH + peerPublicKey, outLen = 32)

        // 2. Ephemeral key mix
        c = kdf1(c, ephPub)
        h = blake2s(h + ephPub, outLen = 32)

        // 3. DH(E_i_priv, S_r_pub) -> encrypt S_i_pub
        val dhEs = ByteArray(32)
        Curve25519.eval(dhEs, 0, ephPriv, peerPublicKey)
        val (c1, k1) = kdf2(c, dhEs)
        c = c1
        val encryptedStatic = chacha20Poly1305Encrypt(
            key = k1,
            nonce = ZERO_NONCE,
            plaintext = staticPub,
            aad = h
        )
        h = blake2s(h + encryptedStatic, outLen = 32)

        // 4. DH(S_i_priv, S_r_pub) -> encrypt TAI64N timestamp
        val dhSs = ByteArray(32)
        Curve25519.eval(dhSs, 0, staticPrivateKey, peerPublicKey)
        val (c2, k2) = kdf2(c, dhSs)
        @Suppress("UNUSED_VARIABLE")
        val finalC = c2
        val tai64n = tai64nOverride ?: nextTai64n()
        require(tai64n.size == 12) { "TAI64N timestamp must be 12 bytes" }
        val encryptedTimestamp = chacha20Poly1305Encrypt(
            key = k2,
            nonce = ZERO_NONCE,
            plaintext = tai64n,
            aad = h
        )

        // 5. Assemble 148-byte message
        val msg = ByteArray(HANDSHAKE_INITIATION_SIZE)
        msg[0] = 0x01 // Type = Handshake Initiation
        msg[1] = 0x00
        msg[2] = 0x00
        msg[3] = 0x00
        putIntLE(msg, 4, senderIndex)
        System.arraycopy(ephPub, 0, msg, 8, 32)
        System.arraycopy(encryptedStatic, 0, msg, 40, 48)
        System.arraycopy(encryptedTimestamp, 0, msg, 88, 28)

        // 6. MAC1 = BLAKE2s_128(key = BLAKE2s_256(LABEL_MAC1 || S_r_pub), msg[0..116])
        val mac1Key = blake2s(LABEL_MAC1 + peerPublicKey, outLen = 32)
        val mac1 = blake2s(msg, offset = 0, length = 116, key = mac1Key, outLen = 16)
        System.arraycopy(mac1, 0, msg, 116, 16)
        // MAC2 (132..148) remains all zeros.

        return msg
    }

    /**
     * Checks whether a received UDP datagram is a valid WireGuard Handshake Response (type 2,
     * 92 bytes) or Cookie Reply (type 3, 64 bytes) addressed to [expectedSenderIndex].
     */
    fun matchResponse(
        packet: ByteArray,
        length: Int,
        expectedSenderIndex: Int
    ): ResponseMatch {
        if (length >= HANDSHAKE_RESPONSE_SIZE &&
            packet[0] == 0x02.toByte() &&
            packet[1] == 0x00.toByte() &&
            packet[2] == 0x00.toByte() &&
            packet[3] == 0x00.toByte()
        ) {
            val receiverIndex = getIntLE(packet, 8)
            if (receiverIndex == expectedSenderIndex) {
                return ResponseMatch.HANDSHAKE_RESPONSE
            }
        }
        if (length >= COOKIE_REPLY_SIZE &&
            packet[0] == 0x03.toByte() &&
            packet[1] == 0x00.toByte() &&
            packet[2] == 0x00.toByte() &&
            packet[3] == 0x00.toByte()
        ) {
            val receiverIndex = getIntLE(packet, 4)
            if (receiverIndex == expectedSenderIndex) {
                return ResponseMatch.COOKIE_REPLY
            }
        }
        return ResponseMatch.NONE
    }

    fun nextSenderIndex(): Int {
        var idx = secureRandom.nextInt()
        if (idx == 0) idx = 1
        return idx
    }

    /**
     * Generates a strictly monotonic 12-byte TAI64N timestamp (8-byte BE seconds + 4-byte BE nanos).
     */
    internal fun nextTai64n(): ByteArray {
        val nowMillis = System.currentTimeMillis()
        val nowNanos = nowMillis * 1_000_000L
        var current: Long
        var next: Long
        do {
            current = lastTai64nEpochNanos.get()
            next = if (nowNanos > current) nowNanos else current + 1_000L
        } while (!lastTai64nEpochNanos.compareAndSet(current, next))

        val seconds = (next / 1_000_000_000L) + 0x400000000000000aL
        val nanos = (next % 1_000_000_000L).toInt()
        val out = ByteArray(12)
        for (i in 0 until 8) {
            out[i] = ((seconds ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }
        out[8] = ((nanos ushr 24) and 0xFF).toByte()
        out[9] = ((nanos ushr 16) and 0xFF).toByte()
        out[10] = ((nanos ushr 8) and 0xFF).toByte()
        out[11] = (nanos and 0xFF).toByte()
        return out
    }

    private fun hmacBlake2s(key: ByteArray, input: ByteArray): ByteArray {
        val blockKey = ByteArray(64)
        if (key.size > 64) {
            val hashed = blake2s(key, outLen = 32)
            System.arraycopy(hashed, 0, blockKey, 0, 32)
        } else {
            System.arraycopy(key, 0, blockKey, 0, key.size)
        }
        val ipad = ByteArray(64 + input.size)
        for (i in 0 until 64) {
            ipad[i] = (blockKey[i].toInt() xor 0x36).toByte()
        }
        System.arraycopy(input, 0, ipad, 64, input.size)
        val innerHash = blake2s(ipad, outLen = 32)

        val opad = ByteArray(64 + 32)
        for (i in 0 until 64) {
            opad[i] = (blockKey[i].toInt() xor 0x5c).toByte()
        }
        System.arraycopy(innerHash, 0, opad, 64, 32)
        return blake2s(opad, outLen = 32)
    }

    private fun kdf1(key: ByteArray, input: ByteArray): ByteArray {
        val t0 = hmacBlake2s(key, input)
        return hmacBlake2s(t0, byteArrayOf(0x01))
    }

    private fun kdf2(key: ByteArray, input: ByteArray): Pair<ByteArray, ByteArray> {
        val t0 = hmacBlake2s(key, input)
        val t1 = hmacBlake2s(t0, byteArrayOf(0x01))
        val t2Input = ByteArray(t1.size + 1)
        System.arraycopy(t1, 0, t2Input, 0, t1.size)
        t2Input[t1.size] = 0x02
        val t2 = hmacBlake2s(t0, t2Input)
        return t1 to t2
    }

    // -------------------------------------------------------------------------
    // RFC 7693 BLAKE2s
    // -------------------------------------------------------------------------

    private val BLAKE2S_IV = intArrayOf(
        0x6A09E667, 0xBB67AE85.toInt(), 0x3C6EF372, 0xA54FF53A.toInt(),
        0x510E527F, 0x9B05688C.toInt(), 0x1F83D9AB, 0x5BE0CD19
    )

    private val BLAKE2S_SIGMA = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0)
    )

    internal fun blake2s(
        data: ByteArray,
        offset: Int = 0,
        length: Int = data.size - offset,
        key: ByteArray? = null,
        outLen: Int = 32
    ): ByteArray {
        require(outLen in 1..32) { "BLAKE2s outLen must be 1..32" }
        val keyLen = key?.size ?: 0
        require(keyLen in 0..32) { "BLAKE2s keyLen must be 0..32" }

        val h = BLAKE2S_IV.copyOf()
        h[0] = h[0] xor (0x01010000 or (keyLen shl 8) or outLen)

        val buf = ByteArray(64)
        var bufLen = 0
        var totalBytes = 0L

        fun compress(block: ByteArray, t: Long, isLast: Boolean) {
            val v = IntArray(16)
            val m = IntArray(16)
            for (i in 0 until 8) {
                v[i] = h[i]
                v[i + 8] = BLAKE2S_IV[i]
            }
            v[12] = v[12] xor (t and 0xFFFFFFFFL).toInt()
            v[13] = v[13] xor ((t ushr 32) and 0xFFFFFFFFL).toInt()
            if (isLast) {
                v[14] = v[14].inv()
            }
            for (i in 0 until 16) {
                m[i] = getIntLE(block, i * 4)
            }

            fun g(a: Int, b: Int, c: Int, d: Int, x: Int, y: Int) {
                v[a] = v[a] + v[b] + x
                v[d] = Integer.rotateRight(v[d] xor v[a], 16)
                v[c] = v[c] + v[d]
                v[b] = Integer.rotateRight(v[b] xor v[c], 12)
                v[a] = v[a] + v[b] + y
                v[d] = Integer.rotateRight(v[d] xor v[a], 8)
                v[c] = v[c] + v[d]
                v[b] = Integer.rotateRight(v[b] xor v[c], 7)
            }

            for (r in 0 until 10) {
                val s = BLAKE2S_SIGMA[r]
                g(0, 4, 8, 12, m[s[0]], m[s[1]])
                g(1, 5, 9, 13, m[s[2]], m[s[3]])
                g(2, 6, 10, 14, m[s[4]], m[s[5]])
                g(3, 7, 11, 15, m[s[6]], m[s[7]])
                g(0, 5, 10, 15, m[s[8]], m[s[9]])
                g(1, 6, 11, 12, m[s[10]], m[s[11]])
                g(2, 7, 8, 13, m[s[12]], m[s[13]])
                g(3, 4, 9, 14, m[s[14]], m[s[15]])
            }

            for (i in 0 until 8) {
                h[i] = h[i] xor v[i] xor v[i + 8]
            }
        }

        if (key != null && keyLen > 0) {
            System.arraycopy(key, 0, buf, 0, keyLen)
            bufLen = 64
        }

        var pos = offset
        var remaining = length
        while (remaining > 0) {
            if (bufLen == 64) {
                totalBytes += 64L
                compress(buf, totalBytes, isLast = false)
                bufLen = 0
            }
            val take = minOf(remaining, 64 - bufLen)
            System.arraycopy(data, pos, buf, bufLen, take)
            bufLen += take
            pos += take
            remaining -= take
        }

        totalBytes += bufLen.toLong()
        for (i in bufLen until 64) {
            buf[i] = 0
        }
        compress(buf, totalBytes, isLast = true)

        val out = ByteArray(outLen)
        for (i in 0 until outLen) {
            out[i] = ((h[i / 4] ushr ((i % 4) * 8)) and 0xFF).toByte()
        }
        return out
    }

    // -------------------------------------------------------------------------
    // RFC 8439 ChaCha20-Poly1305 AEAD
    // -------------------------------------------------------------------------

    internal fun chacha20Poly1305Encrypt(
        key: ByteArray,
        nonce: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray
    ): ByteArray {
        require(key.size == 32) { "ChaCha20 key must be 32 bytes" }
        require(nonce.size == 12) { "ChaCha20 nonce must be 12 bytes" }

        // One-time Poly1305 key from counter = 0
        val polyKeyBlock = chacha20Block(key, 0, nonce)
        val polyKey = polyKeyBlock.copyOf(32)

        // Encrypt plaintext starting at counter = 1
        val ciphertext = ByteArray(plaintext.size)
        var counter = 1
        var offset = 0
        while (offset < plaintext.size) {
            val keystream = chacha20Block(key, counter++, nonce)
            val blockLen = minOf(64, plaintext.size - offset)
            for (i in 0 until blockLen) {
                ciphertext[offset + i] = (plaintext[offset + i].toInt() xor keystream[i].toInt()).toByte()
            }
            offset += blockLen
        }

        // Build Poly1305 MAC input: aad || pad16 || ciphertext || pad16 || len(aad)64LE || len(ct)64LE
        val aadPad = (16 - (aad.size % 16)) % 16
        val ctPad = (16 - (ciphertext.size % 16)) % 16
        val macInput = ByteArray(aad.size + aadPad + ciphertext.size + ctPad + 16)
        var p = 0
        System.arraycopy(aad, 0, macInput, p, aad.size)
        p += aad.size + aadPad
        System.arraycopy(ciphertext, 0, macInput, p, ciphertext.size)
        p += ciphertext.size + ctPad
        putLongLE(macInput, p, aad.size.toLong())
        putLongLE(macInput, p + 8, ciphertext.size.toLong())

        val tag = poly1305Mac(polyKey, macInput)
        val out = ByteArray(ciphertext.size + 16)
        System.arraycopy(ciphertext, 0, out, 0, ciphertext.size)
        System.arraycopy(tag, 0, out, ciphertext.size, 16)
        return out
    }

    private fun chacha20Block(key: ByteArray, counter: Int, nonce: ByteArray): ByteArray {
        val state = IntArray(16)
        state[0] = 0x61707865
        state[1] = 0x3320646e
        state[2] = 0x79622d32
        state[3] = 0x6b206574
        for (i in 0 until 8) {
            state[4 + i] = getIntLE(key, i * 4)
        }
        state[12] = counter
        state[13] = getIntLE(nonce, 0)
        state[14] = getIntLE(nonce, 4)
        state[15] = getIntLE(nonce, 8)

        val working = state.copyOf()

        fun quarterRound(a: Int, b: Int, c: Int, d: Int) {
            working[a] += working[b]; working[d] = Integer.rotateLeft(working[d] xor working[a], 16)
            working[c] += working[d]; working[b] = Integer.rotateLeft(working[b] xor working[c], 12)
            working[a] += working[b]; working[d] = Integer.rotateLeft(working[d] xor working[a], 8)
            working[c] += working[d]; working[b] = Integer.rotateLeft(working[b] xor working[c], 7)
        }

        for (i in 0 until 10) {
            quarterRound(0, 4, 8, 12)
            quarterRound(1, 5, 9, 13)
            quarterRound(2, 6, 10, 14)
            quarterRound(3, 7, 11, 15)
            quarterRound(0, 5, 10, 15)
            quarterRound(1, 6, 11, 12)
            quarterRound(2, 7, 8, 13)
            quarterRound(3, 4, 9, 14)
        }

        val out = ByteArray(64)
        for (i in 0 until 16) {
            putIntLE(out, i * 4, working[i] + state[i])
        }
        return out
    }

    /**
     * RFC 8439 Poly1305 using 26-bit limbs (Donna-style), avoiding BigInteger allocations.
     */
    private fun poly1305Mac(key: ByteArray, msg: ByteArray): ByteArray {
        val r0 = (getIntLE(key, 0) and 0x03FFFFFF).toLong()
        val r1 = ((getIntLE(key, 3) ushr 2) and 0x03FFFF03).toLong()
        val r2 = ((getIntLE(key, 6) ushr 4) and 0x03FFC0FF).toLong()
        val r3 = ((getIntLE(key, 9) ushr 6) and 0x03F03FFF).toLong()
        val r4 = ((getIntLE(key, 12) ushr 8) and 0x000FFFFF).toLong()

        val s1 = r1 * 5
        val s2 = r2 * 5
        val s3 = r3 * 5
        val s4 = r4 * 5

        var h0 = 0L
        var h1 = 0L
        var h2 = 0L
        var h3 = 0L
        var h4 = 0L

        val block = ByteArray(16)
        var offset = 0
        while (offset < msg.size) {
            val remaining = msg.size - offset
            val take = minOf(16, remaining)
            System.arraycopy(msg, offset, block, 0, take)
            if (take < 16) {
                block[take] = 0x01
                for (i in take + 1 until 16) block[i] = 0
            }

            val t0 = getIntLE(block, 0).toLong() and 0xFFFFFFFFL
            val t1 = getIntLE(block, 4).toLong() and 0xFFFFFFFFL
            val t2 = getIntLE(block, 8).toLong() and 0xFFFFFFFFL
            val t3 = getIntLE(block, 12).toLong() and 0xFFFFFFFFL

            h0 += t0 and 0x03FFFFFFL
            h1 += ((t0 ushr 26) or (t1 shl 6)) and 0x03FFFFFFL
            h2 += ((t1 ushr 20) or (t2 shl 12)) and 0x03FFFFFFL
            h3 += ((t2 ushr 14) or (t3 shl 18)) and 0x03FFFFFFL
            h4 += (t3 ushr 8) + if (take == 16) (1L shl 24) else 0L

            val d0 = h0 * r0 + h1 * s4 + h2 * s3 + h3 * s2 + h4 * s1
            var d1 = h0 * r1 + h1 * r0 + h2 * s4 + h3 * s3 + h4 * s2
            var d2 = h0 * r2 + h1 * r1 + h2 * r0 + h3 * s4 + h4 * s3
            var d3 = h0 * r3 + h1 * r2 + h2 * r1 + h3 * r0 + h4 * s4
            var d4 = h0 * r4 + h1 * r3 + h2 * r2 + h3 * r1 + h4 * r0

            var c = d0 ushr 26; h0 = d0 and 0x03FFFFFFL
            d1 += c; c = d1 ushr 26; h1 = d1 and 0x03FFFFFFL
            d2 += c; c = d2 ushr 26; h2 = d2 and 0x03FFFFFFL
            d3 += c; c = d3 ushr 26; h3 = d3 and 0x03FFFFFFL
            d4 += c; c = d4 ushr 26; h4 = d4 and 0x03FFFFFFL
            h0 += c * 5; c = h0 ushr 26; h0 = h0 and 0x03FFFFFFL
            h1 += c

            offset += 16
        }

        // Final carry
        var c = h1 ushr 26; h1 = h1 and 0x03FFFFFFL
        h2 += c; c = h2 ushr 26; h2 = h2 and 0x03FFFFFFL
        h3 += c; c = h3 ushr 26; h3 = h3 and 0x03FFFFFFL
        h4 += c; c = h4 ushr 26; h4 = h4 and 0x03FFFFFFL
        h0 += c * 5; c = h0 ushr 26; h0 = h0 and 0x03FFFFFFL
        h1 += c

        // Compute h - p = h + 5 - 2^130
        var g0 = h0 + 5; c = g0 ushr 26; g0 = g0 and 0x03FFFFFFL
        var g1 = h1 + c; c = g1 ushr 26; g1 = g1 and 0x03FFFFFFL
        var g2 = h2 + c; c = g2 ushr 26; g2 = g2 and 0x03FFFFFFL
        var g3 = h3 + c; c = g3 ushr 26; g3 = g3 and 0x03FFFFFFL
        val g4 = h4 + c - (1L shl 26)

        val mask = (g4 ushr 63) - 1L
        g0 = g0 and mask; g1 = g1 and mask; g2 = g2 and mask; g3 = g3 and mask
        val g4Masked = g4 and mask
        val nmask = mask.inv()
        h0 = (h0 and nmask) or g0
        h1 = (h1 and nmask) or g1
        h2 = (h2 and nmask) or g2
        h3 = (h3 and nmask) or g3
        h4 = (h4 and nmask) or g4Masked

        // Convert 26-bit limbs back to 32-bit words and add s (key[16..32])
        var f0 = ((h0) or (h1 shl 26)) and 0xFFFFFFFFL
        var f1 = ((h1 ushr 6) or (h2 shl 20)) and 0xFFFFFFFFL
        var f2 = ((h2 ushr 12) or (h3 shl 14)) and 0xFFFFFFFFL
        var f3 = ((h3 ushr 18) or (h4 shl 8)) and 0xFFFFFFFFL

        f0 += getIntLE(key, 16).toLong() and 0xFFFFFFFFL
        f1 += (getIntLE(key, 20).toLong() and 0xFFFFFFFFL) + (f0 ushr 32)
        f2 += (getIntLE(key, 24).toLong() and 0xFFFFFFFFL) + (f1 ushr 32)
        f3 += (getIntLE(key, 28).toLong() and 0xFFFFFFFFL) + (f2 ushr 32)

        val tag = ByteArray(16)
        putIntLE(tag, 0, f0.toInt())
        putIntLE(tag, 4, f1.toInt())
        putIntLE(tag, 8, f2.toInt())
        putIntLE(tag, 12, f3.toInt())
        return tag
    }

    private fun getIntLE(src: ByteArray, offset: Int): Int {
        return (src[offset].toInt() and 0xFF) or
            ((src[offset + 1].toInt() and 0xFF) shl 8) or
            ((src[offset + 2].toInt() and 0xFF) shl 16) or
            ((src[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun putIntLE(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun putLongLE(dst: ByteArray, offset: Int, value: Long) {
        putIntLE(dst, offset, (value and 0xFFFFFFFFL).toInt())
        putIntLE(dst, offset + 4, ((value ushr 32) and 0xFFFFFFFFL).toInt())
    }
}

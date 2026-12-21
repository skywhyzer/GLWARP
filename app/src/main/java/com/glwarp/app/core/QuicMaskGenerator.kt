package com.glwarp.app.core

import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Kotlin port of `quic.js` that synthesizes a QUIC v1 Initial packet carrying a TLS ClientHello
 * with an obfuscated SNI extension for AmneziaWG / Xray protocol masking (`I1`).
 */
object QuicMaskGenerator {

    private val INITIAL_SALT = byteArrayOf(
        0x38, 0x76, 0x2c, 0xf7.toByte(), 0xf5.toByte(), 0x59, 0x34, 0xb3.toByte(),
        0x4d, 0x17, 0x9a.toByte(), 0xe6.toByte(), 0xa4.toByte(), 0xc8.toByte(), 0x0c, 0xad.toByte(),
        0xcc.toByte(), 0xbb.toByte(), 0x7f, 0x0a
    )

    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    private val secureRandom = SecureRandom()

    const val DEFAULT_DCID_LENGTH = 8

    /**
     * Default QUIC Initial packet padding target in bytes (RFC 9000 §14.1).
     * Passes AwgConfigValidator at MTU=1280 for both IPv4 (+28) and IPv6 (+48).
     */
    const val DEFAULT_PAD_TO = 1200

    internal data class QuicLengths(
        val total: Int,
        val header: Int,
        val padding: Int
    )

    /**
     * Generates a full AmneziaWG `I1` line (`I1 = <b 0x...>`) with a QUIC Initial packet
     * containing the specified [sni] domain.
     */
    fun generateI1Line(
        sni: String,
        level: Int = 3,
        padTo: Int = DEFAULT_PAD_TO
    ): String = "I1 = <b 0x${generateRawHex(sni, level, padTo = padTo)}>"

    /**
     * Generates an AmneziaWG/Clash `<b 0x...>` tag with a QUIC Initial packet
     * containing the specified [sni] domain.
     */
    fun generateI1Tag(
        sni: String,
        level: Int = 3,
        padTo: Int = DEFAULT_PAD_TO
    ): String = "<b 0x${generateRawHex(sni, level, padTo = padTo)}>"

    /**
     * Generates the raw lowercase hex representation of a QUIC v1 Initial packet for [sni].
     *
     * @param sni Server Name Indication domain to embed in the TLS ClientHello.
     * @param level Frame slicing preset (0..4); default is 3 matching the web generator.
     * @param dcid Optional destination connection ID; defaults to [DEFAULT_DCID_LENGTH] random bytes.
     * @param randomBytes Optional 32-byte TLS ClientHello random; defaults to 32 secure random bytes.
     * @param padTo Target minimum packet size in bytes (RFC 9000 §14.1); defaults to [DEFAULT_PAD_TO].
     */
    fun generateRawHex(
        sni: String,
        level: Int = 3,
        dcid: ByteArray? = null,
        randomBytes: ByteArray? = null,
        padTo: Int = DEFAULT_PAD_TO
    ): String {
        val effectiveDcid = dcid ?: ByteArray(DEFAULT_DCID_LENGTH).also { secureRandom.nextBytes(it) }
        val effectivePadTo = padTo.coerceAtLeast(0)
        val scid = ByteArray(0)
        val token = ByteArray(0)
        val pkn = byteArrayOf(0x00)
        val clientHello = quicTlsClientHelloSniOnly(sni, randomBytes)
        val (payload, cutSettings) = quicTlsClientHelloToFrames(clientHello, level)
        val packet = quicInitial(effectiveDcid, scid, token, pkn, payload, effectivePadTo)
        quicFixCutSettings(cutSettings, packet.size, pkn.size, payload.size)
        return quicToHex(packet)
    }

    /**
     * Caps the QUIC Initial target size so the resulting `I1` packet stays strictly below [mtu]
     * after outer IP/UDP overhead (with a 2-byte margin for strict `< MTU` and varint length checks).
     */
    fun safePadToForMtu(
        mtu: Int,
        ipv6Enabled: Boolean = false,
        desiredPadTo: Int = DEFAULT_PAD_TO
    ): Int {
        val overhead = if (ipv6Enabled) {
            AwgConfigValidator.IPV6_OVERHEAD_BYTES
        } else {
            AwgConfigValidator.IPV4_OVERHEAD_BYTES
        }
        val maxPayload = (mtu - overhead - 2).coerceAtLeast(0)
        return minOf(desiredPadTo.coerceAtLeast(0), maxPayload)
    }

    /**
     * Computes a safe QUIC Initial target size for an existing WireGuard/AmneziaWG config text
     * by reading its `MTU` and detecting whether IPv6 routing or endpoints are present.
     */
    fun safePadToForConfig(
        configContent: String,
        desiredPadTo: Int = DEFAULT_PAD_TO
    ): Int {
        val mtu = CONFIG_MTU_REGEX.find(configContent)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: AwgConfigValidator.DEFAULT_MTU
        val hasIpv6 = configContent.contains("::/") ||
            CONFIG_IPV6_ADDR_REGEX.containsMatchIn(configContent)
        return safePadToForMtu(mtu = mtu, ipv6Enabled = hasIpv6, desiredPadTo = desiredPadTo)
    }

    private val CONFIG_MTU_REGEX = Regex("(?im)^\\s*MTU\\s*=\\s*(\\d+)")
    private val CONFIG_IPV6_ADDR_REGEX = Regex("(?im)^\\s*(?:Address|Endpoint)\\s*=.*:.*:")

    internal fun quicStr8(data: String?): ByteArray {
        if (data.isNullOrEmpty()) return ByteArray(1)
        return quicStr8(data.toByteArray(StandardCharsets.UTF_8))
    }

    internal fun quicStr8(data: ByteArray?): ByteArray {
        if (data == null || data.isEmpty()) return ByteArray(1)
        val result = ByteArray(data.size + 1)
        result[0] = (data.size and 0xFF).toByte()
        System.arraycopy(data, 0, result, 1, data.size)
        return result
    }

    internal fun quicStr16(data: String?): ByteArray {
        if (data.isNullOrEmpty()) return ByteArray(2)
        return quicStr16(data.toByteArray(StandardCharsets.UTF_8))
    }

    internal fun quicStr16(data: ByteArray?): ByteArray {
        if (data == null || data.isEmpty()) return ByteArray(2)
        val len = data.size
        val result = ByteArray(len + 2)
        result[0] = ((len ushr 8) and 0xFF).toByte()
        result[1] = (len and 0xFF).toByte()
        System.arraycopy(data, 0, result, 2, len)
        return result
    }

    internal fun quicVarint(x: Long): ByteArray {
        return when {
            x < 0x40L -> byteArrayOf((x and 0xFFL).toByte())
            x < 0x4000L -> byteArrayOf(
                (((x ushr 8) and 0x3FL) or 0x40L).toByte(),
                (x and 0xFFL).toByte()
            )
            x < 0x40000000L -> byteArrayOf(
                (((x ushr 24) and 0x3FL) or 0x80L).toByte(),
                ((x ushr 16) and 0xFFL).toByte(),
                ((x ushr 8) and 0xFFL).toByte(),
                (x and 0xFFL).toByte()
            )
            else -> byteArrayOf(
                (((x ushr 56) and 0x3FL) or 0xC0L).toByte(),
                ((x ushr 48) and 0xFFL).toByte(),
                ((x ushr 40) and 0xFFL).toByte(),
                ((x ushr 32) and 0xFFL).toByte(),
                ((x ushr 24) and 0xFFL).toByte(),
                ((x ushr 16) and 0xFFL).toByte(),
                ((x ushr 8) and 0xFFL).toByte(),
                (x and 0xFFL).toByte()
            )
        }
    }

    internal fun quicVarintLength(x: Long): Int = when {
        x < 0x40L -> 1
        x < 0x4000L -> 2
        x < 0x40000000L -> 4
        else -> 8
    }

    internal fun quicToHex(buffer: ByteArray): String {
        val out = CharArray(buffer.size * 2)
        for (i in buffer.indices) {
            val v = buffer[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    internal fun quicConcatBuffers(
        buffers: List<ByteArray>,
        allocateBefore: Int = 0,
        allocateAfter: Int = 0
    ): ByteArray {
        var totalLength = allocateBefore + allocateAfter
        for (buffer in buffers) {
            totalLength += buffer.size
        }
        val result = ByteArray(totalLength)
        var offset = allocateBefore
        for (buffer in buffers) {
            System.arraycopy(buffer, 0, result, offset, buffer.size)
            offset += buffer.size
        }
        return result
    }

    internal fun quicXorBuffer(
        dst: ByteArray,
        src: ByteArray,
        dstOffset: Int,
        srcOffset: Int,
        length: Int
    ) {
        for (i in 0 until length) {
            val d = dst[dstOffset + i].toInt() and 0xFF
            val s = src[srcOffset + i].toInt() and 0xFF
            dst[dstOffset + i] = (d xor s).toByte()
        }
    }

    internal fun quicHmac(key: ByteArray, buffer: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(buffer)
    }

    internal fun quicDeriveSecret(
        key: ByteArray,
        length: Int,
        label: String,
        context: String = ""
    ): ByteArray {
        val dataBuffer = quicConcatBuffers(
            listOf(
                quicStr8("tls13 $label"),
                quicStr8(context),
                byteArrayOf(0x01)
            ),
            allocateBefore = 2
        )
        dataBuffer[0] = ((length ushr 8) and 0xFF).toByte()
        dataBuffer[1] = (length and 0xFF).toByte()
        val hmac = quicHmac(key, dataBuffer)
        return hmac.copyOfRange(0, length)
    }

    internal fun quicEncryptPayload(
        key: ByteArray,
        payload: ByteArray,
        iv: ByteArray,
        aad: ByteArray
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(payload)
    }

    internal fun quicDeriveHpMask(key: ByteArray, sample: ByteArray): ByteArray {
        // Single-block AES-ECB matches WebCrypto AES-CBC with zero IV on a 16-byte sample.
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(sample)
    }

    internal fun quicMeasureLengths(
        dcidLength: Int,
        scidLength: Int,
        tokenLength: Int,
        pknLength: Int,
        payloadLength: Int,
        padto: Int = 0
    ): QuicLengths {
        val baseHeaderLength = 7 + dcidLength + scidLength + quicVarintLength(tokenLength.toLong()) + tokenLength + pknLength
        val tagLength = 16
        var paddingLength = 0

        fun getLengthByteSize(): Int =
            quicVarintLength((pknLength + payloadLength + paddingLength + tagLength).toLong())

        fun getOverallLength(): Int =
            baseHeaderLength + getLengthByteSize() + payloadLength + paddingLength + tagLength

        var overallLength = getOverallLength()
        if (overallLength < padto) {
            paddingLength = padto - overallLength
            while (paddingLength > 0 && getOverallLength() > padto) {
                paddingLength--
            }
            if (getOverallLength() < padto) {
                paddingLength++
            }
            overallLength = getOverallLength()
        }
        if (pknLength + payloadLength + paddingLength + tagLength < 20) {
            paddingLength = 20 - pknLength - payloadLength - tagLength
            overallLength = getOverallLength()
        }
        val headerLength = baseHeaderLength + getLengthByteSize()
        return QuicLengths(
            total = overallLength,
            header = headerLength,
            padding = paddingLength
        )
    }

    internal fun quicInitial(
        dcid: ByteArray,
        scid: ByteArray,
        token: ByteArray,
        pkn: ByteArray,
        payload: ByteArray,
        padto: Int = 0
    ): ByteArray {
        val lengths = quicMeasureLengths(
            dcid.size,
            scid.size,
            token.size,
            pkn.size,
            payload.size,
            padto
        )
        val header = quicConcatBuffers(
            listOf(
                byteArrayOf((0xC0 or (pkn.size - 1)).toByte(), 0x00, 0x00, 0x00, 0x01),
                quicStr8(dcid),
                quicStr8(scid),
                quicConcatBuffers(listOf(quicVarint(token.size.toLong()), token)),
                quicVarint((pkn.size + payload.size + lengths.padding + 16).toLong()),
                pkn
            )
        )
        val initSecret = quicHmac(INITIAL_SALT, dcid)
        val clientSecret = quicDeriveSecret(initSecret, 32, "client in")
        val quicKey = quicDeriveSecret(clientSecret, 16, "quic key")
        val quicIv = quicDeriveSecret(clientSecret, 12, "quic iv")
        val quicHp = quicDeriveSecret(clientSecret, 16, "quic hp")

        quicXorBuffer(quicIv, pkn, 12 - pkn.size, 0, pkn.size)

        val paddedPayload = quicConcatBuffers(listOf(payload), allocateAfter = lengths.padding)
        val encryptedPayload = quicEncryptPayload(quicKey, paddedPayload, quicIv, header)

        val sample = encryptedPayload.copyOfRange(4 - pkn.size, 20 - pkn.size)
        val mask = quicDeriveHpMask(quicHp, sample)
        mask[0] = (mask[0].toInt() and 0x0F).toByte()
        quicXorBuffer(header, mask, 0, 0, 1)
        quicXorBuffer(header, mask, header.size - pkn.size, 1, pkn.size)

        return quicConcatBuffers(listOf(header, encryptedPayload))
    }

    internal fun quicCryptoFrame(data: ByteArray, offset: Int = 0): ByteArray {
        return quicConcatBuffers(
            listOf(
                byteArrayOf(0x06),
                quicVarint(offset.toLong()),
                quicVarint(data.size.toLong()),
                data
            )
        )
    }

    internal fun quicTlsExt(code: Int, content: ByteArray): ByteArray {
        val length = content.size
        val result = quicConcatBuffers(listOf(content), allocateBefore = 4)
        result[0] = ((code ushr 8) and 0xFF).toByte()
        result[1] = (code and 0xFF).toByte()
        result[2] = ((length ushr 8) and 0xFF).toByte()
        result[3] = (length and 0xFF).toByte()
        return result
    }

    internal fun quicTlsExtSni(sni: String): ByteArray {
        val sniBuffer = quicStr16(sni)
        val extBuffer = quicConcatBuffers(listOf(sniBuffer), allocateBefore = 3)
        val listLen = sniBuffer.size + 1
        extBuffer[0] = ((listLen ushr 8) and 0xFF).toByte()
        extBuffer[1] = (listLen and 0xFF).toByte()
        extBuffer[2] = 0x00
        return quicTlsExt(0, extBuffer)
    }

    internal fun quicTlsClientHelloSniOnly(
        sni: String,
        predefinedRandom: ByteArray? = null
    ): ByteArray {
        val randomBytes = if (predefinedRandom != null) {
            predefinedRandom.copyOf(32)
        } else {
            ByteArray(32).also { secureRandom.nextBytes(it) }
        }
        val payload = quicConcatBuffers(
            listOf(
                byteArrayOf(0x03, 0x03),
                randomBytes,
                byteArrayOf(0x00, 0x00, 0x00, 0x00),
                quicStr16(quicTlsExtSni(sni))
            ),
            allocateBefore = 4
        )
        val bodyLength = payload.size - 4
        payload[0] = 0x01
        payload[1] = ((bodyLength ushr 16) and 0xFF).toByte()
        payload[2] = ((bodyLength ushr 8) and 0xFF).toByte()
        payload[3] = (bodyLength and 0xFF).toByte()
        return payload
    }

    internal fun quicTlsClientHelloToFrames(
        clientHello: ByteArray,
        level: Int = 0
    ): Pair<ByteArray, IntArray> {
        if (level == 0) {
            val payload = quicCryptoFrame(clientHello)
            val dataOffset = payload.size - clientHello.size
            val cutSettings = intArrayOf(dataOffset + 6, 32, clientHello.size - 38, 16)
            return payload to cutSettings
        }

        data class CutPreset(
            val p1s: Int,
            val p1e: Int,
            val p2s: Int,
            val p2e: Int,
            val dropTail: Int,
            val skipZeroes: Boolean
        )

        val preset = when (level) {
            1 -> CutPreset(38, Int.MAX_VALUE, 0, 38, 32, false)
            2 -> CutPreset(38, Int.MAX_VALUE, 0, 38, 37, false)
            3 -> CutPreset(0, 1, 38, Int.MAX_VALUE, 0, false)
            4 -> CutPreset(0, 1, 38, Int.MAX_VALUE, 0, true)
            else -> throw IllegalArgumentException("Unsupported QUIC slice level: $level")
        }

        var p2s = preset.p2s
        if (preset.skipZeroes) {
            while (p2s < clientHello.size && (clientHello[p2s].toInt() and 0xFF) == 0) {
                p2s++
            }
        }
        val p1End = minOf(preset.p1e, clientHello.size)
        val p2End = minOf(preset.p2e, clientHello.size)
        val payload = quicConcatBuffers(
            listOf(
                quicCryptoFrame(clientHello.copyOfRange(preset.p1s, p1End), preset.p1s),
                quicCryptoFrame(clientHello.copyOfRange(p2s, p2End), p2s)
            )
        )
        val cutSettings = intArrayOf(payload.size - preset.dropTail, 16 + preset.dropTail)
        return payload to cutSettings
    }

    internal fun quicFixCutSettings(
        cutSettings: IntArray,
        packetLength: Int,
        pknLength: Int,
        payloadLength: Int
    ) {
        if (cutSettings[0] < 20 - pknLength) {
            val toAdd = 20 - pknLength - cutSettings[0]
            cutSettings[0] += toAdd
            cutSettings[1] -= toAdd
        }
        cutSettings[0] += packetLength - payloadLength - 16
    }

    private val I1_HEX_TAG_REGEX = Regex("<b\\s+0x([0-9a-fA-F]+)>", RegexOption.IGNORE_CASE)
    private val I1_LINE_REGEX = Regex("(?im)^\\s*I1\\s*=\\s*([^\\r\\n]+)")
    private val SNI_DOMAIN_REGEX = Regex("^[a-zA-Z0-9.-]+$")

    /**
     * Extracts and decrypts the TLS SNI domain from an AmneziaWG `I1` line or `<b 0x...>` QUIC
     * Initial tag, returning `null` if the payload is not a valid QUIC v1 Initial packet.
     */
    fun extractSniFromI1(i1Text: String): String? = runCatching {
        val hex = I1_HEX_TAG_REGEX.find(i1Text)?.groupValues?.getOrNull(1) ?: return@runCatching null
        if (hex.length % 2 != 0 || hex.length < 72) return@runCatching null

        val data = ByteArray(hex.length / 2) { i ->
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return@runCatching null
            ((hi shl 4) or lo).toByte()
        }

        // Long header + Initial packet type (0xC0 mask) and QUIC v1 version (0x00000001).
        if (data.size < 36) return@runCatching null
        if ((data[0].toInt() and 0xC0) != 0xC0) return@runCatching null
        if (data[1] != 0.toByte() || data[2] != 0.toByte() || data[3] != 0.toByte() || data[4] != 1.toByte()) {
            return@runCatching null
        }

        val dcidLen = data[5].toInt() and 0xFF
        var off = 6
        if (off + dcidLen >= data.size) return@runCatching null
        val dcid = data.copyOfRange(off, off + dcidLen)
        off += dcidLen

        if (off >= data.size) return@runCatching null
        val scidLen = data[off].toInt() and 0xFF
        off += 1 + scidLen
        if (off >= data.size) return@runCatching null

        val tokLen = readQuicVarint(data, off) ?: return@runCatching null
        off += tokLen.second + tokLen.first
        if (off >= data.size) return@runCatching null

        val lenVarint = readQuicVarint(data, off) ?: return@runCatching null
        off += lenVarint.second

        val pknOff = off
        if (pknOff + 20 > data.size) return@runCatching null

        val initSecret = quicHmac(INITIAL_SALT, dcid)
        val clientSecret = quicDeriveSecret(initSecret, 32, "client in")
        val quicKey = quicDeriveSecret(clientSecret, 16, "quic key")
        val quicIv = quicDeriveSecret(clientSecret, 12, "quic iv")
        val quicHp = quicDeriveSecret(clientSecret, 16, "quic hp")

        val sample = data.copyOfRange(pknOff + 4, pknOff + 20)
        val mask = quicDeriveHpMask(quicHp, sample)
        data[0] = (data[0].toInt() xor (mask[0].toInt() and 0x0F)).toByte()
        val pknLen = (data[0].toInt() and 0x03) + 1
        val packetEnd = pknOff + lenVarint.first
        if (pknLen !in 1..4 || lenVarint.first < pknLen + 16 || packetEnd > data.size) return@runCatching null

        for (i in 0 until pknLen) {
            data[pknOff + i] = (data[pknOff + i].toInt() xor (mask[1 + i].toInt() and 0xFF)).toByte()
        }

        val pkn = data.copyOfRange(pknOff, pknOff + pknLen)
        quicXorBuffer(quicIv, pkn, 12 - pknLen, 0, pknLen)

        val aad = data.copyOfRange(0, pknOff + pknLen)
        val ciphertext = data.copyOfRange(pknOff + pknLen, packetEnd)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(quicKey, "AES"), GCMParameterSpec(128, quicIv))
        cipher.updateAAD(aad)
        val plaintext = cipher.doFinal(ciphertext)

        extractSniFromDecryptedFrames(plaintext)
    }.getOrNull()

    /**
     * Finds the `I1` line in [configContent] and decrypts its embedded QUIC SNI domain, if present.
     */
    fun extractSniFromConfig(configContent: String): String? {
        val match = I1_LINE_REGEX.find(configContent) ?: return null
        return extractSniFromI1(match.groupValues[1])
    }

    private fun readQuicVarint(data: ByteArray, offset: Int): Pair<Int, Int>? {
        if (offset >= data.size) return null
        val first = data[offset].toInt() and 0xFF
        val len = 1 shl (first ushr 6)
        if (offset + len > data.size) return null
        var value = (first and 0x3F).toLong()
        for (i in 1 until len) {
            value = (value shl 8) or (data[offset + i].toInt() and 0xFF).toLong()
        }
        if (value > Int.MAX_VALUE) return null
        return value.toInt() to len
    }

    private fun extractSniFromDecryptedFrames(plaintext: ByteArray): String? {
        if (plaintext.size < 10) return null
        for (i in 0..(plaintext.size - 10)) {
            if (plaintext[i] != 0.toByte() || plaintext[i + 1] != 0.toByte()) continue
            val extLen = ((plaintext[i + 2].toInt() and 0xFF) shl 8) or (plaintext[i + 3].toInt() and 0xFF)
            val listLen = ((plaintext[i + 4].toInt() and 0xFF) shl 8) or (plaintext[i + 5].toInt() and 0xFF)
            if (extLen < 5 || listLen != extLen - 2) continue
            if (plaintext[i + 6] != 0.toByte()) continue
            val nameLen = ((plaintext[i + 7].toInt() and 0xFF) shl 8) or (plaintext[i + 8].toInt() and 0xFF)
            if (nameLen !in 3..253 || nameLen != listLen - 3) continue
            if (i + 9 + nameLen > plaintext.size) continue
            val candidate = String(plaintext, i + 9, nameLen, StandardCharsets.US_ASCII)
            if (candidate.contains('.') &&
                !candidate.startsWith('.') &&
                !candidate.endsWith('.') &&
                SNI_DOMAIN_REGEX.matches(candidate)
            ) {
                return candidate
            }
        }
        return null
    }
}

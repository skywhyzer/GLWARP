package com.glwarp.app.core

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale
import java.util.zip.CRC32
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Generates standards-compliant dynamic `I1` protocol masks (AmneziaWG `<b 0x...>`) from scratch:
 * - STUN Binding Request (RFC 5389 / RFC 8445) with HMAC-SHA1 `MESSAGE-INTEGRITY` and CRC-32 `FINGERPRINT`.
 * - DNS Query (RFC 1035 / RFC 6891) with EDNS0 OPT record (UDP payload 1232).
 * - Dynamic SIP `OPTIONS` request (RFC 3261) with randomized identifiers and safe neutral domains.
 */
object ProtocolMaskGenerator {

    private const val STUN_BINDING_REQUEST = 0x0001
    internal const val STUN_MAGIC_COOKIE = 0x2112A442
    internal const val STUN_FINGERPRINT_XOR = 0x5354554E
    internal const val STUN_ATTR_USERNAME = 0x0006
    internal const val STUN_ATTR_MESSAGE_INTEGRITY = 0x0008
    internal const val STUN_ATTR_PRIORITY = 0x0024
    internal const val STUN_ATTR_FINGERPRINT = 0x8028
    internal const val STUN_ATTR_ICE_CONTROLLING = 0x802A
    private const val STUN_HEADER_SIZE = 20

    internal const val DNS_FLAGS_RD_AD = 0x0120
    internal const val DNS_QTYPE_A = 1
    internal const val DNS_QTYPE_HTTPS = 65
    private const val DNS_QCLASS_IN = 1
    internal const val DNS_EDNS0_TYPE_OPT = 0x0029
    internal const val DNS_EDNS0_UDP_SIZE = 1232

    private const val ALPHA_NUM = "abcdefghijklmnopqrstuvwxyz0123456789"
    private const val HEX_LOWER = "0123456789abcdef"

    internal val SIP_DOMAINS = listOf(
        "sip.local",
        "pbx.lan",
        "voip.corp.local",
        "ims.home.arpa",
        "voice.office.lan"
    )

    internal val SIP_USER_AGENTS = listOf(
        "LinphoneAndroid/5.2.0",
        "PJSUA v2.14",
        "MicroSIP/3.21.3",
        "CSipSimple",
        "Zoiper 5.5.14",
        "Baresip v3.11.0"
    )

    private val secureRandom = SecureRandom()

    // region STUN Binding Request (RFC 5389 / 8445)

    /**
     * Generates a full AmneziaWG `I1` line (`I1 = <b 0x...>`) carrying a STUN Binding Request.
     */
    fun generateStunI1Line(random: SecureRandom = secureRandom): String =
        "I1 = ${generateStunI1Tag(random)}"

    /**
     * Generates an AmneziaWG `<b 0x...>` tag carrying a STUN Binding Request.
     */
    fun generateStunI1Tag(random: SecureRandom = secureRandom): String =
        "<b 0x${toHex(generateStunBytes(random))}>"

    /**
     * Builds a valid RFC 5389 / 8445 STUN Binding Request containing `USERNAME`,
     * `ICE-CONTROLLING`, `PRIORITY`, `MESSAGE-INTEGRITY` (HMAC-SHA1), and `FINGERPRINT`
     * (CRC-32 xor `0x5354554E`).
     */
    fun generateStunBytes(
        random: SecureRandom = secureRandom,
        localUfrag: String = randomToken(random, 4, ALPHA_NUM),
        remoteUfrag: String = randomToken(random, 4, ALPHA_NUM),
        icePwd: String = randomToken(random, 22, ALPHA_NUM)
    ): ByteArray {
        val transactionId = ByteArray(12).also { random.nextBytes(it) }
        val iceControlling = ByteArray(8).also { random.nextBytes(it) }
        val priority = ((110 shl 24) or (random.nextInt(0x10000) shl 8) or 255)

        val usernameBytes = "$remoteUfrag:$localUfrag".toByteArray(StandardCharsets.UTF_8)
        val attrs = ByteArrayOutputStream()
        writeStunAttribute(attrs, STUN_ATTR_USERNAME, usernameBytes)
        writeStunAttribute(attrs, STUN_ATTR_ICE_CONTROLLING, iceControlling)
        writeStunAttribute(attrs, STUN_ATTR_PRIORITY, u32Bytes(priority))
        val baseAttrsBytes = attrs.toByteArray()

        // Length covering base attributes + MESSAGE-INTEGRITY TLV (4 header + 20 HMAC)
        val lengthForIntegrity = baseAttrsBytes.size + 24
        val integrityInput = ByteArrayOutputStream(STUN_HEADER_SIZE + baseAttrsBytes.size)
        writeU16(integrityInput, STUN_BINDING_REQUEST)
        writeU16(integrityInput, lengthForIntegrity)
        writeU32(integrityInput, STUN_MAGIC_COOKIE)
        integrityInput.write(transactionId)
        integrityInput.write(baseAttrsBytes)

        val hmac = computeHmacSha1(
            key = icePwd.toByteArray(StandardCharsets.UTF_8),
            data = integrityInput.toByteArray()
        )

        val withIntegrity = ByteArrayOutputStream(baseAttrsBytes.size + 24)
        withIntegrity.write(baseAttrsBytes)
        writeStunAttribute(withIntegrity, STUN_ATTR_MESSAGE_INTEGRITY, hmac)
        val withIntegrityBytes = withIntegrity.toByteArray()

        // Length covering all attributes including FINGERPRINT TLV (4 header + 4 value)
        val lengthForFingerprint = withIntegrityBytes.size + 8
        val packetBeforeFp = ByteArrayOutputStream(STUN_HEADER_SIZE + withIntegrityBytes.size)
        writeU16(packetBeforeFp, STUN_BINDING_REQUEST)
        writeU16(packetBeforeFp, lengthForFingerprint)
        writeU32(packetBeforeFp, STUN_MAGIC_COOKIE)
        packetBeforeFp.write(transactionId)
        packetBeforeFp.write(withIntegrityBytes)
        val beforeFpBytes = packetBeforeFp.toByteArray()

        val crc32 = CRC32().apply { update(beforeFpBytes) }.value.toInt()
        val fingerprint = crc32 xor STUN_FINGERPRINT_XOR

        val finalPacket = ByteArrayOutputStream(beforeFpBytes.size + 8)
        finalPacket.write(beforeFpBytes)
        writeStunAttribute(finalPacket, STUN_ATTR_FINGERPRINT, u32Bytes(fingerprint))
        return finalPacket.toByteArray()
    }

    /**
     * Exposes HMAC-SHA1 computation for tests verifying STUN `MESSAGE-INTEGRITY` with a known
     * password.
     */
    internal fun computeHmacSha1(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key, "HmacSHA1"))
        return mac.doFinal(data)
    }

    private fun writeStunAttribute(out: ByteArrayOutputStream, type: Int, value: ByteArray) {
        writeU16(out, type)
        writeU16(out, value.size)
        out.write(value)
        val pad = (4 - (value.size % 4)) % 4
        repeat(pad) { out.write(0) }
    }

    // endregion

    // region DNS Query (RFC 1035 / 6891)

    /**
     * Generates a full AmneziaWG `I1` line (`I1 = <b 0x...>`) carrying a DNS query for [domain].
     */
    fun generateDnsI1Line(
        domain: String? = null,
        qtype: Int? = null,
        random: SecureRandom = secureRandom
    ): String = "I1 = ${generateDnsI1Tag(domain, qtype, random)}"

    /**
     * Generates an AmneziaWG `<b 0x...>` tag carrying a DNS query for [domain].
     */
    fun generateDnsI1Tag(
        domain: String? = null,
        qtype: Int? = null,
        random: SecureRandom = secureRandom
    ): String = "<b 0x${toHex(generateDnsBytes(domain, qtype, random))}>"

    /**
     * Builds a valid RFC 1035 / RFC 6891 DNS query packet with RD+AD flags (`0x0120`), QTYPE `A`
     * (1) or `HTTPS` (65), and an EDNS0 OPT additional record advertising 1232-byte UDP payloads.
     */
    fun generateDnsBytes(
        domain: String? = null,
        qtype: Int? = null,
        random: SecureRandom = secureRandom
    ): ByteArray {
        val pool = ConfigGenerator.neutralRuDomains
        val selectedDomain = domain?.trim()?.takeIf { it.isNotEmpty() }
            ?: pool[random.nextInt(pool.size)]
        val effectiveQtype = qtype ?: if (random.nextBoolean()) DNS_QTYPE_A else DNS_QTYPE_HTTPS
        val txId = random.nextInt(0x10000)

        val out = ByteArrayOutputStream(96)
        // Header (12 bytes)
        writeU16(out, txId)
        writeU16(out, DNS_FLAGS_RD_AD)
        writeU16(out, 1) // QDCOUNT
        writeU16(out, 0) // ANCOUNT
        writeU16(out, 0) // NSCOUNT
        writeU16(out, 1) // ARCOUNT (EDNS0 OPT)

        // Question section
        val labels = selectedDomain.trim('.').lowercase(Locale.US).split('.')
        for (label in labels) {
            if (label.isEmpty()) continue
            val bytes = label.toByteArray(StandardCharsets.US_ASCII)
            val safeLen = bytes.size.coerceAtMost(63)
            out.write(safeLen)
            out.write(bytes, 0, safeLen)
        }
        out.write(0x00) // root terminator
        writeU16(out, effectiveQtype)
        writeU16(out, DNS_QCLASS_IN)

        // Additional section: EDNS0 OPT record (RFC 6891)
        out.write(0x00) // NAME: root
        writeU16(out, DNS_EDNS0_TYPE_OPT) // TYPE: OPT (41)
        writeU16(out, DNS_EDNS0_UDP_SIZE) // CLASS: requestor's UDP payload size (1232)
        writeU32(out, 0) // TTL: extended RCODE + version + DO/Z flags = 0
        writeU16(out, 0) // RDLENGTH = 0

        return out.toByteArray()
    }

    // endregion

    // region Dynamic SIP OPTIONS (RFC 3261)

    /**
     * Generates a full AmneziaWG `I1` line (`I1 = <b 0x...>`) carrying a dynamic SIP `OPTIONS`
     * request.
     */
    fun generateSipI1Line(random: SecureRandom = secureRandom): String =
        "I1 = ${generateSipI1Tag(random)}"

    /**
     * Generates an AmneziaWG `<b 0x...>` tag carrying a dynamic SIP `OPTIONS` request.
     */
    fun generateSipI1Tag(random: SecureRandom = secureRandom): String =
        "<b 0x${toHex(generateSipBytes(random))}>"

    /**
     * Builds a dynamic RFC 3261 SIP `OPTIONS` request with randomized user, branch, tag, Call-ID,
     * CSeq, RFC 1918 private IP + ephemeral port, and safe neutral domain.
     */
    fun generateSipBytes(random: SecureRandom = secureRandom): ByteArray {
        val domain = SIP_DOMAINS[random.nextInt(SIP_DOMAINS.size)]
        val user = "u${randomToken(random, 6, ALPHA_NUM)}"
        val branch = "z9hG4bK${randomToken(random, 10, HEX_LOWER)}"
        val tag = randomToken(random, 8, HEX_LOWER)
        val callId = "${randomToken(random, 12, HEX_LOWER)}@$domain"
        val cseq = 1 + random.nextInt(99_999)
        val localIp = when (random.nextInt(3)) {
            0 -> "10.${random.nextInt(256)}.${random.nextInt(256)}.${1 + random.nextInt(254)}"
            1 -> "172.${16 + random.nextInt(16)}.${random.nextInt(256)}.${1 + random.nextInt(254)}"
            else -> "192.168.${random.nextInt(256)}.${1 + random.nextInt(254)}"
        }
        val localPort = 10_000 + random.nextInt(50_000)
        val userAgent = SIP_USER_AGENTS[random.nextInt(SIP_USER_AGENTS.size)]

        val request = buildString {
            append("OPTIONS sip:$domain SIP/2.0\r\n")
            append("Via: SIP/2.0/UDP $localIp:$localPort;branch=$branch;rport\r\n")
            append("Max-Forwards: 70\r\n")
            append("To: <sip:$domain>\r\n")
            append("From: <sip:$user@$domain>;tag=$tag\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq OPTIONS\r\n")
            append("Contact: <sip:$user@$localIp:$localPort>\r\n")
            append("Accept: application/sdp\r\n")
            append("User-Agent: $userAgent\r\n")
            append("Content-Length: 0\r\n")
            append("\r\n")
        }
        return request.toByteArray(StandardCharsets.US_ASCII)
    }

    // endregion

    private fun randomToken(random: SecureRandom, length: Int, alphabet: String): String {
        val chars = CharArray(length)
        for (i in 0 until length) {
            chars[i] = alphabet[random.nextInt(alphabet.length)]
        }
        return String(chars)
    }

    private fun writeU16(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeU32(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun u32Bytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    internal fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_LOWER[v ushr 4]
            out[i * 2 + 1] = HEX_LOWER[v and 0x0F]
        }
        return String(out)
    }
}

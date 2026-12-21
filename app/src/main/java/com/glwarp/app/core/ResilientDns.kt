package com.glwarp.app.core

import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * [Dns] implementation resilient to DNS spoofing / blocking:
 * - Resolves IP literals directly without network queries.
 * - Filters out spoofing bogons (`0.0.0.0`, `127.x.x.x`, `::`, `::1`) for non-local hostnames.
 * - Uses RFC 8484 wireformat (`application/dns-message`) POST queries against multiple DoH
 *   endpoints (`1.1.1.1`, `8.8.8.8`, `9.9.9.9`) with TTL caching.
 * - Supports both system-first (default) and DoH-first ([asDohPreferred]) resolution orders.
 */
class ResilientDns(
    private val systemDns: Dns = Dns.SYSTEM,
    private val dohEndpoints: List<String> = DEFAULT_DOH_ENDPOINTS,
    private val dohClient: OkHttpClient = defaultDohClient(),
    private val preferDoh: Boolean = false,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val cache: ConcurrentHashMap<String, CacheEntry> = ConcurrentHashMap()
) : Dns {

    data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMillis: Long
    )

    internal data class DnsARecord(
        val address: InetAddress,
        val ttlSeconds: Long
    )

    /**
     * Returns a [ResilientDns] instance sharing configuration and cache with this one,
     * but querying DoH before falling back to system DNS.
     */
    fun asDohPreferred(): ResilientDns = ResilientDns(
        systemDns = systemDns,
        dohEndpoints = dohEndpoints,
        dohClient = dohClient,
        preferDoh = true,
        clock = clock,
        cache = cache
    )

    /** Clears all cached DoH answers. */
    fun clearCache() {
        cache.clear()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val trimmed = hostname.trim()
        if (trimmed.isEmpty()) {
            throw UnknownHostException("Empty hostname")
        }

        parseIpLiteral(trimmed)?.let { return listOf(it) }

        if (preferDoh) {
            val dohResult = resolveDoh(trimmed)
            if (dohResult.isNotEmpty()) return dohResult

            val systemResult = runCatching { resolveSystem(trimmed) }.getOrNull().orEmpty()
            if (systemResult.isNotEmpty()) return systemResult
        } else {
            val systemResult = runCatching { resolveSystem(trimmed) }.getOrNull().orEmpty()
            if (systemResult.isNotEmpty()) return systemResult

            val dohResult = resolveDoh(trimmed)
            if (dohResult.isNotEmpty()) return dohResult
        }

        throw UnknownHostException("Unable to resolve $trimmed")
    }

    private fun resolveSystem(hostname: String): List<InetAddress> {
        val raw = systemDns.lookup(hostname)
        val sorted = raw.sortedBy { it is Inet6Address }
        return if (isLocalHostname(hostname)) {
            sorted
        } else {
            sorted.filterNot(::isSpoofedAddress)
        }
    }

    private fun resolveDoh(hostname: String): List<InetAddress> {
        val cacheKey = hostname.lowercase(Locale.US)
        val now = clock()
        cache[cacheKey]?.let { entry ->
            if (entry.expiresAtMillis > now && entry.addresses.isNotEmpty()) {
                return entry.addresses
            }
            cache.remove(cacheKey, entry)
        }

        for (endpoint in dohEndpoints) {
            val records = queryDohEndpoint(endpoint, hostname)
            val validRecords = records.filterNot { isSpoofedAddress(it.address) }
            if (validRecords.isNotEmpty()) {
                val addresses = validRecords.map {
                    InetAddress.getByAddress(hostname, it.address.address)
                }
                val minTtlSeconds = validRecords.minOf { it.ttlSeconds }
                val ttlMs = (minTtlSeconds.coerceAtMost(MAX_CACHE_TTL_MS / 1000L) * 1000L)
                    .coerceIn(MIN_CACHE_TTL_MS, MAX_CACHE_TTL_MS)
                cache[cacheKey] = CacheEntry(
                    addresses = addresses,
                    expiresAtMillis = clock() + ttlMs
                )
                return addresses
            }
        }
        return emptyList()
    }

    private fun queryDohEndpoint(endpoint: String, hostname: String): List<DnsARecord> {
        val txId = randomTxId()
        val queryBytes = try {
            buildDnsAQuery(hostname, txId)
        } catch (_: Exception) {
            return emptyList()
        }

        val request = Request.Builder()
            .url(endpoint)
            .header("Content-Type", DNS_MESSAGE_MEDIA_TYPE_VALUE)
            .header("Accept", DNS_MESSAGE_MEDIA_TYPE_VALUE)
            .post(queryBytes.toRequestBody(DNS_MESSAGE_MEDIA_TYPE))
            .build()

        return try {
            dohClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.bytes() ?: return emptyList()
                parseDnsAResponse(body, expectedTxId = txId)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseIpLiteral(value: String): InetAddress? {
        if (IPV4_LITERAL_REGEX.matches(value)) {
            val parts = value.split('.')
            val bytes = ByteArray(4)
            for (i in 0..3) {
                val octet = parts[i].toIntOrNull() ?: return null
                if (octet !in 0..255) return null
                bytes[i] = octet.toByte()
            }
            return runCatching { InetAddress.getByAddress(bytes) }.getOrNull()
        }

        val unbracketed = if (value.startsWith('[') && value.endsWith(']') && value.length > 2) {
            value.substring(1, value.length - 1)
        } else {
            value
        }
        if (unbracketed.contains(':') && IPV6_ALLOWED_CHARS_REGEX.matches(unbracketed)) {
            return runCatching { InetAddress.getByName(unbracketed) }.getOrNull()
        }
        return null
    }

    private fun isLocalHostname(hostname: String): Boolean {
        val lower = hostname.lowercase(Locale.US).trimEnd('.')
        return lower == "localhost" ||
            lower.endsWith(".localhost") ||
            lower.endsWith(".local") ||
            lower.endsWith(".lan")
    }

    private fun isSpoofedAddress(address: InetAddress): Boolean =
        address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.address.all { it == 0.toByte() }

    companion object {
        val DEFAULT_DOH_ENDPOINTS = listOf(
            "https://1.1.1.1/dns-query",
            "https://8.8.8.8/dns-query",
            "https://9.9.9.9/dns-query"
        )

        internal const val MIN_CACHE_TTL_MS = 30_000L
        internal const val MAX_CACHE_TTL_MS = 300_000L

        private const val DNS_MESSAGE_MEDIA_TYPE_VALUE = "application/dns-message"
        private val DNS_MESSAGE_MEDIA_TYPE = DNS_MESSAGE_MEDIA_TYPE_VALUE.toMediaType()
        private const val DNS_HEADER_SIZE = 12
        private const val DNS_FLAGS_RD = 0x0100
        private const val DNS_FLAG_QR = 0x8000
        private const val DNS_MASK_RCODE = 0x000F
        private const val DNS_TYPE_A = 1
        private const val DNS_CLASS_IN = 1
        private const val MAX_LABEL_LENGTH = 63
        private const val MAX_NAME_STEPS = 128

        private val IPV4_LITERAL_REGEX = Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$")
        private val IPV6_ALLOWED_CHARS_REGEX = Regex("^[0-9a-fA-F:.%]+$")
        private val txRandom = SecureRandom()

        private fun randomTxId(): Int = txRandom.nextInt(0x10000)

        /**
         * Builds a dedicated OkHttpClient for DoH requests.
         * Explicitly uses [Dns.SYSTEM] (never [ResilientDns]) to avoid recursion,
         * and wraps sockets with [TlsSplitSocketFactory].
         */
        fun defaultDohClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(Dns.SYSTEM)
            .socketFactory(TlsSplitSocketFactory())
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        /**
         * Encodes an RFC 1035 / RFC 8484 DNS A-record query packet.
         */
        internal fun buildDnsAQuery(hostname: String, txId: Int = randomTxId()): ByteArray {
            val normalized = hostname.trim().trimEnd('.')
            require(normalized.isNotEmpty()) { "Hostname must not be blank" }

            val labels = normalized.split('.')
            val encodedLabels = ArrayList<ByteArray>(labels.size)
            var qnameLength = 1 // trailing 0x00
            for (label in labels) {
                val bytes = label.toByteArray(Charsets.US_ASCII)
                require(bytes.isNotEmpty() && bytes.size <= MAX_LABEL_LENGTH) {
                    "Invalid DNS label length for '$hostname'"
                }
                encodedLabels += bytes
                qnameLength += 1 + bytes.size
            }

            val packet = ByteArray(DNS_HEADER_SIZE + qnameLength + 4)
            writeU16(packet, 0, txId and 0xFFFF)
            writeU16(packet, 2, DNS_FLAGS_RD)
            writeU16(packet, 4, 1) // QDCOUNT
            writeU16(packet, 6, 0) // ANCOUNT
            writeU16(packet, 8, 0) // NSCOUNT
            writeU16(packet, 10, 0) // ARCOUNT

            var offset = DNS_HEADER_SIZE
            for (labelBytes in encodedLabels) {
                packet[offset++] = labelBytes.size.toByte()
                System.arraycopy(labelBytes, 0, packet, offset, labelBytes.size)
                offset += labelBytes.size
            }
            packet[offset++] = 0 // end of QNAME
            writeU16(packet, offset, DNS_TYPE_A)
            offset += 2
            writeU16(packet, offset, DNS_CLASS_IN)

            return packet
        }

        /**
         * Parses A records from an RFC 1035 / RFC 8484 DNS response packet.
         * Safely handles DNS name compression pointers (`0xC0`) and malformed/truncated packets.
         */
        internal fun parseDnsAResponse(
            packet: ByteArray,
            expectedTxId: Int? = null
        ): List<DnsARecord> {
            if (packet.size < DNS_HEADER_SIZE) return emptyList()

            val txId = readU16(packet, 0)
            if (expectedTxId != null && txId != (expectedTxId and 0xFFFF)) {
                return emptyList()
            }

            val flags = readU16(packet, 2)
            val isResponse = (flags and DNS_FLAG_QR) != 0
            val rcode = flags and DNS_MASK_RCODE
            if (!isResponse || rcode != 0) return emptyList()

            val qdCount = readU16(packet, 4)
            val anCount = readU16(packet, 6)
            var offset = DNS_HEADER_SIZE

            // Skip Question section
            repeat(qdCount) {
                offset = skipDnsName(packet, offset) ?: return emptyList()
                if (offset + 4 > packet.size) return emptyList()
                offset += 4 // QTYPE + QCLASS
            }

            // Read Answer section
            val records = mutableListOf<DnsARecord>()
            repeat(anCount) {
                offset = skipDnsName(packet, offset) ?: return emptyList()
                if (offset + 10 > packet.size) return emptyList()

                val type = readU16(packet, offset)
                val rrClass = readU16(packet, offset + 2)
                val ttlSeconds = readU32(packet, offset + 4)
                val rdLength = readU16(packet, offset + 8)
                offset += 10

                if (offset + rdLength > packet.size) return emptyList()

                if (type == DNS_TYPE_A && rrClass == DNS_CLASS_IN && rdLength == 4) {
                    val ipv4Bytes = packet.copyOfRange(offset, offset + 4)
                    val addr = runCatching { InetAddress.getByAddress(ipv4Bytes) }.getOrNull()
                    if (addr != null) {
                        records += DnsARecord(address = addr, ttlSeconds = ttlSeconds)
                    }
                }
                offset += rdLength
            }

            return records
        }

        private fun skipDnsName(packet: ByteArray, startOffset: Int): Int? {
            var offset = startOffset
            var steps = 0
            while (offset < packet.size && steps < MAX_NAME_STEPS) {
                steps++
                val len = packet[offset].toInt() and 0xFF
                if (len == 0) {
                    return offset + 1
                }
                if ((len and 0xC0) == 0xC0) {
                    if (offset + 1 >= packet.size) return null
                    val pointerTarget = ((len and 0x3F) shl 8) or (packet[offset + 1].toInt() and 0xFF)
                    if (pointerTarget >= packet.size) return null
                    return offset + 2
                }
                if ((len and 0xC0) != 0) {
                    return null
                }
                val next = offset + 1 + len
                if (next > packet.size) return null
                offset = next
            }
            return null
        }

        private fun readU16(data: ByteArray, offset: Int): Int =
            ((data[offset].toInt() and 0xFF) shl 8) or
                (data[offset + 1].toInt() and 0xFF)

        private fun readU32(data: ByteArray, offset: Int): Long =
            ((data[offset].toLong() and 0xFFL) shl 24) or
                ((data[offset + 1].toLong() and 0xFFL) shl 16) or
                ((data[offset + 2].toLong() and 0xFFL) shl 8) or
                (data[offset + 3].toLong() and 0xFFL)

        private fun writeU16(data: ByteArray, offset: Int, value: Int) {
            data[offset] = ((value ushr 8) and 0xFF).toByte()
            data[offset + 1] = (value and 0xFF).toByte()
        }
    }
}

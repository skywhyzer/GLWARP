package com.glwarp.app.core

import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

class ResilientDnsTest {

    private fun dnsResponseBytes(
        txId: Int,
        answers: List<Pair<ByteArray, Long>>,
        rcode: Int = 0,
        useCompression: Boolean = true,
        qname: String = "api.cloudflareclient.com"
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeU16(v: Int) {
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        fun writeU32(v: Long) {
            out.write(((v ushr 24) and 0xFF).toInt())
            out.write(((v ushr 16) and 0xFF).toInt())
            out.write(((v ushr 8) and 0xFF).toInt())
            out.write((v and 0xFF).toInt())
        }
        fun writeName(name: String) {
            for (label in name.split('.')) {
                val b = label.toByteArray(Charsets.US_ASCII)
                out.write(b.size)
                out.write(b)
            }
            out.write(0)
        }

        val flags = 0x8180 or (rcode and 0x000F)
        writeU16(txId)
        writeU16(flags)
        writeU16(1) // QDCOUNT
        writeU16(answers.size) // ANCOUNT
        writeU16(0) // NSCOUNT
        writeU16(0) // ARCOUNT

        writeName(qname)
        writeU16(1) // QTYPE A
        writeU16(1) // QCLASS IN

        for ((ipv4, ttl) in answers) {
            if (useCompression) {
                writeU16(0xC00C) // pointer to question name at offset 12
            } else {
                writeName(qname)
            }
            writeU16(1) // TYPE A
            writeU16(1) // CLASS IN
            writeU32(ttl)
            writeU16(4) // RDLENGTH
            out.write(ipv4)
        }
        return out.toByteArray()
    }

    private fun readTxId(query: ByteArray): Int =
        ((query[0].toInt() and 0xFF) shl 8) or (query[1].toInt() and 0xFF)

    private fun dnsHttpResponse(request: okhttp3.Request, body: ByteArray, code: Int = 200): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/dns-message".toMediaType()))
            .build()

    private fun buildDohOkClient(
        handler: (okhttp3.Request, ByteArray) -> Response
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val req = chain.request()
            val buf = Buffer()
            req.body?.writeTo(buf)
            handler(req, buf.readByteArray())
        }
        .build()

    @Test
    fun `defaultDohClient uses system DNS to prevent recursion`() {
        val dohClient = ResilientDns.defaultDohClient()
        assertEquals(Dns.SYSTEM, dohClient.dns)
        assertFalse(dohClient.dns is ResilientDns)
    }

    @Test
    fun `RFC 8484 encode and decode supports compression and multiple A records`() {
        val query = ResilientDns.buildDnsAQuery("api.cloudflareclient.com", txId = 0x1234)
        assertEquals(0x1234, readTxId(query))
        assertEquals(0x01, query[2].toInt() and 0xFF)
        assertEquals(0x00, query[3].toInt() and 0xFF)
        assertEquals(1, query[5].toInt() and 0xFF) // QDCOUNT = 1

        val packet = dnsResponseBytes(
            txId = 0x1234,
            answers = listOf(
                byteArrayOf(104.toByte(), 16, 132.toByte(), 229.toByte()) to 120L,
                byteArrayOf(104.toByte(), 16, 133.toByte(), 229.toByte()) to 60L
            ),
            useCompression = true
        )

        val records = ResilientDns.parseDnsAResponse(packet, expectedTxId = 0x1234)
        assertEquals(2, records.size)
        assertEquals("104.16.132.229", records[0].address.hostAddress)
        assertEquals(120L, records[0].ttlSeconds)
        assertEquals("104.16.133.229", records[1].address.hostAddress)
        assertEquals(60L, records[1].ttlSeconds)

        // Mismatched txId returns empty
        assertTrue(ResilientDns.parseDnsAResponse(packet, expectedTxId = 0x9999).isEmpty())
    }

    @Test
    fun `parseDnsAResponse rejects non-zero RCODE and truncated packets`() {
        val nxDomain = dnsResponseBytes(
            txId = 0x42,
            answers = listOf(byteArrayOf(1, 2, 3, 4) to 60L),
            rcode = 3
        )
        assertTrue(ResilientDns.parseDnsAResponse(nxDomain, expectedTxId = 0x42).isEmpty())

        val valid = dnsResponseBytes(
            txId = 0x42,
            answers = listOf(byteArrayOf(1, 2, 3, 4) to 60L)
        )
        assertTrue(ResilientDns.parseDnsAResponse(valid.copyOf(5), expectedTxId = 0x42).isEmpty())
        assertTrue(ResilientDns.parseDnsAResponse(valid.copyOf(valid.size - 2), expectedTxId = 0x42).isEmpty())
        assertTrue(ResilientDns.parseDnsAResponse(ByteArray(0)).isEmpty())
    }

    @Test
    fun `successful system DNS sorts IPv4 before IPv6 and skips DoH`() {
        var dohCalls = 0
        val ipv6 = InetAddress.getByName("2606:4700::6810:84e5")
        val ipv4 = InetAddress.getByName("104.16.132.229")

        val dns = ResilientDns(
            systemDns = Dns { listOf(ipv6, ipv4) },
            dohClient = buildDohOkClient { req, _ ->
                dohCalls++
                dnsHttpResponse(req, ByteArray(0), 500)
            }
        )

        val result = dns.lookup("api.cloudflareclient.com")
        assertEquals(listOf(ipv4, ipv6), result)
        assertEquals(0, dohCalls)
    }

    @Test
    fun `UnknownHostException from system DNS falls back to 1_1_1_1 DoH`() {
        val queriedUrls = mutableListOf<String>()
        val dns = ResilientDns(
            systemDns = Dns { throw UnknownHostException("blocked") },
            dohClient = buildDohOkClient { req, query ->
                queriedUrls += req.url.toString()
                assertEquals("POST", req.method)
                assertEquals("application/dns-message", req.header("Content-Type"))
                assertEquals("application/dns-message", req.header("Accept"))
                val packet = dnsResponseBytes(
                    txId = readTxId(query),
                    answers = listOf(byteArrayOf(104.toByte(), 16, 132.toByte(), 229.toByte()) to 90L)
                )
                dnsHttpResponse(req, packet)
            }
        )

        val result = dns.lookup("api.cloudflareclient.com")
        assertEquals(listOf("https://1.1.1.1/dns-query"), queriedUrls)
        assertEquals(listOf("104.16.132.229"), result.map { it.hostAddress })
        assertEquals("api.cloudflareclient.com", result.first().hostName)
    }

    @Test
    fun `empty response or bogon addresses from system DNS trigger DoH fallback`() {
        val bogonCases = listOf(
            emptyList(),
            listOf(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))),
            listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        )

        for (systemResult in bogonCases) {
            var dohCalls = 0
            val dns = ResilientDns(
                systemDns = Dns { systemResult },
                dohClient = buildDohOkClient { req, query ->
                    dohCalls++
                    val packet = dnsResponseBytes(
                        txId = readTxId(query),
                        answers = listOf(byteArrayOf(172.toByte(), 67, 1, 2) to 60L)
                    )
                    dnsHttpResponse(req, packet)
                }
            )

            val resolved = dns.lookup("warp-api.cfd")
            assertEquals(1, dohCalls)
            assertEquals(listOf("172.67.1.2"), resolved.map { it.hostAddress })
        }
    }

    @Test
    fun `DoH endpoint failures cascade from 1_1_1_1 to 8_8_8_8 to 9_9_9_9`() {
        val visited = mutableListOf<String>()
        val dns = ResilientDns(
            systemDns = Dns { throw UnknownHostException("no system dns") },
            dohClient = buildDohOkClient { req, query ->
                val url = req.url.toString()
                visited += url
                when (url) {
                    "https://1.1.1.1/dns-query" -> throw IOException("1.1.1.1 blocked")
                    "https://8.8.8.8/dns-query" -> dnsHttpResponse(req, ByteArray(0), 503)
                    "https://9.9.9.9/dns-query" -> {
                        val packet = dnsResponseBytes(
                            txId = readTxId(query),
                            answers = listOf(byteArrayOf(140.toByte(), 82, 121, 6) to 60L)
                        )
                        dnsHttpResponse(req, packet)
                    }
                    else -> error("Unexpected endpoint: $url")
                }
            }
        )

        val resolved = dns.lookup("api.github.com")
        assertEquals(
            listOf(
                "https://1.1.1.1/dns-query",
                "https://8.8.8.8/dns-query",
                "https://9.9.9.9/dns-query"
            ),
            visited
        )
        assertEquals(listOf("140.82.121.6"), resolved.map { it.hostAddress })
    }

    @Test
    fun `asDohPreferred queries DoH first caches by TTL and expires when clock advances`() {
        var now = 1_000_000L
        var systemCalls = 0
        var dohCalls = 0

        val baseDns = ResilientDns(
            systemDns = Dns {
                systemCalls++
                listOf(InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 2, 1)))
            },
            dohClient = buildDohOkClient { req, query ->
                dohCalls++
                val lastOctet = dohCalls.toByte()
                val packet = dnsResponseBytes(
                    txId = readTxId(query),
                    answers = listOf(byteArrayOf(104.toByte(), 16, 10, lastOctet) to 60L)
                )
                dnsHttpResponse(req, packet)
            },
            clock = { now }
        )

        val dohFirst = baseDns.asDohPreferred()

        // First call hits DoH (not system DNS)
        val first = dohFirst.lookup("warp-api.cfd")
        assertEquals(listOf("104.16.10.1"), first.map { it.hostAddress })
        assertEquals(1, dohCalls)
        assertEquals(0, systemCalls)

        // Within 60s TTL -> served from cache
        now += 59_999L
        val cached = dohFirst.lookup("WARP-API.CFD")
        assertEquals(listOf("104.16.10.1"), cached.map { it.hostAddress })
        assertEquals(1, dohCalls)
        assertEquals(0, systemCalls)

        // At TTL boundary -> cache expired, queries DoH again
        now += 1L
        val refreshed = dohFirst.lookup("warp-api.cfd")
        assertEquals(listOf("104.16.10.2"), refreshed.map { it.hostAddress })
        assertEquals(2, dohCalls)
        assertEquals(0, systemCalls)

        // clearCache forces fresh lookup immediately
        dohFirst.clearCache()
        val afterClear = dohFirst.lookup("warp-api.cfd")
        assertEquals(listOf("104.16.10.3"), afterClear.map { it.hostAddress })
        assertEquals(3, dohCalls)
    }

    @Test
    fun `IP literals bypass both system DNS and DoH`() {
        var systemCalls = 0
        var dohCalls = 0

        val dns = ResilientDns(
            systemDns = Dns {
                systemCalls++
                throw UnknownHostException("should not be called")
            },
            dohClient = buildDohOkClient { req, _ ->
                dohCalls++
                dnsHttpResponse(req, ByteArray(0), 500)
            }
        )

        assertEquals(listOf("1.1.1.1"), dns.lookup("1.1.1.1").map { it.hostAddress })
        assertEquals(listOf("8.8.8.8"), dns.lookup("8.8.8.8").map { it.hostAddress })
        assertEquals(0, systemCalls)
        assertEquals(0, dohCalls)
    }

    @Test
    fun `throws UnknownHostException when both system DNS and all DoH endpoints fail`() {
        val dns = ResilientDns(
            systemDns = Dns { throw UnknownHostException("system failed") },
            dohClient = buildDohOkClient { _, _ -> throw IOException("doh failed") }
        )

        try {
            dns.lookup("unreachable.example")
            fail("Expected UnknownHostException")
        } catch (e: UnknownHostException) {
            assertTrue(e.message.orEmpty().contains("unreachable.example"))
        }
    }
}

package com.glwarp.app.core

import com.glwarp.app.model.SelfHostedServerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.EOFException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class ServerApiClientTest {

    @Test
    fun `parseStatusJson parses full payload with string load_average and boolean flags`() {
        val json = """
            {
              "server": {
                "external_ip": "203.0.113.42",
                "listen_port": 51820,
                "hopping_range": "20000-25000",
                "awg_version": "3.1.20261116",
                "uptime_seconds": 93600,
                "load_average": "0.12, 0.34, 0.56",
                "nginx_status": "active",
                "awg_status": "active",
                "blocklist_status": "ok"
              },
              "traffic": {
                "rx_bytes": 1073741824,
                "tx_bytes": 2147483648,
                "rx_today": 10485760,
                "tx_today": 20971520,
                "rx_month": 536870912,
                "tx_month": 268435456
              },
              "peers": [
                {
                  "id": "peer-1",
                  "public_key_prefix": "AbCd1234",
                  "name": "Phone",
                  "allowed_ips": "10.66.66.2/32",
                  "latest_handshake_epoch_sec": 1730000000,
                  "rx_bytes": 123456,
                  "tx_bytes": 654321,
                  "active": true
                },
                {
                  "id": "peer-2",
                  "public_key_prefix": "EfGh5678",
                  "name": "Laptop",
                  "allowed_ips": "10.66.66.3/32",
                  "latest_handshake_epoch_sec": 0,
                  "rx_bytes": 0,
                  "tx_bytes": 0,
                  "active": false
                }
              ],
              "awg": {
                "jc": 6,
                "jmin": 20,
                "jmax": 70,
                "s1": 24,
                "s2": 42,
                "s3": 18,
                "s4": 16,
                "h1": "111",
                "h2": "222",
                "h3": "333",
                "h4": "444",
                "disable_cookies": true,
                "content_padding_addition": "16-64",
                "mtu": 1320,
                "random_trailers": true
              }
            }
        """.trimIndent()

        val snapshot = ServerApiClient.parseStatusJson(json, fetchedAtMillis = 1_700_000_000_000L)

        assertEquals(1_700_000_000_000L, snapshot.fetchedAtMillis)
        assertEquals("203.0.113.42", snapshot.server.externalIp)
        assertEquals(51820, snapshot.server.listenPort)
        assertEquals("20000-25000", snapshot.server.hoppingRange)
        assertEquals("3.1.20261116", snapshot.server.awgVersion)
        assertEquals(93600L, snapshot.server.uptimeSeconds)
        assertEquals("0.12, 0.34, 0.56", snapshot.server.loadAverage)
        assertEquals("active", snapshot.server.nginxStatus)
        assertEquals("active", snapshot.server.awgStatus)
        assertEquals("ok", snapshot.server.blocklistStatus)

        assertEquals(1073741824L, snapshot.traffic.rxBytes)
        assertEquals(2147483648L, snapshot.traffic.txBytes)
        assertEquals(10485760L, snapshot.traffic.rxToday)
        assertEquals(20971520L, snapshot.traffic.txToday)
        assertEquals(536870912L, snapshot.traffic.rxMonth)
        assertEquals(268435456L, snapshot.traffic.txMonth)

        assertEquals(2, snapshot.totalPeerCount)
        assertEquals(1, snapshot.activePeerCount)
        assertEquals("peer-1", snapshot.peers[0].id)
        assertEquals("AbCd1234", snapshot.peers[0].publicKeyPrefix)
        assertEquals("Phone", snapshot.peers[0].name)
        assertEquals("10.66.66.2/32", snapshot.peers[0].allowedIps)
        assertEquals(1730000000L, snapshot.peers[0].latestHandshakeEpochSec)
        assertEquals(123456L, snapshot.peers[0].rxBytes)
        assertEquals(654321L, snapshot.peers[0].txBytes)
        assertTrue(snapshot.peers[0].active)
        assertFalse(snapshot.peers[1].active)

        assertEquals(6, snapshot.awg.jc)
        assertEquals(20, snapshot.awg.jmin)
        assertEquals(70, snapshot.awg.jmax)
        assertEquals(24, snapshot.awg.s1)
        assertEquals(42, snapshot.awg.s2)
        assertEquals(18, snapshot.awg.s3)
        assertEquals(16, snapshot.awg.s4)
        assertEquals("111", snapshot.awg.h1)
        assertEquals("222", snapshot.awg.h2)
        assertEquals("333", snapshot.awg.h3)
        assertEquals("444", snapshot.awg.h4)
        assertTrue(snapshot.awg.disableCookies)
        assertEquals("16-64", snapshot.awg.contentPaddingAddition)
        assertEquals(1320, snapshot.awg.mtu)
        assertTrue(snapshot.awg.randomTrailers)
    }

    @Test
    fun `parseStatusJson handles JSONArray load_average int flags and missing optional fields`() {
        val json = """
            {
              "server": {
                "external_ip": "198.51.100.5",
                "load_average": [0.1, 0.25, 0.5]
              },
              "awg": {
                "disable_cookies": 1,
                "random_trailers": 0
              }
            }
        """.trimIndent()

        val snapshot = ServerApiClient.parseStatusJson(json, fetchedAtMillis = 42L)

        assertEquals("198.51.100.5", snapshot.server.externalIp)
        assertEquals(443, snapshot.server.listenPort)
        assertEquals("", snapshot.server.hoppingRange)
        assertEquals("0.1, 0.25, 0.5", snapshot.server.loadAverage)
        assertEquals("unknown", snapshot.server.nginxStatus)
        assertEquals("unknown", snapshot.server.awgStatus)
        assertEquals("unknown", snapshot.server.blocklistStatus)

        assertEquals(0L, snapshot.traffic.rxBytes)
        assertEquals(0L, snapshot.traffic.txMonth)
        assertTrue(snapshot.peers.isEmpty())

        assertTrue(snapshot.awg.disableCookies)
        assertFalse(snapshot.awg.randomTrailers)
        assertEquals(1280, snapshot.awg.mtu)
    }

    @Test
    fun `parseCreatedClientJson parses valid payload and handles missing conf or invalid json`() {
        val validJson = """
            {
              "client": {
                "id": "peer-99",
                "name": "Tablet",
                "allowed_ips": "10.66.66.9/32",
                "conf": "[Interface]\nPrivateKey = abc=",
                "wg_uri": "wg://203.0.113.42:443#Tablet",
                "qr_png_base64": "iVBORw0KGgo="
              }
            }
        """.trimIndent()

        val parsed = ServerApiClient.parseCreatedClientJson(validJson)
        assertEquals("peer-99", parsed.id)
        assertEquals("Tablet", parsed.name)
        assertEquals("10.66.66.9/32", parsed.allowedIps)
        assertEquals("[Interface]\nPrivateKey = abc=", parsed.conf)
        assertEquals("wg://203.0.113.42:443#Tablet", parsed.wgUri)
        assertEquals("iVBORw0KGgo=", parsed.qrPngBase64)

        val missingConf = ServerApiClient.parseCreatedClientJson(
            """{"client": {"id": "peer-100", "name": "NoConf"}}"""
        )
        assertEquals("peer-100", missingConf.id)
        assertEquals("", missingConf.conf)

        try {
            ServerApiClient.parseCreatedClientJson("{not valid json")
            fail("Expected ServerApiException for malformed JSON")
        } catch (e: ServerApiException) {
            assertEquals("Сервер вернул некорректный JSON-ответ.", e.message)
        }
    }

    @Test
    fun `parseRotatePortJson parses port hopping range and message`() {
        val json = """
            {
              "listen_port": 41234,
              "hopping_range": "40000-45000",
              "message": "Порт обновлён"
            }
        """.trimIndent()

        val result = ServerApiClient.parseRotatePortJson(json)
        assertEquals(41234, result.listenPort)
        assertEquals("40000-45000", result.hoppingRange)
        assertEquals("Порт обновлён", result.message)
    }

    @Test
    fun `normalizeApiBaseUrl normalizes paths trailing slashes localhost and rejects public http`() {
        assertEquals(
            "https://vpn.example.com/api/glwarp",
            ServerApiClient.normalizeApiBaseUrl("https://vpn.example.com///")
        )
        assertEquals(
            "https://vpn.example.com/api/glwarp",
            ServerApiClient.normalizeApiBaseUrl("  https://vpn.example.com  ")
        )
        assertEquals(
            "https://vpn.example.com/api/glwarp",
            ServerApiClient.normalizeApiBaseUrl("https://vpn.example.com/api/glwarp/")
        )
        assertEquals(
            "http://127.0.0.1:8080/api/glwarp",
            ServerApiClient.normalizeApiBaseUrl("http://127.0.0.1:8080/")
        )

        try {
            ServerApiClient.normalizeApiBaseUrl("http://vpn.example.com")
            fail("Expected ServerApiException for non-localhost http URL")
        } catch (e: ServerApiException) {
            assertEquals("Адрес API должен начинаться с https://.", e.message)
        }

        try {
            ServerApiClient.normalizeApiBaseUrl("   ")
            fail("Expected ServerApiException for blank URL")
        } catch (e: ServerApiException) {
            assertEquals("Не указан адрес API сервера.", e.message)
        }
    }

    @Test
    fun `normalizeCertSha256 cleans colons spaces case blank and rejects invalid length on request`() = runTest {
        val upperWithColons = "AA:BB:CC:DD 00:11:22:33\n44:55:66:77\t88:99:aa:bb"
        assertEquals("aabbccdd00112233445566778899aabb", ServerApiClient.normalizeCertSha256(upperWithColons))
        assertEquals("", ServerApiClient.normalizeCertSha256("   \t\n "))
        assertEquals("abcd", ServerApiClient.normalizeCertSha256("AB:CD"))

        val client = ServerApiClient()
        val result = client.fetchStatus(
            SelfHostedServerConfig(
                apiBaseUrl = "https://vpn.example.com",
                apiToken = "dummy-token",
                certSha256Pin = "AB:CD"
            )
        )
        assertTrue(result.isFailure)
        assertEquals(
            "Некорректный отпечаток TLS-сертификата (нужно 64 hex-символа).",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun `mapHttpError maps status codes and custom json error messages`() {
        assertEquals(
            "Неверный или устаревший токен API (401).",
            ServerApiClient.mapHttpError(401, """{"error":"bad token"}""")
        )
        assertEquals(
            "Ресурс не найден на сервере (404).",
            ServerApiClient.mapHttpError(404, "")
        )
        assertEquals(
            "Ресурс не найден на сервере (404): peer missing",
            ServerApiClient.mapHttpError(404, """{"detail":"peer missing"}""")
        )
        assertEquals(
            "Конфликт данных на сервере (409): Имя уже занято",
            ServerApiClient.mapHttpError(409, """{"error":"Имя уже занято"}""")
        )
        assertEquals(
            "Слишком много запросов к API (429). Повторите позже.",
            ServerApiClient.mapHttpError(429, """{"error":"rate limited"}""")
        )
        assertEquals(
            "Внутренняя ошибка API на сервере (500).",
            ServerApiClient.mapHttpError(500, "<html>500</html>")
        )
        assertEquals(
            "Внутренняя ошибка API на сервере (500): disk full",
            ServerApiClient.mapHttpError(500, """{"message":"disk full"}""")
        )
    }

    @Test
    fun `mapException maps network and TLS exceptions to Russian messages`() {
        assertEquals(
            "Таймаут запроса к серверу.",
            ServerApiClient.mapException(SocketTimeoutException("timeout"))
        )
        assertEquals(
            "Хост API-сервера не найден. Проверьте адрес.",
            ServerApiClient.mapException(UnknownHostException("vpn.invalid"))
        )
        assertEquals(
            "Сервер отклонил подключение к API.",
            ServerApiClient.mapException(ConnectException("refused"))
        )
        assertEquals(
            "Несовпадение TLS-сертификата сервера",
            ServerApiClient.mapException(SSLPeerUnverifiedException("pin mismatch"))
        )
        assertEquals(
            "Несовпадение TLS-сертификата сервера (leaf)",
            ServerApiClient.mapException(SSLPeerUnverifiedException("Несовпадение TLS-сертификата сервера (leaf)"))
        )
    }

    @Test
    fun `parseStatusJson preserves backward compatibility for old API without ai_proxy`() {
        val legacyJson = """
            {
              "server": {
                "external_ip": "198.51.100.7",
                "listen_port": 443,
                "awg_status": "active"
              },
              "peers": []
            }
        """.trimIndent()

        val snapshot = ServerApiClient.parseStatusJson(legacyJson, fetchedAtMillis = 100L)
        assertEquals(1, snapshot.apiVersion)
        assertEquals(null, snapshot.aiProxy)
        assertFalse(snapshot.supportsAiProxy)
    }

    @Test
    fun `parseStatusJson parses api_version 2 and ai_proxy block`() {
        val json = """
            {
              "api_version": 2,
              "server": {
                "external_ip": "203.0.113.55",
                "listen_port": 443,
                "awg_status": "active"
              },
              "ai_proxy": {
                "installed": true,
                "enabled": true,
                "country": "NL",
                "presets": ["google_ai", "openai"],
                "custom_domains": ["perplexity.ai"],
                "psiphon_status": "active",
                "singbox_status": "active",
                "tproxy_status": "active",
                "exit_ip": "185.100.87.1",
                "exit_country": "NL"
              }
            }
        """.trimIndent()

        val snapshot = ServerApiClient.parseStatusJson(json, fetchedAtMillis = 200L)
        assertEquals(2, snapshot.apiVersion)
        assertTrue(snapshot.supportsAiProxy)
        val ai = snapshot.aiProxy!!
        assertTrue(ai.installed)
        assertTrue(ai.enabled)
        assertEquals("NL", ai.country)
        assertEquals(listOf("google_ai", "openai"), ai.presets)
        assertEquals(listOf("perplexity.ai"), ai.customDomains)
        assertEquals("active", ai.psiphonStatus)
        assertEquals("active", ai.singboxStatus)
        assertEquals("active", ai.tproxyStatus)
        assertEquals("185.100.87.1", ai.exitIp)
        assertEquals("NL", ai.exitCountry)
    }

    @Test
    fun `parseAiProxyCheckJson parses direct and psiphon probe results`() {
        val json = """
            {
              "needs_ai_proxy": true,
              "direct": {
                "ip": "203.0.113.55",
                "google_country": "RU",
                "youtube_country": "RU",
                "google_status": 429,
                "google_sorry": true,
                "gemini_status": 302,
                "gemini_ok": false,
                "chatgpt_status": 403,
                "chatgpt_ok": false,
                "claude_status": 200,
                "claude_ok": true
              },
              "psiphon": {
                "active": true,
                "exit_ip": "185.100.87.9",
                "exit_country": "DE",
                "google_status": 200,
                "google_sorry": false,
                "youtube_country": "DE",
                "ok": true
              },
              "ai_proxy": {
                "installed": true,
                "enabled": true,
                "country": "DE",
                "presets": ["google_ai"],
                "custom_domains": [],
                "psiphon_status": "active",
                "singbox_status": "active",
                "tproxy_status": "active",
                "exit_ip": "185.100.87.9",
                "exit_country": "DE"
              }
            }
        """.trimIndent()

        val res = ServerApiClient.parseAiProxyCheckJson(json, checkedAtMillis = 500L)
        assertTrue(res.needsAiProxy)
        assertEquals("RU", res.direct.googleCountry)
        assertEquals(429, res.direct.googleStatus)
        assertTrue(res.direct.googleSorry)
        assertFalse(res.direct.geminiOk)
        assertTrue(res.direct.claudeOk)
        val ps = res.psiphon!!
        assertTrue(ps.active)
        assertTrue(ps.ok)
        assertEquals("185.100.87.9", ps.exitIp)
        assertEquals("DE", ps.exitCountry)
        assertEquals(200, ps.googleStatus)
        assertEquals("DE", ps.youtubeCountry)
        assertEquals("DE", res.aiProxy?.country)
        // Legacy v2 psiphon response without per-service flags must yield null rather than false.
        assertEquals(0, ps.geminiStatus)
        assertNull(ps.geminiOk)
        assertNull(ps.chatgptOk)
        assertNull(ps.claudeOk)
    }

    @Test
    fun `parseStatusJson parses api_version 3 and server ssh_port`() {
        val json = """
            {
              "api_version": 3,
              "server": {
                "external_ip": "203.0.113.77",
                "listen_port": 443,
                "ssh_port": 2222,
                "awg_status": "active"
              },
              "peers": []
            }
        """.trimIndent()

        val snapshot = ServerApiClient.parseStatusJson(json, fetchedAtMillis = 300L)
        assertEquals(3, snapshot.apiVersion)
        assertFalse(snapshot.hasApiUpdate)
        assertEquals(2222, snapshot.server.sshPort)

        val legacyV2 = ServerApiClient.parseStatusJson(
            """{"api_version": 2, "server": {"external_ip": "203.0.113.77"}}""",
            fetchedAtMillis = 301L
        )
        assertEquals(2, legacyV2.apiVersion)
        assertTrue(legacyV2.hasApiUpdate)
        assertEquals(22, legacyV2.server.sshPort)
    }

    @Test
    fun `parseAiProxyCheckJson parses v3 psiphon per-service flags when present`() {
        val json = """
            {
              "needs_ai_proxy": true,
              "direct": {
                "ip": "203.0.113.55",
                "google_country": "RU",
                "gemini_ok": false
              },
              "psiphon": {
                "active": true,
                "exit_ip": "185.100.87.9",
                "exit_country": "NL",
                "google_status": 200,
                "google_sorry": false,
                "youtube_country": "NL",
                "ok": true,
                "gemini_status": 200,
                "gemini_ok": true,
                "chatgpt_ok": false,
                "claude_ok": 1
              }
            }
        """.trimIndent()

        val res = ServerApiClient.parseAiProxyCheckJson(json, checkedAtMillis = 600L)
        val ps = res.psiphon!!
        assertEquals(200, ps.geminiStatus)
        assertEquals(true, ps.geminiOk)
        assertEquals(false, ps.chatgptOk)
        assertEquals(true, ps.claudeOk)
    }

    @Test
    fun `runCatchingApi rethrows CancellationException instead of wrapping it`() {
        val client = ServerApiClient()
        try {
            client.runCatchingApi<Unit> {
                throw CancellationException("cancelled")
            }
            fail("Expected CancellationException to be rethrown")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    fun `encodeHex outputs lowercase two-char hex per byte`() {
        assertEquals("", ServerApiClient.encodeHex(byteArrayOf()))
        assertEquals("000a1f7f80ff", ServerApiClient.encodeHex(byteArrayOf(0x00, 0x0A, 0x1F, 0x7F, 0x80.toByte(), 0xFF.toByte())))
    }

    @Test
    fun `mapException unwraps SSLPeerUnverifiedException inside SSLHandshakeException`() {
        val pinMessage = "Несовпадение TLS-сертификата сервера (ожидался 1f22a8c8…, получен e7044af9…)"
        val wrapped = SSLHandshakeException("Handshake failed").apply {
            initCause(SSLPeerUnverifiedException(pinMessage))
        }
        assertEquals(pinMessage, ServerApiClient.mapException(wrapped))
    }

    @Test
    fun `mapException maps EOFException to closed connection message`() {
        assertEquals(
            "Сервер закрыл соединение без HTTP-ответа (проверьте адрес и порт API на VPS).",
            ServerApiClient.mapException(EOFException("unexpected end of stream"))
        )
    }

    @Test
    fun `mapException maps CertificateException inside SSLHandshakeException to untrusted cert message`() {
        val wrapped = SSLHandshakeException("Chain validation failed").apply {
            initCause(CertificateException("untrusted"))
        }
        assertEquals(
            "Сертификат сервера не доверен. Укажите SHA-256 отпечаток TLS в настройках API.",
            ServerApiClient.mapException(wrapped)
        )
    }

    @Test
    fun `fetchStatus invokes onDiagnosticLog on failure without leaking token`() = runTest {
        val logs = mutableListOf<Triple<String, String, Boolean>>()
        val secretToken = "super-secret-api-token-12345"
        val client = ServerApiClient(
            onDiagnosticLog = { title, detail, isError ->
                logs.add(Triple(title, detail, isError))
            }
        )
        val result = client.fetchStatus(
            SelfHostedServerConfig(
                apiBaseUrl = "https://vpn.example.com",
                apiToken = secretToken,
                certSha256Pin = "AB:CD"
            )
        )
        assertTrue(result.isFailure)
        assertEquals(1, logs.size)
        assertEquals("API сервера: ошибка", logs[0].first)
        assertEquals("Некорректный отпечаток TLS-сертификата (нужно 64 hex-символа).", logs[0].second)
        assertTrue(logs[0].third)
        assertFalse(logs[0].first.contains(secretToken))
        assertFalse(logs[0].second.contains(secretToken))
    }
}

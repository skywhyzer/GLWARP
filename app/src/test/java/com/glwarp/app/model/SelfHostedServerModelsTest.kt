package com.glwarp.app.model

import com.glwarp.app.vpn.VpnLogStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfHostedServerModelsTest {

    @Test
    fun `formatTrafficBytes formats zero bytes KB MB GB TB and clamps negative`() {
        assertEquals("0 Б", formatTrafficBytes(0L))
        assertEquals("0 Б", formatTrafficBytes(-1024L))
        assertEquals("512 Б", formatTrafficBytes(512L))
        assertEquals("1023 Б", formatTrafficBytes(1023L))
        assertEquals("1 КБ", formatTrafficBytes(1024L))
        assertEquals("5 КБ", formatTrafficBytes(5L * 1024L))
        assertEquals("1.0 МБ", formatTrafficBytes(1024L * 1024L))
        assertEquals("2.5 МБ", formatTrafficBytes((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.0 ГБ", formatTrafficBytes(1024L * 1024L * 1024L))
        assertEquals("1.0 ТБ", formatTrafficBytes(1024L * 1024L * 1024L * 1024L))
    }

    @Test
    fun `formatServerUptime formats under minute minutes hours and days`() {
        assertEquals("< 1 мин.", formatServerUptime(-5L))
        assertEquals("< 1 мин.", formatServerUptime(0L))
        assertEquals("< 1 мин.", formatServerUptime(59L))
        assertEquals("1 мин.", formatServerUptime(60L))
        assertEquals("59 мин.", formatServerUptime(3_599L))
        assertEquals("1 ч.", formatServerUptime(3_600L))
        assertEquals("23 ч.", formatServerUptime(86_399L))
        assertEquals("1 дн.", formatServerUptime(86_400L))
        assertEquals("4 дн.", formatServerUptime(4L * 86_400L))
    }

    @Test
    fun `formatRelativeHandshake formats unknown just now minutes hours and days`() {
        val nowMillis = 1_700_000_000_000L
        val nowSec = nowMillis / 1000L

        assertEquals("нет данных", formatRelativeHandshake(0L, nowMillis))
        assertEquals("нет данных", formatRelativeHandshake(-50L, nowMillis))
        assertEquals("только что", formatRelativeHandshake(nowSec + 10L, nowMillis))
        assertEquals("только что", formatRelativeHandshake(nowSec - 59L, nowMillis))
        assertEquals("5 мин. назад", formatRelativeHandshake(nowSec - 300L, nowMillis))
        assertEquals("2 ч. назад", formatRelativeHandshake(nowSec - 7_200L, nowMillis))
        assertEquals("3 дн. назад", formatRelativeHandshake(nowSec - 3L * 86_400L, nowMillis))
    }

    @Test
    fun `formatCompactServerSummary applies Russian peer pluralization and prefers monthly traffic`() {
        fun snapshotWith(
            peerCount: Int,
            traffic: ServerTrafficInfo
        ): ServerStatusSnapshot = ServerStatusSnapshot(
            server = ServerInfo(uptimeSeconds = 7_200L),
            traffic = traffic,
            peers = List(peerCount) { idx ->
                ServerPeerInfo(
                    id = "p$idx",
                    publicKeyPrefix = "pk$idx",
                    name = "Peer $idx",
                    allowedIps = "10.66.66.${idx + 2}/32"
                )
            }
        )

        val monthlyTraffic = ServerTrafficInfo(
            rxBytes = 10L * 1024L * 1024L * 1024L,
            txBytes = 20L * 1024L * 1024L * 1024L,
            rxMonth = 1024L * 1024L * 1024L,
            txMonth = 2L * 1024L * 1024L * 1024L
        )
        assertEquals(
            "Мой сервер · ↓ 1.0 ГБ / ↑ 2.0 ГБ · 1 пир · 2 ч.",
            formatCompactServerSummary(snapshotWith(1, monthlyTraffic))
        )
        assertEquals(
            "Мой сервер · ↓ 1.0 ГБ / ↑ 2.0 ГБ · 2 пира · 2 ч.",
            formatCompactServerSummary(snapshotWith(2, monthlyTraffic))
        )
        assertEquals(
            "Мой сервер · ↓ 1.0 ГБ / ↑ 2.0 ГБ · 4 пира · 2 ч.",
            formatCompactServerSummary(snapshotWith(4, monthlyTraffic))
        )

        val totalOnlyTraffic = ServerTrafficInfo(
            rxBytes = 512L * 1024L,
            txBytes = 1024L * 1024L,
            rxMonth = 0L,
            txMonth = 0L
        )
        assertEquals(
            "Мой сервер · ↓ 512 КБ / ↑ 1.0 МБ · 0 пиров · 2 ч.",
            formatCompactServerSummary(snapshotWith(0, totalOnlyTraffic))
        )
        assertEquals(
            "Мой сервер · ↓ 512 КБ / ↑ 1.0 МБ · 5 пиров · 2 ч.",
            formatCompactServerSummary(snapshotWith(5, totalOnlyTraffic))
        )
        assertEquals(
            "Мой сервер · ↓ 512 КБ / ↑ 1.0 МБ · 11 пиров · 2 ч.",
            formatCompactServerSummary(snapshotWith(11, totalOnlyTraffic))
        )
    }

    @Test
    fun `staleAgeMinutes returns zero when fresh or future and exact minutes when stale`() {
        val now = 1_700_000_000_000L
        assertEquals(0L, staleAgeMinutes(0L, now))
        assertEquals(0L, staleAgeMinutes(-100L, now))
        assertEquals(0L, staleAgeMinutes(now, now))
        assertEquals(0L, staleAgeMinutes(now + 120_000L, now))
        assertEquals(0L, staleAgeMinutes(now - 59_999L, now))
        assertEquals(5L, staleAgeMinutes(now - 330_000L, now))
    }

    @Test
    fun `ServerStatusSnapshot toJson and fromJson round-trip preserves all fields`() {
        val original = ServerStatusSnapshot(
            fetchedAtMillis = 1_700_000_123_456L,
            server = ServerInfo(
                externalIp = "203.0.113.10",
                listenPort = 443,
                hoppingRange = "20000-25000",
                awgVersion = "3.1",
                uptimeSeconds = 86_500L,
                loadAverage = "0.10, 0.20, 0.30",
                nginxStatus = "active",
                awgStatus = "active",
                blocklistStatus = "clean"
            ),
            traffic = ServerTrafficInfo(
                rxBytes = 1000L,
                txBytes = 2000L,
                rxToday = 100L,
                txToday = 200L,
                rxMonth = 500L,
                txMonth = 600L
            ),
            peers = listOf(
                ServerPeerInfo(
                    id = "peer-1",
                    publicKeyPrefix = "pk1234",
                    name = "Pixel",
                    allowedIps = "10.66.66.2/32",
                    latestHandshakeEpochSec = 1_700_000_000L,
                    rxBytes = 50L,
                    txBytes = 75L,
                    active = true
                )
            ),
            awg = ServerAwgParams(
                jc = 5,
                jmin = 10,
                jmax = 50,
                s1 = 15,
                s2 = 25,
                s3 = 35,
                s4 = 45,
                h1 = "101",
                h2 = "202",
                h3 = "303",
                h4 = "404",
                disableCookies = true,
                contentPaddingAddition = "8-32",
                mtu = 1280,
                randomTrailers = false
            )
        )

        val restored = ServerStatusSnapshot.fromJson(original.toJson())
        assertEquals(original, restored)
    }

    @Test
    fun `ServerStatusSnapshot toJson and fromJson round-trip preserves apiVersion and aiProxy`() {
        val original = ServerStatusSnapshot(
            fetchedAtMillis = 1_700_000_555_000L,
            apiVersion = 2,
            server = ServerInfo(externalIp = "203.0.113.10"),
            aiProxy = AiProxyStatus(
                installed = true,
                enabled = true,
                country = "NL",
                presets = listOf("google_ai", "claude"),
                customDomains = listOf("poe.com"),
                psiphonStatus = "active",
                singboxStatus = "active",
                tproxyStatus = "active",
                exitIp = "185.100.87.5",
                exitCountry = "NL"
            )
        )
        assertTrue(original.supportsAiProxy)
        val restored = ServerStatusSnapshot.fromJson(original.toJson())
        assertEquals(original, restored)
        assertEquals("NL", DEFAULT_AI_PROXY_COUNTRY)
        assertTrue(AI_PROXY_COUNTRIES.first().isEurope)
    }

    @Test
    fun `ServerApiUpdateRequest toString redacts SSH secrets`() {
        val req = ServerApiUpdateRequest(
            host = "203.0.113.10",
            sshPort = 22,
            username = "root",
            authMethod = VpsAuthMethod.PASSWORD,
            password = "super_secret_ssh_pw",
            privateKeyPem = "-----BEGIN OPENSSH PRIVATE KEY-----",
            privateKeyPassphrase = "key_passphrase_123"
        )
        val str = req.toString()
        assertFalse(str.contains("super_secret_ssh_pw"))
        assertFalse(str.contains("OPENSSH PRIVATE KEY"))
        assertFalse(str.contains("key_passphrase_123"))
        assertTrue(str.contains("password=<redacted>"))
    }

    @Test
    fun `SelfHostedServerConfig toString redacts apiToken`() {
        val secretToken = "glwarp_super_secret_token_987654"
        val config = SelfHostedServerConfig(
            apiBaseUrl = "https://vpn.example.com/api/glwarp",
            apiToken = secretToken,
            certSha256Pin = "aabbcc",
            monthlyLimitGb = 1000
        )

        val text = config.toString()
        assertFalse(text.contains(secretToken))
        assertTrue(text.contains("apiToken=<redacted>"))
        assertTrue(text.contains("apiBaseUrl=https://vpn.example.com/api/glwarp"))
    }

    @Test
    fun `VpnLogStore sanitizeSecrets redacts bearer tokens api tokens and private keys`() {
        val raw = "Authorization: Bearer tok_bearer_123, " +
            "Bearer tok_inline_456, " +
            "api_token=tok_snake_789, " +
            "apiToken=tok_camel_101, " +
            "token=tok_plain_202, " +
            "PrivateKey = priv_key_secret=="

        val sanitized = VpnLogStore.sanitizeSecrets(raw)

        assertFalse(sanitized.contains("tok_bearer_123"))
        assertFalse(sanitized.contains("tok_inline_456"))
        assertFalse(sanitized.contains("tok_snake_789"))
        assertFalse(sanitized.contains("tok_camel_101"))
        assertFalse(sanitized.contains("tok_plain_202"))
        assertFalse(sanitized.contains("priv_key_secret=="))
        assertTrue(sanitized.contains("=[скрыто]"))
    }

    @Test
    fun `resolveAiProxyVerdict handles all 6 cases accurately without false Gemini error`() {
        val ruDirectOk = AiProxyCheckResult(
            needsAiProxy = false,
            direct = AiProxyDirectCheck(ip = "198.51.100.1", googleCountry = "RU", geminiOk = true)
        )
        val activeProxy = AiProxyStatus(
            installed = true,
            enabled = true,
            country = "NL",
            psiphonStatus = "active",
            singboxStatus = "active",
            tproxyStatus = "active",
            exitIp = "185.100.87.5",
            exitCountry = "NL"
        )
        val working = resolveAiProxyVerdict(activeProxy, ruDirectOk)
        assertEquals(AiProxyVerdictKind.ACTIVE_WORKING, working.kind)
        assertTrue(working.title.contains("NL"))
        assertTrue(working.secondaryNote?.contains("RU") == true)

        val degraded = resolveAiProxyVerdict(
            activeProxy.copy(psiphonStatus = "inactive"),
            ruDirectOk
        )
        assertEquals(AiProxyVerdictKind.ACTIVE_DEGRADED, degraded.kind)

        val directOkGeoMismatch = resolveAiProxyVerdict(null, ruDirectOk)
        assertEquals(AiProxyVerdictKind.DIRECT_OK_GEO_MISMATCH, directOkGeoMismatch.kind)
        assertTrue(directOkGeoMismatch.title.contains("работает напрямую"))

        val directOk = resolveAiProxyVerdict(
            null,
            AiProxyCheckResult(direct = AiProxyDirectCheck(googleCountry = "DE", geminiOk = true))
        )
        assertEquals(AiProxyVerdictKind.DIRECT_OK, directOk.kind)

        val blocked = resolveAiProxyVerdict(
            null,
            AiProxyCheckResult(direct = AiProxyDirectCheck(googleCountry = "RU", geminiOk = false))
        )
        assertEquals(AiProxyVerdictKind.DIRECT_BLOCKED, blocked.kind)

        val unknown = resolveAiProxyVerdict(null, null)
        assertEquals(AiProxyVerdictKind.UNKNOWN, unknown.kind)
    }

    @Test
    fun `hasApiUpdate sshPort round-trip and formatCompactServerMetrics work`() {
        val v2 = ServerStatusSnapshot(
            apiVersion = 2,
            server = ServerInfo(externalIp = "203.0.113.10", listenPort = 443, hoppingRange = "20000-25000", uptimeSeconds = 3_600L, sshPort = 2222),
            traffic = ServerTrafficInfo(rxMonth = 1024L * 1024L, txMonth = 2L * 1024L * 1024L)
        )
        assertTrue(v2.hasApiUpdate)
        val restored = ServerStatusSnapshot.fromJson(v2.toJson())
        assertEquals(2222, restored.server.sshPort)
        assertEquals("↓ 1.0 МБ / ↑ 2.0 МБ · 0 пиров · порт 20000-25000 · 1 ч.", formatCompactServerMetrics(v2))

        val v3 = v2.copy(apiVersion = LATEST_SERVER_API_VERSION)
        assertFalse(v3.hasApiUpdate)
    }
}

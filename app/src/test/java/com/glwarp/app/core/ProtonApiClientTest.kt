package com.glwarp.app.core

import com.glwarp.app.model.InMemoryProtonSessionStore
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.ProtonSessionStore
import com.glwarp.app.model.ProtonStoredCredentials
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64

class ProtonApiClientTest {

    private data class ResponseSpec(val code: Int, val body: String)

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val body: String,
        val url: String
    )

    private class FakeBackend {
        private val responses = ArrayDeque<ResponseSpec>()
        val requests = mutableListOf<RecordedRequest>()

        fun enqueue(code: Int, body: String) {
            responses.addLast(ResponseSpec(code, body))
        }

        fun client(): OkHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val buffer = Buffer()
                request.body?.writeTo(buffer)
                val recorded = RecordedRequest(
                    method = request.method,
                    path = request.url.encodedPath,
                    body = buffer.readUtf8(),
                    url = request.url.toString()
                )
                synchronized(this) {
                    requests += recorded
                    val spec = responses.removeFirstOrNull()
                        ?: throw IOException("Unexpected request: ${request.method} ${request.url}")
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(spec.code)
                        .message("OK")
                        .body(spec.body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()
    }

    private class FixedRandom(private val seed: ByteArray) : SecureRandom() {
        override fun nextBytes(bytes: ByteArray) {
            for (i in bytes.indices) {
                bytes[i] = seed[i % seed.size]
            }
        }
    }

    private fun apiClient(
        backend: FakeBackend,
        store: ProtonSessionStore = InMemoryProtonSessionStore(),
        keyGenerator: ProtonKeyGenerator = ProtonKeyGenerator(
            FixedRandom(ByteArray(32) { (it + 1).toByte() })
        ),
        clock: () -> Long
    ): ProtonApiClient = ProtonApiClient(
        client = backend.client(),
        baseUrl = "https://proton.test",
        keyGenerator = keyGenerator,
        sessionStore = store,
        clock = clock,
        retryDelayMillis = { 0L }
    )

    private fun activeCredentials(now: Long): ProtonStoredCredentials = ProtonStoredCredentials(
        sessionJson = "\"tok-current\"",
        sessionCreatedAtMillis = now - 1_000L,
        sessionExpiresAtMillis = now + ProtonDefaults.SESSION_TTL_MS,
        wgPrivateKeyBase64 = Base64.getEncoder().encodeToString(ByteArray(32) { 7 }),
        certificateRegistered = true
    )

    private val validServerJson =
        """{"id":"s1","name":"NL-FREE#1","exitCountry":"NL","city":"Amsterdam","load":42,"entryIp":"185.159.157.1","publicKey":"bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="}"""

    @Test
    fun `createSession parses string session request shape and 24h expiry`() = runTest {
        var now = 1_000_000L
        val backend = FakeBackend()
        backend.enqueue(200, """{"ok":true,"session":"tok-1"}""")
        val store = InMemoryProtonSessionStore()
        val api = apiClient(backend, store) { now }

        assertFalse(api.hasActiveSession())
        assertEquals(0L, api.remainingSessionMillis())

        val credentials = api.createSession()

        assertEquals(1, backend.requests.size)
        val request = backend.requests[0]
        assertEquals("POST", request.method)
        assertEquals("/api/proton/session", request.path)
        assertEquals("https://proton.test/api/proton/session", request.url)
        assertEquals("{}", request.body)

        assertEquals("\"tok-1\"", credentials.sessionJson)
        assertEquals(now, credentials.sessionCreatedAtMillis)
        assertEquals(now + ProtonDefaults.SESSION_TTL_MS, credentials.sessionExpiresAtMillis)
        assertTrue(credentials.hasActiveSession(now))
        assertTrue(api.hasActiveSession())
        assertEquals(ProtonDefaults.SESSION_TTL_MS, api.remainingSessionMillis())
        assertEquals(credentials, api.cachedCredentials())
        assertEquals(credentials, store.current())
    }

    @Test
    fun `createSession and fetchServers preserve object-valued session payload`() = runTest {
        var now = 2_000_000L
        val backend = FakeBackend()
        backend.enqueue(200, """{"ok":true,"session":{"token":"abc","validUntil":"later"}}""")
        backend.enqueue(200, """{"ok":true,"servers":[$validServerJson]}""")
        val store = InMemoryProtonSessionStore()
        val api = apiClient(backend, store) { now }

        val credentials = api.createSession()

        assertTrue(credentials.sessionJson.startsWith("{"))
        val storedSession = JSONObject(credentials.sessionJson)
        assertEquals("abc", storedSession.getString("token"))
        assertEquals("later", storedSession.getString("validUntil"))
        assertEquals(now + ProtonDefaults.SESSION_TTL_MS, credentials.sessionExpiresAtMillis)

        val servers = api.fetchServers()
        assertEquals(1, servers.size)
        assertEquals(2, backend.requests.size)
        val serversPayload = JSONObject(backend.requests[1].body)
        val sentSession = serversPayload.getJSONObject("session")
        assertEquals("abc", sentSession.getString("token"))
        assertEquals("later", sentSession.getString("validUntil"))
    }

    @Test
    fun `fetchServers parses server fields and reuses cached active session`() = runTest {
        var now = 3_000_000L
        val backend = FakeBackend()
        backend.enqueue(200, """{"ok":true,"session":"tok-1"}""")
        backend.enqueue(
            200,
            """{"ok":true,"servers":[$validServerJson,{"id":"s2","name":"US-1","exitCountry":"US","city":"NY","load":0,"entryIp":"1.2.3.4","publicKey":"cGVlcnB1YmxpY2tleXBlZXJwdWJsaWNrZXlwZWVyMQ=="}]}"""
        )
        backend.enqueue(200, """{"ok":true,"servers":[$validServerJson]}""")
        val api = apiClient(backend, InMemoryProtonSessionStore()) { now }

        val first = api.fetchServers()
        val second = api.fetchServers()

        assertEquals(
            listOf("/api/proton/session", "/api/proton/servers", "/api/proton/servers"),
            backend.requests.map { it.path }
        )
        assertEquals(1, backend.requests.count { it.path == "/api/proton/session" })
        assertEquals("{}", backend.requests[0].body)
        assertEquals("tok-1", JSONObject(backend.requests[1].body).getString("session"))
        assertEquals("tok-1", JSONObject(backend.requests[2].body).getString("session"))

        assertEquals(2, first.size)
        val server = first[0]
        assertEquals("s1", server.id)
        assertEquals("NL-FREE#1", server.name)
        assertEquals("NL", server.exitCountry)
        assertEquals("Amsterdam", server.city)
        assertEquals(42, server.load)
        assertEquals("185.159.157.1", server.entryIp)
        assertEquals("bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=", server.publicKey)

        val secondServer = first[1]
        assertEquals("s2", secondServer.id)
        assertEquals("US-1", secondServer.name)
        assertEquals("US", secondServer.exitCountry)
        assertEquals("NY", secondServer.city)
        assertEquals(0, secondServer.load)
        assertEquals("1.2.3.4", secondServer.entryIp)

        assertEquals(1, second.size)
        assertEquals(server, second[0])
        assertTrue(backend.requests.all { it.method == "POST" })
    }

    @Test
    fun `fetchServers auto-creates a new session when the cached session is expired`() = runTest {
        var now = 4_000_000L
        val backend = FakeBackend()
        backend.enqueue(200, """{"ok":true,"session":"tok-old"}""")
        backend.enqueue(200, """{"ok":true,"servers":[$validServerJson]}""")
        backend.enqueue(200, """{"ok":true,"session":"tok-new"}""")
        backend.enqueue(200, """{"ok":true,"servers":[$validServerJson]}""")
        val store = InMemoryProtonSessionStore()
        val api = apiClient(backend, store) { now }

        api.fetchServers()
        assertEquals(2, backend.requests.size)
        assertTrue(api.hasActiveSession())

        now += ProtonDefaults.SESSION_TTL_MS + 1
        assertFalse(api.hasActiveSession())
        assertEquals(0L, api.remainingSessionMillis())

        api.fetchServers()

        assertEquals(
            listOf(
                "/api/proton/session",
                "/api/proton/servers",
                "/api/proton/session",
                "/api/proton/servers"
            ),
            backend.requests.map { it.path }
        )
        assertEquals("{}", backend.requests[2].body)
        assertEquals("tok-new", JSONObject(backend.requests[3].body).getString("session"))
        assertEquals("\"tok-new\"", store.current().sessionJson)
        assertEquals(now, store.current().sessionCreatedAtMillis)
        assertEquals(now + ProtonDefaults.SESSION_TTL_MS, store.current().sessionExpiresAtMillis)
        assertTrue(api.hasActiveSession())
        assertTrue(api.remainingSessionMillis() > 0L)
    }

    @Test
    fun `fetchServers forceNewSession resets credentials and creates a new session`() = runTest {
        val now = 5_000_000L
        val initial = activeCredentials(now)
        val store = InMemoryProtonSessionStore(initial)
        val backend = FakeBackend()
        backend.enqueue(200, """{"ok":true,"session":"tok-new"}""")
        backend.enqueue(200, """{"ok":true,"servers":[]}""")
        val api = apiClient(backend, store) { now }

        val servers = api.fetchServers(forceNewSession = true)

        assertTrue(servers.isEmpty())
        assertEquals(2, backend.requests.size)
        assertEquals("/api/proton/session", backend.requests[0].path)
        assertEquals("{}", backend.requests[0].body)
        assertEquals("/api/proton/servers", backend.requests[1].path)
        assertEquals("tok-new", JSONObject(backend.requests[1].body).getString("session"))

        val credentials = store.current()
        assertEquals("\"tok-new\"", credentials.sessionJson)
        assertEquals(now, credentials.sessionCreatedAtMillis)
        assertEquals(now + ProtonDefaults.SESSION_TTL_MS, credentials.sessionExpiresAtMillis)
        // Persistent key/certificate survive API session recreation.
        assertEquals(initial.wgPrivateKeyBase64, credentials.wgPrivateKeyBase64)
        assertTrue(credentials.certificateRegistered)
        assertTrue(api.hasActiveSession())
    }

    @Test
    fun `ensureClientKeyAndCertificate registers PEM key persists wg key and reuses cache`() = runTest {
        val now = 6_000_000L
        val seed = ByteArray(32) { (it + 1).toByte() }
        val keyGenerator = ProtonKeyGenerator(FixedRandom(seed))
        val store = InMemoryProtonSessionStore()
        val backend = FakeBackend()
        backend.enqueue(200, """{"ok":true,"session":"tok-1"}""")
        backend.enqueue(200, """{"ok":true,"registered":true}""")
        val api = apiClient(backend, store, keyGenerator) { now }

        val wgKey = api.ensureClientKeyAndCertificate()

        assertEquals(2, backend.requests.size)
        assertEquals("/api/proton/session", backend.requests[0].path)
        assertEquals("{}", backend.requests[0].body)
        assertEquals("/api/proton/certificate", backend.requests[1].path)
        assertEquals("POST", backend.requests[1].method)

        val payload = JSONObject(backend.requests[1].body)
        assertEquals("tok-1", payload.getString("session"))
        assertTrue(payload.getBoolean("persistent"))

        val pem = payload.getString("clientPublicKey")
        assertTrue(pem.startsWith("-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEA"))
        assertTrue(pem.endsWith("\n-----END PUBLIC KEY-----\n"))
        assertEquals(
            ProtonKeyGenerator.encodePublicKeyPem(ProtonKeyGenerator.deriveEd25519PublicKey(seed)),
            pem
        )

        val expectedWgKey = Base64.getEncoder().encodeToString(ProtonKeyGenerator.deriveWgPrivateKey(seed))
        assertEquals(expectedWgKey, wgKey)
        assertEquals(44, wgKey.length)
        assertTrue(wgKey.endsWith("="))
        assertEquals(32, Base64.getDecoder().decode(wgKey).size)

        val credentials = store.current()
        assertEquals(wgKey, credentials.wgPrivateKeyBase64)
        assertTrue(credentials.certificateRegistered)
        assertTrue(credentials.hasActiveSession(now))

        // No responses are queued: a network call here would fail the test.
        val secondKey = api.ensureClientKeyAndCertificate()
        assertEquals(wgKey, secondKey)
        assertEquals(2, backend.requests.size)
    }

    @Test
    fun `401 403 200 invalid token and 200 session expired clear credentials and throw exact message`() = runTest {
        val cases = listOf(
            401 to """{"ok":false,"error":"unauthorized"}""",
            403 to """{"ok":false,"error":"forbidden"}""",
            200 to """{"ok":false,"error":"invalid token"}""",
            200 to """{"ok":false,"error":"session expired"}"""
        )

        for ((code, body) in cases) {
            val now = 7_000_000L
            val store = InMemoryProtonSessionStore(activeCredentials(now))
            val backend = FakeBackend()
            backend.enqueue(code, body)
            val api = apiClient(backend, store) { now }

            var caught: ProtonSessionExpiredException? = null
            try {
                api.fetchServers()
            } catch (e: ProtonSessionExpiredException) {
                caught = e
            }

            assertNotNull("Expected ProtonSessionExpiredException for HTTP $code body=$body", caught)
            assertEquals("Сессия устарела, подключитесь заново", caught!!.message)
            assertEquals("Expected only the servers request for HTTP $code", 1, backend.requests.size)
            assertEquals("/api/proton/servers", backend.requests[0].path)

            val cleared = store.current()
            assertEquals("", cleared.sessionJson)
            assertEquals(0L, cleared.sessionCreatedAtMillis)
            assertEquals(0L, cleared.sessionExpiresAtMillis)
            // Session expiry must not wipe the persistent Proton key/certificate.
            assertEquals(activeCredentials(now).wgPrivateKeyBase64, cleared.wgPrivateKeyBase64)
            assertTrue(cleared.certificateRegistered)
            assertFalse(api.hasActiveSession())
            assertEquals(0L, api.remainingSessionMillis())
        }
    }

    @Test
    fun `generic API error throws IOException and does not clear credentials or throw session expired`() = runTest {
        val cases = listOf(
            200 to """{"ok":false,"error":"server unavailable"}""",
            500 to """{"ok":false,"error":"server unavailable"}"""
        )

        for ((code, body) in cases) {
            val now = 8_000_000L
            val initial = activeCredentials(now)
            val store = InMemoryProtonSessionStore(initial)
            val backend = FakeBackend()
            backend.enqueue(code, body)
            val api = apiClient(backend, store) { now }

            var caught: IOException? = null
            try {
                api.fetchServers()
            } catch (e: IOException) {
                caught = e
            }

            assertNotNull("Expected IOException for HTTP $code", caught)
            assertFalse(
                "Generic API error must not be ProtonSessionExpiredException",
                caught is ProtonSessionExpiredException
            )
            assertTrue(
                "Error message should contain server error: ${caught!!.message}",
                caught!!.message.orEmpty().contains("server unavailable")
            )
            assertEquals(initial, store.current())
            assertTrue(api.hasActiveSession())
        }
    }

    @Test
    fun `resetSession clears only session and keeps persistent key and certificate`() = runTest {
        val now = 9_000_000L
        val initial = activeCredentials(now)
        val store = InMemoryProtonSessionStore(initial)
        val backend = FakeBackend()
        val api = apiClient(backend, store) { now }

        assertTrue(api.hasActiveSession())
        assertTrue(api.remainingSessionMillis() > 0L)

        api.resetSession()

        val current = store.current()
        assertEquals("", current.sessionJson)
        assertEquals(0L, current.sessionCreatedAtMillis)
        assertEquals(0L, current.sessionExpiresAtMillis)
        assertEquals(initial.wgPrivateKeyBase64, current.wgPrivateKeyBase64)
        assertTrue(current.certificateRegistered)
        assertFalse(api.hasActiveSession())
        assertEquals(0L, api.remainingSessionMillis())
        assertTrue(backend.requests.isEmpty())
    }

    @Test
    fun `offline ensureClientKeyAndCertificate reuses persisted key even with expired session`() = runTest {
        val now = 12_000_000L
        val expired = ProtonStoredCredentials(
            sessionJson = "\"tok-expired\"",
            sessionCreatedAtMillis = now - ProtonDefaults.SESSION_TTL_MS - 10_000L,
            sessionExpiresAtMillis = now - 1_000L,
            wgPrivateKeyBase64 = Base64.getEncoder().encodeToString(ByteArray(32) { 9 }),
            certificateRegistered = true
        )
        val store = InMemoryProtonSessionStore(expired)
        val backend = FakeBackend()
        val api = apiClient(backend, store) { now }

        val wgKey = api.ensureClientKeyAndCertificate()

        assertEquals(expired.wgPrivateKeyBase64, wgKey)
        assertTrue(backend.requests.isEmpty())
        assertEquals(expired, store.current())
    }

    @Test
    fun `certificate 409 fingerprint conflict is treated as already registered and persists key`() = runTest {
        val now = 13_000_000L
        val seed = ByteArray(32) { (it + 3).toByte() }
        val keyGenerator = ProtonKeyGenerator(FixedRandom(seed))
        val store = InMemoryProtonSessionStore()
        val backend = FakeBackend()
        backend.enqueue(200, """{"ok":true,"session":"tok-1"}""")
        backend.enqueue(409, """{"ok":false,"code":2500,"error":"ClientPublicKey fingerprint conflict"}""")
        val api = apiClient(backend, store, keyGenerator) { now }

        val wgKey = api.ensureClientKeyAndCertificate()

        assertEquals(2, backend.requests.size)
        assertEquals("/api/proton/certificate", backend.requests[1].path)
        assertEquals(
            Base64.getEncoder().encodeToString(ProtonKeyGenerator.deriveWgPrivateKey(seed)),
            wgKey
        )
        val current = store.current()
        assertEquals(wgKey, current.wgPrivateKeyBase64)
        assertTrue(current.certificateRegistered)
        assertTrue(current.hasActiveSession(now))
    }

    @Test
    fun `fetchServers 409 session conflict does not clear persistent key or throw session expired`() = runTest {
        val now = 14_000_000L
        val initial = activeCredentials(now)
        val store = InMemoryProtonSessionStore(initial)
        val backend = FakeBackend()
        backend.enqueue(409, """{"ok":false,"error":"session conflict"}""")
        val api = apiClient(backend, store) { now }

        var caught: IOException? = null
        try {
            api.fetchServers()
        } catch (e: IOException) {
            caught = e
        }

        assertNotNull(caught)
        assertFalse(caught is ProtonSessionExpiredException)
        assertEquals(1, backend.requests.size)
        assertEquals(initial, store.current())
        assertTrue(api.hasActiveSession())
    }

    @Test
    fun `transient 502 and 503 responses are retried automatically until success`() = runTest {
        val now = 10_000_000L
        val backend = FakeBackend()
        backend.enqueue(502, """{"error":"Upstream request failed"}""")
        backend.enqueue(503, """{"error":"Service unavailable"}""")
        backend.enqueue(200, """{"ok":true,"session":"tok-retry-ok"}""")
        val store = InMemoryProtonSessionStore()
        val api = apiClient(backend, store) { now }

        val credentials = api.createSession()

        assertEquals(3, backend.requests.size)
        assertEquals("\"tok-retry-ok\"", credentials.sessionJson)
        assertTrue(api.hasActiveSession())
    }

    @Test
    fun `502 exhausted after max retries throws IOException without clearing session`() = runTest {
        val now = 11_000_000L
        val initial = activeCredentials(now)
        val store = InMemoryProtonSessionStore(initial)
        val backend = FakeBackend()
        backend.enqueue(502, """{"error":"Upstream request failed"}""")
        backend.enqueue(502, """{"error":"Upstream request failed"}""")
        backend.enqueue(502, """{"error":"Upstream request failed"}""")
        val api = apiClient(backend, store) { now }

        var caught: IOException? = null
        try {
            api.fetchServers()
        } catch (e: IOException) {
            caught = e
        }

        assertNotNull(caught)
        assertFalse(caught is ProtonSessionExpiredException)
        assertEquals(3, backend.requests.size)
        assertEquals(initial, store.current())
    }

    @Test
    fun `network IOException triggers TLS-split fallback for session and servers`() = runTest {
        val now = 15_000_000L
        val progress = mutableListOf<String>()
        val primaryCalls = mutableListOf<String>()
        val splitBackend = FakeBackend()
        splitBackend.enqueue(200, """{"ok":true,"session":"tok-split"}""")
        splitBackend.enqueue(200, """{"ok":true,"servers":[$validServerJson]}""")

        val failingPrimary = OkHttpClient.Builder()
            .addInterceptor { chain ->
                primaryCalls += chain.request().url.encodedPath
                throw IOException("simulated DPI reset")
            }
            .build()

        val api = ProtonApiClient(
            client = failingPrimary,
            baseUrl = "https://proton.test",
            sessionStore = InMemoryProtonSessionStore(),
            clock = { now },
            retryDelayMillis = { 0L },
            tlsSplitClient = splitBackend.client()
        )

        val servers = api.fetchServers(onProgress = { progress += it })

        assertEquals(1, servers.size)
        assertEquals("s1", servers[0].id)
        assertEquals(listOf("/api/proton/session", "/api/proton/servers"), primaryCalls)
        assertEquals(
            listOf("/api/proton/session", "/api/proton/servers"),
            splitBackend.requests.map { it.path }
        )
        assertTrue(progress.any { it.contains("TLS-split") })
    }

    @Test
    fun `HTTP 403 and 500 do not trigger TLS-split client`() = runTest {
        for (statusCode in listOf(403, 500)) {
            val now = 16_000_000L
            val store = InMemoryProtonSessionStore(activeCredentials(now))
            val primaryBackend = FakeBackend()
            primaryBackend.enqueue(statusCode, """{"ok":false,"error":"http error $statusCode"}""")
            val splitBackend = FakeBackend()

            val api = ProtonApiClient(
                client = primaryBackend.client(),
                baseUrl = "https://proton.test",
                sessionStore = store,
                clock = { now },
                retryDelayMillis = { 0L },
                tlsSplitClient = splitBackend.client()
            )

            runCatching { api.fetchServers() }

            assertEquals(1, primaryBackend.requests.size)
            assertTrue(
                "tlsSplitClient must not be called for HTTP $statusCode",
                splitBackend.requests.isEmpty()
            )
        }
    }
}

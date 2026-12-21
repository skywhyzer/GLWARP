package com.glwarp.app.core

import com.glwarp.app.model.InMemoryProtonSessionStore
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.ProtonSessionStore
import com.glwarp.app.model.ProtonStoredCredentials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thrown when the Proton VPN session is missing, rejected with HTTP 401/403, or reported as an
 * expired token/session by the API. Stored credentials are cleared before this is thrown.
 */
class ProtonSessionExpiredException(
    message: String = ProtonDefaults.SESSION_EXPIRED_MESSAGE
) : IOException(message)

/**
 * Client for the Proton VPN companion API (`warp-api.cfd`). Manages session creation/reuse,
 * server list fetching, and registration of a locally generated Ed25519 client public key.
 */
class ProtonApiClient(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = BASE_URL,
    private val keyGenerator: ProtonKeyGenerator = ProtonKeyGenerator(),
    private val sessionStore: ProtonSessionStore = InMemoryProtonSessionStore(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxRetryAttempts: Int = DEFAULT_MAX_RETRY_ATTEMPTS,
    private val retryDelayMillis: (Int) -> Long = { attempt -> 500L * attempt },
    private val tlsSplitClient: OkHttpClient = defaultTlsSplitClient(client)
) {

    private val mutex = Mutex()

    private data class RawHttpResponse(val code: Int, val body: String)

    fun cachedCredentials(): ProtonStoredCredentials = sessionStore.current()

    fun hasActiveSession(): Boolean = sessionStore.current().hasActiveSession(clock())

    fun remainingSessionMillis(): Long {
        val now = clock()
        val current = sessionStore.current()
        if (!current.hasActiveSession(now)) return 0L
        return (current.sessionExpiresAtMillis - now).coerceAtLeast(0L)
    }

    suspend fun resetSession() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                clearSessionOnly()
            }
        }
    }

    suspend fun createSession(): ProtonStoredCredentials = withContext(Dispatchers.IO) {
        mutex.withLock {
            createSessionLocked(null)
        }
    }

    suspend fun ensureSession(): ProtonStoredCredentials = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureSessionLocked(null)
        }
    }

    suspend fun fetchServers(
        forceNewSession: Boolean = false,
        onProgress: ((String) -> Unit)? = null
    ): List<ProtonServer> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (forceNewSession) {
                clearSessionOnly()
                onProgress?.invoke("Создание новой сессии Proton VPN…")
            }
            val session = ensureSessionLocked(
                onProgress = if (forceNewSession) null else onProgress
            )
            onProgress?.invoke("Загрузка списка серверов Proton VPN…")
            val payload = JSONObject().put("session", parseStoredSessionValue(session.sessionJson))
            val json = parseResponse(
                executePostWithRetry("/api/proton/servers", payload.toString(), onProgress)
            )
            val servers = json.optJSONArray("servers")
                ?: throw IOException("Некорректный ответ API Proton VPN: отсутствует список серверов")
            buildList {
                for (i in 0 until servers.length()) {
                    val item = servers.optJSONObject(i) ?: continue
                    add(
                        ProtonServer(
                            id = item.optTrimmedString("id"),
                            name = item.optTrimmedString("name"),
                            exitCountry = item.optTrimmedString("exitCountry"),
                            city = item.optTrimmedString("city"),
                            load = if (item.has("load") && !item.isNull("load")) {
                                item.optInt("load", 0)
                            } else {
                                0
                            },
                            entryIp = item.optTrimmedString("entryIp"),
                            publicKey = item.optTrimmedString("publicKey")
                        )
                    )
                }
            }
        }
    }

    suspend fun ensureClientKeyAndCertificate(
        onProgress: ((String) -> Unit)? = null
    ): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cached = sessionStore.current()
            // Persistent certificate/key: reuse offline even if the API session TTL elapsed,
            // otherwise saved Proton profiles would get a new PrivateKey on every session reset.
            if (cached.wgPrivateKeyBase64.isNotBlank() && cached.certificateRegistered) {
                return@withLock cached.wgPrivateKeyBase64
            }
            val session = ensureSessionLocked(onProgress)
            onProgress?.invoke("Генерация ключей Proton VPN…")
            val material = keyGenerator.generate()
            onProgress?.invoke("Регистрация сертификата Proton VPN…")
            val payload = JSONObject()
                .put("session", parseStoredSessionValue(session.sessionJson))
                .put("clientPublicKey", material.publicKeyPem)
                .put("persistent", true)
            val response = executePostWithRetry(
                "/api/proton/certificate",
                payload.toString(),
                onProgress
            )
            if (!isCertificateConflict(response)) {
                parseResponse(response)
            }
            sessionStore.update {
                it.copy(
                    wgPrivateKeyBase64 = material.wgPrivateKeyBase64,
                    certificateRegistered = true
                )
            }
            material.wgPrivateKeyBase64
        }
    }

    private fun isCertificateConflict(response: RawHttpResponse): Boolean {
        if (response.code == 409) return true
        val raw = response.body.trim()
        if (raw.isEmpty()) return false
        val json = runCatching { JSONObject(raw) }.getOrNull()
        if (json != null) {
            if (json.optInt("code", 0) == 2500) return true
            val haystack = extractErrorText(json).lowercase(Locale.US)
            if (haystack.contains("fingerprint conflict") ||
                haystack.contains("already registered") ||
                haystack.contains("already exists")
            ) {
                return true
            }
        }
        val lowerRaw = raw.lowercase(Locale.US)
        return lowerRaw.contains("fingerprint conflict") ||
            lowerRaw.contains("\"code\":2500") ||
            lowerRaw.contains("\"code\": 2500")
    }

    private suspend fun ensureSessionLocked(
        onProgress: ((String) -> Unit)?
    ): ProtonStoredCredentials {
        val current = sessionStore.current()
        if (current.hasActiveSession(clock())) return current
        onProgress?.invoke("Создание сессии Proton VPN…")
        return createSessionLocked(onProgress)
    }

    private suspend fun createSessionLocked(
        onProgress: ((String) -> Unit)?
    ): ProtonStoredCredentials {
        val json = parseResponse(
            executePostWithRetry("/api/proton/session", "{}", onProgress)
        )
        if (!json.has("session") || json.isNull("session")) {
            throw IOException("Некорректный ответ API Proton VPN: отсутствует поле session")
        }
        val rawSession = encodeSessionRawValue(json.get("session"))
        val now = clock()
        sessionStore.update { current ->
            current.copy(
                sessionJson = rawSession,
                sessionCreatedAtMillis = now,
                sessionExpiresAtMillis = now + ProtonDefaults.SESSION_TTL_MS
            )
        }
        return sessionStore.current()
    }

    private suspend fun executePostWithRetry(
        path: String,
        bodyJson: String,
        onProgress: ((String) -> Unit)? = null
    ): RawHttpResponse {
        val totalAttempts = maxRetryAttempts.coerceAtLeast(1)
        var lastException: IOException? = null
        var lastResponse: RawHttpResponse? = null
        var useTlsSplit = false

        for (attempt in 1..totalAttempts) {
            if (attempt > 1) {
                runCatching { client.connectionPool.evictAll() }
                runCatching { tlsSplitClient.connectionPool.evictAll() }
                onProgress?.invoke("Повтор запроса к Proton VPN ($attempt/$totalAttempts)…")
                val waitMs = retryDelayMillis(attempt - 1).coerceAtLeast(0L)
                if (waitMs > 0L) delay(waitMs)
            }
            try {
                val response = if (!useTlsSplit) {
                    try {
                        executePost(client, path, bodyJson)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: IOException) {
                        runCatching { client.connectionPool.evictAll() }
                        useTlsSplit = true
                        onProgress?.invoke("Повтор запроса к Proton VPN (TLS-split)…")
                        executePost(tlsSplitClient, path, bodyJson)
                    }
                } else {
                    executePost(tlsSplitClient, path, bodyJson)
                }
                lastResponse = response
                if (!isRetryableHttpCode(response.code) || attempt == totalAttempts) {
                    return response
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                lastException = e
                if (attempt == totalAttempts) {
                    throw e
                }
            }
        }
        lastResponse?.let { return it }
        throw lastException ?: IOException("Ошибка сети Proton VPN")
    }

    private fun isRetryableHttpCode(code: Int): Boolean =
        code == 408 || code == 429 || code == 502 || code == 503 || code == 504 || code in 520..526

    private suspend fun executePost(
        httpClient: OkHttpClient,
        path: String,
        bodyJson: String
    ): RawHttpResponse {
        val url = baseUrl.trimEnd('/') + path
        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isCancelled) return
                    val isTimeout = e is SocketTimeoutException ||
                        e.message?.contains("timeout", ignoreCase = true) == true
                    val message = if (isTimeout) {
                        "Превышено время ожидания ответа Proton VPN. Попробуйте ещё раз."
                    } else {
                        "Ошибка сети Proton VPN: ${e.message ?: e.javaClass.simpleName}"
                    }
                    continuation.resumeWithException(IOException(message, e))
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val code = resp.code
                        val body = resp.body?.string().orEmpty()
                        if (continuation.isCancelled) return
                        continuation.resume(RawHttpResponse(code, body))
                    }
                }
            })
        }
    }

    private fun parseResponse(response: RawHttpResponse): JSONObject {
        val code = response.code
        if (code == 401 || code == 403) {
            clearSessionOnly()
            throw ProtonSessionExpiredException()
        }
        val raw = response.body.trim()
        if (raw.isEmpty()) {
            if (code !in 200..299) {
                throw IOException("Ошибка API Proton VPN: HTTP $code (пустой ответ)")
            }
            throw IOException("Некорректный ответ API Proton VPN: пустой ответ")
        }
        val json = try {
            JSONObject(raw)
        } catch (e: Exception) {
            if (code !in 200..299) {
                throw IOException("Ошибка API Proton VPN: HTTP $code", e)
            }
            throw IOException("Некорректный ответ API Proton VPN: некорректный JSON", e)
        }
        val ok = if (json.has("ok")) json.optBoolean("ok", false) else code in 200..299
        if (!ok || code !in 200..299) {
            val errorText = extractErrorText(json).ifBlank { raw.take(300) }
            val haystack = errorText.lowercase(Locale.US)
            if (code != 409 && (haystack.contains("token") || haystack.contains("session"))) {
                clearSessionOnly()
                throw ProtonSessionExpiredException()
            }
            throw IOException(
                "Ошибка API Proton VPN: ${errorText.ifBlank { "HTTP $code" }}"
            )
        }
        return json
    }

    private fun extractErrorText(json: JSONObject): String {
        val parts = mutableListOf<String>()
        for (key in ERROR_KEYS) {
            if (!json.has(key) || json.isNull(key)) continue
            val value = json.opt(key)
            val text = when (value) {
                null, JSONObject.NULL -> ""
                is String -> value
                is JSONObject, is JSONArray -> value.toString()
                else -> value.toString()
            }.trim()
            if (text.isNotEmpty()) parts += text
        }
        return parts.joinToString("; ")
    }

    private fun clearSessionOnly() {
        sessionStore.update { current ->
            current.copy(
                sessionJson = "",
                sessionCreatedAtMillis = 0L,
                sessionExpiresAtMillis = 0L
            )
        }
    }

    private fun encodeSessionRawValue(value: Any): String = when (value) {
        JSONObject.NULL -> throw IOException("Некорректный ответ API Proton VPN: пустая сессия")
        is String -> JSONObject.quote(value)
        is JSONObject -> value.toString()
        is JSONArray -> value.toString()
        is Number, is Boolean -> value.toString()
        else -> throw IOException("Некорректный ответ API Proton VPN: неподдерживаемый формат сессии")
    }

    private fun parseStoredSessionValue(sessionJson: String): Any {
        val trimmed = sessionJson.trim()
        if (trimmed.isEmpty()) {
            throw ProtonSessionExpiredException()
        }
        val parsed = try {
            JSONTokener(trimmed).nextValue()
        } catch (e: Exception) {
            throw IOException("Некорректные данные сессии Proton VPN", e)
        }
        if (parsed == null || parsed == JSONObject.NULL) {
            throw IOException("Некорректные данные сессии Proton VPN")
        }
        return parsed
    }

    private fun JSONObject.optTrimmedString(key: String): String =
        if (has(key) && !isNull(key)) optString(key, "").trim() else ""

    companion object {
        const val BASE_URL = "https://warp-api.cfd"
        private const val DEFAULT_MAX_RETRY_ATTEMPTS = 3
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val ERROR_KEYS = listOf("error", "message", "detail", "reason")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(ResilientDns())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        fun defaultTlsSplitClient(base: OkHttpClient): OkHttpClient {
            val builder = base.newBuilder()
                .socketFactory(TlsSplitSocketFactory())
            val baseDns = base.dns
            if (baseDns is ResilientDns) {
                builder.dns(baseDns.asDohPreferred())
            }
            return builder.build()
        }
    }
}

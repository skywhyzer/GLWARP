package com.glwarp.app.core

import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.model.WarpKeySource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.amnezia.awg.crypto.KeyPair
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Fetches and caches Cloudflare WARP (WireGuard) credentials, preferring direct local
 * Cloudflare registration (with an automatic TLS ClientHello SNI split retry on network/TLS
 * failures) and falling back to redundant API mirrors.
 */
class WarpApiClient(
    private val client: OkHttpClient = defaultClient(),
    private val cloudflareRegUrl: String = CLOUDFLARE_REG_URL,
    private val mirrorEndpoints: List<String> = WARP_ENDPOINTS,
    private val keyPairFactory: () -> KeyPair = { KeyPair() },
    private val tlsSplitClient: OkHttpClient = defaultTlsSplitClient(client),
    private val onLog: ((title: String, detail: String?) -> Unit)? = null
) {

    private val directCloudflareClient: OkHttpClient = client.newBuilder()
        .connectTimeout(DIRECT_CF_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(DIRECT_CF_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(DIRECT_CF_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private class HttpStatusException(val code: Int) : IOException("HTTP $code")
    private class InvalidResponseException(message: String) : IOException(message)

    @Volatile
    private var cachedWarp: WarpCredentials? = null

    private val warpMutex = Mutex()

    /**
     * Fetches WARP WireGuard credentials, returning the cached session credentials unless
     * [forceRefresh] is true. Order:
     * 1. Direct local registration with Cloudflare via [client].
     * 2. On network/TLS [IOException], retry direct registration via [tlsSplitClient].
     * 3. On remaining failure (or HTTP/JSON error), fall back to [mirrorEndpoints].
     */
    suspend fun fetchWarpConfig(
        forceRefresh: Boolean = false,
        onProgress: ((String) -> Unit)? = null
    ): WarpCredentials {
        if (!forceRefresh) {
            cachedWarp?.let { return it }
        }
        return warpMutex.withLock {
            if (!forceRefresh) {
                cachedWarp?.let { return@withLock it }
            }
            val creds = withContext(Dispatchers.IO) {
                var directError: String
                var shouldTryTlsSplit = false
                try {
                    onProgress?.invoke("Регистрация ключей в Cloudflare…")
                    return@withContext registerLocallyWithCloudflare(directCloudflareClient)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HttpStatusException) {
                    directError = e.message ?: "HTTP ${e.code}"
                    onLog?.invoke("WARP: прямой запрос к Cloudflare", directError)
                } catch (e: InvalidResponseException) {
                    directError = e.message ?: e.javaClass.simpleName
                    onLog?.invoke("WARP: некорректный ответ Cloudflare", directError)
                } catch (e: IOException) {
                    directError = e.message ?: e.javaClass.simpleName
                    onLog?.invoke("WARP: сбой прямого запроса к Cloudflare", directError)
                    shouldTryTlsSplit = true
                } catch (e: Exception) {
                    directError = e.message ?: e.javaClass.simpleName
                    onLog?.invoke("WARP: ошибка регистрации Cloudflare", directError)
                }

                runCatching { directCloudflareClient.connectionPool.evictAll() }
                runCatching { client.connectionPool.evictAll() }

                if (shouldTryTlsSplit) {
                    try {
                        onProgress?.invoke("Повторная регистрация в Cloudflare (TLS-split)…")
                        return@withContext registerLocallyWithCloudflare(tlsSplitClient)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val splitError = e.message ?: e.javaClass.simpleName
                        onLog?.invoke("WARP: TLS-split к Cloudflare не сработал", splitError)
                        directError = "$directError; TLS-split: $splitError"
                    }
                }

                fetchFromEndpoints(
                    endpoints = mirrorEndpoints,
                    headers = mapOf("X-Client" to "WARP"),
                    kind = "WARP",
                    directError = directError,
                    onProgress = onProgress
                )
            }
            cachedWarp = creds
            creds
        }
    }

    /** Clears the in-memory credential cache. */
    fun clearCache() {
        cachedWarp = null
    }

    /** Returns true if WARP credentials are currently cached in memory. */
    fun hasCachedKeys(): Boolean = cachedWarp != null

    /** Returns the [WarpKeySource] of the currently cached credentials, if any. */
    fun cachedKeySource(): WarpKeySource? = cachedWarp?.source

    private fun registerLocallyWithCloudflare(httpClient: OkHttpClient): WarpCredentials {
        val keyPair = keyPairFactory()
        val privateKeyBase64 = keyPair.privateKey.toBase64()
        val publicKeyBase64 = keyPair.publicKey.toBase64()

        val tos = Instant.now().atOffset(ZoneOffset.UTC).format(TOS_FORMATTER)
        val payload = JSONObject().apply {
            put("key", publicKeyBase64)
            put("install_id", "")
            put("fcm_token", "")
            put("tos", tos)
            put("type", "Android")
            put("locale", "en_US")
        }.toString()

        val request = Request.Builder()
            .url(cloudflareRegUrl)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", CLOUDFLARE_USER_AGENT)
            .header("Content-Type", "application/json")
            .header("CF-Client-Version", CLOUDFLARE_CLIENT_VERSION)
            .header("Accept", "application/json")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code)
            }
            val body = response.body?.string()
                ?: throw InvalidResponseException("Empty response body")
            return try {
                parseCloudflareRegResponse(body, privateKeyBase64)
            } catch (e: InvalidResponseException) {
                throw e
            } catch (e: Exception) {
                throw InvalidResponseException(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Parses a Cloudflare `/reg` JSON payload together with the locally generated
     * [privateKeyBase64] into [WarpCredentials] marked as [WarpKeySource.LOCAL_CLOUDFLARE].
     */
    internal fun parseCloudflareRegResponse(
        jsonBody: String,
        privateKeyBase64: String
    ): WarpCredentials {
        val root = JSONObject(jsonBody)
        val config = root.optJSONObject("config")
            ?: throw InvalidResponseException("Missing 'config' object in Cloudflare response")
        val peers = config.optJSONArray("peers")?.takeIf { it.length() > 0 }
            ?: throw InvalidResponseException("Missing 'config.peers' in Cloudflare response")
        val peerPub = peers.optJSONObject(0)?.nonNullString("public_key").orEmpty()
        val iface = config.optJSONObject("interface")
            ?: throw InvalidResponseException("Missing 'config.interface' in Cloudflare response")
        val addresses = iface.optJSONObject("addresses")
            ?: throw InvalidResponseException("Missing 'config.interface.addresses' in Cloudflare response")
        val v4 = addresses.nonNullString("v4")
        val v6 = addresses.nonNullString("v6")

        if (privateKeyBase64.isBlank() || peerPub.isBlank() || v4.isBlank() || v6.isBlank()) {
            throw InvalidResponseException("Incomplete credential fields in Cloudflare registration response")
        }
        return WarpCredentials(
            privKey = privateKeyBase64,
            peerPub = peerPub,
            clientIpv4 = v4,
            clientIpv6 = v6,
            source = WarpKeySource.LOCAL_CLOUDFLARE
        )
    }

    private fun fetchFromEndpoints(
        endpoints: List<String>,
        headers: Map<String, String>,
        kind: String,
        directError: String? = null,
        onProgress: ((String) -> Unit)? = null
    ): WarpCredentials {
        val errors = mutableListOf<String>()
        for ((index, endpoint) in endpoints.withIndex()) {
            val requestBuilder = Request.Builder().url(endpoint).get()
            headers.forEach { (name, value) -> requestBuilder.header(name, value) }
            val request = requestBuilder.build()

            val mirrorError: String = try {
                onProgress?.invoke("Cloudflare недоступен — зеркало ${index + 1} из ${endpoints.size}…")
                return fetchMirrorCredentials(client, request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                e.message ?: "HTTP ${e.code}"
            } catch (e: InvalidResponseException) {
                e.message ?: e.javaClass.simpleName
            } catch (e: IOException) {
                val primaryError = e.message ?: e.javaClass.simpleName
                runCatching { client.connectionPool.evictAll() }
                try {
                    onProgress?.invoke("Зеркало ${index + 1} из ${endpoints.size} (TLS-split)…")
                    return fetchMirrorCredentials(tlsSplitClient, request)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (splitEx: Exception) {
                    val splitError = splitEx.message ?: splitEx.javaClass.simpleName
                    "$primaryError; TLS-split: $splitError"
                }
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }

            onLog?.invoke("WARP: зеркало ${index + 1}/${endpoints.size} недоступно", "$endpoint ($mirrorError)")
            errors += "$endpoint ($mirrorError)"
        }
        val mirrorFailure = "Failed to fetch $kind config from all ${endpoints.size} endpoints: ${errors.joinToString("; ")}"
        val message = if (directError != null) {
            "Cloudflare registration failed ($directError); $mirrorFailure"
        } else {
            mirrorFailure
        }
        throw IOException(message)
    }

    private fun fetchMirrorCredentials(
        httpClient: OkHttpClient,
        request: Request
    ): WarpCredentials {
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code)
            }
            val body = response.body?.string()
                ?: throw InvalidResponseException("Empty response body")
            return try {
                parseCredentials(body)
            } catch (e: InvalidResponseException) {
                throw e
            } catch (e: Exception) {
                throw InvalidResponseException(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun parseCredentials(jsonBody: String): WarpCredentials {
        val json = JSONObject(jsonBody)
        val privKey = json.nonNullString("privKey")
        val peerPub = json.nonNullString("peer_pub")
        val clientIpv4 = json.nonNullString("client_ipv4")
        val clientIpv6 = json.nonNullString("client_ipv6")
        if (privKey.isBlank() || peerPub.isBlank() || clientIpv4.isBlank() || clientIpv6.isBlank()) {
            throw IOException("Incomplete credential fields in API response")
        }
        return WarpCredentials(
            privKey = privKey,
            peerPub = peerPub,
            clientIpv4 = clientIpv4,
            clientIpv6 = clientIpv6,
            source = WarpKeySource.MIRROR
        )
    }

    private fun JSONObject.nonNullString(key: String): String =
        if (isNull(key)) "" else optString(key, "").trim()

    companion object {
        const val CLOUDFLARE_REG_URL = "https://api.cloudflareclient.com/v0a2158/reg"
        const val DIRECT_CF_TIMEOUT_SECONDS = 4L
        private const val CLOUDFLARE_USER_AGENT = "okhttp/3.12.1"
        private const val CLOUDFLARE_CLIENT_VERSION = "a-6.11-2223"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val TOS_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)

        val WARP_ENDPOINTS = listOf(
            "https://warp-vercel-murex.warp-api.cfd",
            "https://warp-netlify.warp-api.cfd",
            "https://warp-vercel-chi.warp-api.cfd",
            "https://warp-workers.warp-api.cfd"
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(ResilientDns())
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        fun defaultTlsSplitClient(base: OkHttpClient): OkHttpClient {
            val builder = base.newBuilder()
                .socketFactory(TlsSplitSocketFactory())
                .connectTimeout(DIRECT_CF_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(DIRECT_CF_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(DIRECT_CF_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
            val baseDns = base.dns
            if (baseDns is ResilientDns) {
                builder.dns(baseDns.asDohPreferred())
            }
            return builder.build()
        }
    }
}

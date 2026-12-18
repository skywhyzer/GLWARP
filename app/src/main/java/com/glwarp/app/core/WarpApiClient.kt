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
 * Cloudflare registration with automatic fallback to redundant API mirrors.
 */
class WarpApiClient(
    private val client: OkHttpClient = defaultClient(),
    private val cloudflareRegUrl: String = CLOUDFLARE_REG_URL,
    private val mirrorEndpoints: List<String> = WARP_ENDPOINTS,
    private val keyPairFactory: () -> KeyPair = { KeyPair() }
) {

    @Volatile
    private var cachedWarp: WarpCredentials? = null

    private val warpMutex = Mutex()

    /**
     * Fetches WARP WireGuard credentials, returning the cached session credentials unless
     * [forceRefresh] is true. Tries direct local registration with Cloudflare first on
     * [Dispatchers.IO], falling back to [mirrorEndpoints] on failure.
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
                val directError = try {
                    onProgress?.invoke("Регистрация ключей в Cloudflare…")
                    return@withContext registerLocallyWithCloudflare()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.message ?: e.javaClass.simpleName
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

    private fun registerLocallyWithCloudflare(): WarpCredentials {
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

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}")
            }
            val body = response.body?.string()
                ?: throw IOException("Empty response body")
            return parseCloudflareRegResponse(body, privateKeyBase64)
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
            ?: throw IOException("Missing 'config' object in Cloudflare response")
        val peers = config.optJSONArray("peers")?.takeIf { it.length() > 0 }
            ?: throw IOException("Missing 'config.peers' in Cloudflare response")
        val peerPub = peers.optJSONObject(0)?.nonNullString("public_key").orEmpty()
        val iface = config.optJSONObject("interface")
            ?: throw IOException("Missing 'config.interface' in Cloudflare response")
        val addresses = iface.optJSONObject("addresses")
            ?: throw IOException("Missing 'config.interface.addresses' in Cloudflare response")
        val v4 = addresses.nonNullString("v4")
        val v6 = addresses.nonNullString("v6")

        if (privateKeyBase64.isBlank() || peerPub.isBlank() || v4.isBlank() || v6.isBlank()) {
            throw IOException("Incomplete credential fields in Cloudflare registration response")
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
            try {
                onProgress?.invoke("Cloudflare недоступен — зеркало ${index + 1} из ${endpoints.size}…")
                val requestBuilder = Request.Builder().url(endpoint).get()
                headers.forEach { (name, value) -> requestBuilder.header(name, value) }

                client.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}")
                    }
                    val body = response.body?.string()
                        ?: throw IOException("Empty response body")
                    return parseCredentials(body)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors += "$endpoint (${e.message ?: e.javaClass.simpleName})"
            }
        }
        val mirrorFailure = "Failed to fetch $kind config from all ${endpoints.size} endpoints: ${errors.joinToString("; ")}"
        val message = if (directError != null) {
            "Cloudflare registration failed ($directError); $mirrorFailure"
        } else {
            mirrorFailure
        }
        throw IOException(message)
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
        private const val CLOUDFLARE_USER_AGENT = "okhttp/3.12.1"
        private const val CLOUDFLARE_CLIENT_VERSION = "a-6.11-2223"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val TOS_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)

        val WARP_ENDPOINTS = listOf(
            "https://warp-workers.warp-api.cfd",
            "https://warp-sub.warp-api.cfd",
            "https://warp-vercel-chi.warp-api.cfd",
            "https://warp-vercel-murex.warp-api.cfd",
            "https://warp-netlify.warp-api.cfd"
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(4, TimeUnit.SECONDS)
            .build()
    }
}

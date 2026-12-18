package com.glwarp.app.core

import com.glwarp.app.model.WarpCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Fetches and caches Cloudflare WARP (WireGuard) and MASQUE credentials from redundant API mirrors.
 */
class WarpApiClient(private val client: OkHttpClient = defaultClient()) {

    @Volatile
    private var cachedWarp: WarpCredentials? = null

    @Volatile
    private var cachedMasque: WarpCredentials? = null

    private val warpMutex = Mutex()
    private val masqueMutex = Mutex()

    /**
     * Fetches WARP WireGuard credentials, returning the cached session credentials unless
     * [forceRefresh] is true. Tries each mirror in [WARP_ENDPOINTS] sequentially on [Dispatchers.IO].
     */
    suspend fun fetchWarpConfig(forceRefresh: Boolean = false): WarpCredentials {
        if (!forceRefresh) {
            cachedWarp?.let { return it }
        }
        return warpMutex.withLock {
            if (!forceRefresh) {
                cachedWarp?.let { return@withLock it }
            }
            val creds = withContext(Dispatchers.IO) {
                fetchFromEndpoints(
                    endpoints = WARP_ENDPOINTS,
                    headers = mapOf("X-Client" to "WARP"),
                    kind = "WARP"
                )
            }
            cachedWarp = creds
            creds
        }
    }

    /**
     * Fetches MASQUE credentials, returning the cached session credentials unless
     * [forceRefresh] is true. Tries each mirror in [MASQUE_ENDPOINTS] sequentially on [Dispatchers.IO].
     */
    suspend fun fetchMasqueConfig(forceRefresh: Boolean = false): WarpCredentials {
        if (!forceRefresh) {
            cachedMasque?.let { return it }
        }
        return masqueMutex.withLock {
            if (!forceRefresh) {
                cachedMasque?.let { return@withLock it }
            }
            val creds = withContext(Dispatchers.IO) {
                fetchFromEndpoints(
                    endpoints = MASQUE_ENDPOINTS,
                    headers = emptyMap(),
                    kind = "MASQUE"
                )
            }
            cachedMasque = creds
            creds
        }
    }

    /** Clears both in-memory credential caches. */
    fun clearCache() {
        cachedWarp = null
        cachedMasque = null
    }

    /** Returns true if either WARP or MASQUE credentials are currently cached in memory. */
    fun hasCachedKeys(): Boolean = cachedWarp != null || cachedMasque != null

    private fun fetchFromEndpoints(
        endpoints: List<String>,
        headers: Map<String, String>,
        kind: String
    ): WarpCredentials {
        val errors = mutableListOf<String>()
        for (endpoint in endpoints) {
            try {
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
            } catch (e: Exception) {
                errors += "$endpoint (${e.message ?: e.javaClass.simpleName})"
            }
        }
        throw IOException(
            "Failed to fetch $kind config from all ${endpoints.size} endpoints: ${errors.joinToString("; ")}"
        )
    }

    private fun parseCredentials(jsonBody: String): WarpCredentials {
        val json = JSONObject(jsonBody)
        val privKey = json.getString("privKey")
        val peerPub = json.getString("peer_pub")
        val clientIpv4 = json.getString("client_ipv4")
        val clientIpv6 = json.getString("client_ipv6")
        if (privKey.isBlank() || peerPub.isBlank() || clientIpv4.isBlank() || clientIpv6.isBlank()) {
            throw IOException("Incomplete credential fields in API response")
        }
        return WarpCredentials(
            privKey = privKey,
            peerPub = peerPub,
            clientIpv4 = clientIpv4,
            clientIpv6 = clientIpv6
        )
    }

    companion object {
        val WARP_ENDPOINTS = listOf(
            "https://warp-workers.warp-api.cfd",
            "https://warp-sub.warp-api.cfd",
            "https://warp-vercel-chi.warp-api.cfd",
            "https://warp-vercel-murex.warp-api.cfd",
            "https://warp-netlify.warp-api.cfd"
        )

        val MASQUE_ENDPOINTS = listOf(
            "https://masque-workers.warp-api.cfd",
            "https://masque-vercel.warp-api.cfd"
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }
}

package com.glwarp.app.core

import com.glwarp.app.model.AiProxyCheckResult
import com.glwarp.app.model.AiProxyDirectCheck
import com.glwarp.app.model.AiProxyStatus
import com.glwarp.app.model.AiProxyTunnelCheck
import com.glwarp.app.model.DEFAULT_AI_PROXY_COUNTRY
import com.glwarp.app.model.SelfHostedServerConfig
import com.glwarp.app.model.ServerAwgParams
import com.glwarp.app.model.ServerCreateClientRequest
import com.glwarp.app.model.ServerCreatedClientResult
import com.glwarp.app.model.ServerInfo
import com.glwarp.app.model.ServerPeerInfo
import com.glwarp.app.model.ServerRotatePortResult
import com.glwarp.app.model.ServerStatusSnapshot
import com.glwarp.app.model.ServerTrafficInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ServerApiException(
    val httpCode: Int? = null,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * HTTP client for the self-hosted GLWARP VPS management API.
 * Enforces strict TLS by default or fail-closed leaf certificate SHA-256 pinning when configured.
 * Never logs Authorization headers or API tokens.
 */
class ServerApiClient(
    baseClient: OkHttpClient? = null,
    private val onDiagnosticLog: ((title: String, detail: String, isError: Boolean) -> Unit)? = null
) {
    private val defaultClient: OkHttpClient = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
        .dns(ipv4FirstDns)
        .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val mutationClient: OkHttpClient = defaultClient.newBuilder()
        .readTimeout(MUTATION_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .writeTimeout(MUTATION_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .callTimeout(MUTATION_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    private val pinnedClientsLock = Any()
    private val pinnedClients = object : LinkedHashMap<String, OkHttpClient>(
        MAX_PINNED_CLIENTS,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, OkHttpClient>?): Boolean =
            size > MAX_PINNED_CLIENTS
    }

    /**
     * Evicts idle pooled connections across default, mutation, and pinned clients (e.g. after VPN
     * state changes so subsequent requests do not stall on stale sockets).
     */
    fun evictConnectionPools() {
        runCatching { defaultClient.connectionPool.evictAll() }
        runCatching { mutationClient.connectionPool.evictAll() }
        val pinned = synchronized(pinnedClientsLock) { pinnedClients.values.toList() }
        for (client in pinned) {
            runCatching { client.connectionPool.evictAll() }
        }
    }

    suspend fun fetchStatus(
        config: SelfHostedServerConfig,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<ServerStatusSnapshot> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val client = resolveClient(config.certSha256Pin)
            val url = baseUrl.newBuilder().addPathSegment("status").build()
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get()
                .build()

            val body = executeWithOptionalRetry(client, request, allowSingleRetry = true)
            parseStatusJson(body, fetchedAtMillis = nowMillis)
        }.onFailure { err ->
            val mappedMessage = mapException(err)
            onDiagnosticLog?.invoke("API сервера: ошибка", mappedMessage, true)
        }
    }

    suspend fun createClient(
        config: SelfHostedServerConfig,
        request: ServerCreateClientRequest
    ): Result<ServerCreatedClientResult> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val clientName = request.name.trim()
            if (clientName.isEmpty()) {
                throw ServerApiException(message = "Укажите имя клиента.")
            }
            val client = resolveMutationClient(config.certSha256Pin)
            val url = baseUrl.newBuilder().addPathSegment("clients").build()
            val payload = JSONObject().apply {
                put("name", clientName)
                put("awg_mode", request.awgMode)
                put("junk_preset", request.junkPreset)
                if (request.sni.isNotBlank()) {
                    put("sni", request.sni.trim())
                }
                if (request.port != null) {
                    put("port", request.port)
                }
            }.toString()

            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val body = executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            parseCreatedClientJson(body)
        }
    }

    suspend fun renameClient(
        config: SelfHostedServerConfig,
        peerId: String,
        newName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val cleanPeerId = peerId.trim()
            val cleanName = newName.trim()
            if (cleanPeerId.isEmpty()) {
                throw ServerApiException(message = "Не указан идентификатор пира.")
            }
            if (cleanName.isEmpty()) {
                throw ServerApiException(message = "Укажите новое имя клиента.")
            }
            val client = resolveMutationClient(config.certSha256Pin)
            val url = baseUrl.newBuilder()
                .addPathSegment("clients")
                .addPathSegment(cleanPeerId)
                .build()
            val payload = JSONObject().apply {
                put("name", cleanName)
            }.toString()

            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            Unit
        }
    }

    suspend fun deleteClient(
        config: SelfHostedServerConfig,
        peerId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val cleanPeerId = peerId.trim()
            if (cleanPeerId.isEmpty()) {
                throw ServerApiException(message = "Не указан идентификатор пира.")
            }
            val client = resolveMutationClient(config.certSha256Pin)
            val url = baseUrl.newBuilder()
                .addPathSegment("clients")
                .addPathSegment(cleanPeerId)
                .build()

            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .delete()
                .build()

            executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            Unit
        }
    }

    suspend fun rotatePort(
        config: SelfHostedServerConfig,
        port: Int? = null,
        hoppingRange: String? = null,
        random: Boolean = false
    ): Result<ServerRotatePortResult> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val client = resolveMutationClient(config.certSha256Pin)
            val url = baseUrl.newBuilder().addPathSegment("rotate-port").build()
            val payload = JSONObject().apply {
                if (port != null) {
                    put("port", port)
                }
                if (!hoppingRange.isNullOrBlank()) {
                    put("hopping_range", hoppingRange.trim())
                }
                put("random", random)
            }.toString()

            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val body = executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            parseRotatePortJson(body)
        }
    }

    suspend fun checkAiProxy(
        config: SelfHostedServerConfig,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<AiProxyCheckResult> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val client = resolveClientWithTimeout(config.certSha256Pin, AI_PROXY_CHECK_TIMEOUT_SEC)
            val url = baseUrl.newBuilder()
                .addPathSegment("ai-proxy")
                .addPathSegment("check")
                .build()
            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val body = executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            parseAiProxyCheckJson(body, checkedAtMillis = nowMillis)
        }
    }

    suspend fun installAiProxy(
        config: SelfHostedServerConfig,
        country: String = DEFAULT_AI_PROXY_COUNTRY,
        presets: List<String> = listOf("google_ai"),
        customDomains: List<String> = emptyList()
    ): Result<AiProxyStatus> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val client = resolveClientWithTimeout(config.certSha256Pin, AI_PROXY_INSTALL_TIMEOUT_SEC)
            val url = baseUrl.newBuilder()
                .addPathSegment("ai-proxy")
                .addPathSegment("install")
                .build()
            val payload = JSONObject().apply {
                put("country", country.trim().uppercase(Locale.US))
                put("presets", JSONArray(presets))
                put("custom_domains", JSONArray(customDomains))
            }.toString()
            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val body = executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            parseAiProxyActionResponse(body)
        }
    }

    suspend fun toggleAiProxy(
        config: SelfHostedServerConfig,
        enabled: Boolean
    ): Result<AiProxyStatus> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val client = resolveClientWithTimeout(config.certSha256Pin, AI_PROXY_ACTION_TIMEOUT_SEC)
            val url = baseUrl.newBuilder()
                .addPathSegment("ai-proxy")
                .addPathSegment("toggle")
                .build()
            val payload = JSONObject().apply {
                put("enabled", enabled)
            }.toString()
            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val body = executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            parseAiProxyActionResponse(body)
        }
    }

    suspend fun updateAiProxyConfig(
        config: SelfHostedServerConfig,
        country: String,
        presets: List<String>,
        customDomains: List<String>
    ): Result<AiProxyStatus> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val client = resolveClientWithTimeout(config.certSha256Pin, AI_PROXY_ACTION_TIMEOUT_SEC)
            val url = baseUrl.newBuilder()
                .addPathSegment("ai-proxy")
                .addPathSegment("config")
                .build()
            val payload = JSONObject().apply {
                put("country", country.trim().uppercase(Locale.US))
                put("presets", JSONArray(presets))
                put("custom_domains", JSONArray(customDomains))
            }.toString()
            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val body = executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            parseAiProxyActionResponse(body)
        }
    }

    suspend fun rotateAiProxyIp(
        config: SelfHostedServerConfig
    ): Result<AiProxyStatus> = withContext(Dispatchers.IO) {
        runCatchingApi {
            val baseUrl = validateAndParseBaseUrl(config)
            val token = config.apiToken.trim()
            val client = resolveClientWithTimeout(config.certSha256Pin, AI_PROXY_ACTION_TIMEOUT_SEC)
            val url = baseUrl.newBuilder()
                .addPathSegment("ai-proxy")
                .addPathSegment("rotate")
                .build()
            val httpRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val body = executeWithOptionalRetry(client, httpRequest, allowSingleRetry = false)
            parseAiProxyActionResponse(body)
        }
    }

    private fun resolveMutationClient(rawPin: String): OkHttpClient =
        if (rawPin.isBlank()) {
            mutationClient
        } else {
            resolveClient(rawPin).newBuilder()
                .readTimeout(MUTATION_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                .writeTimeout(MUTATION_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                .callTimeout(MUTATION_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
                .build()
        }

    private fun resolveClientWithTimeout(rawPin: String, timeoutSec: Long): OkHttpClient =
        resolveClient(rawPin).newBuilder()
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(timeoutSec, TimeUnit.SECONDS)
            .callTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()

    internal inline fun <T> runCatchingApi(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ServerApiException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(ServerApiException(message = mapException(e), cause = e))
    }

    private fun validateAndParseBaseUrl(config: SelfHostedServerConfig): HttpUrl {
        if (config.apiBaseUrl.isBlank()) {
            throw ServerApiException(message = "Не указан адрес API сервера.")
        }
        if (config.apiToken.isBlank()) {
            throw ServerApiException(message = "Не указан токен доступа к API сервера.")
        }
        val normalized = normalizeApiBaseUrl(config.apiBaseUrl)
        return normalized.toHttpUrlOrNull()
            ?: throw ServerApiException(message = "Некорректный адрес API сервера.")
    }

    private fun resolveClient(rawPin: String): OkHttpClient {
        if (rawPin.isBlank()) return defaultClient
        val normalizedPin = normalizeCertSha256(rawPin)
        if (!HEX_64_REGEX.matches(normalizedPin)) {
            throw ServerApiException(
                message = "Некорректный отпечаток TLS-сертификата (нужно 64 hex-символа)."
            )
        }
        synchronized(pinnedClientsLock) {
            pinnedClients[normalizedPin]?.let { return it }
            val pinned = buildPinnedClient(normalizedPin)
            pinnedClients[normalizedPin] = pinned
            return pinned
        }
    }

    private fun buildPinnedClient(expectedHexPin: String): OkHttpClient {
        val expectedBytes = decodeHex(expectedHexPin)
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Client certificates are not supported")
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                    ?: throw SSLPeerUnverifiedException(PIN_MISMATCH_MESSAGE)
                val actualBytes = sha256Digest(leaf.encoded)
                if (!MessageDigest.isEqual(actualBytes, expectedBytes)) {
                    val actualHex = encodeHex(actualBytes)
                    throw SSLPeerUnverifiedException(
                        "$PIN_MISMATCH_MESSAGE (ожидался ${expectedHexPin.take(8)}…, получен ${actualHex.take(8)}…)"
                    )
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val hostnameVerifier = HostnameVerifier { _, session ->
            val leaf = session.peerCertificates.firstOrNull() as? X509Certificate
                ?: return@HostnameVerifier false
            val actualBytes = sha256Digest(leaf.encoded)
            MessageDigest.isEqual(actualBytes, expectedBytes)
        }

        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustManager), null)

        return defaultClient.newBuilder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(hostnameVerifier)
            .build()
    }

    private suspend fun executeWithOptionalRetry(
        client: OkHttpClient,
        request: Request,
        allowSingleRetry: Boolean
    ): String {
        val maxAttempts = if (allowSingleRetry) 2 else 1
        var lastError: IOException? = null
        for (attempt in 1..maxAttempts) {
            try {
                return executeCancellable(client, request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ServerApiException) {
                throw e
            } catch (e: SSLException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                if (attempt >= maxAttempts) {
                    throw e
                }
                evictConnectionPools()
            }
        }
        throw lastError ?: IOException("Не удалось выполнить запрос к серверу.")
    }

    private suspend fun executeCancellable(client: OkHttpClient, request: Request): String =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val bodyText = response.use { resp ->
                            val text = resp.body.string()
                            if (!resp.isSuccessful) {
                                throw ServerApiException(
                                    httpCode = resp.code,
                                    message = mapHttpError(resp.code, text)
                                )
                            }
                            text
                        }
                        if (continuation.isActive) {
                            continuation.resume(bodyText)
                        }
                    } catch (e: Throwable) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(e)
                        }
                    }
                }
            })
        }

    companion object {
        private const val CONNECT_TIMEOUT_SEC = 5L
        private const val READ_TIMEOUT_SEC = 8L
        private const val WRITE_TIMEOUT_SEC = 8L
        private const val CALL_TIMEOUT_SEC = 8L
        private const val MUTATION_READ_TIMEOUT_SEC = 30L
        private const val MUTATION_CALL_TIMEOUT_SEC = 35L
        private const val AI_PROXY_CHECK_TIMEOUT_SEC = 35L
        private const val AI_PROXY_ACTION_TIMEOUT_SEC = 65L
        private const val AI_PROXY_INSTALL_TIMEOUT_SEC = 180L
        private const val MAX_PINNED_CLIENTS = 8
        private const val DEFAULT_API_PATH = "/api/glwarp"
        private const val PIN_MISMATCH_MESSAGE = "Несовпадение TLS-сертификата сервера"

        private val ipv4FirstDns = Dns { hostname ->
            InetAddress.getAllByName(hostname).sortedBy { addr ->
                when (addr) {
                    is Inet4Address -> 0
                    is Inet6Address -> 2
                    else -> 1
                }
            }
        }

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")
        private const val HEX_CHARS = "0123456789abcdef"

        internal fun normalizeApiBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) {
                throw ServerApiException(message = "Не указан адрес API сервера.")
            }
            val lower = trimmed.lowercase(Locale.US)
            val isHttps = lower.startsWith("https://")
            val isHttp = lower.startsWith("http://")
            if (!isHttps && !isHttp) {
                throw ServerApiException(message = "Адрес API должен начинаться с https://.")
            }
            val canonicalScheme = if (isHttps) {
                "https://" + trimmed.substring("https://".length)
            } else {
                "http://" + trimmed.substring("http://".length)
            }
            val parsed = canonicalScheme.toHttpUrlOrNull()
                ?: throw ServerApiException(message = "Некорректный адрес API сервера.")
            if (isHttp && !isLocalhost(parsed.host)) {
                throw ServerApiException(message = "Адрес API должен начинаться с https://.")
            }
            val encodedPath = parsed.encodedPath.trimEnd('/')
            val builder = parsed.newBuilder()
                .query(null)
                .fragment(null)
            if (encodedPath.isEmpty()) {
                builder.encodedPath(DEFAULT_API_PATH)
            } else {
                builder.encodedPath(encodedPath)
            }
            return builder.build().toString().trimEnd('/')
        }

        internal fun normalizeCertSha256(raw: String): String =
            raw.replace(":", "")
                .replace(" ", "")
                .replace("\t", "")
                .replace("\n", "")
                .replace("\r", "")
                .lowercase(Locale.US)

        internal fun parseStatusJson(
            jsonText: String,
            fetchedAtMillis: Long = System.currentTimeMillis()
        ): ServerStatusSnapshot {
            val root = parseJsonObject(jsonText)
            val serverObj = root.optJSONObject("server") ?: root
            val trafficObj = root.optJSONObject("traffic") ?: JSONObject()
            val peersArr = root.optJSONArray("peers")
            val awgObj = root.optJSONObject("awg") ?: JSONObject()

            val server = ServerInfo(
                externalIp = serverObj.optFirstString("external_ip", "externalIp", "ip"),
                listenPort = serverObj.optFirstInt("listen_port", "listenPort", default = 443),
                hoppingRange = serverObj.optFirstString("hopping_range", "hoppingRange"),
                awgVersion = serverObj.optFirstString("awg_version", "awgVersion"),
                uptimeSeconds = serverObj.optFirstLong("uptime_seconds", "uptimeSeconds").coerceAtLeast(0L),
                loadAverage = parseLoadAverage(serverObj),
                nginxStatus = serverObj.optFirstString("nginx_status", "nginxStatus", default = "unknown"),
                awgStatus = serverObj.optFirstString("awg_status", "awgStatus", default = "unknown"),
                blocklistStatus = serverObj.optFirstString("blocklist_status", "blocklistStatus", default = "unknown"),
                sshPort = serverObj.optInt("ssh_port", serverObj.optInt("sshPort", 22)).coerceIn(1, 65535)
            )

            val traffic = ServerTrafficInfo(
                rxBytes = trafficObj.optFirstLong("rx_bytes", "rxBytes").coerceAtLeast(0L),
                txBytes = trafficObj.optFirstLong("tx_bytes", "txBytes").coerceAtLeast(0L),
                rxToday = trafficObj.optFirstLong("rx_today", "rxToday").coerceAtLeast(0L),
                txToday = trafficObj.optFirstLong("tx_today", "txToday").coerceAtLeast(0L),
                rxMonth = trafficObj.optFirstLong("rx_month", "rxMonth").coerceAtLeast(0L),
                txMonth = trafficObj.optFirstLong("tx_month", "txMonth").coerceAtLeast(0L)
            )

            val peers = buildList {
                if (peersArr != null) {
                    for (i in 0 until peersArr.length()) {
                        val item = peersArr.optJSONObject(i) ?: continue
                        val id = item.optFirstString("id", "public_key_prefix", "publicKeyPrefix")
                        if (id.isEmpty()) continue
                        add(
                            ServerPeerInfo(
                                id = id,
                                publicKeyPrefix = item.optFirstString("public_key_prefix", "publicKeyPrefix"),
                                name = item.optFirstString("name"),
                                allowedIps = item.optFirstString("allowed_ips", "allowedIps"),
                                latestHandshakeEpochSec = item.optFirstLong(
                                    "latest_handshake_epoch_sec",
                                    "latest_handshake",
                                    "latestHandshakeEpochSec"
                                ).coerceAtLeast(0L),
                                rxBytes = item.optFirstLong("rx_bytes", "rxBytes").coerceAtLeast(0L),
                                txBytes = item.optFirstLong("tx_bytes", "txBytes").coerceAtLeast(0L),
                                active = item.optFlexibleBoolean("active")
                            )
                        )
                    }
                }
            }

            val awg = ServerAwgParams(
                jc = awgObj.optFirstInt("jc", default = 0),
                jmin = awgObj.optFirstInt("jmin", default = 0),
                jmax = awgObj.optFirstInt("jmax", default = 0),
                s1 = awgObj.optFirstInt("s1", default = 0),
                s2 = awgObj.optFirstInt("s2", default = 0),
                s3 = awgObj.optFirstInt("s3", default = 0),
                s4 = awgObj.optFirstInt("s4", default = 0),
                h1 = awgObj.optFirstString("h1"),
                h2 = awgObj.optFirstString("h2"),
                h3 = awgObj.optFirstString("h3"),
                h4 = awgObj.optFirstString("h4"),
                disableCookies = awgObj.optFlexibleBoolean("disable_cookies", "disableCookies"),
                contentPaddingAddition = awgObj.optFirstString("content_padding_addition", "contentPaddingAddition"),
                mtu = awgObj.optFirstInt("mtu", default = 1280),
                randomTrailers = awgObj.optFlexibleBoolean("random_trailers", "randomTrailers")
            )

            val apiVersion = root.optFirstInt("api_version", "apiVersion", default = 1).coerceAtLeast(1)
            val aiProxyObj = root.optJSONObject("ai_proxy") ?: root.optJSONObject("aiProxy")
            val aiProxy = aiProxyObj?.let { parseAiProxyStatusObject(it) }

            return ServerStatusSnapshot(
                fetchedAtMillis = fetchedAtMillis,
                apiVersion = apiVersion,
                server = server,
                traffic = traffic,
                peers = peers,
                awg = awg,
                aiProxy = aiProxy
            )
        }

        internal fun parseAiProxyStatusObject(obj: JSONObject): AiProxyStatus {
            val presetsArr = obj.optJSONArray("presets")
            val presets = buildList {
                if (presetsArr != null) {
                    for (i in 0 until presetsArr.length()) {
                        val v = presetsArr.optString(i, "").trim().lowercase(Locale.US)
                        if (v.isNotEmpty() && !contains(v)) add(v)
                    }
                }
            }
            val customArr = obj.optJSONArray("custom_domains") ?: obj.optJSONArray("customDomains")
            val customDomains = buildList {
                if (customArr != null) {
                    for (i in 0 until customArr.length()) {
                        val v = customArr.optString(i, "").trim().lowercase(Locale.US)
                        if (v.isNotEmpty() && !contains(v)) add(v)
                    }
                }
            }
            return AiProxyStatus(
                installed = obj.optFlexibleBoolean("installed"),
                enabled = obj.optFlexibleBoolean("enabled"),
                country = obj.optFirstString("country", default = DEFAULT_AI_PROXY_COUNTRY).uppercase(Locale.US),
                presets = presets,
                customDomains = customDomains,
                psiphonStatus = obj.optFirstString("psiphon_status", "psiphonStatus", default = "inactive"),
                singboxStatus = obj.optFirstString("singbox_status", "singboxStatus", default = "inactive"),
                tproxyStatus = obj.optFirstString("tproxy_status", "tproxyStatus", default = "inactive"),
                exitIp = obj.optFirstString("exit_ip", "exitIp"),
                exitCountry = obj.optFirstString("exit_country", "exitCountry").uppercase(Locale.US)
            )
        }

        internal fun parseAiProxyActionResponse(jsonText: String): AiProxyStatus {
            val root = parseJsonObject(jsonText)
            val obj = root.optJSONObject("ai_proxy") ?: root.optJSONObject("aiProxy") ?: root
            return parseAiProxyStatusObject(obj)
        }

        internal fun parseAiProxyCheckJson(
            jsonText: String,
            checkedAtMillis: Long = System.currentTimeMillis()
        ): AiProxyCheckResult {
            val root = parseJsonObject(jsonText)
            val directObj = root.optJSONObject("direct") ?: JSONObject()
            val psiphonObj = root.optJSONObject("psiphon")
            val aiProxyObj = root.optJSONObject("ai_proxy") ?: root.optJSONObject("aiProxy")

            val direct = AiProxyDirectCheck(
                ip = directObj.optFirstString("ip"),
                googleCountry = directObj.optFirstString("google_country", "googleCountry").uppercase(Locale.US),
                youtubeCountry = directObj.optFirstString("youtube_country", "youtubeCountry").uppercase(Locale.US),
                googleStatus = directObj.optFirstInt("google_status", "googleStatus", default = 0),
                googleSorry = directObj.optFlexibleBoolean("google_sorry", "googleSorry"),
                geminiStatus = directObj.optFirstInt("gemini_status", "geminiStatus", default = 0),
                geminiOk = directObj.optFlexibleBoolean("gemini_ok", "geminiOk"),
                chatgptStatus = directObj.optFirstInt("chatgpt_status", "chatgptStatus", default = 0),
                chatgptOk = directObj.optFlexibleBoolean("chatgpt_ok", "chatgptOk"),
                claudeStatus = directObj.optFirstInt("claude_status", "claudeStatus", default = 0),
                claudeOk = directObj.optFlexibleBoolean("claude_ok", "claudeOk")
            )

            val psiphon = psiphonObj?.let { p ->
                AiProxyTunnelCheck(
                    active = p.optFlexibleBoolean("active"),
                    exitIp = p.optFirstString("exit_ip", "exitIp"),
                    exitCountry = p.optFirstString("exit_country", "exitCountry").uppercase(Locale.US),
                    googleStatus = p.optFirstInt("google_status", "googleStatus", default = 0),
                    googleSorry = p.optFlexibleBoolean("google_sorry", "googleSorry"),
                    youtubeCountry = p.optFirstString("youtube_country", "youtubeCountry").uppercase(Locale.US),
                    ok = p.optFlexibleBoolean("ok"),
                    geminiStatus = p.optFirstInt("gemini_status", "geminiStatus", default = 0),
                    geminiOk = p.optNullableFlexibleBoolean("gemini_ok", "geminiOk"),
                    chatgptOk = p.optNullableFlexibleBoolean("chatgpt_ok", "chatgptOk"),
                    claudeOk = p.optNullableFlexibleBoolean("claude_ok", "claudeOk")
                )
            }

            return AiProxyCheckResult(
                needsAiProxy = root.optFlexibleBoolean("needs_ai_proxy", "needsAiProxy"),
                direct = direct,
                psiphon = psiphon,
                aiProxy = aiProxyObj?.let { parseAiProxyStatusObject(it) },
                checkedAtMillis = checkedAtMillis
            )
        }

        internal fun parseCreatedClientJson(jsonText: String): ServerCreatedClientResult {
            val root = parseJsonObject(jsonText)
            val obj = root.optJSONObject("client") ?: root
            val conf = obj.optFirstString("conf", "config")
            return ServerCreatedClientResult(
                id = obj.optFirstString("id", "public_key_prefix", "publicKeyPrefix"),
                name = obj.optFirstString("name"),
                allowedIps = obj.optFirstString("allowed_ips", "allowedIps"),
                conf = conf,
                wgUri = obj.optFirstString("wg_uri", "wgUri", "uri"),
                qrPngBase64 = obj.optFirstString("qr_png_base64", "qrPngBase64")
            )
        }

        internal fun parseRotatePortJson(jsonText: String): ServerRotatePortResult {
            val root = parseJsonObject(jsonText)
            return ServerRotatePortResult(
                listenPort = root.optFirstInt("listen_port", "listenPort", default = 0),
                hoppingRange = root.optFirstString("hopping_range", "hoppingRange"),
                message = root.optFirstString("message")
            )
        }

        internal fun mapHttpError(code: Int, body: String): String {
            val detail = extractSafeErrorDetail(body)
            val suffix = if (detail.isNotEmpty()) ": $detail" else "."
            return when (code) {
                400 -> "Некорректный запрос к серверу (400)$suffix"
                401 -> "Неверный или устаревший токен API (401)."
                403 -> "Доступ к API запрещён (403)."
                404 -> "Ресурс не найден на сервере (404)$suffix"
                409 -> "Конфликт данных на сервере (409)$suffix"
                422 -> "Сервер отклонил параметры запроса (422)$suffix"
                429 -> "Слишком много запросов к API (429). Повторите позже."
                in 500..599 -> "Внутренняя ошибка API на сервере ($code)$suffix"
                else -> "Ошибка API сервера ($code)$suffix"
            }
        }

        internal fun mapException(error: Throwable): String {
            val chain = generateSequence(error) { it.cause }.take(8).toList()
            chain.filterIsInstance<ServerApiException>().firstOrNull()?.let { ex ->
                return ex.message.orEmpty().ifBlank { "Ошибка API сервера." }
            }
            chain.filterIsInstance<SSLPeerUnverifiedException>().firstOrNull()?.let { ex ->
                val msg = ex.message.orEmpty()
                return if (msg.contains("TLS", ignoreCase = true) ||
                    msg.contains("сертификат", ignoreCase = true)
                ) {
                    msg
                } else {
                    PIN_MISMATCH_MESSAGE
                }
            }
            if (chain.any { it is CertificateException || it is CertPathValidatorException }) {
                return "Сертификат сервера не доверен. Укажите SHA-256 отпечаток TLS в настройках API."
            }
            if (chain.any {
                    it is EOFException ||
                        it is ProtocolException ||
                        it.message?.contains("unexpected end of stream", ignoreCase = true) == true ||
                        it.message?.contains("Connection reset", ignoreCase = true) == true
                }
            ) {
                return "Сервер закрыл соединение без HTTP-ответа (проверьте адрес и порт API на VPS)."
            }
            if (chain.any { it is SocketTimeoutException }) {
                return "Таймаут запроса к серверу."
            }
            if (chain.any { it is UnknownHostException }) {
                return "Хост API-сервера не найден. Проверьте адрес."
            }
            if (chain.any { it is ConnectException }) {
                return "Сервер отклонил подключение к API."
            }
            if (chain.any { it is NoRouteToHostException }) {
                return "Нет маршрута до сервера."
            }
            if (chain.any { it is JSONException }) {
                return "Сервер вернул некорректный JSON-ответ."
            }
            if (chain.any { it is SSLException }) {
                return "Ошибка защищённого TLS-соединения с сервером."
            }
            return error.message.orEmpty().ifBlank { "Не удалось связаться с API сервера." }
        }

        private fun parseJsonObject(jsonText: String): JSONObject = try {
            JSONObject(jsonText)
        } catch (e: JSONException) {
            throw ServerApiException(message = "Сервер вернул некорректный JSON-ответ.", cause = e)
        }

        private fun isLocalhost(host: String): Boolean {
            val lower = host.lowercase(Locale.US)
            return lower == "127.0.0.1" || lower == "localhost" || lower == "::1" || lower == "[::1]"
        }

        private fun parseLoadAverage(serverObj: JSONObject): String {
            val key = when {
                serverObj.has("load_average") && !serverObj.isNull("load_average") -> "load_average"
                serverObj.has("loadAverage") && !serverObj.isNull("loadAverage") -> "loadAverage"
                else -> return ""
            }
            val value = serverObj.opt(key) ?: return ""
            return when (value) {
                is JSONArray -> {
                    buildList {
                        for (i in 0 until value.length()) {
                            val item = value.opt(i) ?: continue
                            add(item.toString())
                        }
                    }.joinToString(", ")
                }
                else -> value.toString().trim()
            }
        }

        private fun extractSafeErrorDetail(body: String): String {
            val trimmed = body.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("<")) return ""
            return try {
                val obj = JSONObject(trimmed)
                val msg = obj.optFirstString("error", "message", "detail")
                msg.take(160)
            } catch (_: Exception) {
                ""
            }
        }

        private fun sha256Digest(bytes: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(bytes)

        internal fun encodeHex(bytes: ByteArray): String =
            buildString(bytes.size * 2) {
                for (b in bytes) {
                    val v = b.toInt() and 0xFF
                    append(HEX_CHARS[v ushr 4])
                    append(HEX_CHARS[v and 0x0F])
                }
            }

        private fun decodeHex(hex: String): ByteArray {
            val len = hex.length
            val out = ByteArray(len / 2)
            var i = 0
            while (i < len) {
                out[i / 2] = ((hex[i].digitToInt(16) shl 4) + hex[i + 1].digitToInt(16)).toByte()
                i += 2
            }
            return out
        }

        private fun JSONObject.optFirstString(vararg keys: String, default: String = ""): String {
            for (key in keys) {
                if (has(key) && !isNull(key)) {
                    val value = optString(key, "")
                    if (value.isNotEmpty()) return value
                }
            }
            return default
        }

        private fun JSONObject.optFirstInt(vararg keys: String, default: Int): Int {
            for (key in keys) {
                if (has(key) && !isNull(key)) {
                    val raw = opt(key)
                    if (raw is Number) return raw.toInt()
                    if (raw is String) raw.trim().toIntOrNull()?.let { return it }
                }
            }
            return default
        }

        private fun JSONObject.optFirstLong(vararg keys: String): Long {
            for (key in keys) {
                if (has(key) && !isNull(key)) {
                    val raw = opt(key)
                    if (raw is Number) return raw.toLong()
                    if (raw is String) raw.trim().toLongOrNull()?.let { return it }
                }
            }
            return 0L
        }

        private fun JSONObject.optFlexibleBoolean(vararg keys: String): Boolean =
            optNullableFlexibleBoolean(*keys) ?: false

        private fun JSONObject.optNullableFlexibleBoolean(vararg keys: String): Boolean? {
            for (key in keys) {
                if (has(key) && !isNull(key)) {
                    val raw = opt(key)
                    when (raw) {
                        is Boolean -> return raw
                        is Number -> return raw.toInt() != 0
                        is String -> {
                            when (raw.trim().lowercase(Locale.US)) {
                                "true", "1", "yes", "on" -> return true
                                "false", "0", "no", "off" -> return false
                            }
                        }
                    }
                }
            }
            return null
        }
    }
}

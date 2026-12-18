package com.glwarp.app.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.glwarp.app.model.DiagnosticCheckItem
import com.glwarp.app.model.DiagnosticCheckStatus
import com.glwarp.app.model.DiagnosticReport
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.TunerGoal
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.VpnTrafficStats
import com.glwarp.app.model.extractEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Runs network, DNS, WARP API mirror, tunnel handshake, UDP endpoint, and Cloudflare exit checks
 * strictly off the main thread.
 */
class DiagnosticsEngine(
    private val appContext: Context,
    private val clientFactory: () -> OkHttpClient = { buildFreshClient() },
    private val tcpProbe: (host: String, port: Int, timeoutMs: Int) -> Boolean = ::defaultTcpProbe
) {

    suspend fun runFullDiagnostics(
        vpnStatus: VpnStatus,
        trafficStats: VpnTrafficStats,
        activeConfig: GeneratedConfig?,
        onProgress: (DiagnosticReport) -> Unit
    ): DiagnosticReport = withContext(Dispatchers.IO) {
        val runClient = clientFactory()
        try {
            val initialChecks = listOf(
                DiagnosticCheckItem("network", "Сеть устройства", DiagnosticCheckStatus.RUNNING, "Проверка подключения…"),
                DiagnosticCheckItem("whitelist", "Режим белых списков (БС)", DiagnosticCheckStatus.PENDING, "Ожидание…"),
                DiagnosticCheckItem("dns", "DNS-резолвер", DiagnosticCheckStatus.PENDING, "Ожидание…"),
                DiagnosticCheckItem("mirrors", "Серверы ключей WARP", DiagnosticCheckStatus.PENDING, "Ожидание…"),
                DiagnosticCheckItem("tunnel", "Туннель и Handshake", DiagnosticCheckStatus.PENDING, "Ожидание…"),
                DiagnosticCheckItem("endpoint", "UDP-эндпоинт профиля", DiagnosticCheckStatus.PENDING, "Ожидание…"),
                DiagnosticCheckItem("telegram", "Доступ к Telegram", DiagnosticCheckStatus.PENDING, "Ожидание…"),
                DiagnosticCheckItem("exit", "Выходной IP и страна", DiagnosticCheckStatus.PENDING, "Ожидание…")
            )

            var report = DiagnosticReport(
                isRunning = true,
                checks = initialChecks
            )
            onProgress(report)

            fun updateCheck(id: String, status: DiagnosticCheckStatus, detail: String) {
                report = report.copy(
                    checks = report.checks.map { if (it.id == id) it.copy(status = status, detail = detail) else it }
                )
                onProgress(report)
            }

            // 1. Network
            val networkCheck = checkNetwork()
            updateCheck("network", networkCheck.first, networkCheck.second)

            // 1a. Indirect Whitelist Mode (БС) check
            updateCheck("whitelist", DiagnosticCheckStatus.RUNNING, "Проверка 1.1.1.1:443 и 8.8.8.8:443…")
            val whitelistResult = evaluateWhitelistMode(vpnStatus.state, networkCheck.first) { host, port, timeoutMs ->
                withContext(Dispatchers.IO) { tcpProbe(host, port, timeoutMs) }
            }
            report = report.copy(whitelistSuspected = whitelistResult.suspected)
            updateCheck("whitelist", whitelistResult.status, whitelistResult.detail)

            // 2. DNS
            updateCheck("dns", DiagnosticCheckStatus.RUNNING, "Резолв cloudflare.com…")
            val dnsCheck = checkDns()
            updateCheck("dns", dnsCheck.first, dnsCheck.second)

            // 3. WARP key mirrors
            updateCheck("mirrors", DiagnosticCheckStatus.RUNNING, "Проверка ${WarpApiClient.WARP_ENDPOINTS.size} зеркал…")
            val mirrorsCheck = checkWarpMirrors(runClient)
            updateCheck("mirrors", mirrorsCheck.first, mirrorsCheck.second)

            // 4. Tunnel & Handshake
            val tunnelCheck = checkTunnelAndHandshake(vpnStatus, trafficStats)
            updateCheck("tunnel", tunnelCheck.first, tunnelCheck.second)

            // 5. Endpoint UDP reachability check
            updateCheck("endpoint", DiagnosticCheckStatus.RUNNING, "Проверка адреса и порта…")
            val endpointToCheck = vpnStatus.endpoint.ifBlank { activeConfig?.extractEndpoint().orEmpty() }
            val endpointCheck = checkUdpEndpoint(endpointToCheck)
            updateCheck("endpoint", endpointCheck.first, endpointCheck.second)

            // 5a. Telegram DC TCP reachability check
            updateCheck("telegram", DiagnosticCheckStatus.RUNNING, "Проверка серверов Telegram (DC2 / DC4 / DC5)…")
            val telegramCheck = checkTelegramServers()
            updateCheck("telegram", telegramCheck.first, telegramCheck.second)

            // 6. Cloudflare trace (exit IP + country + WARP status)
            updateCheck("exit", DiagnosticCheckStatus.RUNNING, "Запрос Cloudflare trace…")
            val exitTrace = checkCloudflareTrace(runClient)
            report = report.copy(
                exitIp = exitTrace.ip,
                exitCountryCode = exitTrace.loc,
                exitColo = exitTrace.colo,
                warpState = exitTrace.warp
            )
            updateCheck("exit", exitTrace.status, exitTrace.detail)

            val (summaryTitle, summaryAdvice) = buildSummary(report, vpnStatus)
            val completed = report.copy(
                isRunning = false,
                completedAtMillis = System.currentTimeMillis(),
                summaryTitle = summaryTitle,
                summaryAdvice = summaryAdvice
            )
            onProgress(completed)
            completed
        } finally {
            runCatching { runClient.connectionPool.evictAll() }
        }
    }

    data class TunnelTrafficCheckResult(
        val httpsOk: Boolean,
        val telegramOk: Boolean,
        val warpActive: Boolean,
        val payload48kOk: Boolean = false,
        val dnsOk: Boolean = false,
        val latencyMs: Long = 0L,
        val exitColo: String? = null,
        val exitCountryCode: String? = null,
        val speedKbps: Int = 0
    ) {
        val isFullyWorking: Boolean get() = httpsOk && telegramOk

        fun matchesGoal(goal: TunerGoal): Boolean = when (goal) {
            TunerGoal.TELEGRAM_AND_WEB -> httpsOk && payload48kOk && telegramOk
            TunerGoal.WEB_ONLY -> httpsOk && payload48kOk
        }
    }

    data class WhitelistProbeResult(
        val status: DiagnosticCheckStatus,
        val detail: String,
        val suspected: Boolean
    )

    /**
     * Runs a fast concurrent liveness check through the active tunnel: HTTPS Cloudflare trace
     * (`1.1.1.1/cdn-cgi/trace`) and TCP reachability to Telegram DC2/DC5 on port 443.
     */
    suspend fun verifyTunnelTraffic(): TunnelTrafficCheckResult = withContext(Dispatchers.IO) {
        val client = clientFactory().newBuilder()
            .connectTimeout(TRAFFIC_CHECK_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(TRAFFIC_CHECK_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(TRAFFIC_CHECK_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        try {
            coroutineScope {
                val httpsDeferred = async { probeCloudflareHttpsDetailed(client) }
                val tgDeferred = async { probeTelegramReachability() }
                val trace = httpsDeferred.await()
                val telegramOk = tgDeferred.await()
                TunnelTrafficCheckResult(
                    httpsOk = trace.httpsOk,
                    telegramOk = telegramOk,
                    warpActive = trace.warpActive,
                    latencyMs = trace.latencyMs,
                    exitColo = trace.exitColo,
                    exitCountryCode = trace.exitCountryCode
                )
            }
        } finally {
            runCatching { client.connectionPool.evictAll() }
        }
    }

    /**
     * Neutral liveness probe for live tunnel verification in RU mobile networks: checks lightweight
     * `generate_204` endpoints concurrently (3 s per probe, at most ~3 s total), without using
     * Telegram as a hard kill trigger. Returns `httpsOk = true` when at least one neutral HTTPS
     * endpoint responds through the tunnel.
     */
    suspend fun verifyTunnelConnectivity(): TunnelTrafficCheckResult = withContext(Dispatchers.IO) {
        val probes = NEUTRAL_CONNECTIVITY_PROBES
        val results = coroutineScope {
            probes.map { (url, timeoutSec) ->
                async {
                    val client = clientFactory().newBuilder()
                        .connectTimeout(timeoutSec, TimeUnit.SECONDS)
                        .readTimeout(timeoutSec, TimeUnit.SECONDS)
                        .callTimeout(timeoutSec, TimeUnit.SECONDS)
                        .retryOnConnectionFailure(false)
                        .build()
                    try {
                        probeNeutralHttps(client, url)
                    } finally {
                        runCatching { client.connectionPool.evictAll() }
                    }
                }
            }.awaitAll()
        }
        val successfulLatency = results.firstOrNull { it.first }?.second
        if (successfulLatency != null) {
            TunnelTrafficCheckResult(
                httpsOk = true,
                telegramOk = false,
                warpActive = false,
                latencyMs = successfulLatency,
                exitColo = null,
                exitCountryCode = null
            )
        } else {
            TunnelTrafficCheckResult(
                httpsOk = false,
                telegramOk = false,
                warpActive = false,
                latencyMs = 0L,
                exitColo = null,
                exitCountryCode = null
            )
        }
    }

    private fun probeNeutralHttps(client: OkHttpClient, url: String): Pair<Boolean, Long> {
        val start = System.currentTimeMillis()
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Cache-Control", "no-cache")
                .header("Connection", "close")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val ok = resp.code in 200..399
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                ok to elapsed
            }
        }.getOrDefault(false to 0L)
    }

    /**
     * Runs an extended tunnel verification checking Cloudflare trace (with latency + colo),
     * 48 KB HTTPS download over DNS (detects MTU blackholes and 16 KB DPI throttling), and
     * Telegram DC TCP:443 + HTTPS reachability when [requireTelegram] is true.
     */
    suspend fun verifyTunnelTrafficDetailed(requireTelegram: Boolean = true): TunnelTrafficCheckResult =
        withContext(Dispatchers.IO) {
            val client = clientFactory().newBuilder()
                .connectTimeout(TRAFFIC_CHECK_TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(DETAILED_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                .callTimeout(DETAILED_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build()
            try {
                coroutineScope {
                    val traceDeferred = async { probeCloudflareHttpsDetailed(client) }
                    val payloadDeferred = async { probePayload48k(client) }
                    val tgDcDeferred = if (requireTelegram) {
                        async { probeTelegramReachability() }
                    } else {
                        null
                    }
                    val tgHttpsDeferred = if (requireTelegram) {
                        async { probeTelegramHttps(client) }
                    } else {
                        null
                    }

                    val trace = traceDeferred.await()
                    val payload = payloadDeferred.await()
                    val telegramOk = if (requireTelegram) {
                        val dcOk = tgDcDeferred?.await() == true
                        val tgHttpsOk = tgHttpsDeferred?.await() == true
                        dcOk && tgHttpsOk
                    } else {
                        true
                    }

                    TunnelTrafficCheckResult(
                        httpsOk = trace.httpsOk,
                        telegramOk = telegramOk,
                        warpActive = trace.warpActive,
                        payload48kOk = payload.payloadOk,
                        dnsOk = payload.dnsOk,
                        latencyMs = trace.latencyMs,
                        exitColo = trace.exitColo,
                        exitCountryCode = trace.exitCountryCode,
                        speedKbps = payload.speedKbps
                    )
                }
            } finally {
                runCatching { client.connectionPool.evictAll() }
            }
        }

    /**
     * Runs the Whitelist Mode (БС) preflight probe on the direct operator network.
     */
    internal suspend fun runWhitelistPreflight(): WhitelistProbeResult = withContext(Dispatchers.IO) {
        val networkCheck = checkNetwork()
        evaluateWhitelistMode(
            vpnState = VpnConnectionState.DISCONNECTED,
            networkStatus = networkCheck.first
        ) { host, port, timeoutMs ->
            withContext(Dispatchers.IO) { tcpProbe(host, port, timeoutMs) }
        }
    }

    private data class DetailedTraceProbe(
        val httpsOk: Boolean,
        val warpActive: Boolean,
        val latencyMs: Long,
        val exitColo: String?,
        val exitCountryCode: String?
    )

    private fun probeCloudflareHttpsDetailed(client: OkHttpClient): DetailedTraceProbe {
        val start = System.currentTimeMillis()
        return runCatching {
            val req = Request.Builder()
                .url("https://1.1.1.1/cdn-cgi/trace")
                .header("Cache-Control", "no-cache")
                .header("Connection", "close")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@runCatching DetailedTraceProbe(false, false, 0L, null, null)
                }
                val body = resp.body?.string().orEmpty()
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                var warpLine: String? = null
                var colo: String? = null
                var loc: String? = null
                for (line in body.lineSequence()) {
                    val idx = line.indexOf('=')
                    if (idx <= 0) continue
                    val key = line.substring(0, idx).trim().lowercase(Locale.US)
                    val value = line.substring(idx + 1).trim()
                    when (key) {
                        "warp" -> warpLine = value.lowercase(Locale.US)
                        "colo" -> colo = value.takeIf { it.isNotBlank() }
                        "loc" -> loc = value.uppercase(Locale.US).takeIf { it.isNotBlank() }
                    }
                }
                DetailedTraceProbe(
                    httpsOk = true,
                    warpActive = warpLine == "on" || warpLine == "plus",
                    latencyMs = latency,
                    exitColo = colo,
                    exitCountryCode = loc
                )
            }
        }.getOrDefault(DetailedTraceProbe(false, false, 0L, null, null))
    }

    private data class PayloadProbeResult(
        val dnsOk: Boolean,
        val payloadOk: Boolean,
        val speedKbps: Int
    )

    private fun probePayload48k(client: OkHttpClient): PayloadProbeResult {
        val start = System.currentTimeMillis()
        return runCatching {
            val req = Request.Builder()
                .url(PAYLOAD_PROBE_URL)
                .header("Cache-Control", "no-cache")
                .header("Connection", "close")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching PayloadProbeResult(false, false, 0)
                val body = resp.body ?: return@runCatching PayloadProbeResult(true, false, 0)
                var totalRead = 0L
                val buf = ByteArray(8192)
                body.byteStream().use { stream ->
                    while (totalRead < PAYLOAD_TARGET_BYTES) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        totalRead += n
                    }
                }
                val elapsedMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val payloadOk = totalRead >= MIN_PAYLOAD_BYTES
                val speedKbps = if (payloadOk) ((totalRead * 8L) / elapsedMs).toInt() else 0
                PayloadProbeResult(
                    dnsOk = true,
                    payloadOk = payloadOk,
                    speedKbps = speedKbps
                )
            }
        }.getOrDefault(PayloadProbeResult(false, false, 0))
    }

    private fun probeTelegramHttps(client: OkHttpClient): Boolean = runCatching {
        val req = Request.Builder()
            .url(TELEGRAM_HTTPS_URL)
            .header("Cache-Control", "no-cache")
            .header("Connection", "close")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            resp.code in 200..499
        }
    }.getOrDefault(false)

    private suspend fun probeTelegramReachability(): Boolean = coroutineScope {
        val dc2 = async { tcpProbe(TELEGRAM_DC2_HOST, TELEGRAM_PORT, TELEGRAM_PROBE_TIMEOUT_MS) }
        val dc4 = async { tcpProbe(TELEGRAM_DC4_HOST, TELEGRAM_PORT, TELEGRAM_PROBE_TIMEOUT_MS) }
        val dc5 = async { tcpProbe(TELEGRAM_DC5_HOST, TELEGRAM_PORT, TELEGRAM_PROBE_TIMEOUT_MS) }
        dc2.await() || dc4.await() || dc5.await()
    }

    private suspend fun checkTelegramServers(): Pair<DiagnosticCheckStatus, String> = coroutineScope {
        val (dc2Ok, dc4Ok, dc5Ok) = withContext(Dispatchers.IO) {
            val dc2 = async { tcpProbe(TELEGRAM_DC2_HOST, TELEGRAM_PORT, TELEGRAM_PROBE_TIMEOUT_MS) }
            val dc4 = async { tcpProbe(TELEGRAM_DC4_HOST, TELEGRAM_PORT, TELEGRAM_PROBE_TIMEOUT_MS) }
            val dc5 = async { tcpProbe(TELEGRAM_DC5_HOST, TELEGRAM_PORT, TELEGRAM_PROBE_TIMEOUT_MS) }
            Triple(dc2.await(), dc4.await(), dc5.await())
        }
        val reachableLabels = buildList {
            if (dc2Ok) add("DC2")
            if (dc4Ok) add("DC4")
            if (dc5Ok) add("DC5")
        }
        when {
            reachableLabels.size == 3 ->
                DiagnosticCheckStatus.OK to "Серверы Telegram доступны (DC2, DC4 и DC5 отвечают)"
            reachableLabels.isNotEmpty() ->
                DiagnosticCheckStatus.OK to "Telegram доступен (отвечают: ${reachableLabels.joinToString(", ")})"
            else ->
                DiagnosticCheckStatus.ERROR to "Серверы Telegram не отвечают — попробуйте «Сменить SNI» или «Автоподбор порта и SNI»"
        }
    }

    private fun checkNetwork(): Pair<DiagnosticCheckStatus, String> {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return DiagnosticCheckStatus.ERROR to "Не удалось получить состояние сети"
        val active = cm.activeNetwork
            ?: return DiagnosticCheckStatus.ERROR to "Нет активного сетевого подключения"
        val caps = cm.getNetworkCapabilities(active)
            ?: return DiagnosticCheckStatus.WARNING to "Параметры сети недоступны"

        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val transports = buildList {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("Wi-Fi")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("Мобильная сеть")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("Ethernet")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
        }.joinToString(" + ").ifBlank { "Сеть" }

        return when {
            !hasInternet -> DiagnosticCheckStatus.ERROR to "$transports (нет выхода в интернет)"
            validated -> DiagnosticCheckStatus.OK to "$transports — интернет подтверждён"
            else -> DiagnosticCheckStatus.WARNING to "$transports — соединение есть, но доступ не подтверждён"
        }
    }

    private fun checkDns(): Pair<DiagnosticCheckStatus, String> {
        return try {
            val start = System.currentTimeMillis()
            val cfAddrs = InetAddress.getAllByName("cloudflare.com")
            val engageAddrs = InetAddress.getAllByName("engage.cloudflareclient.com")
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            if (cfAddrs.isNotEmpty() && engageAddrs.isNotEmpty()) {
                DiagnosticCheckStatus.OK to "Домены резолвятся за ${elapsed} мс"
            } else {
                DiagnosticCheckStatus.WARNING to "Пустой DNS-ответ"
            }
        } catch (e: Exception) {
            DiagnosticCheckStatus.ERROR to "Ошибка DNS: ${e.localizedMessage ?: e.javaClass.simpleName}"
        }
    }

    private suspend fun checkWarpMirrors(runClient: OkHttpClient): Pair<DiagnosticCheckStatus, String> = withContext(Dispatchers.IO) {
        val results = WarpApiClient.WARP_ENDPOINTS.map { url ->
            async {
                val start = System.currentTimeMillis()
                runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("Connection", "close")
                        .head()
                        .build()
                    runClient.newCall(req).execute().use { resp ->
                        val ms = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        // Any HTTP reply means the mirror itself is reachable over TLS.
                        (resp.code < 500) to ms
                    }
                }.getOrElse { false to 0L }
            }
        }.awaitAll()

        val reachableTimes = results.filter { it.first }.map { it.second }
        val total = WarpApiClient.WARP_ENDPOINTS.size
        when {
            reachableTimes.isEmpty() ->
                DiagnosticCheckStatus.ERROR to "0 из $total зеркал доступны (возможна блокировка или нет сети)"
            reachableTimes.size < total ->
                DiagnosticCheckStatus.WARNING to "${reachableTimes.size} из $total зеркал доступны (мин. ${reachableTimes.min()} мс)"
            else ->
                DiagnosticCheckStatus.OK to "Все $total из $total зеркал доступны (мин. ${reachableTimes.min()} мс)"
        }
    }

    private fun checkTunnelAndHandshake(
        vpnStatus: VpnStatus,
        trafficStats: VpnTrafficStats
    ): Pair<DiagnosticCheckStatus, String> {
        return when (vpnStatus.state) {
            VpnConnectionState.CONNECTED -> {
                val now = System.currentTimeMillis()
                val ageSec = if (trafficStats.lastHandshakeMillis > 0L) {
                    ((now - trafficStats.lastHandshakeMillis).coerceAtLeast(0L)) / 1000L
                } else {
                    null
                }
                val connectedSec = if (vpnStatus.connectedSinceMillis > 0L) {
                    ((now - vpnStatus.connectedSinceMillis).coerceAtLeast(0L)) / 1000L
                } else {
                    0L
                }
                when {
                    ageSec != null && ageSec <= 180L ->
                        DiagnosticCheckStatus.OK to "Подключён • Handshake ${ageSec}с назад (↓ ${formatBytes(trafficStats.rxBytes)}, ↑ ${formatBytes(trafficStats.txBytes)})"
                    ageSec != null ->
                        DiagnosticCheckStatus.WARNING to "Handshake устарел (${ageSec}с назад) — стоит сменить порт"
                    connectedSec >= 8L ->
                        DiagnosticCheckStatus.WARNING to "Нет Handshake уже ${connectedSec}с — провайдер режет порт или мусор"
                    else ->
                        DiagnosticCheckStatus.OK to "Туннель запускается, ожидание первого Handshake"
                }
            }
            VpnConnectionState.ERROR ->
                DiagnosticCheckStatus.ERROR to (vpnStatus.errorMessage ?: "Ошибка запуска туннеля")
            VpnConnectionState.CONNECTING ->
                DiagnosticCheckStatus.WARNING to "Идёт подключение…"
            VpnConnectionState.DISCONNECTING ->
                DiagnosticCheckStatus.WARNING to "Идёт отключение…"
            VpnConnectionState.DISCONNECTED ->
                DiagnosticCheckStatus.OK to "VPN сейчас отключён (проверка шла по прямой сети)"
        }
    }

    private fun checkUdpEndpoint(endpoint: String): Pair<DiagnosticCheckStatus, String> {
        if (endpoint.isBlank()) {
            return DiagnosticCheckStatus.WARNING to "Профиль ещё не выбран (создастся автоматически при старте)"
        }
        val (host, port) = splitHostPort(endpoint)
        if (host.isBlank() || port == null || port !in 1..65535) {
            return DiagnosticCheckStatus.ERROR to "Некорректный формат Endpoint: $endpoint"
        }
        return try {
            val start = System.currentTimeMillis()
            val address = InetAddress.getByName(host)
            DatagramSocket().use { socket ->
                socket.soTimeout = 1500
                socket.connect(InetSocketAddress(address, port))
            }
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            DiagnosticCheckStatus.OK to "$endpoint (${address.hostAddress}) • UDP-сокет готов (${elapsed} мс)"
        } catch (e: Exception) {
            DiagnosticCheckStatus.ERROR to "Ошибка проверки $endpoint: ${e.localizedMessage ?: e.javaClass.simpleName}"
        }
    }

    private data class TraceCheckResult(
        val status: DiagnosticCheckStatus,
        val detail: String,
        val ip: String?,
        val loc: String?,
        val colo: String?,
        val warp: String?
    )

    private fun checkCloudflareTrace(runClient: OkHttpClient): TraceCheckResult {
        val traceUrls = listOf(
            "https://1.1.1.1/cdn-cgi/trace",
            "https://cloudflare.com/cdn-cgi/trace"
        )
        var lastError: String? = null

        for (url in traceUrls) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache")
                    .header("Connection", "close")
                    .get()
                    .build()
                runClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = "Cloudflare trace вернул HTTP ${resp.code}"
                        return@use
                    }
                    val body = resp.body?.string().orEmpty()
                    val map = body.lineSequence()
                        .mapNotNull { line ->
                            val idx = line.indexOf('=')
                            if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
                        }
                        .toMap()
                    val ip = map["ip"]
                    val loc = map["loc"]
                    val colo = map["colo"]
                    val warp = map["warp"]
                    val countryText = formatCountry(loc)
                    val warpLabel = when (warp?.lowercase(Locale.US)) {
                        "on", "plus" -> "WARP активен ($warp)"
                        else -> "WARP не активен (${warp ?: "off"})"
                    }
                    val detailParts = listOfNotNull(
                        ip?.let { "IP: $it" },
                        countryText,
                        colo?.let { "узел $it" },
                        warpLabel
                    )
                    return TraceCheckResult(
                        status = DiagnosticCheckStatus.OK,
                        detail = detailParts.joinToString(" • "),
                        ip = ip,
                        loc = loc,
                        colo = colo,
                        warp = warp
                    )
                }
            } catch (e: Exception) {
                lastError = "Нет доступа к Cloudflare: ${e.localizedMessage ?: e.javaClass.simpleName}"
            }
        }

        return TraceCheckResult(
            status = DiagnosticCheckStatus.ERROR,
            detail = lastError ?: "Не удалось получить ответ от Cloudflare trace",
            ip = null,
            loc = null,
            colo = null,
            warp = null
        )
    }

    private fun splitHostPort(endpoint: String): Pair<String, Int?> {
        val trimmed = endpoint.trim()
        return when {
            trimmed.startsWith("[") && trimmed.contains("]:") -> {
                val host = trimmed.substring(1, trimmed.indexOf("]:"))
                val port = trimmed.substringAfter("]:").toIntOrNull()
                host to port
            }
            !trimmed.startsWith("[") && trimmed.count { it == ':' } >= 2 -> trimmed to null
            trimmed.contains(":") -> {
                val host = trimmed.substringBeforeLast(":")
                val port = trimmed.substringAfterLast(":").toIntOrNull()
                host to port
            }
            else -> trimmed to null
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatReportText(report: DiagnosticReport): String = buildString {
        appendLine("GLWARP Диагностика")
        if (report.summaryTitle.isNotBlank()) {
            appendLine("Итог: ${report.summaryTitle}")
        }
        if (report.whitelistSuspected) {
            appendLine("Внимание: вероятен режим белых списков (БС)")
        }
        if (!report.exitIp.isNullOrBlank()) {
            appendLine("Выход: ${report.exitIp} (${formatCountry(report.exitCountryCode)}, colo=${report.exitColo ?: "-"}, warp=${report.warpState ?: "-"})")
        }
        appendLine()
        report.checks.forEach { item ->
            appendLine("[${item.status.name}] ${item.title}: ${item.detail}")
        }
    }.trim()

    companion object {
        private const val WHITELIST_PROBE_TIMEOUT_MS = 2500
        private const val TELEGRAM_DC2_HOST = "149.154.167.50"
        private const val TELEGRAM_DC4_HOST = "149.154.167.91"
        private const val TELEGRAM_DC5_HOST = "91.108.56.130"
        private const val TELEGRAM_PORT = 443
        private const val TELEGRAM_PROBE_TIMEOUT_MS = 3000
        private const val TRAFFIC_CHECK_TIMEOUT_SEC = 3L
        private const val TRAFFIC_CHECK_CALL_TIMEOUT_SEC = 4L
        internal val NEUTRAL_CONNECTIVITY_PROBES = listOf(
            "https://connectivitycheck.gstatic.com/generate_204" to 3L,
            "https://cp.cloudflare.com/generate_204" to 3L
        )
        private const val DETAILED_READ_TIMEOUT_SEC = 4L
        private const val DETAILED_CALL_TIMEOUT_SEC = 5L
        private const val PAYLOAD_PROBE_URL = "https://speed.cloudflare.com/__down?bytes=131072"
        private const val TELEGRAM_HTTPS_URL = "https://api.telegram.org/"
        private const val MIN_PAYLOAD_BYTES = 32_768L
        private const val PAYLOAD_TARGET_BYTES = 131_072L

        /**
         * Attempts a direct TCP connection to [host]:[port] within [timeoutMs] and returns
         * `true` if the handshake succeeds, or `false` on any error/timeout.
         */
        fun defaultTcpProbe(host: String, port: Int, timeoutMs: Int): Boolean =
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                    true
                }
            } catch (_: Exception) {
                false
            }

        /**
         * Indirectly detects operator Whitelist Mode (режим белых списков, БС) by probing
         * `1.1.1.1:443` and `8.8.8.8:443` concurrently when VPN is inactive and device network
         * is available.
         */
        internal suspend fun evaluateWhitelistMode(
            vpnState: VpnConnectionState,
            networkStatus: DiagnosticCheckStatus,
            probe: suspend (host: String, port: Int, timeoutMs: Int) -> Boolean
        ): WhitelistProbeResult {
            if (vpnState != VpnConnectionState.DISCONNECTED && vpnState != VpnConnectionState.ERROR) {
                return WhitelistProbeResult(
                    status = DiagnosticCheckStatus.OK,
                    detail = "Проверка пропускается при активном VPN (отключите VPN для проверки БС)",
                    suspected = false
                )
            }
            if (networkStatus != DiagnosticCheckStatus.OK) {
                val detail = if (networkStatus == DiagnosticCheckStatus.ERROR) {
                    "Нет активной сети — невозможно проверить режим белых списков"
                } else {
                    "Доступ в интернет не подтверждён (возможен Wi-Fi без интернета или captive-портал) — проверка БС пропущена"
                }
                return WhitelistProbeResult(
                    status = DiagnosticCheckStatus.WARNING,
                    detail = detail,
                    suspected = false
                )
            }

            val (cfOk, googleOk) = coroutineScope {
                val cf = async { probe("1.1.1.1", 443, WHITELIST_PROBE_TIMEOUT_MS) }
                val google = async { probe("8.8.8.8", 443, WHITELIST_PROBE_TIMEOUT_MS) }
                cf.await() to google.await()
            }

            return when {
                !cfOk && !googleOk -> WhitelistProbeResult(
                    status = DiagnosticCheckStatus.WARNING,
                    detail = "1.1.1.1:443 и 8.8.8.8:443 недоступны при активной сети — оператор, вероятно, включил режим белых списков (БС). Обычный WARP/AWG в этом режиме не работает, пока БС не отключат.",
                    suspected = true
                )
                cfOk && googleOk -> WhitelistProbeResult(
                    status = DiagnosticCheckStatus.OK,
                    detail = "1.1.1.1:443 и 8.8.8.8:443 доступны — признаков режима белых списков нет",
                    suspected = false
                )
                else -> {
                    val reachable = if (cfOk) "1.1.1.1:443" else "8.8.8.8:443"
                    val unreachable = if (cfOk) "8.8.8.8:443" else "1.1.1.1:443"
                    WhitelistProbeResult(
                        status = DiagnosticCheckStatus.OK,
                        detail = "Внешний доступ есть ($reachable отвечает, $unreachable недоступен) — режим белых списков не активен",
                        suspected = false
                    )
                }
            }
        }

        /**
         * Builds the user-facing summary title and advice for a finished [DiagnosticReport].
         */
        internal fun buildSummary(report: DiagnosticReport, vpnStatus: VpnStatus): Pair<String, String> {
            if (report.whitelistSuspected) {
                return "Возможен режим белых списков (БС)" to
                    "Оператор, вероятно, включил режим белых списков: при активной сети недоступны 1.1.1.1:443 и 8.8.8.8:443. Обычный WARP/AWG в этом режиме не работает, пока БС не отключат."
            }

            val errors = report.checks.count { it.status == DiagnosticCheckStatus.ERROR }
            val warnings = report.checks.count { it.status == DiagnosticCheckStatus.WARNING }
            val tunnelWarn = report.checks.firstOrNull { it.id == "tunnel" }?.status == DiagnosticCheckStatus.WARNING
            val telegramErr = report.checks.firstOrNull { it.id == "telegram" }?.status == DiagnosticCheckStatus.ERROR

            return when {
                errors == 0 && warnings == 0 -> {
                    if (vpnStatus.state == VpnConnectionState.CONNECTED) {
                        "Всё работает отлично" to "Туннель активен, Handshake подтверждён, соединение стабильно."
                    } else {
                        "Сеть готова к подключению" to "Ошибок не найдено. Можно нажимать кнопку подключения на главном экране."
                    }
                }
                tunnelWarn && vpnStatus.state == VpnConnectionState.CONNECTED ->
                    "Туннель не получает ответ" to "Нажмите «Сменить порт», «Сменить SNI» или «Сменить мусор» — провайдер, вероятно, режет текущий UDP-порт или профиль обфускации."
                telegramErr && vpnStatus.state == VpnConnectionState.CONNECTED ->
                    "Туннель поднят, но трафик/Telegram не проходит" to "Нажмите «Сменить SNI» или «Автоподбор порта и SNI» — оператор, вероятно, ограничивает текущую маскировку I1."
                errors > 0 ->
                    "Обнаружены проблемы ($errors)" to "Проверьте пункты с красным значком ниже и при активном VPN попробуйте сменить порт, SNI или мусор."
                else ->
                    "Есть замечания ($warnings)" to "Обратите внимание на пункты с жёлтым значком."
            }
        }

        fun countryCodeToFlagEmoji(code: String?): String {
            val upper = code?.trim()?.uppercase(Locale.US).orEmpty()
            if (upper.length != 2 || upper == "XX" || upper == "T1") return ""
            val first = upper[0]
            val second = upper[1]
            if (first !in 'A'..'Z' || second !in 'A'..'Z') return ""
            val firstCp = 0x1F1E6 + (first - 'A')
            val secondCp = 0x1F1E6 + (second - 'A')
            return String(Character.toChars(firstCp)) + String(Character.toChars(secondCp))
        }

        fun formatCountry(code: String?): String {
            val upper = code?.trim()?.uppercase(Locale.US).orEmpty()
            if (upper.isBlank()) return "Страна неизвестна"
            val flag = countryCodeToFlagEmoji(upper)
            val name = COUNTRY_NAMES_PLAIN[upper] ?: return if (flag.isNotEmpty()) "$flag $upper" else upper
            return if (flag.isNotEmpty()) "$flag $name ($upper)" else "$name ($upper)"
        }

        fun formatExitBadge(code: String?, colo: String? = null): String {
            val upper = code?.trim()?.uppercase(Locale.US).orEmpty()
            if (upper.isBlank()) return ""
            val flag = countryCodeToFlagEmoji(upper)
            val name = COUNTRY_NAMES_PLAIN[upper] ?: upper
            val base = if (flag.isNotEmpty()) "$flag $name" else name
            val cleanColo = colo?.trim()?.uppercase(Locale.US).orEmpty()
            return if (cleanColo.isNotEmpty()) "$base • $cleanColo" else base
        }

        /**
         * Maps a Cloudflare colo (edge airport) code to the ISO country of that datacenter,
         * e.g. `AMS` -> `NL`, `ARN` -> `SE`, `DME`/`SVO`/`LED` -> `RU`.
         */
        fun coloCountry(colo: String?): String? =
            CLOUDFLARE_COLO_COUNTRIES[colo?.trim()?.uppercase(Locale.US)]

        /**
         * Resolves the real exit country: WARP exits through Cloudflare, so the colo is more
         * trustworthy ([preferColo] = true); for Proton/other providers the `loc` returned by
         * the trace is used first, with the colo country as a fallback.
         */
        fun resolveExitCountry(loc: String?, colo: String?, preferColo: Boolean): String? {
            val normalizedLoc = loc?.trim()?.uppercase(Locale.US)
                ?.takeIf { it.length == 2 && it != "XX" && it != "T1" }
            val coloCountryCode = coloCountry(colo)
            return if (preferColo) {
                coloCountryCode ?: normalizedLoc
            } else {
                normalizedLoc ?: coloCountryCode
            }
        }

        private val CLOUDFLARE_COLO_COUNTRIES = mapOf(
            // Europe
            "AMS" to "NL",
            "FRA" to "DE",
            "HEL" to "FI",
            "ARN" to "SE",
            "WAW" to "PL",
            "LHR" to "GB",
            "CDG" to "FR",
            "ZRH" to "CH",
            "VIE" to "AT",
            "PRG" to "CZ",
            "BUD" to "HU",
            "SOF" to "BG",
            "OTP" to "RO",
            "CPH" to "DK",
            "OSL" to "NO",
            "BRU" to "BE",
            "MAD" to "ES",
            "MXP" to "IT",
            "LIS" to "PT",
            "TLL" to "EE",
            "RIX" to "LV",
            "VNO" to "LT",
            "IST" to "TR",
            // Russia
            "DME" to "RU",
            "SVO" to "RU",
            "LED" to "RU",
            // Americas
            "EWR" to "US",
            "IAD" to "US",
            "ORD" to "US",
            "LAX" to "US",
            "SJC" to "US",
            "MIA" to "US",
            "YYZ" to "CA",
            "GRU" to "BR",
            "MEX" to "MX",
            // Asia-Pacific
            "NRT" to "JP",
            "SIN" to "SG",
            "BOM" to "IN",
            "HKG" to "HK",
            "ICN" to "KR",
            "SYD" to "AU"
        )

        private val COUNTRY_NAMES_PLAIN = mapOf(
            "FI" to "Финляндия",
            "DE" to "Германия",
            "NL" to "Нидерланды",
            "PL" to "Польша",
            "SE" to "Швеция",
            "GB" to "Великобритания",
            "US" to "США",
            "FR" to "Франция",
            "EE" to "Эстония",
            "LV" to "Латвия",
            "LT" to "Литва",
            "NO" to "Норвегия",
            "CH" to "Швейцария",
            "AT" to "Австрия",
            "RO" to "Румыния",
            "CZ" to "Чехия",
            "DK" to "Дания",
            "BE" to "Бельгия",
            "HU" to "Венгрия",
            "BG" to "Болгария",
            "SK" to "Словакия",
            "IT" to "Италия",
            "ES" to "Испания",
            "CA" to "Канада",
            "MX" to "Мексика",
            "JP" to "Япония",
            "SG" to "Сингапур",
            "IN" to "Индия",
            "HK" to "Гонконг",
            "KR" to "Южная Корея",
            "AU" to "Австралия",
            "BR" to "Бразилия",
            "PT" to "Португалия",
            "TR" to "Турция",
            "KZ" to "Казахстан",
            "RU" to "Россия"
        )

        private val ipv4FirstDns = Dns { hostname ->
            InetAddress.getAllByName(hostname)
                .sortedBy { it is Inet6Address }
        }

        fun buildFreshClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(ipv4FirstDns)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

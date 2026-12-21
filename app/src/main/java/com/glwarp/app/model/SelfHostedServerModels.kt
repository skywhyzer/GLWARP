package com.glwarp.app.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

data class SelfHostedServerConfig(
    val apiBaseUrl: String = "",
    val apiToken: String = "",
    val certSha256Pin: String = "",
    val monthlyLimitGb: Int? = null
) {
    val isConfigured: Boolean
        get() = apiBaseUrl.isNotBlank() && apiToken.isNotBlank()

    override fun toString(): String =
        "SelfHostedServerConfig(" +
            "apiBaseUrl=$apiBaseUrl, " +
            "apiToken=<redacted>, " +
            "certSha256Pin=$certSha256Pin, " +
            "monthlyLimitGb=$monthlyLimitGb" +
            ")"
}

data class ServerInfo(
    val externalIp: String = "",
    val listenPort: Int = 443,
    val hoppingRange: String = "",
    val awgVersion: String = "",
    val uptimeSeconds: Long = 0L,
    val loadAverage: String = "",
    val nginxStatus: String = "unknown",
    val awgStatus: String = "unknown",
    val blocklistStatus: String = "unknown"
)

data class ServerTrafficInfo(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val rxToday: Long = 0L,
    val txToday: Long = 0L,
    val rxMonth: Long = 0L,
    val txMonth: Long = 0L
)

data class ServerPeerInfo(
    val id: String,
    val publicKeyPrefix: String,
    val name: String,
    val allowedIps: String,
    val latestHandshakeEpochSec: Long = 0L,
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val active: Boolean = false
)

data class ServerAwgParams(
    val jc: Int = 0,
    val jmin: Int = 0,
    val jmax: Int = 0,
    val s1: Int = 0,
    val s2: Int = 0,
    val s3: Int = 0,
    val s4: Int = 0,
    val h1: String = "",
    val h2: String = "",
    val h3: String = "",
    val h4: String = "",
    val disableCookies: Boolean = false,
    val contentPaddingAddition: String = "",
    val mtu: Int = 1280,
    val randomTrailers: Boolean = false
)

data class ServerStatusSnapshot(
    val fetchedAtMillis: Long = 0L,
    val server: ServerInfo = ServerInfo(),
    val traffic: ServerTrafficInfo = ServerTrafficInfo(),
    val peers: List<ServerPeerInfo> = emptyList(),
    val awg: ServerAwgParams = ServerAwgParams()
) {
    val activePeerCount: Int
        get() = peers.count { it.active }

    val totalPeerCount: Int
        get() = peers.size

    fun toJson(): JSONObject = JSONObject().apply {
        put("fetchedAtMillis", fetchedAtMillis)
        put(
            "server",
            JSONObject().apply {
                put("externalIp", server.externalIp)
                put("listenPort", server.listenPort)
                put("hoppingRange", server.hoppingRange)
                put("awgVersion", server.awgVersion)
                put("uptimeSeconds", server.uptimeSeconds)
                put("loadAverage", server.loadAverage)
                put("nginxStatus", server.nginxStatus)
                put("awgStatus", server.awgStatus)
                put("blocklistStatus", server.blocklistStatus)
            }
        )
        put(
            "traffic",
            JSONObject().apply {
                put("rxBytes", traffic.rxBytes)
                put("txBytes", traffic.txBytes)
                put("rxToday", traffic.rxToday)
                put("txToday", traffic.txToday)
                put("rxMonth", traffic.rxMonth)
                put("txMonth", traffic.txMonth)
            }
        )
        put(
            "peers",
            JSONArray().apply {
                for (peer in peers) {
                    put(
                        JSONObject().apply {
                            put("id", peer.id)
                            put("publicKeyPrefix", peer.publicKeyPrefix)
                            put("name", peer.name)
                            put("allowedIps", peer.allowedIps)
                            put("latestHandshakeEpochSec", peer.latestHandshakeEpochSec)
                            put("rxBytes", peer.rxBytes)
                            put("txBytes", peer.txBytes)
                            put("active", peer.active)
                        }
                    )
                }
            }
        )
        put(
            "awg",
            JSONObject().apply {
                put("jc", awg.jc)
                put("jmin", awg.jmin)
                put("jmax", awg.jmax)
                put("s1", awg.s1)
                put("s2", awg.s2)
                put("s3", awg.s3)
                put("s4", awg.s4)
                put("h1", awg.h1)
                put("h2", awg.h2)
                put("h3", awg.h3)
                put("h4", awg.h4)
                put("disableCookies", awg.disableCookies)
                put("contentPaddingAddition", awg.contentPaddingAddition)
                put("mtu", awg.mtu)
                put("randomTrailers", awg.randomTrailers)
            }
        )
    }

    companion object {
        fun fromJson(obj: JSONObject): ServerStatusSnapshot {
            val serverObj = obj.optJSONObject("server") ?: JSONObject()
            val trafficObj = obj.optJSONObject("traffic") ?: JSONObject()
            val peersArr = obj.optJSONArray("peers")
            val awgObj = obj.optJSONObject("awg") ?: JSONObject()

            val peers = buildList {
                if (peersArr != null) {
                    for (i in 0 until peersArr.length()) {
                        val item = peersArr.optJSONObject(i) ?: continue
                        val id = item.optSafeString("id")
                        if (id.isEmpty()) continue
                        add(
                            ServerPeerInfo(
                                id = id,
                                publicKeyPrefix = item.optSafeString("publicKeyPrefix"),
                                name = item.optSafeString("name"),
                                allowedIps = item.optSafeString("allowedIps"),
                                latestHandshakeEpochSec = item.optLong("latestHandshakeEpochSec", 0L)
                                    .coerceAtLeast(0L),
                                rxBytes = item.optLong("rxBytes", 0L).coerceAtLeast(0L),
                                txBytes = item.optLong("txBytes", 0L).coerceAtLeast(0L),
                                active = item.optBoolean("active", false)
                            )
                        )
                    }
                }
            }

            return ServerStatusSnapshot(
                fetchedAtMillis = obj.optLong("fetchedAtMillis", 0L).coerceAtLeast(0L),
                server = ServerInfo(
                    externalIp = serverObj.optSafeString("externalIp"),
                    listenPort = serverObj.optInt("listenPort", 443),
                    hoppingRange = serverObj.optSafeString("hoppingRange"),
                    awgVersion = serverObj.optSafeString("awgVersion"),
                    uptimeSeconds = serverObj.optLong("uptimeSeconds", 0L).coerceAtLeast(0L),
                    loadAverage = serverObj.optSafeString("loadAverage"),
                    nginxStatus = serverObj.optSafeString("nginxStatus", "unknown"),
                    awgStatus = serverObj.optSafeString("awgStatus", "unknown"),
                    blocklistStatus = serverObj.optSafeString("blocklistStatus", "unknown")
                ),
                traffic = ServerTrafficInfo(
                    rxBytes = trafficObj.optLong("rxBytes", 0L).coerceAtLeast(0L),
                    txBytes = trafficObj.optLong("txBytes", 0L).coerceAtLeast(0L),
                    rxToday = trafficObj.optLong("rxToday", 0L).coerceAtLeast(0L),
                    txToday = trafficObj.optLong("txToday", 0L).coerceAtLeast(0L),
                    rxMonth = trafficObj.optLong("rxMonth", 0L).coerceAtLeast(0L),
                    txMonth = trafficObj.optLong("txMonth", 0L).coerceAtLeast(0L)
                ),
                peers = peers,
                awg = ServerAwgParams(
                    jc = awgObj.optInt("jc", 0),
                    jmin = awgObj.optInt("jmin", 0),
                    jmax = awgObj.optInt("jmax", 0),
                    s1 = awgObj.optInt("s1", 0),
                    s2 = awgObj.optInt("s2", 0),
                    s3 = awgObj.optInt("s3", 0),
                    s4 = awgObj.optInt("s4", 0),
                    h1 = awgObj.optSafeString("h1"),
                    h2 = awgObj.optSafeString("h2"),
                    h3 = awgObj.optSafeString("h3"),
                    h4 = awgObj.optSafeString("h4"),
                    disableCookies = awgObj.optBoolean("disableCookies", false),
                    contentPaddingAddition = awgObj.optSafeString("contentPaddingAddition"),
                    mtu = awgObj.optInt("mtu", 1280),
                    randomTrailers = awgObj.optBoolean("randomTrailers", false)
                )
            )
        }

        private fun JSONObject.optSafeString(key: String, default: String = ""): String =
            if (has(key) && !isNull(key)) optString(key, default) else default
    }
}

data class ServerCreateClientRequest(
    val name: String,
    val awgMode: String = "standard",
    val junkPreset: String = "standard",
    val sni: String = "",
    val port: Int? = null
)

data class ServerCreatedClientResult(
    val id: String,
    val name: String,
    val allowedIps: String,
    val conf: String,
    val wgUri: String,
    val qrPngBase64: String = ""
)

data class ServerRotatePortResult(
    val listenPort: Int,
    val hoppingRange: String,
    val message: String = ""
)

data class SelfHostedServerUiState(
    val isConfigured: Boolean = false,
    val apiBaseUrl: String = "",
    val hasToken: Boolean = false,
    val certSha256Pin: String = "",
    val monthlyLimitGb: Int? = null,
    val status: ServerStatusSnapshot? = null,
    val isLoading: Boolean = false,
    val isMutating: Boolean = false,
    val errorMessage: String? = null,
    val lastCreatedClient: ServerCreatedClientResult? = null
)

interface SelfHostedServerStore {
    fun currentConfig(): SelfHostedServerConfig
    fun updateConfig(transform: (SelfHostedServerConfig) -> SelfHostedServerConfig)
    fun currentCachedStatus(): ServerStatusSnapshot?
    fun saveCachedStatus(snapshot: ServerStatusSnapshot?)
}

class InMemorySelfHostedServerStore(
    initialConfig: SelfHostedServerConfig = SelfHostedServerConfig(),
    initialStatus: ServerStatusSnapshot? = null
) : SelfHostedServerStore {

    private val lock = Any()
    private var config: SelfHostedServerConfig = initialConfig
    private var cachedStatus: ServerStatusSnapshot? = initialStatus

    override fun currentConfig(): SelfHostedServerConfig = synchronized(lock) { config }

    override fun updateConfig(transform: (SelfHostedServerConfig) -> SelfHostedServerConfig) {
        synchronized(lock) {
            config = transform(config)
        }
    }

    override fun currentCachedStatus(): ServerStatusSnapshot? = synchronized(lock) { cachedStatus }

    override fun saveCachedStatus(snapshot: ServerStatusSnapshot?) {
        synchronized(lock) {
            cachedStatus = snapshot
        }
    }
}

private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L
private const val BYTES_PER_GB = 1024L * 1024L * 1024L
private const val BYTES_PER_TB = 1024L * 1024L * 1024L * 1024L

fun formatTrafficBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < BYTES_PER_KB -> "$safe Б"
        safe < BYTES_PER_MB -> "${safe / BYTES_PER_KB} КБ"
        safe < BYTES_PER_GB -> String.format(Locale.US, "%.1f МБ", safe.toDouble() / BYTES_PER_MB)
        safe < BYTES_PER_TB -> String.format(Locale.US, "%.1f ГБ", safe.toDouble() / BYTES_PER_GB)
        else -> String.format(Locale.US, "%.1f ТБ", safe.toDouble() / BYTES_PER_TB)
    }
}

fun formatServerUptime(uptimeSeconds: Long): String {
    val safe = uptimeSeconds.coerceAtLeast(0L)
    return when {
        safe >= 86_400L -> "${safe / 86_400L} дн."
        safe >= 3_600L -> "${safe / 3_600L} ч."
        safe >= 60L -> "${safe / 60L} мин."
        else -> "< 1 мин."
    }
}

fun formatRelativeHandshake(epochSec: Long, nowMillis: Long = System.currentTimeMillis()): String {
    if (epochSec <= 0L) return "нет данных"
    val diffSec = ((nowMillis / 1000L) - epochSec).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "только что"
        diffSec < 3_600L -> "${diffSec / 60L} мин. назад"
        diffSec < 86_400L -> "${diffSec / 3_600L} ч. назад"
        else -> "${diffSec / 86_400L} дн. назад"
    }
}

fun formatCompactServerSummary(snapshot: ServerStatusSnapshot): String {
    val useMonthly = snapshot.traffic.rxMonth > 0L || snapshot.traffic.txMonth > 0L
    val rx = if (useMonthly) snapshot.traffic.rxMonth else snapshot.traffic.rxBytes
    val tx = if (useMonthly) snapshot.traffic.txMonth else snapshot.traffic.txBytes
    val peersCount = snapshot.totalPeerCount
    val peersLabel = pluralizePeersRu(peersCount)
    val uptimeLabel = formatServerUptime(snapshot.server.uptimeSeconds)
    return "Мой сервер · ↓ ${formatTrafficBytes(rx)} / ↑ ${formatTrafficBytes(tx)} · $peersCount $peersLabel · $uptimeLabel"
}

fun staleAgeMinutes(fetchedAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): Long {
    if (fetchedAtMillis <= 0L) return 0L
    return ((nowMillis - fetchedAtMillis) / 60_000L).coerceAtLeast(0L)
}

private fun pluralizePeersRu(count: Int): String {
    val mod100 = abs(count) % 100
    val mod10 = abs(count) % 10
    return when {
        mod100 in 11..14 -> "пиров"
        mod10 == 1 -> "пир"
        mod10 in 2..4 -> "пира"
        else -> "пиров"
    }
}

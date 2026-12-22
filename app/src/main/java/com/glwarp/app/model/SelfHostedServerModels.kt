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

const val LATEST_SERVER_API_VERSION = 3

enum class SelfHostedServerTab(val label: String) {
    OVERVIEW("Обзор"),
    AI_PROXY("AI-прокси"),
    PEERS("Устройства"),
    SETTINGS("Настройки")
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
    val blocklistStatus: String = "unknown",
    val sshPort: Int = 22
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

const val DEFAULT_AI_PROXY_COUNTRY = "NL"

data class AiProxyCountryOption(
    val code: String,
    val label: String,
    val isEurope: Boolean
)

val AI_PROXY_COUNTRIES: List<AiProxyCountryOption> = listOf(
    AiProxyCountryOption("NL", "Нидерланды", true),
    AiProxyCountryOption("DE", "Германия", true),
    AiProxyCountryOption("GB", "Великобритания", true),
    AiProxyCountryOption("FR", "Франция", true),
    AiProxyCountryOption("CH", "Швейцария", true),
    AiProxyCountryOption("SE", "Швеция", true),
    AiProxyCountryOption("FI", "Финляндия", true),
    AiProxyCountryOption("AT", "Австрия", true),
    AiProxyCountryOption("US", "США", false),
    AiProxyCountryOption("CA", "Канада", false),
    AiProxyCountryOption("JP", "Япония", false),
    AiProxyCountryOption("SG", "Сингапур", false)
)

data class AiProxyPresetOption(
    val id: String,
    val label: String,
    val description: String
)

val AI_PROXY_PRESETS: List<AiProxyPresetOption> = listOf(
    AiProxyPresetOption("google_ai", "Google AI / Gemini", "Gemini, AI Studio, NotebookLM, Antigravity, Labs"),
    AiProxyPresetOption("openai", "OpenAI / ChatGPT", "ChatGPT, OpenAI API, Sora"),
    AiProxyPresetOption("claude", "Claude / Anthropic", "Claude AI, Anthropic")
)

data class AiProxyStatus(
    val installed: Boolean = false,
    val enabled: Boolean = false,
    val country: String = DEFAULT_AI_PROXY_COUNTRY,
    val presets: List<String> = listOf("google_ai"),
    val customDomains: List<String> = emptyList(),
    val psiphonStatus: String = "inactive",
    val singboxStatus: String = "inactive",
    val tproxyStatus: String = "inactive",
    val exitIp: String = "",
    val exitCountry: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("installed", installed)
        put("enabled", enabled)
        put("country", country)
        put("presets", JSONArray(presets))
        put("customDomains", JSONArray(customDomains))
        put("psiphonStatus", psiphonStatus)
        put("singboxStatus", singboxStatus)
        put("tproxyStatus", tproxyStatus)
        put("exitIp", exitIp)
        put("exitCountry", exitCountry)
    }

    companion object {
        fun fromJson(obj: JSONObject): AiProxyStatus {
            val presetsArr = obj.optJSONArray("presets")
            val presets = buildList {
                if (presetsArr != null) {
                    for (i in 0 until presetsArr.length()) {
                        val v = presetsArr.optString(i, "").trim()
                        if (v.isNotEmpty()) add(v)
                    }
                }
            }
            val customArr = obj.optJSONArray("customDomains") ?: obj.optJSONArray("custom_domains")
            val custom = buildList {
                if (customArr != null) {
                    for (i in 0 until customArr.length()) {
                        val v = customArr.optString(i, "").trim()
                        if (v.isNotEmpty()) add(v)
                    }
                }
            }
            return AiProxyStatus(
                installed = obj.optBoolean("installed", false),
                enabled = obj.optBoolean("enabled", false),
                country = obj.optString("country", DEFAULT_AI_PROXY_COUNTRY).ifBlank { DEFAULT_AI_PROXY_COUNTRY },
                presets = presets,
                customDomains = custom,
                psiphonStatus = obj.optString("psiphonStatus", obj.optString("psiphon_status", "inactive")),
                singboxStatus = obj.optString("singboxStatus", obj.optString("singbox_status", "inactive")),
                tproxyStatus = obj.optString("tproxyStatus", obj.optString("tproxy_status", "inactive")),
                exitIp = obj.optString("exitIp", obj.optString("exit_ip", "")),
                exitCountry = obj.optString("exitCountry", obj.optString("exit_country", ""))
            )
        }
    }
}

data class AiProxyDirectCheck(
    val ip: String = "",
    val googleCountry: String = "",
    val youtubeCountry: String = "",
    val googleStatus: Int = 0,
    val googleSorry: Boolean = false,
    val geminiStatus: Int = 0,
    val geminiOk: Boolean = false,
    val chatgptStatus: Int = 0,
    val chatgptOk: Boolean = false,
    val claudeStatus: Int = 0,
    val claudeOk: Boolean = false
)

data class AiProxyTunnelCheck(
    val active: Boolean = false,
    val exitIp: String = "",
    val exitCountry: String = "",
    val googleStatus: Int = 0,
    val googleSorry: Boolean = false,
    val youtubeCountry: String = "",
    val ok: Boolean = false,
    val geminiStatus: Int = 0,
    val geminiOk: Boolean? = null,
    val chatgptOk: Boolean? = null,
    val claudeOk: Boolean? = null
)

private val RESTRICTED_GEO_COUNTRIES = setOf("RU", "BY", "CN", "IR", "KP", "SY")

enum class AiProxyVerdictKind {
    ACTIVE_WORKING,
    ACTIVE_DEGRADED,
    DIRECT_OK,
    DIRECT_OK_GEO_MISMATCH,
    DIRECT_BLOCKED,
    UNKNOWN
}

data class AiProxyVerdict(
    val kind: AiProxyVerdictKind,
    val title: String,
    val description: String,
    val secondaryNote: String? = null
)

fun resolveAiProxyVerdict(
    aiProxy: AiProxyStatus?,
    check: AiProxyCheckResult?
): AiProxyVerdict {
    val active = aiProxy?.enabled == true
    val psiphon = check?.psiphon
    val direct = check?.direct
    val directCountry = direct?.googleCountry?.trim()?.uppercase(Locale.US).orEmpty()
    val directCountryLabel = directCountry.ifBlank { "не определена" }

    if (active) {
        val psiphonActive = aiProxy.psiphonStatus == "active"
        val exitIp = psiphon?.exitIp?.ifBlank { aiProxy.exitIp } ?: aiProxy.exitIp
        val exitCountry = psiphon?.exitCountry?.ifBlank { aiProxy.exitCountry } ?: aiProxy.exitCountry
        val countryLabel = exitCountry.trim().uppercase(Locale.US).ifBlank { aiProxy.country }
        val degraded = !psiphonActive || (psiphon != null && psiphon.geminiOk == false)
        if (degraded) {
            val reason = if (!psiphonActive) {
                "Служба Psiphon не активна — AI-трафик сейчас не проходит через прокси."
            } else {
                "Gemini не отвечает через текущий выход ($countryLabel). Попробуйте сменить IP или страну."
            }
            return AiProxyVerdict(
                kind = AiProxyVerdictKind.ACTIVE_DEGRADED,
                title = "AI-прокси требует внимания",
                description = reason
            )
        }
        val secondaryNote = if (direct != null && directCountry in RESTRICTED_GEO_COUNTRIES && direct.ip.isNotBlank()) {
            "Прямой IP сервера (${direct.ip}) определяется как $directCountry — AI-прокси успешно это обходит."
        } else {
            null
        }
        val desc = if (exitIp.isNotBlank()) {
            "Трафик ИИ-сервисов идёт через выход $exitIp ($countryLabel)."
        } else {
            "Трафик ИИ-сервисов направляется через защищённый выход ($countryLabel)."
        }
        return AiProxyVerdict(
            kind = AiProxyVerdictKind.ACTIVE_WORKING,
            title = "AI-прокси работает · $countryLabel",
            description = desc,
            secondaryNote = secondaryNote
        )
    }

    if (check == null || direct == null) {
        return AiProxyVerdict(
            kind = AiProxyVerdictKind.UNKNOWN,
            title = "Проверка ещё не выполнялась",
            description = "Проверьте доступность Gemini, ChatGPT и Claude с этого сервера."
        )
    }

    if (direct.geminiOk) {
        return if (directCountry in RESTRICTED_GEO_COUNTRIES) {
            AiProxyVerdict(
                kind = AiProxyVerdictKind.DIRECT_OK_GEO_MISMATCH,
                title = "Gemini работает напрямую",
                description = "Гео-база относит IP к $directCountryLabel, но Gemini доступен напрямую. AI-прокси можно включить при необходимости."
            )
        } else {
            AiProxyVerdict(
                kind = AiProxyVerdictKind.DIRECT_OK,
                title = "ИИ-сервисы доступны напрямую",
                description = if (directCountry.isNotBlank()) {
                    "Регион выхода: $directCountryLabel. AI-прокси сейчас не требуется."
                } else {
                    "Gemini отвечает с сервера без ограничений. AI-прокси сейчас не требуется."
                }
            )
        }
    }

    val blockedLabel = if (directCountry.isNotBlank()) " ($directCountryLabel)" else ""
    return AiProxyVerdict(
        kind = AiProxyVerdictKind.DIRECT_BLOCKED,
        title = "Gemini ограничен напрямую$blockedLabel",
        description = "Прямой доступ к Gemini с IP сервера заблокирован. Рекомендуется включить AI-прокси."
    )
}

data class AiProxyCheckResult(
    val needsAiProxy: Boolean = false,
    val direct: AiProxyDirectCheck = AiProxyDirectCheck(),
    val psiphon: AiProxyTunnelCheck? = null,
    val aiProxy: AiProxyStatus? = null,
    val checkedAtMillis: Long = 0L
)

data class ServerApiUpdateRequest(
    val host: String,
    val sshPort: Int = 22,
    val username: String = "root",
    val authMethod: VpsAuthMethod = VpsAuthMethod.PASSWORD,
    val password: String = "",
    val privateKeyPem: String = "",
    val privateKeyPassphrase: String = ""
) {
    override fun toString(): String =
        "ServerApiUpdateRequest(" +
            "host='$host', " +
            "sshPort=$sshPort, " +
            "username='$username', " +
            "authMethod=$authMethod, " +
            "password=<redacted>, " +
            "privateKeyPem=<redacted>, " +
            "privateKeyPassphrase=<redacted>" +
            ")"
}

enum class ServerApiUpdatePhase {
    IDLE,
    RUNNING,
    SUCCESS,
    ERROR
}

data class ServerApiUpdateUiState(
    val phase: ServerApiUpdatePhase = ServerApiUpdatePhase.IDLE,
    val statusText: String = "",
    val logs: List<String> = emptyList(),
    val errorMessage: String? = null
) {
    val isRunning: Boolean
        get() = phase == ServerApiUpdatePhase.RUNNING
}

data class ServerStatusSnapshot(
    val fetchedAtMillis: Long = 0L,
    val apiVersion: Int = 1,
    val server: ServerInfo = ServerInfo(),
    val traffic: ServerTrafficInfo = ServerTrafficInfo(),
    val peers: List<ServerPeerInfo> = emptyList(),
    val awg: ServerAwgParams = ServerAwgParams(),
    val aiProxy: AiProxyStatus? = null
) {
    val supportsAiProxy: Boolean
        get() = apiVersion >= 2 || aiProxy != null

    val hasApiUpdate: Boolean
        get() = apiVersion < LATEST_SERVER_API_VERSION

    val activePeerCount: Int
        get() = peers.count { it.active }

    val totalPeerCount: Int
        get() = peers.size

    fun toJson(): JSONObject = JSONObject().apply {
        put("fetchedAtMillis", fetchedAtMillis)
        put("apiVersion", apiVersion)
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
                put("sshPort", server.sshPort)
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
        if (aiProxy != null) {
            put("aiProxy", aiProxy.toJson())
        }
    }

    companion object {
        fun fromJson(obj: JSONObject): ServerStatusSnapshot {
            val serverObj = obj.optJSONObject("server") ?: JSONObject()
            val trafficObj = obj.optJSONObject("traffic") ?: JSONObject()
            val peersArr = obj.optJSONArray("peers")
            val awgObj = obj.optJSONObject("awg") ?: JSONObject()
            val aiProxyObj = obj.optJSONObject("aiProxy") ?: obj.optJSONObject("ai_proxy")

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
                apiVersion = obj.optInt("apiVersion", obj.optInt("api_version", 1)).coerceAtLeast(1),
                server = ServerInfo(
                    externalIp = serverObj.optSafeString("externalIp"),
                    listenPort = serverObj.optInt("listenPort", 443),
                    hoppingRange = serverObj.optSafeString("hoppingRange"),
                    awgVersion = serverObj.optSafeString("awgVersion"),
                    uptimeSeconds = serverObj.optLong("uptimeSeconds", 0L).coerceAtLeast(0L),
                    loadAverage = serverObj.optSafeString("loadAverage"),
                    nginxStatus = serverObj.optSafeString("nginxStatus", "unknown"),
                    awgStatus = serverObj.optSafeString("awgStatus", "unknown"),
                    blocklistStatus = serverObj.optSafeString("blocklistStatus", "unknown"),
                    sshPort = serverObj.optInt("sshPort", serverObj.optInt("ssh_port", 22)).coerceIn(1, 65535)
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
                ),
                aiProxy = aiProxyObj?.let { AiProxyStatus.fromJson(it) }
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
    val lastCreatedClient: ServerCreatedClientResult? = null,
    val aiProxyCheck: AiProxyCheckResult? = null,
    val isCheckingAiProxy: Boolean = false,
    val isAiProxyMutating: Boolean = false,
    val aiProxyErrorMessage: String? = null,
    val apiUpdateState: ServerApiUpdateUiState = ServerApiUpdateUiState(),
    val selectedTab: SelfHostedServerTab = SelfHostedServerTab.OVERVIEW,
    val currentDevicePublicKeyPrefix: String? = null,
    val currentDeviceAddressIp: String? = null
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

fun formatCompactServerMetrics(snapshot: ServerStatusSnapshot): String {
    val useMonthly = snapshot.traffic.rxMonth > 0L || snapshot.traffic.txMonth > 0L
    val rx = if (useMonthly) snapshot.traffic.rxMonth else snapshot.traffic.rxBytes
    val tx = if (useMonthly) snapshot.traffic.txMonth else snapshot.traffic.txBytes
    val peersCount = snapshot.totalPeerCount
    val peersLabel = pluralizePeersRu(peersCount)
    val uptimeLabel = formatServerUptime(snapshot.server.uptimeSeconds)
    val portLabel = if (snapshot.server.hoppingRange.isNotBlank()) {
        snapshot.server.hoppingRange
    } else {
        "${snapshot.server.listenPort}"
    }
    return "↓ ${formatTrafficBytes(rx)} / ↑ ${formatTrafficBytes(tx)} · $peersCount $peersLabel · порт $portLabel · $uptimeLabel"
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

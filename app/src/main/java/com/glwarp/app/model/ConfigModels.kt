package com.glwarp.app.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class DnsOption(
    val id: String,
    val label: String,
    val servers: String,
    val filenamePrefix: String,
    val isBlocking: Boolean
) {
    CLOUDFLARE(
        id = "cf",
        label = "1.1.1.1",
        servers = "1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001",
        filenamePrefix = "",
        isBlocking = false
    ),
    GOOGLE(
        id = "google",
        label = "8.8.8.8",
        servers = "8.8.8.8, 8.8.4.4, 2001:4860:4860::8888, 2001:4860:4860::8844",
        filenamePrefix = "",
        isBlocking = false
    ),
    MALW(
        id = "malw",
        label = "dns.malw.link",
        servers = "179.254.166.171, 164.5.224.81, 2a12:bec4:1bb0:27dd::2, 2a13:82c0:0:d::3",
        filenamePrefix = "mlw",
        isBlocking = true
    ),
    BEZMEZHAU(
        id = "bezmezhau",
        label = "bezmezhau.com",
        servers = "143.20.64.55, 31.58.216.201",
        filenamePrefix = "bzm",
        isBlocking = false
    ),
    GEOHIDE(
        id = "geohide",
        label = "geohide.ru",
        servers = "37.221.93.141, 37.221.93.128, 45.13.237.213, 31.25.239.132, 143.20.64.192",
        filenamePrefix = "ghd",
        isBlocking = true
    ),
    GEODEMA(
        id = "geodema",
        label = "dns.geodema.love",
        servers = "2.27.169.10, 2.27.169.11",
        filenamePrefix = "gdm",
        isBlocking = false
    ),
    TRANSIT(
        id = "transit",
        label = "Транзитный (4.2.2.1)",
        servers = "4.2.2.1, 4.2.2.2, 74.82.42.42, 129.250.35.250, 64.6.64.6",
        filenamePrefix = "tr",
        isBlocking = false
    ),
    CUSTOM(
        id = "custom",
        label = "Свой DNS",
        servers = "1.1.1.1, 1.0.0.1",
        filenamePrefix = "cdns",
        isBlocking = false
    );

    companion object {
        fun fromId(id: String?): DnsOption = entries.firstOrNull { it.id == id } ?: CLOUDFLARE
    }
}

enum class ServerOption(
    val id: String,
    val label: String,
    val host: String?,
    val filenamePrefix: String,
    val requiresRegistration: Boolean
) {
    DEFAULT("def", "Стандартный", null, "", false);

    val countryCode: String?
        get() = null

    companion object {
        fun fromId(id: String?): ServerOption = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

enum class SplitTunnelSite(val id: String, val label: String) {
    YOUTUBE("youtube", "YouTube"),
    DISCORD("discord", "Discord"),
    WHATSAPP("whatsapp", "WhatsApp"),
    TELEGRAM("telegram", "Telegram"),
    TWITTER("twitter", "Twitter"),
    INSTAGRAM("instagram", "Instagram"),
    FACEBOOK("facebook", "Facebook"),
    VIBER("viber", "Viber"),
    ITCH("itch", "Itch.io"),
    RUTRACKER("rutracker", "RuTracker"),
    RUTOR("rutor", "Rutor"),
    NNMCLUB("nnmclub", "NNMClub"),
    BESTCHANGE("bestchange", "BestChange"),
    ANIMEGO("animego", "AnimeGo"),
    HDREZKA("hdrezka", "HDrezka");

    companion object {
        fun fromId(id: String?): SplitTunnelSite? = entries.firstOrNull { it.id == id }
    }
}

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        fun fromName(name: String?): AppThemeMode = entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class AppRoute {
    CONNECT,
    MY_SERVER,
    CONFIGS,
    GENERATOR,
    SETTINGS,
    DIAGNOSTICS,
    APP_SPLIT_TUNNEL,
    SETTINGS_TUNER,
    WARP_SCANNER,
    VPS_DEPLOY,
    VLESS
}

object AppBackStack {
    val INITIAL: List<AppRoute> = listOf(AppRoute.CONNECT)

    fun navigateTo(stack: List<AppRoute>, route: AppRoute): List<AppRoute> {
        val safeStack = stack.ifEmpty { INITIAL }
        if (safeStack.last() == route) return safeStack
        if (route == AppRoute.CONNECT) return INITIAL
        val withoutDup = safeStack.filterNot { it == route }.ifEmpty { INITIAL }
        return withoutDup + route
    }

    fun selectBottomTab(stack: List<AppRoute>, tab: AppRoute): List<AppRoute> {
        val safeStack = stack.ifEmpty { INITIAL }
        if (tab == AppRoute.CONNECT) return INITIAL
        val current = safeStack.last()
        if (current == tab) return safeStack
        if (tab == AppRoute.CONFIGS && (current == AppRoute.GENERATOR || current == AppRoute.VPS_DEPLOY)) {
            val configsIdx = safeStack.lastIndexOf(AppRoute.CONFIGS)
            return if (configsIdx >= 0) {
                safeStack.subList(0, configsIdx + 1)
            } else {
                listOf(AppRoute.CONNECT, AppRoute.CONFIGS)
            }
        }
        if (tab == AppRoute.MY_SERVER && current == AppRoute.VPS_DEPLOY) {
            val serverIdx = safeStack.lastIndexOf(AppRoute.MY_SERVER)
            return if (serverIdx >= 0) {
                safeStack.subList(0, serverIdx + 1)
            } else {
                listOf(AppRoute.CONNECT, AppRoute.MY_SERVER)
            }
        }
        return navigateTo(safeStack, tab)
    }

    fun popBack(stack: List<AppRoute>): List<AppRoute> =
        if (stack.size > 1) stack.dropLast(1) else INITIAL
}

enum class AppSplitMode(val id: String, val label: String) {
    ALL("all", "Все приложения"),
    EXCLUDE("exclude", "Исключить выбранные"),
    INCLUDE("include", "Только выбранные");

    companion object {
        fun fromId(id: String?): AppSplitMode = entries.firstOrNull { it.id == id } ?: ALL
    }
}

enum class GeoIpBypassMode(val id: String, val shortLabel: String, val description: String) {
    OFF("off", "Выкл", "Весь трафик по IP идёт через VPN"),
    RU_BY_DIRECT("direct", "RU + BY", "Подсети РФ и РБ (roscomvpn-geoip) идут напрямую"),
    RU_WHITELIST("whitelist", "Белые списки", "Только IP из белых списков РФ идут напрямую");

    companion object {
        fun fromId(id: String?): GeoIpBypassMode = entries.firstOrNull { it.id == id } ?: OFF
    }
}

data class GeoIpCacheMeta(
    val updatedAtMillis: Long = 0L,
    val totalRawCount: Int = 0,
    val activeRouteCount: Int = 0,
    val coveragePercent: Int = 0
) {
    val isReady: Boolean get() = updatedAtMillis > 0L && activeRouteCount > 0
}

data class GeoIpUiState(
    val isUpdating: Boolean = false,
    val directMeta: GeoIpCacheMeta = GeoIpCacheMeta(),
    val whitelistMeta: GeoIpCacheMeta = GeoIpCacheMeta(),
    val errorMessage: String? = null
) {
    fun metaFor(mode: GeoIpBypassMode): GeoIpCacheMeta = when (mode) {
        GeoIpBypassMode.RU_BY_DIRECT -> directMeta
        GeoIpBypassMode.RU_WHITELIST -> whitelistMeta
        GeoIpBypassMode.OFF -> GeoIpCacheMeta()
    }
}

enum class SettingsSection {
    AWG,
    NETWORK,
    APP
}

enum class JunkPreset(
    val id: String,
    val label: String,
    val jc: Int,
    val jmin: Int,
    val jmax: Int
) {
    STANDARD("std", "Стандарт (6/10/50)", 6, 10, 50),
    BALANCED("bal", "Декабрь (16/40/70)", 16, 40, 70),
    HEAVY("heavy", "Большой (120/25/1000)", 120, 25, 1000),
    LIGHT("light", "МГТС/МТС (5/40/70)", 5, 40, 70),
    MINIMAL("min", "Мин (3/8/30)", 3, 8, 30),
    NONE("none", "Без мусора (0)", 0, 0, 0),
    CUSTOM("custom", "Свой", 6, 10, 50);

    companion object {
        fun fromId(id: String?): JunkPreset = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

enum class Awg3Mode(val id: String, val label: String) {
    AUTO("auto", "Авто (рекомендуется)"),
    STANDARD("standard", "Стандарт 3.1"),
    ENHANCED("enhanced", "Усиленный 3.1"),
    OFF("off", "Совместимость (AWG 2.0)"),
    CUSTOM("custom", "Свой");

    companion object {
        fun fromId(id: String?): Awg3Mode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

data class GeneratorSettings(
    val dns: DnsOption = DnsOption.CLOUDFLARE,
    val server: ServerOption = ServerOption.DEFAULT,
    val excludeLan: Boolean = false,
    val selectedSites: Set<SplitTunnelSite> = emptySet(),
    val mtu: String = "",
    val ipv6Enabled: Boolean = false,
    val keepaliveEnabled: Boolean = false,
    val keepaliveSeconds: String = "",
    val customI1Enabled: Boolean = false,
    val customI1Domain: String = "",
    val junkPreset: JunkPreset = JunkPreset.STANDARD,
    val customJc: String = "6",
    val customJmin: String = "10",
    val customJmax: String = "50",
    val awg3Mode: Awg3Mode = Awg3Mode.STANDARD,
    val customContentPadding: String = "27-97",
    val customRekeyAfterTime: String = "110-140",
    val customDisableCookies: Boolean = false,
    val customEndpoint: String = "",
    val quickConnectVariant: Int = 2,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val selectedConfigId: String? = null,
    val appSplitMode: AppSplitMode = AppSplitMode.ALL,
    val splitAppPackages: Set<String> = emptySet(),
    val geoIpBypassMode: GeoIpBypassMode = GeoIpBypassMode.OFF,
    val provider: VpnProvider = VpnProvider.CLOUDFLARE_WARP,
    val protonPort: Int = ProtonDefaults.DEFAULT_PORT,
    val protonVariant: Int = 2,
    val autoFailoverEnabled: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val activeProfileCollapsed: Boolean = false,
    val customDns: String = ""
) {
    val effectiveJc: Int
        get() = if (junkPreset == JunkPreset.CUSTOM) {
            customJc.toIntOrNull()?.coerceIn(0, 128) ?: 6
        } else {
            junkPreset.jc
        }

    val effectiveJmin: Int
        get() = if (junkPreset == JunkPreset.CUSTOM) {
            val minBound = if (effectiveJc == 0) 0 else 1
            customJmin.toIntOrNull()?.coerceIn(minBound, 1280) ?: 10
        } else {
            junkPreset.jmin
        }

    val effectiveJmax: Int
        get() = if (junkPreset == JunkPreset.CUSTOM) {
            val minBound = if (effectiveJc == 0) maxOf(effectiveJmin, 0) else maxOf(effectiveJmin, 1)
            customJmax.toIntOrNull()?.coerceIn(minBound, 1280) ?: maxOf(minBound, 50)
        } else {
            junkPreset.jmax
        }

    val resolvedMtu: Int
        get() = mtu.trim().toIntOrNull()?.takeIf { it > 0 } ?: 1280

    /** Worst-case outer IP/UDP overhead used for the settings-screen MTU warning. */
    val junkMtuOverheadBytes: Int
        get() = if (ipv6Enabled) 48 else 28

    val hasJunkMtuConflict: Boolean
        get() = effectiveJmax + junkMtuOverheadBytes >= resolvedMtu

    val isAwg3Enabled: Boolean
        get() = awg3Mode != Awg3Mode.OFF

    val effectiveContentPadding: String?
        get() = when (awg3Mode) {
            Awg3Mode.OFF -> null
            Awg3Mode.AUTO, Awg3Mode.STANDARD -> "16-64"
            Awg3Mode.ENHANCED -> "27-97"
            Awg3Mode.CUSTOM -> sanitizeAwgRange(customContentPadding)
        }

    val effectiveRekeyAfterTime: String?
        get() = when (awg3Mode) {
            Awg3Mode.OFF -> null
            Awg3Mode.AUTO, Awg3Mode.STANDARD -> "110-140"
            Awg3Mode.ENHANCED -> "95-130"
            Awg3Mode.CUSTOM -> sanitizeAwgRange(customRekeyAfterTime)
        }

    val effectiveRekeyTimeout: String?
        get() = if (awg3Mode == Awg3Mode.ENHANCED) "4-7" else null

    val effectiveRejectAfterTime: String?
        get() = if (awg3Mode == Awg3Mode.ENHANCED) "165-195" else null

    val effectiveKeepaliveTimeout: String?
        get() = when (awg3Mode) {
            Awg3Mode.AUTO, Awg3Mode.STANDARD -> "8-14"
            Awg3Mode.ENHANCED -> "8-15"
            Awg3Mode.OFF, Awg3Mode.CUSTOM -> null
        }

    val effectiveMaxHandshakeAttempts: String?
        get() = if (awg3Mode == Awg3Mode.ENHANCED) "18-24" else null

    /**
     * DisableCookies breaks WARP/Proton handshakes locally for no DPI benefit, so it stays off for
     * every preset and is only emitted as an explicit experimental CUSTOM toggle (WARP only;
     * Proton never emits it).
     */
    val effectiveDisableCookies: Boolean
        get() = when (awg3Mode) {
            Awg3Mode.OFF, Awg3Mode.AUTO, Awg3Mode.STANDARD, Awg3Mode.ENHANCED -> false
            Awg3Mode.CUSTOM -> customDisableCookies
        }

    companion object {
        fun sanitizeAwgRange(raw: String): String? {
            val clean = raw.trim()
            if (clean.isEmpty()) return null
            if (!clean.contains('-')) {
                val single = clean.toIntOrNull() ?: return null
                return if (single > 0) single.toString() else null
            }
            val parts = clean.split('-')
            if (parts.size != 2) return null
            val min = parts[0].trim().toIntOrNull() ?: return null
            val max = parts[1].trim().toIntOrNull() ?: return null
            if (min < 0 || max <= 0 || min > max) return null
            return "$min-$max"
        }

        private val IPV4_DNS_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
        private val IPV6_DNS_REGEX = Regex("""^[0-9a-fA-F:]+$""")

        fun isValidDnsIp(token: String): Boolean {
            val clean = token.trim()
            if (clean.isEmpty()) return false
            val v4 = IPV4_DNS_REGEX.matchEntire(clean)
            if (v4 != null) {
                return (1..4).all { idx ->
                    val octet = v4.groupValues[idx].toIntOrNull() ?: -1
                    octet in 0..255
                }
            }
            if (clean.contains(':') && IPV6_DNS_REGEX.matches(clean) && clean.length in 2..39) {
                val doubleColonCount = clean.split("::").size - 1
                if (doubleColonCount > 1) return false
                val groups = clean.split(':').filter { it.isNotEmpty() }
                if (groups.size > 8) return false
                if (doubleColonCount == 0 && groups.size != 8) return false
                return groups.all { it.length in 1..4 }
            }
            return false
        }

        fun sanitizeCustomDns(raw: String, ipv6Enabled: Boolean = true): String? {
            val tokens = raw.split(',', ';', ' ', '\n', '\t')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return null
            val valid = LinkedHashSet<String>()
            for (token in tokens) {
                if (!isValidDnsIp(token)) return null
                if (!ipv6Enabled && token.contains(':')) continue
                valid.add(token)
            }
            return valid.takeIf { it.isNotEmpty() }?.joinToString(", ")
        }
    }
}

enum class WarpKeySource(val displayLabel: String) {
    LOCAL_CLOUDFLARE("Ключи созданы локально"),
    MIRROR("Ключи получены через зеркало")
}

data class WarpCredentials(
    val privKey: String,
    val peerPub: String,
    val clientIpv4: String,
    val clientIpv6: String,
    val source: WarpKeySource = WarpKeySource.MIRROR
)

enum class ConfigFormat(val extension: String, val mimeType: String) {
    CONF("conf", "text/plain")
}

enum class GeneratorTarget(
    val displayTitle: String,
    val category: String,
    val format: ConfigFormat
) {
    AWG_V1("1 вариант · Статическая", "AmneziaWG", ConfigFormat.CONF),
    AWG_V2("2 вариант · QUIC", "AmneziaWG", ConfigFormat.CONF),
    AWG_V3("3 вариант · SIP", "AmneziaWG", ConfigFormat.CONF),
    AWG_V4("4 вариант · Комби (I1–I3)", "AmneziaWG", ConfigFormat.CONF),
    AWG_V5("5 вариант · STUN", "AmneziaWG", ConfigFormat.CONF),
    AWG_V6("6 вариант · DNS", "AmneziaWG", ConfigFormat.CONF),
    IMPORTED("Свой конфиг", "Импорт", ConfigFormat.CONF);

    val supportsBuiltInVpn: Boolean
        get() = true

    companion object {
        fun fromName(name: String?): GeneratorTarget = entries.firstOrNull { it.name == name } ?: AWG_V1

        fun fromNameOrNull(name: String?): GeneratorTarget? = entries.firstOrNull { it.name == name }
    }
}

data class GeneratedConfig(
    val id: String,
    val fileName: String,
    val content: String,
    val target: GeneratorTarget,
    val createdAtMillis: Long,
    val summary: String,
    val usedSniDomain: String? = null,
    val provider: VpnProvider = VpnProvider.CLOUDFLARE_WARP,
    val serverName: String? = null,
    val countryCode: String? = null,
    val city: String? = null,
    val customTitle: String? = null
)

val GeneratedConfig.categoryLabel: String
    get() = when (provider) {
        VpnProvider.PROTON_VPN -> "Proton VPN"
        VpnProvider.SELF_HOSTED -> "Свой сервер"
        VpnProvider.CLOUDFLARE_WARP -> target.category
    }

val GeneratedConfig.isProton: Boolean
    get() = provider == VpnProvider.PROTON_VPN

val GeneratedConfig.isSelfHosted: Boolean
    get() = provider == VpnProvider.SELF_HOSTED

fun GeneratedConfig.resolveSniDomain(): String? =
    usedSniDomain?.trim()?.takeIf { it.isNotBlank() }
        ?: com.glwarp.app.core.QuicMaskGenerator.extractSniFromConfig(content)

fun GeneratedConfig.extractEndpoint(): String? =
    content.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith("Endpoint", ignoreCase = true) && it.contains('=') }
        ?.substringAfter('=')
        ?.trim()
        ?.takeIf { it.isNotBlank() }

/**
 * Formats [createdAtMillis] in Russian relative/short format (`Сегодня, HH:mm`, `Вчера, HH:mm`,
 * or `dd.MM.yyyy, HH:mm`), or returns an empty string when unset.
 */
fun formatAddedDateTime(
    createdAtMillis: Long,
    nowMillis: Long = System.currentTimeMillis()
): String {
    if (createdAtMillis <= 0L) return ""
    val locale = Locale.getDefault()
    val timeText = SimpleDateFormat("HH:mm", locale).format(Date(createdAtMillis))

    val targetCal = Calendar.getInstance().apply { timeInMillis = createdAtMillis }
    val todayCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val yesterdayCal = Calendar.getInstance().apply {
        timeInMillis = nowMillis
        add(Calendar.DAY_OF_YEAR, -1)
    }

    val isSameDay = targetCal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
        targetCal.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR)
    if (isSameDay) return "Сегодня, $timeText"

    val isYesterday = targetCal.get(Calendar.YEAR) == yesterdayCal.get(Calendar.YEAR) &&
        targetCal.get(Calendar.DAY_OF_YEAR) == yesterdayCal.get(Calendar.DAY_OF_YEAR)
    if (isYesterday) return "Вчера, $timeText"

    val dateText = SimpleDateFormat("dd.MM.yyyy", locale).format(Date(createdAtMillis))
    return "$dateText, $timeText"
}

enum class VpnConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECOVERING,
    DISCONNECTING,
    ERROR
}

data class VpnStatus(
    val state: VpnConnectionState = VpnConnectionState.DISCONNECTED,
    val activeConfig: GeneratedConfig? = null,
    val endpoint: String = "",
    val connectedSinceMillis: Long = 0L,
    val errorMessage: String? = null,
    val strippedAwg3Notice: Boolean = false,
    val verificationState: TunnelVerificationState = TunnelVerificationState.CHECKING,
    val exitIp: String? = null,
    val exitCountryCode: String? = null,
    val exitColo: String? = null,
    val warpState: String? = null,
    val fallbackFromConfigId: String? = null,
    val fallbackFromConfigName: String? = null,
    val fallbackReason: String? = null,
    val recoveryStepText: String? = null,
    val activeVlessNodeId: String? = null,
    val activeVlessTitle: String? = null,
    val activeVlessCascadeLabel: String? = null
)

enum class TunnelVerificationState {
    CHECKING,
    VERIFIED,
    TELEGRAM_UNREACHABLE,
    NO_TRAFFIC,
    RECOVERING
}

data class VpnTrafficStats(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val lastHandshakeMillis: Long = 0L,
    val sessionId: Long = 0L,
    val verificationState: TunnelVerificationState = TunnelVerificationState.CHECKING,
    val verifiedLatencyMs: Long? = null
)

enum class ConfigHealthState {
    UNKNOWN,
    CONNECTING,
    CHECKING,
    RECOVERING,
    WORKING,
    PARTIAL,
    NO_TRAFFIC,
    FAILED
}

/**
 * Result of an on-demand reachability check of a saved profile for the current [NetworkBucket].
 * [countryCode]/[colo] describe the real exit node when the check managed to pass traffic.
 */
data class ConfigHealthStatus(
    val configId: String,
    val state: ConfigHealthState = ConfigHealthState.UNKNOWN,
    val latencyMs: Long? = null,
    val countryCode: String? = null,
    val colo: String? = null,
    val checkedAtMillis: Long = 0L,
    val bucket: NetworkBucket? = null,
    val message: String? = null
) {
    fun isFreshFor(bucket: NetworkBucket?, maxAgeMillis: Long, nowMillis: Long): Boolean =
        state != ConfigHealthState.UNKNOWN &&
            state != ConfigHealthState.CONNECTING &&
            state != ConfigHealthState.CHECKING &&
            state != ConfigHealthState.RECOVERING &&
            this.bucket == bucket &&
            checkedAtMillis > 0L &&
            nowMillis - checkedAtMillis <= maxAgeMillis
}

/**
 * Resolves the badge state shown for a profile. The active tunnel always wins over a stale
 * on-demand health check so a connected profile can never display «Не проверен».
 */
fun effectiveConfigHealthStatus(
    configId: String?,
    stored: ConfigHealthStatus?,
    vpnStatus: VpnStatus
): ConfigHealthStatus? {
    if (configId == null) return stored
    val active = vpnStatus.activeConfig
    if (active?.id != configId) return stored

    val countryCode = vpnStatus.exitCountryCode ?: stored?.countryCode
    val colo = vpnStatus.exitColo ?: stored?.colo
    val base = ConfigHealthStatus(
        configId = configId,
        countryCode = countryCode,
        colo = colo,
        checkedAtMillis = stored?.checkedAtMillis ?: 0L,
        bucket = stored?.bucket
    )
    return when (vpnStatus.state) {
        VpnConnectionState.CONNECTING -> base.copy(state = ConfigHealthState.CONNECTING)
        VpnConnectionState.RECOVERING -> base.copy(state = ConfigHealthState.RECOVERING)
        VpnConnectionState.CONNECTED -> when (vpnStatus.verificationState) {
            TunnelVerificationState.VERIFIED -> base.copy(
                state = ConfigHealthState.WORKING,
                latencyMs = stored?.takeIf { it.state == ConfigHealthState.WORKING }?.latencyMs
                    ?: stored?.latencyMs,
                message = "Работает"
            )
            TunnelVerificationState.TELEGRAM_UNREACHABLE -> base.copy(
                state = ConfigHealthState.PARTIAL,
                message = "Telegram не отвечает"
            )
            TunnelVerificationState.NO_TRAFFIC -> base.copy(
                state = ConfigHealthState.NO_TRAFFIC,
                message = "Нет трафика"
            )
            TunnelVerificationState.CHECKING -> base.copy(state = ConfigHealthState.CHECKING)
            TunnelVerificationState.RECOVERING -> base.copy(state = ConfigHealthState.RECOVERING)
        }
        VpnConnectionState.ERROR -> base.copy(
            state = ConfigHealthState.FAILED,
            message = vpnStatus.errorMessage
        )
        VpnConnectionState.DISCONNECTING,
        VpnConnectionState.DISCONNECTED -> stored
    }
}

/**
 * Builds a health record that should be persisted automatically when the active tunnel reaches
 * a terminal verification state. Returns null while the tunnel is not yet settled.
 */
fun activeTunnelHealthStatus(
    vpnStatus: VpnStatus,
    existing: ConfigHealthStatus?,
    latencyMs: Long?,
    nowMillis: Long
): ConfigHealthStatus? {
    if (vpnStatus.state != VpnConnectionState.CONNECTED) return null
    val active = vpnStatus.activeConfig ?: return null
    val state = when (vpnStatus.verificationState) {
        TunnelVerificationState.VERIFIED -> ConfigHealthState.WORKING
        TunnelVerificationState.TELEGRAM_UNREACHABLE -> ConfigHealthState.PARTIAL
        TunnelVerificationState.NO_TRAFFIC -> ConfigHealthState.NO_TRAFFIC
        TunnelVerificationState.CHECKING,
        TunnelVerificationState.RECOVERING -> return null
    }
    return ConfigHealthStatus(
        configId = active.id,
        state = state,
        latencyMs = if (state == ConfigHealthState.WORKING) latencyMs else null,
        countryCode = vpnStatus.exitCountryCode ?: existing?.countryCode,
        colo = vpnStatus.exitColo ?: existing?.colo,
        checkedAtMillis = nowMillis,
        bucket = existing?.bucket,
        message = when (state) {
            ConfigHealthState.WORKING -> "Работает"
            ConfigHealthState.PARTIAL -> "Telegram не отвечает"
            ConfigHealthState.NO_TRAFFIC -> "Нет трафика"
            else -> null
        }
    )
}

data class ConfigHealthCheckProgress(
    val running: Boolean = false,
    val checked: Int = 0,
    val total: Int = 0,
    val currentConfigName: String? = null
)

enum class DiagnosticCheckStatus {
    PENDING,
    RUNNING,
    OK,
    WARNING,
    ERROR
}

data class DiagnosticCheckItem(
    val id: String,
    val title: String,
    val status: DiagnosticCheckStatus,
    val detail: String
)

data class DiagnosticReport(
    val isRunning: Boolean = false,
    val completedAtMillis: Long = 0L,
    val checks: List<DiagnosticCheckItem> = emptyList(),
    val exitIp: String? = null,
    val exitCountryCode: String? = null,
    val exitColo: String? = null,
    val warpState: String? = null,
    val summaryTitle: String = "",
    val summaryAdvice: String = "",
    val whitelistSuspected: Boolean = false
)

data class EndpointStats(
    val endpoint: String,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val lastSuccessMillis: Long = 0L,
    val lastFailureMillis: Long = 0L,
    val avgHandshakeLatencyMs: Long = 0L
)

enum class NetworkBucket(val id: String, val label: String) {
    WIFI("wifi", "Wi-Fi"),
    MOBILE("mobile", "Мобильная сеть"),
    OTHER("other", "Сеть");

    companion object {
        fun fromId(id: String?): NetworkBucket = entries.firstOrNull { it.id == id } ?: OTHER
    }
}

data class EndpointMemorySnapshot(
    val verifiedEndpoints: List<String> = emptyList(),
    val recentlyFailedEndpoints: Set<String> = emptySet(),
    val preferredSni: String? = null,
    val recentlyFailedSni: Set<String> = emptySet(),
    val networkBucket: NetworkBucket = NetworkBucket.OTHER
)

data class AutoPortPickerState(
    val isRunning: Boolean = false,
    val currentStep: Int = 0,
    val totalSteps: Int = 0,
    val currentEndpoint: String = "",
    val statusText: String = "",
    val foundEndpoint: String? = null
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val isRussian: Boolean
)

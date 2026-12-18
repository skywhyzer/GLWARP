package com.glwarp.app.model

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
        servers = "4.2.2.1, 4.2.2.2, 64.6.64.6, 64.6.65.6",
        filenamePrefix = "tr",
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
    DEFAULT("def", "Стандартный", null, "", false),
    FI("FL", "\uD83C\uDDEB\uD83C\uDDEE Финляндия", "fi.llimonix.pw", "fl", true),
    NL("NL", "\uD83C\uDDF3\uD83C\uDDF1 Нидерланды", "nl.llimonix.pw", "nl", true),
    PL("PL", "\uD83C\uDDF5\uD83C\uDDF1 Польша", "pl.llimonix.pw", "pl", true),
    LV("LV", "\uD83C\uDDF1\uD83C\uDDFB Латвия", "lv.llimonix.pw", "lv", true),
    DE("DE", "\uD83C\uDDE9\uD83C\uDDEA Германия", "de.llimonix.pw", "de", true),
    EE("EE", "\uD83C\uDDEA\uD83C\uDDEA Эстония", "ee.llimonix.pw", "ee", true),
    RU("RU", "\uD83C\uDDF7\uD83C\uDDFA Россия", "ru0.llimonix.pw", "ru", true),
    LTE_FI("lteFL", "[LTE] \uD83C\uDDEB\uD83C\uDDEE Финляндия", "tel.fi.llimonix.pw", "LTEf", false),
    LTE_PL("ltePL", "[LTE] \uD83C\uDDF5\uD83C\uDDF1 Польша", "tel.pl.llimonix.pw", "LTEp", false),
    LTE_DE("lteDE", "[LTE] \uD83C\uDDE9\uD83C\uDDEA Германия", "tel.de.llimonix.pw", "LTEd", false);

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

data class Awg3Params(
    val contentPaddingAddition: String = "",
    val maxHandshakeAttempts: String = "",
    val keepaliveTimeout: String = "",
    val rejectAfterTime: String = "",
    val rekeyAfterTime: String = "",
    val rekeyTimeout: String = ""
) {
    companion object {
        const val PLACEHOLDER_CPA = "27-97"
        const val PLACEHOLDER_MHA = "18-26"
        const val PLACEHOLDER_KT = "9-16"
        const val PLACEHOLDER_RAT = "171-196"
        const val PLACEHOLDER_RKAT = "116-131"
        const val PLACEHOLDER_RT = "6-9"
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

enum class SettingsSection {
    AWG,
    CLASH,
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
    MINIMAL("min", "Мин (3/1/3)", 3, 1, 3),
    CUSTOM("custom", "Свой", 6, 10, 50);

    companion object {
        fun fromId(id: String?): JunkPreset = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

data class GeneratorSettings(
    val dns: DnsOption = DnsOption.CLOUDFLARE,
    val server: ServerOption = ServerOption.DEFAULT,
    val excludeLan: Boolean = false,
    val selectedSites: Set<SplitTunnelSite> = emptySet(),
    val mtu: String = "",
    val ipv6Enabled: Boolean = true,
    val keepaliveEnabled: Boolean = false,
    val keepaliveSeconds: String = "",
    val customI1Enabled: Boolean = false,
    val customI1Domain: String = "",
    val awg3Enabled: Boolean = false,
    val awg3Params: Awg3Params = Awg3Params(),
    val awg31Enabled: Boolean = false,
    val awg31RandomTrailers: Boolean = true,
    val awg31DisableCookies: Boolean = false,
    val junkPreset: JunkPreset = JunkPreset.STANDARD,
    val customJc: String = "6",
    val customJmin: String = "10",
    val customJmax: String = "50",
    val customEndpoint: String = "",
    val quickConnectVariant: Int = 2,
    val clashForeignServers: Boolean = false,
    val clashCombineMasque: Boolean = false,
    val clashMtu: String = "",
    val clashAwg3Enabled: Boolean = false,
    val clashAwg3Params: Awg3Params = Awg3Params(),
    val clashAwg31Enabled: Boolean = false,
    val clashAwg31RandomTrailers: Boolean = true,
    val clashAwg31DisableCookies: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColor: Boolean = true
) {
    val effectiveJc: Int
        get() = if (junkPreset == JunkPreset.CUSTOM) {
            customJc.toIntOrNull()?.coerceIn(1, 128) ?: 6
        } else {
            junkPreset.jc
        }

    val effectiveJmin: Int
        get() = if (junkPreset == JunkPreset.CUSTOM) {
            customJmin.toIntOrNull()?.coerceIn(1, 1280) ?: 10
        } else {
            junkPreset.jmin
        }

    val effectiveJmax: Int
        get() = if (junkPreset == JunkPreset.CUSTOM) {
            customJmax.toIntOrNull()?.coerceIn(effectiveJmin, 1280) ?: maxOf(effectiveJmin, 50)
        } else {
            junkPreset.jmax
        }

    val awgVersionLabel: String
        get() = when {
            awg31Enabled -> "3.1"
            awg3Enabled -> "3.0"
            else -> "2.0"
        }

    val clashAwgVersionLabel: String
        get() = when {
            clashAwg31Enabled -> "3.1"
            clashAwg3Enabled -> "3.0"
            else -> "2.0"
        }
}

data class WarpCredentials(
    val privKey: String,
    val peerPub: String,
    val clientIpv4: String,
    val clientIpv6: String
)

enum class ConfigFormat(val extension: String, val mimeType: String) {
    CONF("conf", "text/plain"),
    YAML("yaml", "text/yaml"),
    JSON("json", "application/json")
}

enum class GeneratorTarget(
    val displayTitle: String,
    val category: String,
    val format: ConfigFormat
) {
    AWG_V1("AWG (1 вариант)", "AmneziaWG", ConfigFormat.CONF),
    AWG_V2("AWG (2 вариант)", "AmneziaWG", ConfigFormat.CONF),
    AWG_V3("AWG (3 вариант)", "AmneziaWG", ConfigFormat.CONF),
    CLASH_AWG("Clash AWG", "Clash", ConfigFormat.YAML),
    CLASH_MASQUE("Clash MASQUE", "Clash", ConfigFormat.YAML),
    WIRESOCK("WireSock AWG 2.0", "WireSock", ConfigFormat.CONF),
    XRAY("Xray AWG 2.0", "Xray", ConfigFormat.JSON);

    val supportsBuiltInVpn: Boolean
        get() = this == AWG_V1 || this == AWG_V2 || this == AWG_V3

    companion object {
        fun fromName(name: String?): GeneratorTarget = entries.firstOrNull { it.name == name } ?: AWG_V1
    }
}

data class GeneratedConfig(
    val id: String,
    val fileName: String,
    val content: String,
    val target: GeneratorTarget,
    val createdAtMillis: Long,
    val summary: String
)

enum class VpnConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

data class VpnStatus(
    val state: VpnConnectionState = VpnConnectionState.DISCONNECTED,
    val activeConfig: GeneratedConfig? = null,
    val endpoint: String = "",
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val connectedSinceMillis: Long = 0L,
    val lastHandshakeMillis: Long = 0L,
    val errorMessage: String? = null,
    val strippedAwg3Notice: Boolean = false
)

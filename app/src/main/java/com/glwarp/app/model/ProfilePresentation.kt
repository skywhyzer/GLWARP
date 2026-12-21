package com.glwarp.app.model

private val SUMMARY_COUNTRY_LOCATION_REGEX = Regex("^([A-Za-z]{2})(?:\\s*,\\s*(.+))?$")

/**
 * Best-effort country code resolution for both new profiles (explicit metadata) and legacy
 * history entries that only have `fileName`, `summary` and `serverName`.
 */
fun GeneratedConfig.resolvedCountryCode(): String? {
    CountryCatalog.normalizeCode(countryCode)?.let { return it }

    for (segment in summary.split('•').map { it.trim() }) {
        if (segment.isBlank()) continue
        SUMMARY_COUNTRY_LOCATION_REGEX.matchEntire(segment)?.let { match ->
            CountryCatalog.normalizeCode(match.groupValues[1])?.let { return it }
        }
        CountryCatalog.findCountryCodeInText(segment)?.let { return it }
    }

    if (provider == VpnProvider.PROTON_VPN) {
        val parts = fileName.substringBeforeLast('.').split('_')
        if (parts.size >= 2 && parts[0].equals("Proton", ignoreCase = true)) {
            CountryCatalog.normalizeCode(parts[1])?.let { return it }
        }
    }
    return null
}

/**
 * Best-effort city resolution for legacy Proton profiles (`Proton_NL_Amsterdam_...` or summary
 * `NL, Amsterdam`). Returns the original (English) city name when no translation is needed.
 */
fun GeneratedConfig.resolvedCity(): String? {
    city?.trim()?.takeIf { it.isNotBlank() }?.let { return it }

    for (segment in summary.split('•').map { it.trim() }) {
        if (segment.isBlank()) continue
        SUMMARY_COUNTRY_LOCATION_REGEX.matchEntire(segment)?.let { match ->
            match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        // Legacy Russian summary without an explicit country code: "Нидерланды, Амстердам".
        val commaIdx = segment.indexOf(',')
        if (commaIdx > 0) {
            val left = segment.substring(0, commaIdx).trim()
            val right = segment.substring(commaIdx + 1).trim()
            if (right.isNotBlank() && CountryCatalog.findCountryCodeInText(left) != null) {
                return right
            }
        }
    }

    if (provider == VpnProvider.PROTON_VPN) {
        val parts = fileName.substringBeforeLast('.').split('_')
        if (parts.size >= 4 && parts[0].equals("Proton", ignoreCase = true)) {
            val candidate = parts[2]
            if (candidate.isNotBlank() && candidate.any { it.isLetter() }) {
                return candidate.replace('_', ' ')
            }
        }
    }
    return null
}

/**
 * Human-readable profile title: Proton profiles use the country flag, Russian country name and
 * (when known) city, while Cloudflare WARP profiles use a cloud icon instead of a flag.
 * Examples: `🇳🇱 Нидерланды · Амстердам`, `☁️ Cloudflare WARP · Стандартный`,
 * `☁️ Cloudflare WARP · Нидерланды · Амстердам`.
 */
fun GeneratedConfig.displayTitle(): String {
    customTitle?.trim()?.takeIf { it.isNotBlank() }?.let { return it }

    val countryCode = resolvedCountryCode()
    val city = resolvedCity()

    if (provider == VpnProvider.CLOUDFLARE_WARP) {
        val locationText = CountryCatalog.locationTitle(countryCode, city)
            .removePrefix(CountryCatalog.flagEmoji(countryCode))
            .trim()
        val fallbackPart = if (locationText.isBlank()) {
            summary.split('•')
                .map { it.trim() }
                .lastOrNull { it.isNotBlank() && !it.startsWith("AWG", ignoreCase = true) }
                ?: fileName.removeSuffix(".conf")
        } else {
            locationText
        }
        return if (fallbackPart.isNotBlank()) {
            "☁️ Cloudflare WARP · $fallbackPart"
        } else {
            "☁️ Cloudflare WARP"
        }
    }

    val location = CountryCatalog.locationTitle(countryCode, city)
    if (location.isNotBlank()) return location

    if (provider == VpnProvider.SELF_HOSTED) {
        val hostOrName = serverName?.trim()?.takeIf { it.isNotBlank() }
            ?: extractEndpoint()?.substringBeforeLast(':')?.takeIf { it.isNotBlank() }
            ?: fileName.removeSuffix(".conf")
        return "🖥️ Свой сервер · $hostOrName"
    }

    if (provider == VpnProvider.PROTON_VPN) {
        val server = serverName?.trim()?.takeIf { it.isNotBlank() }
        return if (server != null) {
            "Proton VPN · $server"
        } else {
            "Proton VPN · ${fileName.removeSuffix(".conf")}"
        }
    }

    val serverPart = summary.split('•')
        .map { it.trim() }
        .lastOrNull { it.isNotBlank() && !it.startsWith("AWG", ignoreCase = true) }
    return if (serverPart != null) {
        "Cloudflare WARP · $serverPart"
    } else {
        fileName.removeSuffix(".conf")
    }
}

/**
 * Compact technical subtitle: provider, server name (if any) and original `.conf` filename.
 */
fun GeneratedConfig.displayMetaLine(): String = buildList {
    when (provider) {
        VpnProvider.PROTON_VPN -> add("Proton VPN")
        VpnProvider.SELF_HOSTED -> add("Свой сервер")
        VpnProvider.CLOUDFLARE_WARP -> Unit
    }
    serverName?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
    add(fileName)
}.distinct().joinToString(" · ")

private val WARP_PICKER_PORTS = listOf(443, 500, 1701, 2408, 4500, 51820)
private val SELF_HOSTED_PICKER_PORTS = listOf(443, 8443, 4500, 500, 1194, 51820)

/**
 * Clean user-facing provider & location label for the v2 main screen card.
 * - WARP: `Cloudflare WARP · Авто` (or `Cloudflare WARP · <Страна>` for custom relays)
 * - Proton: `<Флаг> Proton VPN · <Страна> (<Сервер>)`
 */
fun GeneratedConfig.v2LocationCardTitle(): String {
    customTitle?.trim()?.takeIf { it.isNotBlank() }?.let { return it }

    val countryCode = resolvedCountryCode()
    if (provider == VpnProvider.PROTON_VPN) {
        val flag = CountryCatalog.flagEmoji(countryCode)
        val countryRu = CountryCatalog.countryNameRu(countryCode) ?: countryCode
        val cleanServer = serverName?.trim()
            ?.replace("-FREE-", " ", ignoreCase = true)
            ?.replace("#", " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val locationPart = when {
            !countryRu.isNullOrBlank() && cleanServer != null -> "$countryRu ($cleanServer)"
            !countryRu.isNullOrBlank() -> countryRu
            cleanServer != null -> cleanServer
            else -> "Выбранный сервер"
        }
        return if (flag.isNotEmpty()) {
            "$flag Proton VPN · $locationPart"
        } else {
            "Proton VPN · $locationPart"
        }
    }

    if (provider == VpnProvider.SELF_HOSTED) {
        val flag = CountryCatalog.flagEmoji(countryCode)
        val countryRu = CountryCatalog.countryNameRu(countryCode)
        val host = serverName?.trim()?.takeIf { it.isNotBlank() }
            ?: extractEndpoint()?.substringBeforeLast(':')?.takeIf { it.isNotBlank() }
        return when {
            !countryRu.isNullOrBlank() && host != null ->
                if (flag.isNotEmpty()) "$flag Свой сервер · $countryRu ($host)"
                else "Свой сервер · $countryRu ($host)"
            !countryRu.isNullOrBlank() ->
                if (flag.isNotEmpty()) "$flag Свой сервер · $countryRu"
                else "Свой сервер · $countryRu"
            host != null -> "Свой сервер · $host"
            else -> "Свой сервер"
        }
    }

    val countryRu = CountryCatalog.countryNameRu(countryCode)
    return if (!countryRu.isNullOrBlank()) {
        "Cloudflare WARP · $countryRu"
    } else {
        "Cloudflare WARP · Авто"
    }
}

/**
 * Human-readable preset / protocol label for Locations cards and Diagnostics Sheet
 * (e.g. `Стандарт 3.1`, `Усиленный 3.1`, `AWG 2.0`, `Proton · WG + QUIC`).
 */
fun GeneratedConfig.awgPresetShortLabel(): String {
    val lower = content.lowercase()
    if (lower.contains("headerprotectionkey") || lower.contains("randomtrailers")) {
        return "AWG 3.1 Макс"
    }
    val hasEnhanced = lower.contains("rekeytimeout") ||
        lower.contains("rejectaftertime") ||
        lower.contains("maxhandshakeattempts") ||
        lower.contains("contentpaddingaddition = 27-97")
    val hasAwg3 = hasEnhanced ||
        lower.contains("contentpaddingaddition") ||
        lower.contains("rekeyaftertime") ||
        lower.contains("keepalivetimeout")
    return when {
        hasEnhanced -> "Усиленный 3.1"
        hasAwg3 -> "Стандарт 3.1"
        else -> "AWG 2.0"
    }
}

fun GeneratedConfig.protocolSummaryLabel(): String = when (provider) {
    VpnProvider.PROTON_VPN -> {
        val mask = when (target) {
            GeneratorTarget.AWG_V2, GeneratorTarget.AWG_V4 -> "QUIC"
            GeneratorTarget.AWG_V3 -> "SIP"
            GeneratorTarget.AWG_V5 -> "STUN"
            GeneratorTarget.AWG_V6 -> "DNS"
            GeneratorTarget.AWG_V1 -> "Статика"
            GeneratorTarget.IMPORTED -> "Импорт"
        }
        "Proton · WG + $mask"
    }
    VpnProvider.SELF_HOSTED -> "VPS · ${awgPresetShortLabel()}"
    VpnProvider.CLOUDFLARE_WARP -> "WARP · ${awgPresetShortLabel()}"
}

/**
 * Endpoint port presets shown in the quick port picker on the main screen.
 */
fun availableEndpointPorts(provider: VpnProvider?): List<Int> = when (provider) {
    VpnProvider.PROTON_VPN -> ProtonDefaults.PORTS
    VpnProvider.SELF_HOSTED -> SELF_HOSTED_PICKER_PORTS
    VpnProvider.CLOUDFLARE_WARP, null -> WARP_PICKER_PORTS
}

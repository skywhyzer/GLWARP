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
 * Human-readable profile title with a flag, Russian country name and (when known) city.
 * Examples: `🇳🇱 Нидерланды · Амстердам`, `🇩🇪 Германия`, `Cloudflare WARP · Стандартный`.
 */
fun GeneratedConfig.displayTitle(): String {
    val location = CountryCatalog.locationTitle(resolvedCountryCode(), resolvedCity())
    if (location.isNotBlank()) return location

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
    if (provider == VpnProvider.PROTON_VPN) add("Proton VPN")
    serverName?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
    add(fileName)
}.distinct().joinToString(" · ")

private val WARP_PICKER_PORTS = listOf(443, 500, 1701, 2408, 4500, 51820)

/**
 * Endpoint port presets shown in the quick port picker on the main screen.
 */
fun availableEndpointPorts(provider: VpnProvider?): List<Int> =
    if (provider == VpnProvider.PROTON_VPN) ProtonDefaults.PORTS else WARP_PICKER_PORTS

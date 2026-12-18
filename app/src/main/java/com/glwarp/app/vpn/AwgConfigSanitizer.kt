package com.glwarp.app.vpn

import com.glwarp.app.model.AppSplitMode

data class SanitizeResult(
    val sanitizedConfig: String,
    val strippedAwg3Keys: Boolean
)

object AwgConfigSanitizer {

    private val APP_SPLIT_INTERFACE_KEYS = setOf(
        "excludedapplications",
        "includedapplications"
    )

    private val AWG3_INTERFACE_KEYS = setOf(
        "headerprotectionkey",
        "contentpaddingaddition",
        "rekeyaftertime",
        "rekeytimeout",
        "rejectaftertime",
        "keepalivetimeout",
        "maxhandshakeattempts",
        "randomtrailers",
        "disablecookies"
    )

    fun sanitizeForAwg2Backend(rawConfig: String): SanitizeResult {
        // Native :tunnel module supports full AmneziaWG 3.1 parameters directly.
        return SanitizeResult(sanitizedConfig = rawConfig, strippedAwg3Keys = false)
    }

    fun hasAwg3Parameters(rawConfig: String): Boolean {
        var inInterfaceSection = false
        for (rawLine in rawConfig.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterfaceSection = trimmed.equals("[Interface]", ignoreCase = true)
                continue
            }
            if (inInterfaceSection &&
                trimmed.isNotEmpty() &&
                !trimmed.startsWith("#") &&
                !trimmed.startsWith(";")
            ) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0) {
                    val key = trimmed.substring(0, eqIndex).trim().lowercase()
                    val value = trimmed.substring(eqIndex + 1).trim()
                    if (key in AWG3_INTERFACE_KEYS && value.isNotEmpty()) {
                        return true
                    }
                }
            }
        }
        return false
    }

    fun applyAppSplitTunneling(
        rawConfig: String,
        mode: AppSplitMode,
        packages: Set<String>
    ): String {
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        val cleanPackages = packages
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSortedSet()

        require(!(mode == AppSplitMode.INCLUDE && cleanPackages.isEmpty())) {
            "В режиме «Только выбранные» нужно выбрать хотя бы одно приложение"
        }

        val splitLine = when {
            mode == AppSplitMode.EXCLUDE && cleanPackages.isNotEmpty() ->
                "ExcludedApplications = ${cleanPackages.joinToString(", ")}"
            mode == AppSplitMode.INCLUDE && cleanPackages.isNotEmpty() ->
                "IncludedApplications = ${cleanPackages.joinToString(", ")}"
            else -> null
        }

        val result = ArrayList<String>(lines.size + 1)
        var inInterfaceSection = false
        var inserted = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                val isInterfaceHeader = trimmed.equals("[Interface]", ignoreCase = true)
                inInterfaceSection = isInterfaceHeader
                result.add(line)
                if (isInterfaceHeader && splitLine != null && !inserted) {
                    result.add(splitLine)
                    inserted = true
                }
                continue
            }

            if (inInterfaceSection &&
                trimmed.isNotEmpty() &&
                !trimmed.startsWith("#") &&
                !trimmed.startsWith(";")
            ) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0) {
                    val key = trimmed.substring(0, eqIndex).trim().lowercase()
                    if (key in APP_SPLIT_INTERFACE_KEYS) {
                        continue
                    }
                }
            }

            result.add(line)
        }

        return result.joinToString(lineSeparator)
    }

    fun extractEndpoint(rawConfig: String): String {
        for (rawLine in rawConfig.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue
            }
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex > 0) {
                val key = trimmed.substring(0, eqIndex).trim()
                if (key.equals("Endpoint", ignoreCase = true)) {
                    return trimmed.substring(eqIndex + 1).trim()
                }
            }
        }
        return ""
    }
}

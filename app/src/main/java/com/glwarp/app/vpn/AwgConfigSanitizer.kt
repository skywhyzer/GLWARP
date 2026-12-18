package com.glwarp.app.vpn

import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.VpnProvider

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

    /**
     * Prepares a profile for the built-in tunnel: keeps all AmneziaWG/AWG 3.1 parameters,
     * obfuscation keys, I1-SNI and MTU intact for every provider (including Proton), and only
     * applies the user's app split-tunneling choice.
     */
    @Suppress("UNUSED_PARAMETER")
    fun prepareTunnelConfigForProvider(
        rawConfig: String,
        provider: VpnProvider,
        appSplitMode: AppSplitMode,
        packages: Set<String>
    ): SanitizeResult {
        return SanitizeResult(
            sanitizedConfig = applyAppSplitTunneling(rawConfig, appSplitMode, packages),
            strippedAwg3Keys = false
        )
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

    fun extractEndpointPort(rawConfig: String): Int? {
        val ep = extractEndpoint(rawConfig)
        if (ep.isBlank()) return null
        val colonIdx = ep.lastIndexOf(':')
        if (colonIdx <= 0 || colonIdx == ep.lastIndex) return null
        return ep.substring(colonIdx + 1).trim().toIntOrNull()
    }

    fun replaceEndpointPort(rawConfig: String, newPort: Int): String {
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        var replaced = false
        val updated = lines.map { line ->
            val trimmed = line.trim()
            if (!replaced && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0 && trimmed.substring(0, eqIndex).trim().equals("Endpoint", ignoreCase = true)) {
                    val value = trimmed.substring(eqIndex + 1).trim()
                    val colonIdx = value.lastIndexOf(':')
                    if (colonIdx > 0) {
                        replaced = true
                        "Endpoint = ${value.substring(0, colonIdx)}:$newPort"
                    } else {
                        line
                    }
                } else {
                    line
                }
            } else {
                line
            }
        }
        return updated.joinToString(lineSeparator)
    }

    fun replaceI1Line(rawConfig: String, newI1Line: String): String {
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        var inInterface = false
        var replaced = false
        val updated = lines.map { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                line
            } else if (inInterface && !replaced && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0 && trimmed.substring(0, eqIndex).trim().equals("I1", ignoreCase = true)) {
                    replaced = true
                    newI1Line
                } else {
                    line
                }
            } else {
                line
            }
        }
        return updated.joinToString(lineSeparator)
    }

    fun extractListenPort(rawConfig: String): Int? {
        var inInterface = false
        for (rawLine in rawConfig.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                continue
            }
            if (!inInterface || trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue
            }
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) continue
            if (trimmed.substring(0, eqIndex).trim().equals("ListenPort", ignoreCase = true)) {
                return trimmed.substring(eqIndex + 1).trim().toIntOrNull()?.takeIf { it in 1..65535 }
            }
        }
        return null
    }

    /**
     * Sets [ListenPort] in [rawConfig] (or inserts it into `[Interface]` when missing) so the
     * tunnel backend binds a fresh local UDP socket while keeping the remote Endpoint untouched.
     */
    fun replaceOrAddListenPort(rawConfig: String, newPort: Int): String {
        if (newPort !in 1..65535) return rawConfig
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }.toMutableList()
        var inInterface = false
        var replaced = false
        var interfaceHeaderIndex = -1
        for (index in lines.indices) {
            val trimmed = lines[index].trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                if (inInterface && interfaceHeaderIndex < 0) interfaceHeaderIndex = index
                continue
            }
            if (!inInterface || replaced || trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue
            }
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) continue
            if (trimmed.substring(0, eqIndex).trim().equals("ListenPort", ignoreCase = true)) {
                lines[index] = "ListenPort = $newPort"
                replaced = true
            }
        }
        if (!replaced) {
            val insertAt = if (interfaceHeaderIndex >= 0) interfaceHeaderIndex + 1 else lines.size
            lines.add(insertAt, "ListenPort = $newPort")
        }
        return lines.joinToString(lineSeparator)
    }

    private val localPortRandom = java.security.SecureRandom()
    private const val LOCAL_PORT_MIN = 20_000
    private const val LOCAL_PORT_MAX = 60_000

    /**
     * Picks a new ephemeral local UDP port for Proton retries so the new 5-tuple avoids the
     * ТСПУ's cached blocked flow while the remote Endpoint/port stays as configured.
     */
    fun randomLocalListenPort(exclude: Int? = null): Int {
        var port = LOCAL_PORT_MIN + localPortRandom.nextInt(LOCAL_PORT_MAX - LOCAL_PORT_MIN + 1)
        if (port == exclude) port = if (port < LOCAL_PORT_MAX) port + 1 else LOCAL_PORT_MIN
        return port
    }

    /**
     * Rewrites `Jc`, `Jmin`, and `Jmax` inside the `[Interface]` section in place, preserving
     * keys, Endpoint, SNI/I1, AWG 3.1 parameters, MTU, split tunneling lines, and line endings.
     * Missing junk keys are inserted right after `[Interface]`.
     */
    fun applyJunkParameters(rawConfig: String, jc: Int, jmin: Int, jmax: Int): String {
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }.toMutableList()
        val replacements = linkedMapOf(
            "jc" to ("Jc" to jc),
            "jmin" to ("Jmin" to jmin),
            "jmax" to ("Jmax" to jmax)
        )
        val replacedKeys = mutableSetOf<String>()
        var inInterface = false
        var interfaceHeaderIndex = -1

        for (index in lines.indices) {
            val trimmed = lines[index].trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                if (inInterface && interfaceHeaderIndex < 0) interfaceHeaderIndex = index
                continue
            }
            if (!inInterface || trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue
            }
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) continue
            val key = trimmed.substring(0, eqIndex).trim().lowercase()
            val replacement = replacements[key] ?: continue
            lines[index] = "${replacement.first} = ${replacement.second}"
            replacedKeys += key
        }

        val missing = replacements.filterKeys { it !in replacedKeys }
        if (missing.isNotEmpty()) {
            val insertAt = if (interfaceHeaderIndex >= 0) interfaceHeaderIndex + 1 else lines.size
            missing.values.forEachIndexed { offset, (key, value) ->
                lines.add(insertAt + offset, "$key = $value")
            }
        }
        return lines.joinToString(lineSeparator)
    }

    fun replacePrivateKey(rawConfig: String, newPrivateKey: String): String {
        val cleanKey = newPrivateKey.trim()
        if (cleanKey.isEmpty()) return rawConfig
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        var inInterface = false
        var replaced = false
        val updated = lines.map { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                line
            } else if (inInterface && !replaced && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0 && trimmed.substring(0, eqIndex).trim().equals("PrivateKey", ignoreCase = true)) {
                    val existing = trimmed.substring(eqIndex + 1).trim()
                    replaced = true
                    if (existing == cleanKey) line else "PrivateKey = $cleanKey"
                } else {
                    line
                }
            } else {
                line
            }
        }
        return if (replaced) updated.joinToString(lineSeparator) else rawConfig
    }
}

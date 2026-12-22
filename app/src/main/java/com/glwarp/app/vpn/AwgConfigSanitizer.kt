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

    private val PROTON_FORBIDDEN_INTERFACE_KEYS = setOf(
        "headerprotectionkey",
        "randomtrailers",
        "disablecookies"
    )

    private val PROTON_ZERO_S_KEYS = setOf("s1", "s2", "s3", "s4")

    private val PROTON_DEFAULT_H_VALUES = mapOf(
        "h1" to ("H1" to "1"),
        "h2" to ("H2" to "2"),
        "h3" to ("H3" to "3"),
        "h4" to ("H4" to "4")
    )

    private val AWG3_ENHANCED_ONLY_KEYS = setOf(
        "rekeytimeout",
        "rejectaftertime",
        "maxhandshakeattempts"
    )

    fun sanitizeForAwg2Backend(rawConfig: String): SanitizeResult {
        // Native :tunnel module supports full AmneziaWG 3.1 parameters directly.
        return SanitizeResult(sanitizedConfig = rawConfig, strippedAwg3Keys = false)
    }

    /**
     * Forces WireGuard-compatible framing for Proton VPN servers:
     * - removes `HeaderProtectionKey`, `RandomTrailers`, `DisableCookies`;
     * - normalizes `H1`..`H4` to WireGuard defaults (`1`..`4`);
     * - normalizes `S1`..`S4` to `0`;
     * - preserves client-side junk/CPS (`Jc`/`Jmin`/`Jmax`, `I1`..`I5`) and safe padding/timers.
     */
    fun sanitizeForProton(rawConfig: String): SanitizeResult {
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        val result = ArrayList<String>(lines.size)
        var inInterface = false
        var strippedOrNormalized = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                result.add(line)
                continue
            }
            if (inInterface &&
                trimmed.isNotEmpty() &&
                !trimmed.startsWith("#") &&
                !trimmed.startsWith(";")
            ) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0) {
                    val keyLower = trimmed.substring(0, eqIndex).trim().lowercase()
                    val value = trimmed.substring(eqIndex + 1).trim()
                    if (keyLower in PROTON_FORBIDDEN_INTERFACE_KEYS) {
                        strippedOrNormalized = true
                        continue
                    }
                    if (keyLower in PROTON_ZERO_S_KEYS) {
                        if (value != "0") {
                            strippedOrNormalized = true
                            result.add("${keyLower.uppercase()} = 0")
                        } else {
                            result.add(line)
                        }
                        continue
                    }
                    val defaultH = PROTON_DEFAULT_H_VALUES[keyLower]
                    if (defaultH != null) {
                        if (value != defaultH.second) {
                            strippedOrNormalized = true
                            result.add("${defaultH.first} = ${defaultH.second}")
                        } else {
                            result.add(line)
                        }
                        continue
                    }
                }
            }
            result.add(line)
        }
        return SanitizeResult(
            sanitizedConfig = result.joinToString(lineSeparator),
            strippedAwg3Keys = strippedOrNormalized
        )
    }

    /**
     * Downgrades a WARP config one step along `Enhanced 3.1 -> Standard 3.1 -> AWG 2.0`.
     * Returns the updated config and a Russian label describing the target level, or `null` when
     * the config is already at AWG 2.0.
     */
    fun downgradeAwg3Preset(rawConfig: String): Pair<String, String?> {
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        var isEnhanced = false
        var hasAnyAwg3 = false
        var inInterface = false
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                continue
            }
            if (!inInterface || trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue
            }
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) continue
            val key = trimmed.substring(0, eqIndex).trim().lowercase()
            val value = trimmed.substring(eqIndex + 1).trim()
            if (key in AWG3_INTERFACE_KEYS && value.isNotEmpty()) {
                hasAnyAwg3 = true
            }
            if (key in AWG3_ENHANCED_ONLY_KEYS ||
                (key == "contentpaddingaddition" && value == "27-97") ||
                (key == "rekeyaftertime" && value == "95-130")
            ) {
                isEnhanced = true
            }
        }
        if (!hasAnyAwg3) return rawConfig to null

        val result = ArrayList<String>(lines.size)
        inInterface = false
        if (isEnhanced) {
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                    result.add(line)
                    continue
                }
                if (inInterface && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                    val eqIndex = trimmed.indexOf('=')
                    if (eqIndex > 0) {
                        when (trimmed.substring(0, eqIndex).trim().lowercase()) {
                            in AWG3_ENHANCED_ONLY_KEYS,
                            in PROTON_FORBIDDEN_INTERFACE_KEYS -> continue
                            "contentpaddingaddition" -> {
                                result.add("ContentPaddingAddition = 16-64")
                                continue
                            }
                            "rekeyaftertime" -> {
                                result.add("RekeyAfterTime = 110-140")
                                continue
                            }
                            "keepalivetimeout" -> {
                                result.add("KeepaliveTimeout = 8-14")
                                continue
                            }
                        }
                    }
                }
                result.add(line)
            }
            return result.joinToString(lineSeparator) to "Стандарт 3.1"
        }

        // Standard/Custom 3.1 -> AWG 2.0 (strip all AWG 3.1 keys)
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                result.add(line)
                continue
            }
            if (inInterface && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0 && trimmed.substring(0, eqIndex).trim().lowercase() in AWG3_INTERFACE_KEYS) {
                    continue
                }
            }
            result.add(line)
        }
        return result.joinToString(lineSeparator) to "AWG 2.0"
    }

    /**
     * Prepares a profile for the built-in tunnel: for Proton VPN enforces WireGuard-compatible
     * framing via [sanitizeForProton], for WARP and self-hosted servers preserves all AWG 3.1
     * parameters intact, and applies the user's app split-tunneling choice.
     */
    fun prepareTunnelConfigForProvider(
        rawConfig: String,
        provider: VpnProvider,
        appSplitMode: AppSplitMode,
        packages: Set<String>
    ): SanitizeResult {
        val baseResult = when (provider) {
            VpnProvider.PROTON_VPN -> sanitizeForProton(rawConfig)
            VpnProvider.CLOUDFLARE_WARP,
            VpnProvider.SELF_HOSTED -> SanitizeResult(sanitizedConfig = rawConfig, strippedAwg3Keys = false)
        }
        return SanitizeResult(
            sanitizedConfig = applyAppSplitTunneling(baseResult.sanitizedConfig, appSplitMode, packages),
            strippedAwg3Keys = baseResult.strippedAwg3Keys
        )
    }

    /**
     * Returns `true` when `[Interface]` contains AmneziaWG server-side framing/protection keys
     * that neither Cloudflare WARP nor Proton VPN support: non-empty `HeaderProtectionKey`,
     * enabled `RandomTrailers`, non-zero `S1..S4`, or non-default `H1..H4` (`!= 1..4`).
     */
    fun hasServerSideAwgKeys(rawConfig: String): Boolean {
        val enabledFlags = setOf("1", "on", "true", "yes", "t")
        val defaultHValues = mapOf("h1" to "1", "h2" to "2", "h3" to "3", "h4" to "4")
        var inInterfaceSection = false
        for (rawLine in rawConfig.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) continue
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterfaceSection = trimmed.equals("[Interface]", ignoreCase = true)
                continue
            }
            if (!inInterfaceSection) continue
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) continue
            val key = trimmed.substring(0, eqIndex).trim().lowercase()
            val value = trimmed.substring(eqIndex + 1).trim()
            if (value.isEmpty()) continue
            when {
                key == "headerprotectionkey" -> return true
                key == "randomtrailers" && value.lowercase() in enabledFlags -> return true
                key in PROTON_ZERO_S_KEYS && value.toIntOrNull()?.let { it != 0 } == true -> return true
                key in defaultHValues && value != defaultHValues[key] -> return true
            }
        }
        return false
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

    fun extractInterfacePrivateKey(content: String): String? {
        var inInterface = false
        for (rawLine in content.lineSequence()) {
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
            if (trimmed.substring(0, eqIndex).trim().equals("PrivateKey", ignoreCase = true)) {
                return trimmed.substring(eqIndex + 1).trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    fun extractInterfaceAddressIp(content: String): String? {
        var inInterface = false
        for (rawLine in content.lineSequence()) {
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
            if (trimmed.substring(0, eqIndex).trim().equals("Address", ignoreCase = true)) {
                val tokens = trimmed.substring(eqIndex + 1)
                    .split(',')
                    .map { it.trim().substringBefore('/').trim() }
                    .filter { it.isNotEmpty() }
                if (tokens.isEmpty()) return null
                return tokens.firstOrNull { !it.contains(':') && it.contains('.') } ?: tokens.first()
            }
        }
        return null
    }

    fun derivePublicKeyPrefix(content: String, length: Int = 8): String? {
        if (length <= 0) return null
        val privateKeyBase64 = extractInterfacePrivateKey(content) ?: return null
        return runCatching {
            val key = org.amnezia.awg.crypto.Key.fromBase64(privateKeyBase64)
            org.amnezia.awg.crypto.KeyPair(key).publicKey.toBase64().take(length)
        }.getOrNull()
    }

    fun extractEndpoint(rawConfig: String): String {
        var inPeer = false
        for (rawLine in rawConfig.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inPeer = trimmed.equals("[Peer]", ignoreCase = true)
                continue
            }
            if (!inPeer || trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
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

    /**
     * Rewrites the remote `Endpoint` line inside `[Peer]` while preserving all other sections,
     * AWG 3.1/junk parameters, MTU, split-tunneling lines, and line endings.
     */
    fun replaceEndpoint(rawConfig: String, newEndpoint: String): String {
        val clean = newEndpoint.trim()
        if (clean.isEmpty()) return rawConfig
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }.toMutableList()
        var inPeer = false
        var replaced = false
        var peerHeaderIndex = -1
        for (index in lines.indices) {
            val trimmed = lines[index].trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inPeer = trimmed.equals("[Peer]", ignoreCase = true)
                if (inPeer && peerHeaderIndex < 0) {
                    peerHeaderIndex = index
                }
                continue
            }
            if (!inPeer || replaced || trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue
            }
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) continue
            if (trimmed.substring(0, eqIndex).trim().equals("Endpoint", ignoreCase = true)) {
                lines[index] = "Endpoint = $clean"
                replaced = true
            }
        }
        if (!replaced) {
            val insertAt = if (peerHeaderIndex >= 0) peerHeaderIndex + 1 else lines.size
            lines.add(insertAt, "Endpoint = $clean")
        }
        return lines.joinToString(lineSeparator)
    }

    fun extractEndpointPort(rawConfig: String): Int? {
        val ep = extractEndpoint(rawConfig)
        if (ep.isBlank()) return null
        if (!ep.startsWith("[") && ep.count { it == ':' } > 1) return null
        val colonIdx = ep.lastIndexOf(':')
        if (colonIdx <= 0 || colonIdx == ep.lastIndex) return null
        if (ep.startsWith("[") && ep.getOrNull(colonIdx - 1) != ']') return null
        return ep.substring(colonIdx + 1).trim().toIntOrNull()?.takeIf { it in 1..65535 }
    }

    fun replaceEndpointPort(rawConfig: String, newPort: Int): String {
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        var inPeer = false
        var replaced = false
        val updated = lines.map { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inPeer = trimmed.equals("[Peer]", ignoreCase = true)
                line
            } else if (inPeer && !replaced && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0 && trimmed.substring(0, eqIndex).trim().equals("Endpoint", ignoreCase = true)) {
                    val value = trimmed.substring(eqIndex + 1).trim()
                    if (!value.startsWith("[") && value.count { it == ':' } > 1) {
                        line
                    } else {
                        val colonIdx = value.lastIndexOf(':')
                        val validBracket = !value.startsWith("[") || (colonIdx > 0 && value[colonIdx - 1] == ']')
                        if (colonIdx > 0 && validBracket) {
                            replaced = true
                            "Endpoint = ${value.substring(0, colonIdx)}:$newPort"
                        } else {
                            line
                        }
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

    /**
     * Replaces the first `I1 = ...` line in `[Interface]` (case-insensitive) with [newI1Line],
     * or inserts [newI1Line] inside `[Interface]` (before the next section or at the end of
     * `[Interface]`) when no `I1` line is present.
     */
    fun replaceOrAddI1Line(rawConfig: String, newI1Line: String): String {
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }.toMutableList()
        var inInterface = false
        var interfaceEndIndex = -1
        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (inInterface && interfaceEndIndex < 0) {
                    interfaceEndIndex = i
                }
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
            } else if (inInterface && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0 && trimmed.substring(0, eqIndex).trim().equals("I1", ignoreCase = true)) {
                    lines[i] = newI1Line
                    return lines.joinToString(lineSeparator)
                }
            }
        }
        var insertAt = if (interfaceEndIndex >= 0) interfaceEndIndex else lines.size
        while (insertAt > 0 && lines[insertAt - 1].isBlank()) {
            insertAt--
        }
        lines.add(insertAt, newI1Line)
        return lines.joinToString(lineSeparator)
    }

    /**
     * Removes `I2..I5` lines from `[Interface]` (case-insensitive) while keeping `I1`, comments,
     * and `[Peer]` intact so switching to STUN/DNS masks does not leave stale combo packets behind.
     */
    fun removeExtraIPackets(rawConfig: String): String {
        val extraKeys = setOf("i2", "i3", "i4", "i5")
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        var inInterface = false
        var changed = false
        val filtered = lines.filter { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                true
            } else if (inInterface && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0 && trimmed.substring(0, eqIndex).trim().lowercase() in extraKeys) {
                    changed = true
                    false
                } else {
                    true
                }
            } else {
                true
            }
        }
        return if (changed) filtered.joinToString(lineSeparator) else rawConfig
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

    fun replaceDns(rawConfig: String, newDns: String): String {
        val cleanDns = newDns.trim()
        if (cleanDns.isEmpty()) return rawConfig
        val lineSeparator = if (rawConfig.contains("\r\n")) "\r\n" else "\n"
        val lines = rawConfig.split("\n").map { it.removeSuffix("\r") }
        val result = ArrayList<String>(lines.size + 1)
        var inInterface = false
        var replaced = false
        var inserted = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (inInterface && !replaced && !inserted) {
                    result.add("DNS = $cleanDns")
                    inserted = true
                }
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                result.add(line)
                continue
            }
            if (inInterface && trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                val eqIndex = trimmed.indexOf('=')
                if (eqIndex > 0 && trimmed.substring(0, eqIndex).trim().equals("DNS", ignoreCase = true)) {
                    if (!replaced) {
                        result.add("DNS = $cleanDns")
                        replaced = true
                    }
                    continue
                }
            }
            result.add(line)
        }
        if (!replaced && !inserted) {
            result.add("DNS = $cleanDns")
        }
        return result.joinToString(lineSeparator)
    }
}

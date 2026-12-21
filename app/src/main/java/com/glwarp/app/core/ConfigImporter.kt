package com.glwarp.app.core

import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.vpn.AwgConfigSanitizer
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/**
 * Parses and validates user-provided `.conf` text or `wg://` URIs into a [GeneratedConfig].
 */
object ConfigImporter {

    private val AWG3_KEYS = setOf(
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

    private val AWG_KEYS = setOf(
        "jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4",
        "i1", "i2", "i3", "i4", "i5"
    ) + AWG3_KEYS

    private val AWG3_URI_KEYS = listOf(
        "header_protection_key" to "HeaderProtectionKey",
        "content_padding_addition" to "ContentPaddingAddition",
        "rekey_after_time" to "RekeyAfterTime",
        "rekey_timeout" to "RekeyTimeout",
        "reject_after_time" to "RejectAfterTime",
        "keepalive_timeout" to "KeepaliveTimeout",
        "max_handshake_attempts" to "MaxHandshakeAttempts",
        "random_trailers" to "RandomTrailers",
        "disable_cookies" to "DisableCookies"
    )

    private val PROTON_SERVER_COMMENT_REGEX = Regex("""^[A-Z]{2}[-#]""")
    private val SERVER_COMMENT_LINE_REGEX = Regex("""^#\s*Server\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)

    fun importFromRaw(
        rawInput: String,
        preferredFileName: String? = null,
        providerOverride: VpnProvider? = null
    ): Result<GeneratedConfig> {
        val trimmed = rawInput.removePrefix("\uFEFF").trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Вставьте текст конфигурации .conf или ссылку wg://"))
        }

        val parsed = if (trimmed.startsWith("wg://", ignoreCase = true)) {
            convertWgUriToConf(trimmed)
        } else {
            val normalized = trimmed.replace("\r\n", "\n").replace("\r", "\n")
            Result.success(normalized to null)
        }

        return parsed.mapCatching { (confText, uriName) ->
            validateConfText(confText)
            AwgConfigValidator.validateOrThrow(confText)
            val endpoint = extractField(confText, "Endpoint") ?: ""
            val hasAwg3 = hasParameters(confText, AWG3_KEYS)
            val hasAwg = hasAwg3 || hasParameters(confText, AWG_KEYS)
            val protocolLabel = when {
                hasAwg3 -> "AWG 3.1"
                hasAwg -> "AWG"
                else -> "WireGuard"
            }
            val summary = if (endpoint.isNotBlank()) {
                "Импорт • $protocolLabel • $endpoint"
            } else {
                "Импорт • $protocolLabel"
            }
            val fileName = sanitizeFileName(
                preferred = preferredFileName?.takeIf { it.isNotBlank() } ?: uriName
            )
            val trimmedConf = confText.trim()
            val resolvedProvider = providerOverride ?: detectProvider(trimmedConf, endpoint)
            val serverName = if (resolvedProvider == VpnProvider.SELF_HOSTED) {
                extractEndpointHost(endpoint).takeIf { it.isNotBlank() }
            } else {
                null
            }
            GeneratedConfig(
                id = UUID.randomUUID().toString(),
                fileName = fileName,
                content = trimmedConf,
                target = GeneratorTarget.IMPORTED,
                createdAtMillis = System.currentTimeMillis(),
                summary = summary,
                usedSniDomain = QuicMaskGenerator.extractSniFromConfig(trimmedConf),
                provider = resolvedProvider,
                serverName = serverName
            )
        }
    }

    internal fun detectProvider(confText: String, endpoint: String): VpnProvider {
        if (AwgConfigSanitizer.hasServerSideAwgKeys(confText)) {
            return VpnProvider.SELF_HOSTED
        }

        val host = extractEndpointHost(endpoint).lowercase(Locale.US)
        val publicKey = extractField(confText, "PublicKey", section = "peer")
        val address = extractField(confText, "Address", section = "interface").orEmpty()
        val dns = extractField(confText, "DNS", section = "interface").orEmpty()
        val serverComment = extractServerComment(confText)

        val matchesWarpPrefix = host.isNotBlank() && ConfigGenerator.prefixes.any { prefix ->
            val cleanPrefix = prefix.lowercase(Locale.US)
            if (cleanPrefix.endsWith(".")) {
                host.startsWith(cleanPrefix)
            } else {
                host == cleanPrefix || host.startsWith("$cleanPrefix.")
            }
        }
        val isWarp = matchesWarpPrefix ||
            host.startsWith("162.159.") ||
            host.startsWith("188.114.") ||
            host.endsWith(".cloudflareclient.com") ||
            host == "engage.cloudflareclient.com" ||
            publicKey == WireGuardHandshakeBuilder.CLOUDFLARE_WARP_PUBLIC_KEY
        if (isWarp) {
            return VpnProvider.CLOUDFLARE_WARP
        }

        val isProtonServerComment = serverComment != null && (
            serverComment.contains("-FREE", ignoreCase = true) ||
                PROTON_SERVER_COMMENT_REGEX.containsMatchIn(serverComment)
            )
        val isProton = host.endsWith(".protonvpn.net") ||
            host.endsWith(".protonvpn.com") ||
            isProtonServerComment ||
            (address.contains("10.2.0.2/32") && dns.contains("10.2.0.1"))
        if (isProton) {
            return VpnProvider.PROTON_VPN
        }

        return VpnProvider.SELF_HOSTED
    }

    private fun extractEndpointHost(endpoint: String): String {
        val clean = endpoint.trim()
        if (clean.isBlank()) return ""
        return when {
            clean.startsWith("[") && clean.contains("]:") -> clean.substring(1, clean.indexOf("]:")).trim()
            clean.startsWith("[") && clean.endsWith("]") -> clean.substring(1, clean.length - 1).trim()
            clean.count { it == ':' } >= 2 -> clean
            clean.contains(':') -> clean.substringBeforeLast(':').trim()
            else -> clean
        }
    }

    private fun extractServerComment(confText: String): String? =
        confText.lineSequence()
            .mapNotNull { rawLine ->
                SERVER_COMMENT_LINE_REGEX.matchEntire(rawLine.trim())
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
            }
            .firstOrNull()

    private fun convertWgUriToConf(rawUri: String): Result<Pair<String, String?>> {
        return runCatching {
            val uri = URI(rawUri)
            val host = uri.host
            val port = uri.port
            val authority = uri.authority?.substringAfter('@')?.takeIf { it.isNotBlank() }
            val endpoint = when {
                !host.isNullOrBlank() && port > 0 -> {
                    val formattedHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
                    "$formattedHost:$port"
                }
                !authority.isNullOrBlank() -> authority
                else -> throw IllegalArgumentException("В ссылке wg:// не указан Endpoint (адрес и порт)")
            }

            val queryParams = parseQuery(uri.rawQuery.orEmpty())
            val privateKey = queryParams["private_key"]?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("В ссылке wg:// отсутствует private_key")
            val publicKey = queryParams["public_key"]?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("В ссылке wg:// отсутствует public_key")

            val localAddress = queryParams["local_address"]?.takeIf { it.isNotBlank() } ?: "172.16.0.2/32"
            val dns = queryParams["dns"]?.takeIf { it.isNotBlank() } ?: "1.1.1.1"
            val mtu = queryParams["mtu"]?.takeIf { it.isNotBlank() }
            val allowedIps = queryParams["allowed_ips"]?.takeIf { it.isNotBlank() } ?: "0.0.0.0/0, ::/0"
            val keepalive = queryParams["persistent_keepalive_interval"]?.takeIf { it.isNotBlank() }
            val presharedKey = queryParams["preshared_key"]?.takeIf { it.isNotBlank() }

            val conf = buildString {
                appendLine("[Interface]")
                appendLine("PrivateKey = $privateKey")
                appendLine("Address = $localAddress")
                appendLine("DNS = $dns")
                if (mtu != null) appendLine("MTU = $mtu")
                listOf("s1", "s2", "s3", "s4", "jc", "jmin", "jmax", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5")
                    .forEach { key ->
                        val value = queryParams[key]?.takeIf { it.isNotBlank() }
                        if (value != null) {
                            val formattedKey = key.replaceFirstChar { it.uppercaseChar() }
                            appendLine("$formattedKey = $value")
                        }
                    }
                AWG3_URI_KEYS.forEach { (queryKey, canonicalName) ->
                    val value = queryParams[queryKey]?.takeIf { it.isNotBlank() }
                    if (value != null) {
                        appendLine("$canonicalName = $value")
                    }
                }
                appendLine()
                appendLine("[Peer]")
                appendLine("PublicKey = $publicKey")
                if (presharedKey != null) appendLine("PresharedKey = $presharedKey")
                appendLine("AllowedIPs = $allowedIps")
                append("Endpoint = $endpoint")
                if (keepalive != null) {
                    appendLine()
                    append("PersistentKeepalive = $keepalive")
                }
            }

            val fragmentName = uri.rawFragment?.takeIf { it.isNotBlank() }?.let { decodeComponent(it) }
            conf to fragmentName
        }
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            result[decodeComponent(key).lowercase(Locale.US)] = decodeComponent(value)
        }
        return result
    }

    private fun decodeComponent(value: String): String =
        URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")

    private fun validateConfText(confText: String) {
        var hasInterface = false
        var hasPeer = false
        var currentSection = ""
        val interfaceKeys = mutableSetOf<String>()
        val peerKeys = mutableSetOf<String>()

        for (rawLine in confText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                currentSection = line.substring(1, line.length - 1).trim().lowercase(Locale.US)
                if (currentSection == "interface") hasInterface = true
                if (currentSection == "peer") hasPeer = true
                continue
            }
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue
            val key = line.substring(0, eqIdx).trim().lowercase(Locale.US)
            val value = line.substring(eqIdx + 1).trim()
            if (value.isBlank()) continue
            when (currentSection) {
                "interface" -> interfaceKeys += key
                "peer" -> peerKeys += key
            }
        }

        if (!hasInterface) {
            throw IllegalArgumentException("В конфигурации отсутствует секция [Interface]")
        }
        if (!hasPeer) {
            throw IllegalArgumentException("В конфигурации отсутствует секция [Peer]")
        }
        if ("privatekey" !in interfaceKeys) {
            throw IllegalArgumentException("В секции [Interface] отсутствует PrivateKey")
        }
        if ("address" !in interfaceKeys) {
            throw IllegalArgumentException("В секции [Interface] отсутствует Address")
        }
        if ("publickey" !in peerKeys) {
            throw IllegalArgumentException("В секции [Peer] отсутствует PublicKey")
        }
        if ("endpoint" !in peerKeys) {
            throw IllegalArgumentException("В секции [Peer] отсутствует Endpoint")
        }
    }

    private fun extractField(confText: String, targetKey: String, section: String? = null): String? {
        var currentSection = ""
        for (rawLine in confText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                currentSection = line.substring(1, line.length - 1).trim().lowercase(Locale.US)
                continue
            }
            if (section != null && currentSection != section) continue
            val eq = line.indexOf('=')
            if (eq > 0 && line.substring(0, eq).trim().equals(targetKey, ignoreCase = true)) {
                return line.substring(eq + 1).trim().takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun hasParameters(confText: String, targetKeys: Set<String>): Boolean =
        confText.lineSequence().any { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) return@any false
            val eq = line.indexOf('=')
            if (eq <= 0) return@any false
            val key = line.substring(0, eq).trim().lowercase(Locale.US)
            val value = line.substring(eq + 1).trim()
            value.isNotEmpty() && key in targetKeys
        }

    private fun sanitizeFileName(preferred: String?): String {
        val rawStem = preferred
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.removeSuffix(".conf")
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.trim('_', '.')
            ?.take(48)
            .orEmpty()
        val stem = if (rawStem.isNotBlank()) rawStem else "imported_${Random.nextInt(1000, 10000)}"
        return "$stem.conf"
    }
}

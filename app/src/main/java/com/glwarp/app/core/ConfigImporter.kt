package com.glwarp.app.core

import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/**
 * Parses and validates user-provided `.conf` text or `wg://` URIs into a [GeneratedConfig].
 */
object ConfigImporter {

    private val AWG_KEYS = setOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5")

    fun importFromRaw(
        rawInput: String,
        preferredFileName: String? = null
    ): Result<GeneratedConfig> {
        val trimmed = rawInput.trim()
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
            val endpoint = extractField(confText, "Endpoint") ?: ""
            val hasAwg = hasAmneziaParameters(confText)
            val protocolLabel = if (hasAwg) "AWG" else "WireGuard"
            val summary = if (endpoint.isNotBlank()) {
                "Импорт • $protocolLabel • $endpoint"
            } else {
                "Импорт • $protocolLabel"
            }
            val fileName = sanitizeFileName(
                preferred = preferredFileName?.takeIf { it.isNotBlank() } ?: uriName
            )
            GeneratedConfig(
                id = UUID.randomUUID().toString(),
                fileName = fileName,
                content = confText.trim(),
                target = GeneratorTarget.IMPORTED,
                createdAtMillis = System.currentTimeMillis(),
                summary = summary
            )
        }
    }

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

    private fun extractField(confText: String, targetKey: String): String? =
        confText.lineSequence()
            .map { it.trim() }
            .firstOrNull { line ->
                val eq = line.indexOf('=')
                eq > 0 && line.substring(0, eq).trim().equals(targetKey, ignoreCase = true)
            }
            ?.substringAfter('=')
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    private fun hasAmneziaParameters(confText: String): Boolean =
        confText.lineSequence().any { rawLine ->
            val line = rawLine.trim()
            val eq = line.indexOf('=')
            if (eq <= 0) return@any false
            val key = line.substring(0, eq).trim().lowercase(Locale.US)
            key in AWG_KEYS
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

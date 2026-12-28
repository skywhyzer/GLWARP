package com.glwarp.app.core

import com.glwarp.app.model.VlessNode
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

data class SubscriptionUserInfo(
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireSeconds: Long = 0L
)

object VlessUriParser {

    private val STUB_HOSTS = setOf("0.0.0.0", "127.0.0.1", "localhost", "::", "::1")
    private val STUB_NAME_MARKERS = listOf(
        "приложение не поддерживается",
        "unsupported client",
        "обновите приложение",
        "лимит устройств",
        "device limit",
        "подписка истекла",
        "subscription expired"
    )
    private val PLACEHOLDER_MARKERS = listOf(
        "replace_with_",
        "your_server_name",
        "your-domain",
        "example.invalid"
    )

    fun parseSubscriptionPayload(
        rawPayload: String,
        subscriptionId: String
    ): List<VlessNode> {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return emptyList()

        val decoded = if (trimmed.contains("vless://", ignoreCase = true)) {
            trimmed
        } else {
            tryDecodeBase64(trimmed) ?: trimmed
        }

        val result = ArrayList<VlessNode>()
        val seenIds = HashSet<String>()
        for (rawLine in decoded.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("vless://", ignoreCase = true)) continue
            val node = parseVlessUri(line, subscriptionId) ?: continue
            if (isStubOrPlaceholder(node)) continue
            if (seenIds.add(node.id)) {
                result.add(node)
            }
        }
        return result
    }

    fun parseVlessUri(rawUri: String, subscriptionId: String): VlessNode? {
        val clean = rawUri.trim()
        if (!clean.startsWith("vless://", ignoreCase = true)) return null

        val bodyWithoutScheme = clean.substring(8)
        val hashIndex = bodyWithoutScheme.indexOf('#')
        val beforeHash = if (hashIndex >= 0) bodyWithoutScheme.substring(0, hashIndex) else bodyWithoutScheme
        val rawRemark = if (hashIndex >= 0) bodyWithoutScheme.substring(hashIndex + 1) else ""

        val queryIndex = beforeHash.indexOf('?')
        val authority = if (queryIndex >= 0) beforeHash.substring(0, queryIndex) else beforeHash
        val queryString = if (queryIndex >= 0) beforeHash.substring(queryIndex + 1) else ""

        val atIndex = authority.indexOf('@')
        if (atIndex <= 0) return null
        val uuid = urlDecode(authority.substring(0, atIndex)).trim()
        val hostPort = authority.substring(atIndex + 1).trim().trimEnd('/')
        if (uuid.isEmpty() || hostPort.isEmpty()) return null

        val (host, port) = parseHostPort(hostPort) ?: return null
        if (host.isBlank() || port !in 1..65535) return null

        val params = parseQueryParams(queryString)
        val remark = urlDecode(rawRemark).trim().ifBlank { "$host:$port" }

        val rawNetwork = (params["type"] ?: params["net"] ?: "tcp").lowercase()
        val network = when (rawNetwork) {
            "splithttp" -> "xhttp"
            "raw", "" -> "tcp"
            "h2" -> "http"
            else -> rawNetwork
        }

        val security = (params["security"] ?: "none").lowercase().ifBlank { "none" }
        val sni = (params["sni"] ?: params["servername"] ?: "").trim()
        val fp = (params["fp"] ?: params["fingerprint"] ?: "chrome").trim().ifBlank { "chrome" }
        val pbk = (params["pbk"] ?: params["publickey"] ?: "").trim()
        val sid = (params["sid"] ?: params["shortid"] ?: "").trim()
        val flow = (params["flow"] ?: "").trim()
        val encryption = (params["encryption"] ?: "none").trim().ifBlank { "none" }
        val path = (params["path"] ?: "").trim()
        val hostHeader = (params["host"] ?: "").trim()
        val serviceName = (params["servicename"] ?: params["serviceName"] ?: "").trim()
        val xhttpMode = (params["mode"] ?: "auto").trim().ifBlank { "auto" }
        val alpn = (params["alpn"] ?: "")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val allowInsecure = (params["allowinsecure"] ?: params["insecure"] ?: "0")
            .lowercase() in setOf("1", "true", "yes")

        val stableId = computeNodeId(subscriptionId, host, port, uuid, network, security, sni, pbk, path, remark)

        return VlessNode(
            id = stableId,
            subscriptionId = subscriptionId,
            name = remark,
            rawUri = clean,
            uuid = uuid,
            host = host,
            port = port,
            security = security,
            sni = sni,
            fingerprint = fp,
            publicKey = pbk,
            shortId = sid,
            flow = flow,
            encryption = encryption,
            network = network,
            path = path,
            hostHeader = hostHeader,
            serviceName = serviceName,
            xhttpMode = xhttpMode,
            alpn = alpn,
            allowInsecure = allowInsecure
        )
    }

    fun parseUserInfoHeader(rawHeader: String?): SubscriptionUserInfo? {
        if (rawHeader.isNullOrBlank()) return null
        val kv = HashMap<String, Long>()
        for (part in rawHeader.split(';')) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val k = part.substring(0, idx).trim().lowercase()
            val v = part.substring(idx + 1).trim().toLongOrNull() ?: continue
            kv[k] = v
        }
        if (kv.isEmpty()) return null
        return SubscriptionUserInfo(
            uploadBytes = kv["upload"] ?: 0L,
            downloadBytes = kv["download"] ?: 0L,
            totalBytes = kv["total"] ?: 0L,
            expireSeconds = kv["expire"] ?: 0L
        )
    }

    fun decodeHeaderTitle(rawTitle: String?): String {
        val v = rawTitle?.trim().orEmpty()
        if (v.isEmpty()) return ""
        if (v.startsWith("base64:", ignoreCase = true)) {
            val b64 = v.substring(7).trim()
            tryDecodeBase64(b64)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return urlDecode(v).trim()
    }

    fun isHttpSubscriptionUrl(input: String): Boolean {
        val trimmed = input.trim()
        return trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
    }

    fun fallbackSubscriptionNameFromUrl(url: String): String {
        return try {
            val host = URI(url.trim()).host?.trim().orEmpty()
            host.ifBlank { "VLESS подписка" }
        } catch (_: Exception) {
            "VLESS подписка"
        }
    }

    private fun isStubOrPlaceholder(node: VlessNode): Boolean {
        val lowerHost = node.host.lowercase()
        if (lowerHost in STUB_HOSTS) return true
        val lowerName = node.name.lowercase()
        if (STUB_NAME_MARKERS.any { lowerName.contains(it) }) return true
        val lowerUri = node.rawUri.lowercase()
        if (PLACEHOLDER_MARKERS.any { lowerUri.contains(it) }) return true
        return false
    }

    private fun parseHostPort(hostPort: String): Pair<String, Int>? {
        return if (hostPort.startsWith('[')) {
            val closeBracket = hostPort.indexOf(']')
            if (closeBracket <= 1) return null
            val host = hostPort.substring(1, closeBracket)
            val rest = hostPort.substring(closeBracket + 1)
            val port = if (rest.startsWith(':')) rest.substring(1).toIntOrNull() else 443
            if (port == null) null else host to port
        } else {
            val colon = hostPort.lastIndexOf(':')
            if (colon <= 0) {
                hostPort to 443
            } else {
                val host = hostPort.substring(0, colon)
                val port = hostPort.substring(colon + 1).toIntOrNull() ?: return null
                host to port
            }
        }
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isBlank()) continue
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) urlDecode(pair.substring(0, eq)).trim().lowercase() else urlDecode(pair).trim().lowercase()
            val value = if (eq >= 0) urlDecode(pair.substring(eq + 1)) else ""
            if (key.isNotEmpty()) {
                map[key] = value
            }
        }
        return map
    }

    private fun urlDecode(value: String): String {
        return try {
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    private fun tryDecodeBase64(raw: String): String? {
        val compact = raw.replace("\r", "").replace("\n", "").replace(" ", "")
        if (compact.length < 8) return null
        val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
        for (decoder in listOf(Base64.getDecoder(), Base64.getUrlDecoder())) {
            try {
                val bytes = decoder.decode(padded)
                val text = String(bytes, StandardCharsets.UTF_8)
                if (text.contains("vless://", ignoreCase = true) || text.isNotBlank()) {
                    return text
                }
            } catch (_: Exception) {
                // try next decoder
            }
        }
        return null
    }

    private fun computeNodeId(vararg parts: Any): String {
        val md = MessageDigest.getInstance("SHA-256")
        val raw = parts.joinToString("|")
        val hash = md.digest(raw.toByteArray(StandardCharsets.UTF_8))
        return hash.take(10).joinToString("") { "%02x".format(it) }
    }
}

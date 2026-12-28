package com.glwarp.app.core

import com.glwarp.app.model.VlessCascadeMode
import com.glwarp.app.model.VlessNode
import org.json.JSONArray
import org.json.JSONObject

data class ParsedWarpBridge(
    val privateKey: String,
    val addresses: List<String>,
    val peerPublicKey: String,
    val endpointHost: String,
    val endpointPort: Int,
    val mtu: Int = 1280,
    val keepaliveSeconds: Int = 15,
    val jc: Int = 0,
    val jmin: Int = 0,
    val jmax: Int = 0,
    val i1: String = "",
    val i2: String = "",
    val i3: String = "",
    val i4: String = "",
    val i5: String = ""
)

object VlessSingBoxConfigBuilder {

    const val TAG_VLESS_OUT = "vless-out"
    const val TAG_WARP_BRIDGE = "warp-bridge"
    const val TAG_DIRECT = "direct"

    fun parseWarpConfig(confText: String): ParsedWarpBridge? {
        var privateKey = ""
        val addresses = ArrayList<String>()
        var peerPublicKey = ""
        var endpointRaw = ""
        var mtu = 1280
        var keepalive = 15
        var jc = 0
        var jmin = 0
        var jmax = 0
        var i1 = ""
        var i2 = ""
        var i3 = ""
        var i4 = ""
        var i5 = ""

        for (rawLine in confText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("[")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim().lowercase()
            val value = line.substring(eq + 1).trim()
            when (key) {
                "privatekey" -> privateKey = value
                "address" -> {
                    value.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { addr ->
                        // Keep IPv4 first; sing-box accepts CIDR prefixes
                        val normalized = if (addr.contains('/')) addr else if (addr.contains(':')) "$addr/128" else "$addr/32"
                        addresses.add(normalized)
                    }
                }
                "publickey" -> peerPublicKey = value
                "endpoint" -> endpointRaw = value
                "mtu" -> value.toIntOrNull()?.takeIf { it in 1200..1500 }?.let { mtu = it }
                "persistentkeepalive" -> value.toIntOrNull()?.takeIf { it > 0 }?.let { keepalive = it }
                "jc" -> value.toIntOrNull()?.takeIf { it >= 0 }?.let { jc = it }
                "jmin" -> value.toIntOrNull()?.takeIf { it >= 0 }?.let { jmin = it }
                "jmax" -> value.toIntOrNull()?.takeIf { it >= 0 }?.let { jmax = it }
                "i1" -> i1 = value
                "i2" -> i2 = value
                "i3" -> i3 = value
                "i4" -> i4 = value
                "i5" -> i5 = value
            }
        }

        if (privateKey.isBlank() || addresses.isEmpty() || peerPublicKey.isBlank() || endpointRaw.isBlank()) {
            return null
        }

        val (host, port) = parseEndpointHostPort(endpointRaw) ?: return null
        // Prefer IPv4 address if available so gVisor wireguard works smoothly on IPv4-only networks
        val sortedAddresses = addresses.sortedBy { if (it.contains(':')) 1 else 0 }

        return ParsedWarpBridge(
            privateKey = privateKey,
            addresses = sortedAddresses,
            peerPublicKey = peerPublicKey,
            endpointHost = host,
            endpointPort = port,
            mtu = mtu,
            keepaliveSeconds = keepalive,
            jc = jc,
            jmin = jmin,
            jmax = jmax,
            i1 = i1,
            i2 = i2,
            i3 = i3,
            i4 = i4,
            i5 = i5
        )
    }

    fun buildVpnConfig(
        node: VlessNode,
        cascadeMode: VlessCascadeMode,
        warpConfigContent: String?,
        forUrlTest: Boolean = false,
        resolvedHostIp: String? = null,
        cacheFilePath: String? = null
    ): String {
        val useWarpCascade = cascadeMode == VlessCascadeMode.VIA_WARP
        val warpBridge = if (useWarpCascade) {
            val raw = warpConfigContent?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Для каскада WARP → VLESS нужен WARP-профиль")
            parseWarpConfig(raw)
                ?: throw IllegalStateException("Не удалось разобрать WARP-профиль для каскада")
        } else {
            null
        }

        val root = JSONObject()

        root.put(
            "log",
            JSONObject()
                .put("level", if (forUrlTest) "error" else "warn")
                .put("timestamp", false)
        )

        // Use embedded Mozilla CA store so Android 14–16 APEX CA paths never break TLS/DoH.
        root.put(
            "certificate",
            JSONObject().put("store", "mozilla")
        )

        // DNS servers:
        // - dns-direct: Yandex 77.88.8.8:53 (direct, avoids ISP SERVFAIL on 1.1.1.1:53 in RU)
        // - dns-remote: DoH 1.1.1.1 via vless-out (for all tunnelled traffic)
        // - dns-warp: DoH 1.1.1.1 via warp-bridge (when cascading, resolves VLESS host safely through WARP)
        val dnsServers = JSONArray()
        dnsServers.put(
            JSONObject()
                .put("tag", "dns-direct")
                .put("type", "udp")
                .put("server", "77.88.8.8")
                .put("server_port", 53)
        )
        if (warpBridge != null) {
            // Inside the encrypted WireGuard WARP tunnel, plain UDP 1.1.1.1:53 is already encrypted
            // and resolves ~10x faster than nested DoH during handshake + urlTest.
            dnsServers.put(
                JSONObject()
                    .put("tag", "dns-warp")
                    .put("type", "udp")
                    .put("server", "1.1.1.1")
                    .put("server_port", 53)
                    .put("detour", TAG_WARP_BRIDGE)
            )
        }
        if (!forUrlTest) {
            dnsServers.put(
                JSONObject()
                    .put("tag", "dns-remote")
                    .put("type", "https")
                    .put("server", "1.1.1.1")
                    .put("server_port", 443)
                    .put("path", "/dns-query")
                    .put("detour", TAG_VLESS_OUT)
            )
        }

        val dnsObj = JSONObject()
            .put("servers", dnsServers)
            .put("final", if (forUrlTest) "dns-direct" else "dns-remote")
            .put("strategy", "ipv4_only")
            .put("independent_cache", true)
        root.put("dns", dnsObj)

        // Endpoints (WARP WireGuard + AmneziaWG obfuscation when cascade is enabled)
        if (warpBridge != null) {
            val endpoints = JSONArray()
            endpoints.put(buildWarpEndpointJson(warpBridge))
            root.put("endpoints", endpoints)
        }

        // Outbounds
        val outbounds = JSONArray()
        outbounds.put(
            buildVlessOutboundJson(
                node = node,
                detourTag = if (warpBridge != null) TAG_WARP_BRIDGE else null,
                domainResolverTag = if (warpBridge != null) "dns-warp" else "dns-direct",
                resolvedHostIp = if (warpBridge == null) resolvedHostIp else null
            )
        )
        outbounds.put(
            JSONObject()
                .put("type", "direct")
                .put("tag", TAG_DIRECT)
        )
        root.put("outbounds", outbounds)

        // Route
        val routeRules = JSONArray()
        routeRules.put(JSONObject().put("action", "sniff"))
        routeRules.put(
            JSONObject()
                .put("protocol", "dns")
                .put("action", "hijack-dns")
        )
        val routeObj = JSONObject()
            .put("rules", routeRules)
            .put("final", TAG_VLESS_OUT)
            .put("auto_detect_interface", !forUrlTest)
            .put("default_domain_resolver", "dns-direct")
        root.put("route", routeObj)

        if (!cacheFilePath.isNullOrBlank()) {
            root.put(
                "experimental",
                JSONObject().put(
                    "cache_file",
                    JSONObject()
                        .put("enabled", true)
                        .put("path", cacheFilePath)
                )
            )
        }

        return root.toString()
    }

    private fun buildWarpEndpointJson(warp: ParsedWarpBridge): JSONObject {
        val addrArr = JSONArray()
        // Keep IPv4 address(es) first; include IPv4 only to avoid IPv6 blackholes on mobile networks
        val ipv4Only = warp.addresses.filter { !it.contains(':') }
        val chosen = ipv4Only.ifEmpty { warp.addresses }
        chosen.forEach { addrArr.put(it) }

        val allowedIps = JSONArray().put("0.0.0.0/0")
        if (chosen.any { it.contains(':') }) {
            allowedIps.put("::/0")
        }

        val peer = JSONObject()
            .put("address", warp.endpointHost)
            .put("port", warp.endpointPort)
            .put("public_key", warp.peerPublicKey)
            .put("allowed_ips", allowedIps)
            .put("persistent_keepalive_interval", warp.keepaliveSeconds)

        val endpoint = JSONObject()
            .put("type", "wireguard")
            .put("tag", TAG_WARP_BRIDGE)
            .put("system", false)
            .put("mtu", warp.mtu)
            .put("address", addrArr)
            .put("private_key", warp.privateKey)
            .put("peers", JSONArray().put(peer))

        val hasAmnezia = warp.jc > 0 || warp.i1.isNotBlank() || warp.i2.isNotBlank() ||
            warp.i3.isNotBlank() || warp.i4.isNotBlank() || warp.i5.isNotBlank()
        if (hasAmnezia) {
            val amnezia = JSONObject()
            if (warp.jc > 0) {
                amnezia.put("jc", warp.jc)
                if (warp.jmin > 0) amnezia.put("jmin", warp.jmin)
                if (warp.jmax > 0) amnezia.put("jmax", warp.jmax)
            }
            if (warp.i1.isNotBlank()) amnezia.put("i1", warp.i1)
            if (warp.i2.isNotBlank()) amnezia.put("i2", warp.i2)
            if (warp.i3.isNotBlank()) amnezia.put("i3", warp.i3)
            if (warp.i4.isNotBlank()) amnezia.put("i4", warp.i4)
            if (warp.i5.isNotBlank()) amnezia.put("i5", warp.i5)
            endpoint.put("amnezia", amnezia)
        }

        return endpoint
    }

    private fun buildVlessOutboundJson(
        node: VlessNode,
        detourTag: String?,
        domainResolverTag: String,
        resolvedHostIp: String? = null
    ): JSONObject {
        val dialServer = resolvedHostIp?.takeIf { it.isNotBlank() } ?: node.host
        val out = JSONObject()
            .put("type", "vless")
            .put("tag", TAG_VLESS_OUT)
            .put("server", dialServer)
            .put("server_port", node.port)
            .put("uuid", node.uuid)

        val hasCustomEncryption = node.encryption.isNotBlank() && !node.encryption.equals("none", ignoreCase = true)
        val normalizedNet = node.network.lowercase()
        val isRawTcp = normalizedNet.isEmpty() || normalizedNet == "tcp" || normalizedNet == "raw"
        if (node.flow.isNotBlank() && (isRawTcp || hasCustomEncryption)) {
            out.put("flow", node.flow)
        }
        if (hasCustomEncryption) {
            out.put("encryption", node.encryption)
        }
        if (!detourTag.isNullOrBlank()) {
            out.put("detour", detourTag)
        }
        if (!isLiteralIp(dialServer)) {
            out.put("domain_resolver", domainResolverTag)
        }

        // TLS / Reality
        val sec = node.security.lowercase()
        if (sec == "tls" || sec == "reality") {
            val tls = JSONObject().put("enabled", true)
            val sni = node.sni.ifBlank { node.hostHeader.ifBlank { node.host } }
            if (sni.isNotBlank()) {
                tls.put("server_name", sni)
            }
            if (node.allowInsecure && sec == "tls") {
                tls.put("insecure", true)
            }
            if (node.alpn.isNotEmpty() && sec == "tls") {
                val alpnArr = JSONArray()
                node.alpn.forEach { alpnArr.put(it) }
                tls.put("alpn", alpnArr)
            }
            val fp = node.fingerprint.ifBlank { "chrome" }
            tls.put(
                "utls",
                JSONObject()
                    .put("enabled", true)
                    .put("fingerprint", fp)
            )
            if (sec == "reality") {
                val reality = JSONObject()
                    .put("enabled", true)
                    .put("public_key", node.publicKey)
                if (node.shortId.isNotBlank()) {
                    reality.put("short_id", node.shortId)
                }
                tls.put("reality", reality)
            }
            out.put("tls", tls)
        }

        // Transport
        val effectiveTransportHost = node.hostHeader.ifBlank {
            if (dialServer != node.host) node.sni.ifBlank { node.host } else ""
        }
        when (normalizedNet) {
            "xhttp", "splithttp" -> {
                val tr = JSONObject()
                    .put("type", "xhttp")
                    .put("mode", node.xhttpMode.ifBlank { "auto" })
                if (node.path.isNotBlank()) tr.put("path", node.path)
                if (effectiveTransportHost.isNotBlank()) tr.put("host", effectiveTransportHost)
                out.put("transport", tr)
            }
            "ws" -> {
                val tr = JSONObject().put("type", "ws")
                if (node.path.isNotBlank()) tr.put("path", node.path)
                if (effectiveTransportHost.isNotBlank()) {
                    tr.put("headers", JSONObject().put("Host", effectiveTransportHost))
                }
                out.put("transport", tr)
            }
            "grpc" -> {
                val tr = JSONObject().put("type", "grpc")
                val svc = node.serviceName.ifBlank { node.path.trimStart('/') }
                if (svc.isNotBlank()) tr.put("service_name", svc)
                out.put("transport", tr)
            }
            "httpupgrade" -> {
                val tr = JSONObject().put("type", "httpupgrade")
                if (node.path.isNotBlank()) tr.put("path", node.path)
                if (effectiveTransportHost.isNotBlank()) tr.put("host", effectiveTransportHost)
                out.put("transport", tr)
            }
            "http", "h2" -> {
                val tr = JSONObject().put("type", "http")
                if (node.path.isNotBlank()) tr.put("path", node.path)
                if (effectiveTransportHost.isNotBlank()) {
                    tr.put("host", JSONArray().put(effectiveTransportHost))
                }
                out.put("transport", tr)
            }
        }

        return out
    }

    private fun parseEndpointHostPort(raw: String): Pair<String, Int>? {
        val clean = raw.trim()
        return if (clean.startsWith('[')) {
            val end = clean.indexOf(']')
            if (end <= 1) return null
            val host = clean.substring(1, end)
            val rest = clean.substring(end + 1)
            val port = if (rest.startsWith(':')) rest.substring(1).toIntOrNull() else null
            if (port == null || port !in 1..65535) null else host to port
        } else {
            val colon = clean.lastIndexOf(':')
            if (colon <= 0) return null
            val host = clean.substring(0, colon)
            val port = clean.substring(colon + 1).toIntOrNull() ?: return null
            if (port !in 1..65535) null else host to port
        }
    }

    private fun isLiteralIp(host: String): Boolean {
        if (host.contains(':')) return true
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
    }
}

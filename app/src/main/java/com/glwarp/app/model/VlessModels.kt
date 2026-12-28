package com.glwarp.app.model

enum class VlessCascadeMode(val id: String, val label: String, val shortLabel: String) {
    DIRECT("direct", "Обычный VLESS", "Прямой"),
    VIA_WARP("via_warp", "Каскад: WARP → VLESS", "WARP → VLESS");

    companion object {
        fun fromId(id: String?): VlessCascadeMode =
            entries.firstOrNull { it.id == id } ?: DIRECT
    }
}

data class VlessNode(
    val id: String,
    val subscriptionId: String,
    val name: String,
    val rawUri: String,
    val uuid: String,
    val host: String,
    val port: Int,
    val security: String = "none",
    val sni: String = "",
    val fingerprint: String = "chrome",
    val publicKey: String = "",
    val shortId: String = "",
    val flow: String = "",
    val encryption: String = "none",
    val network: String = "tcp",
    val path: String = "",
    val hostHeader: String = "",
    val serviceName: String = "",
    val xhttpMode: String = "auto",
    val alpn: List<String> = emptyList(),
    val allowInsecure: Boolean = false,
    val pingMs: Int? = null
) {
    val endpointLabel: String
        get() = if (host.contains(':') && !host.startsWith('[')) "[$host]:$port" else "$host:$port"

    val transportSummary: String
        get() {
            val net = when (network.lowercase()) {
                "tcp", "raw", "" -> "TCP"
                "xhttp", "splithttp" -> if (xhttpMode.isNotBlank() && xhttpMode != "auto") "XHTTP($xhttpMode)" else "XHTTP"
                "ws" -> "WS"
                "grpc" -> "gRPC"
                "httpupgrade" -> "HTTPUpgrade"
                "http", "h2" -> "H2"
                else -> network.uppercase()
            }
            val sec = when (security.lowercase()) {
                "reality" -> "Reality"
                "tls" -> "TLS"
                else -> "Plain"
            }
            return if (flow.contains("vision", ignoreCase = true)) {
                "$net · Vision · $sec"
            } else {
                "$net · $sec"
            }
        }
}

data class VlessSubscription(
    val id: String,
    val name: String,
    val url: String = "",
    val updatedAtMillis: Long = 0L,
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireSeconds: Long = 0L,
    val nodes: List<VlessNode> = emptyList()
) {
    val isManual: Boolean get() = url.isBlank()
    val usedBytes: Long get() = (uploadBytes + downloadBytes).coerceAtLeast(0L)
}

data class VlessUiState(
    val subscriptions: List<VlessSubscription> = emptyList(),
    val selectedNodeId: String? = null,
    val cascadeMode: VlessCascadeMode = VlessCascadeMode.DIRECT,
    val warpBridgeConfigId: String? = null,
    val isLoadingSubscription: Boolean = false,
    val testingNodeIds: Set<String> = emptySet(),
    val isTestingAll: Boolean = false,
    val lastError: String? = null
) {
    val allNodes: List<VlessNode>
        get() = subscriptions.flatMap { it.nodes }

    val selectedNode: VlessNode?
        get() = allNodes.firstOrNull { it.id == selectedNodeId } ?: allNodes.firstOrNull()
}

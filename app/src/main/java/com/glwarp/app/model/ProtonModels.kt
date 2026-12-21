package com.glwarp.app.model

/**
 * VPN backend selected by the user.
 */
enum class VpnProvider(val id: String, val label: String) {
    CLOUDFLARE_WARP("warp", "Cloudflare WARP"),
    PROTON_VPN("proton", "Proton VPN"),
    SELF_HOSTED("self_hosted", "Свой сервер");

    companion object {
        fun fromId(id: String?): VpnProvider =
            entries.firstOrNull { it.id == id } ?: CLOUDFLARE_WARP
    }
}

/**
 * Static defaults used when building Proton VPN AmneziaWG configurations.
 */
object ProtonDefaults {
    val PORTS: List<Int> = listOf(80, 88, 123, 443, 500, 1194, 1224, 4500, 4569, 5060, 51820)
    /**
     * Ordered UDP ports tried during automatic Proton recovery on mobile/DPI networks:
     * UDP 443 (QUIC-friendly) first, then IPsec/alt WireGuard ports, with 51820 last.
     */
    val RECOVERY_PORTS: List<Int> = listOf(443, 4500, 500, 1224, 88, 5060, 51820)
    const val DEFAULT_PORT = 443
    const val ADDRESS_V4 = "10.2.0.2/32"
    const val ADDRESS_V6 = "2a07:b944::2:2/128"
    const val DNS_V4 = "10.2.0.1"
    const val DNS_V6 = "2a07:b944::2:1"
    const val SESSION_TTL_MS = 24L * 60L * 60L * 1000L
    const val SESSION_EXPIRED_MESSAGE = "Сессия устарела, подключитесь заново"
}

/**
 * Proton VPN logical server exposed by the API.
 */
data class ProtonServer(
    val id: String,
    val name: String,
    val exitCountry: String = "",
    val city: String = "",
    val load: Int = 0,
    val entryIp: String = "",
    val publicKey: String = ""
)

/**
 * Everything the Proton VPN flow persists between application launches.
 */
data class ProtonStoredCredentials(
    val sessionJson: String = "",
    val sessionCreatedAtMillis: Long = 0L,
    val sessionExpiresAtMillis: Long = 0L,
    val wgPrivateKeyBase64: String = "",
    val certificateRegistered: Boolean = false
) {
    fun hasActiveSession(nowMillis: Long): Boolean =
        sessionJson.isNotBlank() && sessionExpiresAtMillis > nowMillis
}

/**
 * Synchronous in-memory access to persisted Proton VPN credentials.
 *
 * Disk persistence is handled asynchronously by `ProtonSessionRepository`.
 */
interface ProtonSessionStore {
    fun current(): ProtonStoredCredentials
    fun update(transform: (ProtonStoredCredentials) -> ProtonStoredCredentials)
}

/**
 * Thread-safe in-memory [ProtonSessionStore] used when no persistent repository is supplied.
 */
class InMemoryProtonSessionStore(
    initial: ProtonStoredCredentials = ProtonStoredCredentials()
) : ProtonSessionStore {

    private val lock = Any()
    private var credentials: ProtonStoredCredentials = initial

    override fun current(): ProtonStoredCredentials = synchronized(lock) { credentials }

    override fun update(transform: (ProtonStoredCredentials) -> ProtonStoredCredentials) {
        synchronized(lock) {
            credentials = transform(credentials)
        }
    }
}

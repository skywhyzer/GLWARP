package com.glwarp.app.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class VpnLogLevel {
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}

data class VpnLogEntry(
    val id: Long,
    val timestampMillis: Long,
    val level: VpnLogLevel,
    val title: String,
    val detail: String? = null
)

/**
 * Thread-safe in-memory ring buffer of human-readable Russian VPN connection events.
 * Exposed as a standalone [StateFlow] isolated from [com.glwarp.app.model.GlwarpUiState].
 */
class VpnLogStore(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val nextId = AtomicLong(1L)
    private val entries = ArrayDeque<VpnLogEntry>(maxEntries.coerceAtLeast(1))

    private val _logs = MutableStateFlow<List<VpnLogEntry>>(emptyList())
    val logs: StateFlow<List<VpnLogEntry>> = _logs.asStateFlow()

    fun record(
        level: VpnLogLevel,
        title: String,
        detail: String? = null
    ) {
        val cleanTitle = sanitizeSecrets(title.trim())
        if (cleanTitle.isEmpty()) return
        val cleanDetail = detail?.trim()?.takeIf { it.isNotEmpty() }?.let(::sanitizeSecrets)
        val entry = VpnLogEntry(
            id = nextId.getAndIncrement(),
            timestampMillis = clock(),
            level = level,
            title = cleanTitle,
            detail = cleanDetail
        )
        synchronized(lock) {
            while (entries.size >= maxEntries) {
                entries.removeFirst()
            }
            entries.addLast(entry)
            _logs.value = entries.toList()
        }
    }

    fun info(title: String, detail: String? = null) = record(VpnLogLevel.INFO, title, detail)
    fun success(title: String, detail: String? = null) = record(VpnLogLevel.SUCCESS, title, detail)
    fun warning(title: String, detail: String? = null) = record(VpnLogLevel.WARNING, title, detail)
    fun error(title: String, detail: String? = null) = record(VpnLogLevel.ERROR, title, detail)

    fun clear() {
        synchronized(lock) {
            entries.clear()
            _logs.value = emptyList()
        }
    }

    fun formatExportText(
        deviceInfo: String,
        networkLabel: String,
        providerLabel: String,
        limit: Int = 80
    ): String {
        val snapshot = synchronized(lock) { entries.toList() }.takeLast(limit.coerceAtLeast(1))
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return buildString {
            appendLine("=== GLWARP Журнал подключения ===")
            appendLine("Устройство: $deviceInfo")
            appendLine("Сеть: $networkLabel")
            appendLine("Провайдер: $providerLabel")
            appendLine("Событий: ${snapshot.size}")
            appendLine("---------------------------------")
            if (snapshot.isEmpty()) {
                appendLine("(журнал пуст)")
            } else {
                for (entry in snapshot) {
                    val time = timeFmt.format(Date(entry.timestampMillis))
                    val tag = when (entry.level) {
                        VpnLogLevel.INFO -> "INFO"
                        VpnLogLevel.SUCCESS -> "OK"
                        VpnLogLevel.WARNING -> "WARN"
                        VpnLogLevel.ERROR -> "ERR"
                    }
                    append("[$time] [$tag] ${entry.title}")
                    if (!entry.detail.isNullOrBlank()) {
                        append(" — ${entry.detail}")
                    }
                    appendLine()
                }
            }
        }.trimEnd()
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 200

        private val SECRET_KEY_VALUE_REGEX = Regex(
            pattern = """(?i)\b(PrivateKey|PublicKey|PresharedKey|HeaderProtectionKey|Authorization|Bearer|AccessToken|RefreshToken|api_token|apiToken|token)["']?\s*[:=]\s*(?:Bearer\s+)?[^\s,;]+|\b(Bearer)\s+[^\s,;]+"""
        )

        internal fun sanitizeSecrets(input: String): String =
            SECRET_KEY_VALUE_REGEX.replace(input) { match ->
                val key = match.groupValues[1].ifEmpty { match.groupValues[2] }
                "$key=[скрыто]"
            }
    }
}

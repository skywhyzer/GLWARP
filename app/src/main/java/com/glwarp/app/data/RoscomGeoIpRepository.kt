package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.core.ResilientDns
import com.glwarp.app.model.GeoIpBypassMode
import com.glwarp.app.model.GeoIpCacheMeta
import com.glwarp.app.model.GeoIpUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.amnezia.awg.config.InetNetwork
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Downloads, caches and filters plain-text CIDR lists from
 * https://github.com/hydraponique/roscomvpn-geoip (`release/text/direct.txt` and `whitelist.txt`).
 *
 * Because Android's VpnService Binder parcel has a 1 MB ceiling, large lists (36k+ CIDRs) are
 * prioritized by prefix length (largest IP blocks first) and capped to [MAX_IPV4_EXCLUDE_ROUTES]
 * + [MAX_IPV6_EXCLUDE_ROUTES] routes — covering ~87% of all RU+BY IP space and ~99% of RU
 * whitelist IPs while staying well under the Binder limit.
 */
class RoscomGeoIpRepository private constructor(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheDir = File(appContext.filesDir, CACHE_DIR_NAME)

    private val _state = MutableStateFlow(
        GeoIpUiState(
            directMeta = loadMeta(GeoIpBypassMode.RU_BY_DIRECT),
            whitelistMeta = loadMeta(GeoIpBypassMode.RU_WHITELIST)
        )
    )
    val state: StateFlow<GeoIpUiState> = _state.asStateFlow()

    suspend fun ensureLoaded(mode: GeoIpBypassMode): Result<GeoIpCacheMeta> {
        if (mode == GeoIpBypassMode.OFF) {
            return Result.success(GeoIpCacheMeta())
        }
        val existingMeta = loadMeta(mode)
        val file = cacheFileFor(mode)
        if (existingMeta.isReady && file.exists() && file.length() > 0L) {
            return Result.success(existingMeta)
        }
        return refresh(mode)
    }

    suspend fun refresh(mode: GeoIpBypassMode): Result<GeoIpCacheMeta> = withContext(Dispatchers.IO) {
        if (mode == GeoIpBypassMode.OFF) {
            return@withContext Result.success(GeoIpCacheMeta())
        }
        _state.update { it.copy(isUpdating = true, errorMessage = null) }
        try {
            val urls = urlsFor(mode)
            val bodyText = downloadFirstAvailable(urls)
            val selection = selectTopCidrs(
                rawLines = bodyText.lineSequence(),
                maxIpv4 = MAX_IPV4_EXCLUDE_ROUTES,
                maxIpv6 = MAX_IPV6_EXCLUDE_ROUTES
            )
            if (selection.selectedCidrs.isEmpty()) {
                throw IOException("База roscomvpn-geoip пуста или не удалось разобрать CIDR-подсети")
            }

            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            val target = cacheFileFor(mode)
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(selection.selectedCidrs.joinToString("\n"), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }

            val meta = GeoIpCacheMeta(
                updatedAtMillis = System.currentTimeMillis(),
                totalRawCount = selection.totalRawCount,
                activeRouteCount = selection.selectedCidrs.size,
                coveragePercent = selection.coveragePercent
            )
            saveMeta(mode, meta)
            _state.update { current ->
                when (mode) {
                    GeoIpBypassMode.RU_BY_DIRECT -> current.copy(
                        isUpdating = false,
                        directMeta = meta,
                        errorMessage = null
                    )
                    GeoIpBypassMode.RU_WHITELIST -> current.copy(
                        isUpdating = false,
                        whitelistMeta = meta,
                        errorMessage = null
                    )
                    GeoIpBypassMode.OFF -> current.copy(isUpdating = false, errorMessage = null)
                }
            }
            Result.success(meta)
        } catch (e: Exception) {
            val msg = "Не удалось обновить базу roscomvpn-geoip: ${e.message ?: "ошибка сети"}"
            _state.update { it.copy(isUpdating = false, errorMessage = msg) }
            Result.failure(e)
        }
    }

    /**
     * Synchronously reads cached excluded routes for [mode] (must be called off the main thread,
     * e.g., inside `GlwarpVpnManager.connect` on `Dispatchers.IO`).
     */
    fun loadCachedExcludedRoutes(mode: GeoIpBypassMode): List<InetNetwork> {
        if (mode == GeoIpBypassMode.OFF) return emptyList()
        val file = cacheFileFor(mode)
        if (!file.exists() || file.length() <= 0L) return emptyList()
        return runCatching {
            file.useLines(Charsets.UTF_8) { lines ->
                val result = ArrayList<InetNetwork>(MAX_IPV4_EXCLUDE_ROUTES + MAX_IPV6_EXCLUDE_ROUTES)
                for (raw in lines) {
                    val trimmed = raw.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                    runCatching { InetNetwork.parse(trimmed) }.getOrNull()?.let { result.add(it) }
                }
                result
            }
        }.getOrDefault(emptyList())
    }

    private fun downloadFirstAvailable(urls: List<String>): String {
        val client = OkHttpClient.Builder()
            .dns(ResilientDns())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
        var lastError: Exception? = null
        try {
            for (url in urls) {
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "GLWARP/Android")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("HTTP ${resp.code} ($url)")
                        }
                        val text = resp.body?.string().orEmpty()
                        if (text.isBlank()) {
                            throw IOException("Пустой ответ ($url)")
                        }
                        return text
                    }
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IOException("Все зеркала roscomvpn-geoip недоступны")
        } finally {
            client.connectionPool.evictAll()
        }
    }

    private fun cacheFileFor(mode: GeoIpBypassMode): File {
        val name = when (mode) {
            GeoIpBypassMode.RU_BY_DIRECT -> "direct.txt"
            GeoIpBypassMode.RU_WHITELIST -> "whitelist.txt"
            GeoIpBypassMode.OFF -> "none.txt"
        }
        return File(cacheDir, name)
    }

    private fun loadMeta(mode: GeoIpBypassMode): GeoIpCacheMeta {
        val prefix = mode.id
        return GeoIpCacheMeta(
            updatedAtMillis = prefs.getLong("${prefix}_updated_at", 0L),
            totalRawCount = prefs.getInt("${prefix}_raw_count", 0),
            activeRouteCount = prefs.getInt("${prefix}_active_count", 0),
            coveragePercent = prefs.getInt("${prefix}_coverage_pct", 0)
        )
    }

    private fun saveMeta(mode: GeoIpBypassMode, meta: GeoIpCacheMeta) {
        val prefix = mode.id
        prefs.edit()
            .putLong("${prefix}_updated_at", meta.updatedAtMillis)
            .putInt("${prefix}_raw_count", meta.totalRawCount)
            .putInt("${prefix}_active_count", meta.activeRouteCount)
            .putInt("${prefix}_coverage_pct", meta.coveragePercent)
            .apply()
    }

    internal data class CidrSelectionResult(
        val selectedCidrs: List<String>,
        val totalRawCount: Int,
        val coveragePercent: Int
    )

    internal data class ParsedIpv4Cidr(
        val normalizedNetwork: Long,
        val prefixLen: Int
    ) {
        val addressCount: Long
            get() = 1L shl (32 - prefixLen)

        fun toCidrString(): String {
            val a = (normalizedNetwork ushr 24) and 0xFF
            val b = (normalizedNetwork ushr 16) and 0xFF
            val c = (normalizedNetwork ushr 8) and 0xFF
            val d = normalizedNetwork and 0xFF
            return "$a.$b.$c.$d/$prefixLen"
        }
    }

    companion object {
        private const val PREFS_NAME = "glwarp_geoip_meta"
        private const val CACHE_DIR_NAME = "roscomvpn_geoip"

        // Fits comfortably in ~220 KB Binder transaction parcel on Android 13+ (1 MB limit).
        const val MAX_IPV4_EXCLUDE_ROUTES = 4096
        const val MAX_IPV6_EXCLUDE_ROUTES = 128

        @Volatile
        private var instance: RoscomGeoIpRepository? = null

        fun getInstance(context: Context): RoscomGeoIpRepository {
            return instance ?: synchronized(this) {
                instance ?: RoscomGeoIpRepository(context.applicationContext).also { instance = it }
            }
        }

        internal fun urlsFor(mode: GeoIpBypassMode): List<String> {
            val file = when (mode) {
                GeoIpBypassMode.RU_BY_DIRECT -> "direct.txt"
                GeoIpBypassMode.RU_WHITELIST -> "whitelist.txt"
                GeoIpBypassMode.OFF -> return emptyList()
            }
            return listOf(
                "https://raw.githubusercontent.com/hydraponique/roscomvpn-geoip/master/release/text/$file",
                "https://cdn.jsdelivr.net/gh/hydraponique/roscomvpn-geoip@master/release/text/$file"
            )
        }

        internal fun parseIpv4Cidr(raw: String): ParsedIpv4Cidr? {
            val slash = raw.indexOf('/')
            if (slash <= 0 || slash >= raw.length - 1) return null
            val prefix = raw.substring(slash + 1).toIntOrNull() ?: return null
            if (prefix !in 1..32) return null

            val ipPart = raw.substring(0, slash)
            var acc = 0L
            var octet = 0
            var digits = 0
            var dots = 0
            for (i in ipPart.indices) {
                val ch = ipPart[i]
                if (ch == '.') {
                    if (digits == 0 || octet > 255 || dots >= 3) return null
                    acc = (acc shl 8) or octet.toLong()
                    octet = 0
                    digits = 0
                    dots++
                } else if (ch in '0'..'9') {
                    octet = octet * 10 + (ch - '0')
                    digits++
                    if (digits > 3 || octet > 255) return null
                } else {
                    return null
                }
            }
            if (dots != 3 || digits == 0 || octet > 255) return null
            acc = (acc shl 8) or octet.toLong()

            val mask = if (prefix == 32) 0xFFFFFFFFL else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            return ParsedIpv4Cidr(normalizedNetwork = acc and mask, prefixLen = prefix)
        }

        internal fun selectTopCidrs(
            rawLines: Sequence<String>,
            maxIpv4: Int = MAX_IPV4_EXCLUDE_ROUTES,
            maxIpv6: Int = MAX_IPV6_EXCLUDE_ROUTES
        ): CidrSelectionResult {
            val ipv4Seen = LinkedHashSet<ParsedIpv4Cidr>()
            val ipv6List = ArrayList<Pair<String, Int>>()
            val ipv6Seen = HashSet<String>()
            var rawValidCount = 0

            for (rawLine in rawLines) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
                if (line.contains(':')) {
                    val slash = line.indexOf('/')
                    val prefix = if (slash > 0) line.substring(slash + 1).toIntOrNull() else null
                    if (prefix != null && prefix in 1..128 && ipv6Seen.add(line)) {
                        rawValidCount++
                        ipv6List.add(line to prefix)
                    }
                } else {
                    val parsed = parseIpv4Cidr(line) ?: continue
                    if (ipv4Seen.add(parsed)) {
                        rawValidCount++
                    }
                }
            }

            val sortedIpv4 = ipv4Seen.sortedWith(
                compareBy<ParsedIpv4Cidr> { it.prefixLen }.thenBy { it.normalizedNetwork }
            )
            val totalIpv4Ips = sortedIpv4.fold(0L) { acc, item -> acc + item.addressCount }
            val chosenIpv4 = sortedIpv4.take(maxIpv4)
            val chosenIpv4Ips = chosenIpv4.fold(0L) { acc, item -> acc + item.addressCount }

            val chosenIpv6 = ipv6List
                .sortedBy { it.second }
                .take(maxIpv6)
                .map { it.first }

            val coveragePct = if (totalIpv4Ips > 0L) {
                ((chosenIpv4Ips.toDouble() / totalIpv4Ips.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            } else if (chosenIpv6.isNotEmpty()) {
                100
            } else {
                0
            }

            val selected = ArrayList<String>(chosenIpv4.size + chosenIpv6.size)
            for (v4 in chosenIpv4) {
                selected.add(v4.toCidrString())
            }
            selected.addAll(chosenIpv6)

            return CidrSelectionResult(
                selectedCidrs = selected,
                totalRawCount = rawValidCount,
                coveragePercent = coveragePct
            )
        }
    }
}

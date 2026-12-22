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
 * Because Android's ConnectivityService broadcasts VPN LinkProperties (including every excluded
 * RouteInfo, ~140 bytes each) over **asynchronous (oneway) Binder** transactions — whose shared
 * per-process buffer is ~508 KB and receives a burst of 10+ concurrent callbacks in processes like
 * GMS — large lists (36k+ CIDRs) are prioritized by prefix length (largest IP blocks first) and
 * strictly capped to [MAX_IPV4_EXCLUDE_ROUTES] + [MAX_IPV6_EXCLUDE_ROUTES] routes (~36 KB parcel).
 * This keeps every LinkProperties callback well below the async Binder ceiling while covering
 * ~94% of RU whitelist IPs and ~41% of RU+BY IPv4 space.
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
        val schemaVersion = prefs.getInt("${mode.id}_schema_version", 0)
        if (existingMeta.isReady &&
            schemaVersion >= CACHE_SCHEMA_VERSION &&
            existingMeta.activeRouteCount <= MAX_TOTAL_EXCLUDE_ROUTES &&
            file.exists() &&
            file.length() > 0L
        ) {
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
                maxIpv6 = MAX_IPV6_EXCLUDE_ROUTES,
                priorityIpv4Cidrs = priorityCidrsFor(mode)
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
            saveMeta(mode, meta, CACHE_SCHEMA_VERSION)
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
     *
     * Always enforces [MAX_IPV4_EXCLUDE_ROUTES] / [MAX_IPV6_EXCLUDE_ROUTES] even when reading an
     * older oversized cache file from disk, and trims oversized legacy caches in place.
     */
    fun loadCachedExcludedRoutes(mode: GeoIpBypassMode): List<InetNetwork> {
        if (mode == GeoIpBypassMode.OFF) return emptyList()
        val file = cacheFileFor(mode)
        val priorityCidrs = priorityCidrsFor(mode)
        val schemaVersion = prefs.getInt("${mode.id}_schema_version", 0)
        if (!file.exists() || file.length() <= 0L) {
            // Even before the remote roscomvpn-geoip list finishes downloading, apply the
            // built-in core RU services list so major Russian websites bypass VPN immediately.
            return priorityCidrs.mapNotNull { runCatching { InetNetwork.parse(it) }.getOrNull() }
        }
        return runCatching {
            val rawFileLines = file.readLines(Charsets.UTF_8)
            if (schemaVersion < CACHE_SCHEMA_VERSION || rawFileLines.size > MAX_TOTAL_EXCLUDE_ROUTES) {
                val upgraded = selectTopCidrs(
                    rawLines = rawFileLines.asSequence(),
                    maxIpv4 = MAX_IPV4_EXCLUDE_ROUTES,
                    maxIpv6 = MAX_IPV6_EXCLUDE_ROUTES,
                    priorityIpv4Cidrs = priorityCidrs
                )
                if (upgraded.selectedCidrs.isNotEmpty()) {
                    runCatching {
                        if (!cacheDir.exists()) cacheDir.mkdirs()
                        val tmp = File(cacheDir, "${file.name}.upgrade.tmp")
                        tmp.writeText(upgraded.selectedCidrs.joinToString("\n"), Charsets.UTF_8)
                        if (!tmp.renameTo(file)) {
                            tmp.copyTo(file, overwrite = true)
                            tmp.delete()
                        }
                        val updatedMeta = loadMeta(mode).copy(
                            activeRouteCount = upgraded.selectedCidrs.size
                        )
                        saveMeta(mode, updatedMeta, CACHE_SCHEMA_VERSION)
                        _state.update { current ->
                            when (mode) {
                                GeoIpBypassMode.RU_BY_DIRECT -> current.copy(directMeta = updatedMeta)
                                GeoIpBypassMode.RU_WHITELIST -> current.copy(whitelistMeta = updatedMeta)
                                GeoIpBypassMode.OFF -> current
                            }
                        }
                    }
                    return@runCatching upgraded.selectedCidrs.mapNotNull {
                        runCatching { InetNetwork.parse(it) }.getOrNull()
                    }
                }
            }

            val result = ArrayList<InetNetwork>(MAX_TOTAL_EXCLUDE_ROUTES)
            var ipv4Count = 0
            var ipv6Count = 0
            for (raw in rawFileLines) {
                val trimmed = raw.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                val parsed = runCatching { InetNetwork.parse(trimmed) }.getOrNull() ?: continue
                val isIpv6 = trimmed.contains(':')
                if (isIpv6) {
                    if (ipv6Count >= MAX_IPV6_EXCLUDE_ROUTES) continue
                    ipv6Count++
                } else {
                    if (ipv4Count >= MAX_IPV4_EXCLUDE_ROUTES) continue
                    ipv4Count++
                }
                if (result.size < MAX_TOTAL_EXCLUDE_ROUTES) {
                    result.add(parsed)
                }
            }
            result
        }.getOrElse {
            priorityCidrs.mapNotNull { runCatching { InetNetwork.parse(it) }.getOrNull() }
        }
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

    private fun saveMeta(mode: GeoIpBypassMode, meta: GeoIpCacheMeta, schemaVersion: Int = CACHE_SCHEMA_VERSION) {
        val prefix = mode.id
        prefs.edit()
            .putLong("${prefix}_updated_at", meta.updatedAtMillis)
            .putInt("${prefix}_raw_count", meta.totalRawCount)
            .putInt("${prefix}_active_count", meta.activeRouteCount)
            .putInt("${prefix}_coverage_pct", meta.coveragePercent)
            .putInt("${prefix}_schema_version", schemaVersion)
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

        fun contains(other: ParsedIpv4Cidr): Boolean {
            if (prefixLen > other.prefixLen) return false
            val mask = if (prefixLen == 32) 0xFFFFFFFFL else (0xFFFFFFFFL shl (32 - prefixLen)) and 0xFFFFFFFFL
            return (other.normalizedNetwork and mask) == normalizedNetwork
        }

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
        private const val CACHE_SCHEMA_VERSION = 2

        // Android ConnectivityService broadcasts VPN LinkProperties over oneway (async) Binder
        // transactions (~140 bytes per RouteInfo). Because the per-process async Binder buffer is
        // ~508 KB and shared across bursts of 10+ concurrent callbacks (e.g., GMS), keeping the
        // total excluded route count <= 256 (~36 KB parcel) prevents TransactionTooLargeException
        // across all system services and apps.
        const val MAX_IPV4_EXCLUDE_ROUTES = 240
        const val MAX_IPV6_EXCLUDE_ROUTES = 16
        const val MAX_TOTAL_EXCLUDE_ROUTES = MAX_IPV4_EXCLUDE_ROUTES + MAX_IPV6_EXCLUDE_ROUTES

        /**
         * Curated, verified IPv4 CIDR blocks of major Russian & Belarusian web services, banks,
         * marketplaces, government portals, media, clouds, and DDoS/CDN providers.
         *
         * Why this is prioritized ahead of raw prefix-length sorting: in `roscomvpn-geoip`'s
         * 36,000+ `direct.txt` entries, the top 240 largest prefixes (`/13`..`/17`) are almost
         * exclusively residential ISP subscriber pools, leaving major web services (`/18`..`/24`)
         * routed through the VPN. Pinning these ~99 compact CIDRs first guarantees direct routing
         * for Yandex, VK, Mail.ru, OK, Sber, T-Bank, Alfa, VTB, Ozon, Wildberries, Avito,
         * Gosuslugi, Nalog, Mos.ru, Rutube, Ivi, Okko, 2GIS, HH.ru, RBC, Qrator, etc., while the
         * remaining route budget is filled with the broadest non-overlapping `roscomvpn-geoip`
         * blocks.
         */
        internal val CORE_RU_SERVICE_CIDRS: List<String> = listOf(
            // Yandex & Yandex Cloud (ya.ru, yandex.ru, kinopoisk, music, market, dzen, go, disk)
            "5.45.192.0/18",
            "5.255.192.0/18",
            "37.9.64.0/18",
            "37.140.128.0/18",
            "51.250.0.0/16",
            "62.84.112.0/20",
            "77.88.0.0/18",
            "84.201.128.0/18",
            "84.252.128.0/18",
            "87.250.192.0/18",
            "89.169.128.0/18",
            "93.158.128.0/18",
            "95.108.128.0/17",
            "130.193.32.0/19",
            "141.8.128.0/18",
            "158.160.0.0/16",
            "178.154.128.0/17",
            "213.180.192.0/19",
            // VK / Mail.ru / OK.ru / VK Cloud
            "5.61.16.0/21",
            "5.188.112.0/20",
            "79.137.128.0/17",
            "87.240.128.0/18",
            "89.208.84.0/22",
            "89.208.192.0/19",
            "89.221.232.0/21",
            "90.156.232.0/21",
            "93.186.224.0/20",
            "94.100.176.0/20",
            "95.142.192.0/20",
            "95.163.0.0/18",
            "95.163.180.0/22",
            "95.163.208.0/20",
            "95.213.0.0/18",
            "128.140.168.0/21",
            "185.16.148.0/22",
            "185.180.200.0/22",
            "195.211.20.0/22",
            "217.20.144.0/20",
            "217.69.128.0/20",
            // Banks & Payment Systems (Sber, T-Bank, Alfa, VTB, GPB, Raiffeisen, NSPK/Mir/SBP)
            "91.194.226.0/23",
            "91.221.164.0/23",
            "132.243.176.0/21",
            "176.99.0.0/16",
            "185.71.64.0/22",
            "185.107.80.0/22",
            "185.157.96.0/22",
            "193.178.144.0/22",
            "194.54.14.0/24",
            "194.186.0.0/16",
            "195.242.82.0/23",
            "217.12.96.0/20",
            // Marketplaces & Retail (Ozon, Wildberries, Avito, DNS, MVideo, Citilink, Lamoda, X5, Magnit)
            "82.202.188.0/22",
            "146.185.208.0/22",
            "155.212.234.0/23",
            "176.114.112.0/20",
            "185.62.200.0/22",
            "185.65.148.0/22",
            "185.73.192.0/22",
            "185.138.252.0/22",
            "185.179.144.0/22",
            "194.9.208.0/22",
            // Government, Transport & Logistics (Gosuslugi, Nalog, Mos.ru, Pochta, RZD, CDEK, Aeroflot)
            "37.220.160.0/21",
            "93.93.88.0/21",
            "109.207.0.0/20",
            "193.28.44.0/24",
            "193.200.10.0/24",
            "194.190.0.0/21",
            "194.190.128.0/17",
            "195.208.64.0/18",
            "212.11.128.0/19",
            "213.59.192.0/18",
            // Media, Portals, Services & DDoS Protection (Rutube, Ivi, Okko, 2GIS, HH, RBC, Rambler, Qrator)
            "31.130.128.0/20",
            "31.172.76.0/24",
            "78.41.96.0/20",
            "80.67.40.0/22",
            "81.19.64.0/19",
            "91.206.126.0/23",
            "91.221.60.0/22",
            "94.124.192.0/20",
            "95.129.232.0/22",
            "109.238.88.0/22",
            "168.113.240.0/20",
            "178.130.128.0/20",
            "178.248.232.0/21",
            "185.163.156.0/22",
            "185.169.152.0/22",
            "185.178.208.0/22",
            // Telecom Portals & Belarus Services
            "5.188.160.0/23",
            "86.57.248.0/21",
            "87.226.128.0/17",
            "178.124.128.0/18",
            "178.177.0.0/16",
            "188.162.0.0/16",
            "194.158.196.0/23",
            "212.164.128.0/17",
            "212.193.128.0/17",
            "213.184.128.0/19",
            "217.21.48.0/20",
            "217.118.64.0/19"
        )

        internal fun priorityCidrsFor(mode: GeoIpBypassMode): List<String> = when (mode) {
            GeoIpBypassMode.RU_BY_DIRECT,
            GeoIpBypassMode.RU_WHITELIST -> CORE_RU_SERVICE_CIDRS
            GeoIpBypassMode.OFF -> emptyList()
        }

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
            maxIpv6: Int = MAX_IPV6_EXCLUDE_ROUTES,
            priorityIpv4Cidrs: List<String> = emptyList()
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

            // 1. Place priority service CIDRs first (broadest first, skipping any already covered).
            val chosenIpv4 = ArrayList<ParsedIpv4Cidr>(maxIpv4)
            if (priorityIpv4Cidrs.isNotEmpty() && maxIpv4 > 0) {
                val parsedPriority = priorityIpv4Cidrs
                    .mapNotNull(::parseIpv4Cidr)
                    .distinct()
                    .sortedWith(compareBy<ParsedIpv4Cidr> { it.prefixLen }.thenBy { it.normalizedNetwork })
                for (prio in parsedPriority) {
                    if (chosenIpv4.size >= maxIpv4) break
                    if (chosenIpv4.none { it.contains(prio) }) {
                        chosenIpv4.add(prio)
                    }
                }
            }

            // 2. Fill remaining slots with the broadest non-overlapping CIDRs from the downloaded list.
            val sortedIpv4 = ipv4Seen.sortedWith(
                compareBy<ParsedIpv4Cidr> { it.prefixLen }.thenBy { it.normalizedNetwork }
            )
            val totalIpv4Ips = sortedIpv4.fold(0L) { acc, item -> acc + item.addressCount }
            for (candidate in sortedIpv4) {
                if (chosenIpv4.size >= maxIpv4) break
                if (chosenIpv4.any { it.contains(candidate) }) continue
                // Skip if a broader candidate would replace a priority entry; keep priority intact
                // unless it is an exact match (already skipped by contains() above).
                chosenIpv4.add(candidate)
            }

            val coveredRawIpv4Ips = sortedIpv4.fold(0L) { acc, item ->
                if (chosenIpv4.any { it.contains(item) }) acc + item.addressCount else acc
            }

            val chosenIpv6 = ipv6List
                .sortedBy { it.second }
                .take(maxIpv6)
                .map { it.first }

            val coveragePct = if (totalIpv4Ips > 0L) {
                ((coveredRawIpv4Ips.toDouble() / totalIpv4Ips.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            } else if (chosenIpv4.isNotEmpty() || chosenIpv6.isNotEmpty()) {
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

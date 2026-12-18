package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.EndpointStats
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persists per-endpoint connection success/failure statistics ("Verified Seeds") and the most
 * recently successful QUIC SNI domain across sessions.
 */
class EndpointStatsRepository internal constructor(
    private val statsFile: File,
    private val clock: () -> Long = System::currentTimeMillis
) {

    constructor(context: Context) : this(File(context.applicationContext.filesDir, FILE_NAME))

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val initialLoadDeferred = CompletableDeferred<Unit>()
    private var initialLoadCompleted = false
    private var sniMutatedBeforeLoad = false

    private val _stats = MutableStateFlow<Map<String, EndpointStats>>(emptyMap())
    val stats: StateFlow<Map<String, EndpointStats>> = _stats.asStateFlow()

    private val _preferredSni = MutableStateFlow<String?>(null)
    val preferredSni: StateFlow<String?> = _preferredSni.asStateFlow()

    private data class LoadedStats(
        val preferredSni: String?,
        val endpoints: Map<String, EndpointStats>
    )

    init {
        ioScope.launch {
            try {
                val loaded = load()
                synchronized(lock) {
                    initialLoadCompleted = true
                    if (!sniMutatedBeforeLoad && _preferredSni.value == null) {
                        _preferredSni.value = loaded.preferredSni
                    }
                    val current = _stats.value
                    val merged = if (current.isEmpty()) {
                        loaded.endpoints
                    } else {
                        mergeStats(loaded.endpoints, current)
                    }
                    _stats.value = capToMaxEntries(merged)
                }
            } finally {
                initialLoadDeferred.complete(Unit)
            }
        }
    }

    /**
     * Suspends until the initial asynchronous disk load completes.
     */
    suspend fun awaitLoaded() {
        initialLoadDeferred.await()
    }

    /**
     * Suspends until initial load and all previously queued persistence writes have finished.
     */
    internal suspend fun awaitIdleForTest() {
        initialLoadDeferred.await()
        val barrier = CompletableDeferred<Unit>()
        ioScope.launch { barrier.complete(Unit) }
        barrier.await()
    }

    /**
     * Records a verified tunnel handshake for [endpoint] and updates running handshake latency.
     */
    fun recordSuccess(endpoint: String, handshakeLatencyMs: Long? = null) {
        val clean = endpoint.trim()
        if (clean.isBlank()) return
        val now = clock()
        synchronized(lock) {
            val currentMap = _stats.value.toMutableMap()
            val prev = currentMap[clean]
            val newSuccessCount = (prev?.successCount ?: 0) + 1
            val newAvgLatency = if (handshakeLatencyMs != null && handshakeLatencyMs > 0L) {
                if (prev == null || prev.avgHandshakeLatencyMs <= 0L || prev.successCount <= 0) {
                    handshakeLatencyMs
                } else {
                    ((prev.avgHandshakeLatencyMs * prev.successCount) + handshakeLatencyMs) / newSuccessCount
                }
            } else {
                prev?.avgHandshakeLatencyMs ?: 0L
            }
            currentMap[clean] = EndpointStats(
                endpoint = clean,
                successCount = newSuccessCount,
                failureCount = prev?.failureCount ?: 0,
                lastSuccessMillis = now,
                lastFailureMillis = prev?.lastFailureMillis ?: 0L,
                avgHandshakeLatencyMs = newAvgLatency
            )
            _stats.value = capToMaxEntries(currentMap)
            scheduleSave()
        }
    }

    /**
     * Records a connection or handshake failure for [endpoint].
     */
    fun recordFailure(endpoint: String) {
        val clean = endpoint.trim()
        if (clean.isBlank()) return
        val now = clock()
        synchronized(lock) {
            val currentMap = _stats.value.toMutableMap()
            val prev = currentMap[clean]
            currentMap[clean] = EndpointStats(
                endpoint = clean,
                successCount = prev?.successCount ?: 0,
                failureCount = (prev?.failureCount ?: 0) + 1,
                lastSuccessMillis = prev?.lastSuccessMillis ?: 0L,
                lastFailureMillis = now,
                avgHandshakeLatencyMs = prev?.avgHandshakeLatencyMs ?: 0L
            )
            _stats.value = capToMaxEntries(currentMap)
            scheduleSave()
        }
    }

    /**
     * Stores [domain] as the preferred QUIC SNI domain for subsequent config generation.
     */
    fun recordSuccessfulSni(domain: String) {
        val clean = domain.trim()
        if (clean.isBlank()) return
        synchronized(lock) {
            if (!initialLoadCompleted) {
                sniMutatedBeforeLoad = true
            }
            if (_preferredSni.value != clean) {
                _preferredSni.value = clean
                scheduleSave()
            }
        }
    }

    /**
     * Returns the most recently remembered successful QUIC SNI domain, if any.
     */
    fun getPreferredSni(): String? = _preferredSni.value

    /**
     * Builds an immutable [EndpointMemorySnapshot] with ranked verified seeds, recently failed
     * endpoints within the cooldown window, and preferred SNI.
     */
    fun snapshot(): EndpointMemorySnapshot {
        val currentMap = _stats.value
        val sni = _preferredSni.value
        val now = clock()

        val recentlyFailed = currentMap.values
            .filter { entry ->
                entry.failureCount > 0 &&
                    entry.lastFailureMillis >= entry.lastSuccessMillis &&
                    (now - entry.lastFailureMillis) < RECENT_FAILURE_COOLDOWN_MS
            }
            .map { it.endpoint }
            .toSet()

        val verified = currentMap.values
            .filter { entry -> entry.successCount > 0 && entry.endpoint !in recentlyFailed }
            .sortedWith(
                compareByDescending<EndpointStats> { it.lastSuccessMillis > it.lastFailureMillis }
                    .thenByDescending { it.successCount - it.failureCount }
                    .thenBy {
                        if (it.avgHandshakeLatencyMs <= 0L) Long.MAX_VALUE else it.avgHandshakeLatencyMs
                    }
                    .thenByDescending { it.lastSuccessMillis }
            )
            .map { it.endpoint }

        return EndpointMemorySnapshot(
            verifiedEndpoints = verified,
            recentlyFailedEndpoints = recentlyFailed,
            preferredSni = sni
        )
    }

    private fun mergeStats(
        disk: Map<String, EndpointStats>,
        earlyMutations: Map<String, EndpointStats>
    ): Map<String, EndpointStats> {
        val merged = disk.toMutableMap()
        for ((endpoint, memEntry) in earlyMutations) {
            val diskEntry = merged[endpoint]
            if (diskEntry == null) {
                merged[endpoint] = memEntry
            } else {
                val combinedSuccess = diskEntry.successCount + memEntry.successCount
                val combinedAvgLatency = when {
                    diskEntry.avgHandshakeLatencyMs > 0L && memEntry.avgHandshakeLatencyMs > 0L && combinedSuccess > 0 ->
                        ((diskEntry.avgHandshakeLatencyMs * diskEntry.successCount) +
                            (memEntry.avgHandshakeLatencyMs * memEntry.successCount)) / combinedSuccess
                    memEntry.avgHandshakeLatencyMs > 0L -> memEntry.avgHandshakeLatencyMs
                    else -> diskEntry.avgHandshakeLatencyMs
                }
                merged[endpoint] = EndpointStats(
                    endpoint = endpoint,
                    successCount = combinedSuccess,
                    failureCount = diskEntry.failureCount + memEntry.failureCount,
                    lastSuccessMillis = maxOf(diskEntry.lastSuccessMillis, memEntry.lastSuccessMillis),
                    lastFailureMillis = maxOf(diskEntry.lastFailureMillis, memEntry.lastFailureMillis),
                    avgHandshakeLatencyMs = combinedAvgLatency
                )
            }
        }
        return merged
    }

    private fun capToMaxEntries(entries: Map<String, EndpointStats>): Map<String, EndpointStats> {
        if (entries.size <= MAX_ENTRIES) return entries.toMap()
        return entries.values
            .sortedWith(
                compareByDescending<EndpointStats> { it.lastSuccessMillis > it.lastFailureMillis }
                    .thenByDescending { it.successCount - it.failureCount }
                    .thenByDescending { maxOf(it.lastSuccessMillis, it.lastFailureMillis) }
                    .thenBy {
                        if (it.avgHandshakeLatencyMs <= 0L) Long.MAX_VALUE else it.avgHandshakeLatencyMs
                    }
            )
            .take(MAX_ENTRIES)
            .associateBy { it.endpoint }
    }

    private fun scheduleSave() {
        ioScope.launch {
            val snapshotStats: List<EndpointStats>
            val snapshotSni: String?
            synchronized(lock) {
                snapshotStats = _stats.value.values.toList()
                snapshotSni = _preferredSni.value
            }
            save(snapshotSni, snapshotStats)
        }
    }

    private fun load(): LoadedStats {
        if (!statsFile.exists()) return LoadedStats(preferredSni = null, endpoints = emptyMap())
        return try {
            val raw = statsFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return LoadedStats(preferredSni = null, endpoints = emptyMap())
            val root = JSONObject(raw)
            val sni = if (root.has("lastSuccessfulSni") && !root.isNull("lastSuccessfulSni")) {
                root.optString("lastSuccessfulSni").trim().takeIf { it.isNotBlank() && it != "null" }
            } else {
                null
            }
            val array = root.optJSONArray("endpoints")
            val map = LinkedHashMap<String, EndpointStats>()
            if (array != null) {
                for (i in 0 until minOf(array.length(), MAX_ENTRIES)) {
                    val obj = array.optJSONObject(i) ?: continue
                    val entry = fromJson(obj) ?: continue
                    map[entry.endpoint] = entry
                }
            }
            LoadedStats(preferredSni = sni, endpoints = map)
        } catch (_: Exception) {
            LoadedStats(preferredSni = null, endpoints = emptyMap())
        }
    }

    private fun save(preferredSni: String?, entries: List<EndpointStats>) {
        try {
            statsFile.parentFile?.mkdirs()
            val root = JSONObject().apply {
                put("lastSuccessfulSni", preferredSni ?: JSONObject.NULL)
                put(
                    "endpoints",
                    JSONArray().apply {
                        entries.take(MAX_ENTRIES).forEach { put(toJson(it)) }
                    }
                )
            }
            statsFile.writeText(root.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
            // Keep in-memory state consistent even if disk write fails.
        }
    }

    private fun toJson(entry: EndpointStats): JSONObject = JSONObject().apply {
        put("endpoint", entry.endpoint)
        put("successCount", entry.successCount)
        put("failureCount", entry.failureCount)
        put("lastSuccessMillis", entry.lastSuccessMillis)
        put("lastFailureMillis", entry.lastFailureMillis)
        put("avgHandshakeLatencyMs", entry.avgHandshakeLatencyMs)
    }

    private fun fromJson(obj: JSONObject): EndpointStats? {
        val endpoint = obj.optString("endpoint").trim()
        if (endpoint.isBlank()) return null
        return EndpointStats(
            endpoint = endpoint,
            successCount = obj.optInt("successCount", 0).coerceAtLeast(0),
            failureCount = obj.optInt("failureCount", 0).coerceAtLeast(0),
            lastSuccessMillis = obj.optLong("lastSuccessMillis", 0L).coerceAtLeast(0L),
            lastFailureMillis = obj.optLong("lastFailureMillis", 0L).coerceAtLeast(0L),
            avgHandshakeLatencyMs = obj.optLong("avgHandshakeLatencyMs", 0L).coerceAtLeast(0L)
        )
    }

    companion object {
        private const val FILE_NAME = "endpoint_stats.json"
        internal const val MAX_ENTRIES = 100
        internal const val RECENT_FAILURE_COOLDOWN_MS = 30 * 60 * 1000L

        @Volatile
        private var instance: EndpointStatsRepository? = null

        /**
         * Returns the process-wide [EndpointStatsRepository] singleton.
         */
        fun getInstance(context: Context): EndpointStatsRepository {
            return instance ?: synchronized(this) {
                instance ?: EndpointStatsRepository(context).also { instance = it }
            }
        }
    }
}

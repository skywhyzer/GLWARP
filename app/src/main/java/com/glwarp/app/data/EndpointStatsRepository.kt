package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.EndpointStats
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.SavedNetworkRecipe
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
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.EnumMap
import java.util.Locale

/**
 * Persists per-endpoint connection success/failure statistics ("Verified Seeds"), the most
 * recently successful QUIC SNI domain, and recently failed SNI cooldowns, isolated per
 * [NetworkBucket] (`Wi-Fi`, `Мобильная сеть`, `Сеть`).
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
    private val sniMutatedBeforeLoad = mutableSetOf<NetworkBucket>()

    private val endpointsByBucket: EnumMap<NetworkBucket, MutableMap<String, EndpointStats>> =
        EnumMap(NetworkBucket::class.java)
    private val preferredSniByBucket: EnumMap<NetworkBucket, String> =
        EnumMap(NetworkBucket::class.java)
    private val failedSniByBucket: EnumMap<NetworkBucket, MutableMap<String, Long>> =
        EnumMap(NetworkBucket::class.java)
    private val savedRecipesByProfile: MutableMap<String, SavedNetworkRecipe> = LinkedHashMap()
    private val clearedRecipesBeforeLoad = mutableSetOf<String>()

    private val _stats = MutableStateFlow<Map<String, EndpointStats>>(emptyMap())
    val stats: StateFlow<Map<String, EndpointStats>> = _stats.asStateFlow()

    private val _preferredSni = MutableStateFlow<String?>(null)
    val preferredSni: StateFlow<String?> = _preferredSni.asStateFlow()

    private data class LoadedStats(
        val endpointsByBucket: Map<NetworkBucket, Map<String, EndpointStats>>,
        val preferredSniByBucket: Map<NetworkBucket, String>,
        val failedSniByBucket: Map<NetworkBucket, Map<String, Long>>,
        val savedRecipesByProfile: Map<String, SavedNetworkRecipe>
    )

    init {
        ioScope.launch {
            try {
                val loaded = load()
                synchronized(lock) {
                    initialLoadCompleted = true
                    for (bucket in NetworkBucket.entries) {
                        val diskEndpoints = loaded.endpointsByBucket[bucket].orEmpty()
                        val earlyEndpoints = endpointsByBucket[bucket]?.toMap().orEmpty()
                        val mergedEndpoints = if (earlyEndpoints.isEmpty()) {
                            diskEndpoints
                        } else {
                            mergeStats(diskEndpoints, earlyEndpoints)
                        }
                        if (mergedEndpoints.isNotEmpty()) {
                            endpointsByBucket[bucket] = capToMaxEntries(mergedEndpoints).toMutableMap()
                        }

                        if (bucket !in sniMutatedBeforeLoad && preferredSniByBucket[bucket] == null) {
                            loaded.preferredSniByBucket[bucket]?.let { diskSni ->
                                preferredSniByBucket[bucket] = diskSni
                            }
                        }

                        val diskFailedSni = loaded.failedSniByBucket[bucket].orEmpty()
                        if (diskFailedSni.isNotEmpty()) {
                            val currentFailed = failedSniByBucket.getOrPut(bucket) { LinkedHashMap() }
                            for ((domain, ts) in diskFailedSni) {
                                val prevTs = currentFailed[domain] ?: 0L
                                if (ts > prevTs) {
                                    currentFailed[domain] = ts
                                }
                            }
                        }
                    }

                    if (loaded.savedRecipesByProfile.isNotEmpty()) {
                        for ((key, diskRecipe) in loaded.savedRecipesByProfile) {
                            if (key in clearedRecipesBeforeLoad) continue
                            val existing = savedRecipesByProfile[key]
                            if (existing == null || diskRecipe.savedAtMillis > existing.savedAtMillis) {
                                savedRecipesByProfile[key] = diskRecipe
                            }
                        }
                        capSavedRecipesLocked()
                    }
                    clearedRecipesBeforeLoad.clear()
                    syncLegacyFlowsLocked()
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
     * Records a verified tunnel handshake + traffic for [endpoint] in [bucket].
     */
    fun recordSuccess(
        endpoint: String,
        handshakeLatencyMs: Long? = null,
        bucket: NetworkBucket = NetworkBucket.OTHER
    ) {
        val clean = endpoint.trim()
        if (clean.isBlank()) return
        val now = clock()
        synchronized(lock) {
            val currentMap = endpointsByBucket.getOrPut(bucket) { LinkedHashMap() }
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
            endpointsByBucket[bucket] = capToMaxEntries(currentMap).toMutableMap()
            syncLegacyFlowsLocked()
            scheduleSaveLocked()
        }
    }

    /**
     * Records a connection or handshake failure for [endpoint] in [bucket].
     */
    fun recordFailure(
        endpoint: String,
        bucket: NetworkBucket = NetworkBucket.OTHER
    ) {
        val clean = endpoint.trim()
        if (clean.isBlank()) return
        val now = clock()
        synchronized(lock) {
            val currentMap = endpointsByBucket.getOrPut(bucket) { LinkedHashMap() }
            val prev = currentMap[clean]
            currentMap[clean] = EndpointStats(
                endpoint = clean,
                successCount = prev?.successCount ?: 0,
                failureCount = (prev?.failureCount ?: 0) + 1,
                lastSuccessMillis = prev?.lastSuccessMillis ?: 0L,
                lastFailureMillis = now,
                avgHandshakeLatencyMs = prev?.avgHandshakeLatencyMs ?: 0L
            )
            endpointsByBucket[bucket] = capToMaxEntries(currentMap).toMutableMap()
            syncLegacyFlowsLocked()
            scheduleSaveLocked()
        }
    }

    /**
     * Stores [domain] as the preferred QUIC SNI domain for [bucket].
     */
    fun recordSuccessfulSni(
        domain: String,
        bucket: NetworkBucket = NetworkBucket.OTHER
    ) {
        val clean = domain.trim()
        if (clean.isBlank()) return
        val lower = clean.lowercase(Locale.US)
        synchronized(lock) {
            if (!initialLoadCompleted) {
                sniMutatedBeforeLoad.add(bucket)
            }
            val failedMap = failedSniByBucket[bucket]
            val removedFailure = failedMap?.remove(lower) != null
            val changed = preferredSniByBucket[bucket] != clean
            if (changed) {
                preferredSniByBucket[bucket] = clean
            }
            if (changed || removedFailure) {
                syncLegacyFlowsLocked()
                scheduleSaveLocked()
            }
        }
    }

    /**
     * Marks [domain] as recently failed in [bucket] for [RECENT_FAILURE_COOLDOWN_MS] and clears
     * it from [preferredSniByBucket] if it was currently preferred.
     */
    fun recordFailedSni(
        domain: String,
        bucket: NetworkBucket = NetworkBucket.OTHER
    ) {
        val clean = domain.trim()
        if (clean.isBlank()) return
        val lower = clean.lowercase(Locale.US)
        val now = clock()
        synchronized(lock) {
            if (!initialLoadCompleted) {
                sniMutatedBeforeLoad.add(bucket)
            }
            val failedMap = failedSniByBucket.getOrPut(bucket) { LinkedHashMap() }
            failedMap[lower] = now
            pruneExpiredSniLocked(failedMap, now)
            if (preferredSniByBucket[bucket]?.equals(clean, ignoreCase = true) == true) {
                preferredSniByBucket.remove(bucket)
            }
            if (_preferredSni.value?.equals(clean, ignoreCase = true) == true &&
                bucket == NetworkBucket.OTHER
            ) {
                _preferredSni.value = null
            }
            syncLegacyFlowsLocked()
            scheduleSaveLocked()
        }
    }

    /**
     * Returns the most recently remembered successful QUIC SNI domain for [bucket], if any.
     */
    fun getPreferredSni(bucket: NetworkBucket = NetworkBucket.OTHER): String? =
        synchronized(lock) { preferredSniByBucket[bucket] }

    /**
     * Persists a verified [SavedNetworkRecipe] keyed by [SavedNetworkRecipe.profileKey].
     */
    fun saveNetworkRecipe(recipe: SavedNetworkRecipe) {
        val cleanKey = recipe.profileKey.trim()
        if (cleanKey.isBlank()) return
        val normalized = recipe.copy(profileKey = cleanKey)
        synchronized(lock) {
            if (!initialLoadCompleted) {
                clearedRecipesBeforeLoad.remove(cleanKey)
            }
            savedRecipesByProfile[cleanKey] = normalized
            capSavedRecipesLocked()
            scheduleSaveLocked()
        }
    }

    /**
     * Returns the saved working recipe for [profileKey], or `null` if none is stored.
     */
    fun getNetworkRecipe(profileKey: String): SavedNetworkRecipe? {
        val cleanKey = profileKey.trim()
        if (cleanKey.isBlank()) return null
        return synchronized(lock) { savedRecipesByProfile[cleanKey] }
    }

    /**
     * Removes any saved working recipe for [profileKey].
     */
    fun clearNetworkRecipe(profileKey: String) {
        val cleanKey = profileKey.trim()
        if (cleanKey.isBlank()) return
        synchronized(lock) {
            if (!initialLoadCompleted) {
                clearedRecipesBeforeLoad.add(cleanKey)
            }
            if (savedRecipesByProfile.remove(cleanKey) != null) {
                scheduleSaveLocked()
            }
        }
    }

    private fun capSavedRecipesLocked() {
        if (savedRecipesByProfile.size <= MAX_SAVED_RECIPES) return
        val kept = savedRecipesByProfile.values
            .sortedByDescending { it.savedAtMillis }
            .take(MAX_SAVED_RECIPES)
            .associateBy { it.profileKey }
        savedRecipesByProfile.clear()
        savedRecipesByProfile.putAll(kept)
    }

    /**
     * Builds an immutable [EndpointMemorySnapshot] for [bucket] with ranked verified seeds,
     * recently failed endpoints/SNIs within the cooldown window, and preferred SNI.
     */
    fun snapshot(bucket: NetworkBucket = NetworkBucket.OTHER): EndpointMemorySnapshot {
        val now = clock()
        val (bucketMap, fallbackOtherMap, bucketPreferredSni, failedSniMap) = synchronized(lock) {
            Quad(
                endpointsByBucket[bucket]?.toMap().orEmpty(),
                if (bucket != NetworkBucket.OTHER) endpointsByBucket[NetworkBucket.OTHER]?.toMap().orEmpty() else emptyMap(),
                preferredSniByBucket[bucket],
                failedSniByBucket[bucket]?.toMap().orEmpty()
            )
        }

        val primaryFailed = computeRecentlyFailed(bucketMap, now)
        val verifiedPrimary = rankVerified(bucketMap, primaryFailed)

        val verified = if (verifiedPrimary.isNotEmpty() || bucket == NetworkBucket.OTHER) {
            verifiedPrimary
        } else {
            val otherFailed = computeRecentlyFailed(fallbackOtherMap, now)
            rankVerified(fallbackOtherMap, otherFailed + primaryFailed)
        }

        val recentlyFailedSni = failedSniMap.entries
            .asSequence()
            .filter { (_, ts) -> (now - ts) < RECENT_FAILURE_COOLDOWN_MS }
            .map { it.key.lowercase(Locale.US) }
            .toSet()

        val activePreferredSni = bucketPreferredSni
            ?.takeIf { it.lowercase(Locale.US) !in recentlyFailedSni }

        return EndpointMemorySnapshot(
            verifiedEndpoints = verified,
            recentlyFailedEndpoints = primaryFailed,
            preferredSni = activePreferredSni,
            recentlyFailedSni = recentlyFailedSni,
            networkBucket = bucket
        )
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    private fun computeRecentlyFailed(
        entries: Map<String, EndpointStats>,
        now: Long
    ): Set<String> = entries.values
        .filter { entry ->
            entry.failureCount > 0 &&
                entry.lastFailureMillis >= entry.lastSuccessMillis &&
                (now - entry.lastFailureMillis) < RECENT_FAILURE_COOLDOWN_MS
        }
        .map { it.endpoint }
        .toSet()

    private fun rankVerified(
        entries: Map<String, EndpointStats>,
        recentlyFailed: Set<String>
    ): List<String> = entries.values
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

    private fun pruneExpiredSniLocked(map: MutableMap<String, Long>, now: Long) {
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if ((now - entry.value) >= RECENT_FAILURE_COOLDOWN_MS) {
                it.remove()
            }
        }
    }

    private fun syncLegacyFlowsLocked() {
        _stats.value = endpointsByBucket[NetworkBucket.OTHER]?.toMap().orEmpty()
        _preferredSni.value = preferredSniByBucket[NetworkBucket.OTHER]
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

    private fun scheduleSaveLocked() {
        val snapshotEndpoints = EnumMap<NetworkBucket, List<EndpointStats>>(NetworkBucket::class.java)
        for ((bucket, map) in endpointsByBucket) {
            snapshotEndpoints[bucket] = map.values.toList()
        }
        val snapshotSni = EnumMap<NetworkBucket, String>(NetworkBucket::class.java).apply {
            putAll(preferredSniByBucket)
        }
        val snapshotFailedSni = EnumMap<NetworkBucket, Map<String, Long>>(NetworkBucket::class.java)
        for ((bucket, map) in failedSniByBucket) {
            snapshotFailedSni[bucket] = map.toMap()
        }
        val snapshotRecipes = savedRecipesByProfile.toMap()
        ioScope.launch {
            save(snapshotEndpoints, snapshotSni, snapshotFailedSni, snapshotRecipes)
        }
    }

    private fun load(): LoadedStats {
        if (!statsFile.exists()) {
            return LoadedStats(emptyMap(), emptyMap(), emptyMap(), emptyMap())
        }
        return try {
            val raw = statsFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return LoadedStats(emptyMap(), emptyMap(), emptyMap(), emptyMap())
            val root = JSONObject(raw)

            val loadedEndpoints = EnumMap<NetworkBucket, Map<String, EndpointStats>>(NetworkBucket::class.java)
            val endpointsObj = root.optJSONObject("endpointsByNetwork")
            if (endpointsObj != null) {
                for (bucket in NetworkBucket.entries) {
                    val arr = endpointsObj.optJSONArray(bucket.id) ?: continue
                    val map = parseEndpointArray(arr)
                    if (map.isNotEmpty()) {
                        loadedEndpoints[bucket] = map
                    }
                }
            }
            // Legacy top-level "endpoints" maps strictly to OTHER so it never overwrites WIFI/MOBILE.
            if (NetworkBucket.OTHER !in loadedEndpoints) {
                root.optJSONArray("endpoints")?.let { legacyArr ->
                    val legacyMap = parseEndpointArray(legacyArr)
                    if (legacyMap.isNotEmpty()) {
                        loadedEndpoints[NetworkBucket.OTHER] = legacyMap
                    }
                }
            }

            val loadedSni = EnumMap<NetworkBucket, String>(NetworkBucket::class.java)
            val sniObj = root.optJSONObject("preferredSniByNetwork")
            if (sniObj != null) {
                for (bucket in NetworkBucket.entries) {
                    if (sniObj.has(bucket.id) && !sniObj.isNull(bucket.id)) {
                        sniObj.optString(bucket.id).trim()
                            .takeIf { it.isNotBlank() && it != "null" }
                            ?.let { loadedSni[bucket] = it }
                    }
                }
            }
            // Legacy top-level "lastSuccessfulSni" maps strictly to OTHER (never pollutes LTE/Wi-Fi).
            if (NetworkBucket.OTHER !in loadedSni &&
                root.has("lastSuccessfulSni") &&
                !root.isNull("lastSuccessfulSni")
            ) {
                root.optString("lastSuccessfulSni").trim()
                    .takeIf { it.isNotBlank() && it != "null" }
                    ?.let { loadedSni[NetworkBucket.OTHER] = it }
            }

            val loadedFailedSni = EnumMap<NetworkBucket, Map<String, Long>>(NetworkBucket::class.java)
            val failedSniObj = root.optJSONObject("failedSniByNetwork")
            if (failedSniObj != null) {
                for (bucket in NetworkBucket.entries) {
                    val bucketFailed = failedSniObj.optJSONObject(bucket.id) ?: continue
                    val map = LinkedHashMap<String, Long>()
                    val keys = bucketFailed.keys()
                    while (keys.hasNext()) {
                        val domain = keys.next().trim().lowercase(Locale.US)
                        val ts = bucketFailed.optLong(domain, 0L)
                        if (domain.isNotBlank() && ts > 0L) {
                            map[domain] = ts
                        }
                    }
                    if (map.isNotEmpty()) {
                        loadedFailedSni[bucket] = map
                    }
                }
            }

            val loadedRecipes = LinkedHashMap<String, SavedNetworkRecipe>()
            val recipesObj = root.optJSONObject("savedRecipesByProfile")
            if (recipesObj != null) {
                val keys = recipesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next().trim()
                    val obj = recipesObj.optJSONObject(key) ?: continue
                    val parsed = recipeFromJson(key, obj) ?: continue
                    loadedRecipes[parsed.profileKey] = parsed
                }
            }

            LoadedStats(
                endpointsByBucket = loadedEndpoints,
                preferredSniByBucket = loadedSni,
                failedSniByBucket = loadedFailedSni,
                savedRecipesByProfile = loadedRecipes
            )
        } catch (_: Exception) {
            LoadedStats(emptyMap(), emptyMap(), emptyMap(), emptyMap())
        }
    }

    private fun parseEndpointArray(array: JSONArray): Map<String, EndpointStats> {
        val map = LinkedHashMap<String, EndpointStats>()
        for (i in 0 until minOf(array.length(), MAX_ENTRIES)) {
            val obj = array.optJSONObject(i) ?: continue
            val entry = fromJson(obj) ?: continue
            map[entry.endpoint] = entry
        }
        return map
    }

    private fun save(
        endpoints: Map<NetworkBucket, List<EndpointStats>>,
        preferredSni: Map<NetworkBucket, String>,
        failedSni: Map<NetworkBucket, Map<String, Long>>,
        savedRecipes: Map<String, SavedNetworkRecipe>
    ) {
        val tempFile = File(statsFile.parentFile, "${statsFile.name}.tmp")
        try {
            statsFile.parentFile?.mkdirs()
            val root = JSONObject().apply {
                put("lastSuccessfulSni", preferredSni[NetworkBucket.OTHER] ?: JSONObject.NULL)
                put(
                    "endpoints",
                    JSONArray().apply {
                        endpoints[NetworkBucket.OTHER].orEmpty().take(MAX_ENTRIES).forEach { put(toJson(it)) }
                    }
                )
                put(
                    "endpointsByNetwork",
                    JSONObject().apply {
                        for ((bucket, list) in endpoints) {
                            put(
                                bucket.id,
                                JSONArray().apply {
                                    list.take(MAX_ENTRIES).forEach { put(toJson(it)) }
                                }
                            )
                        }
                    }
                )
                put(
                    "preferredSniByNetwork",
                    JSONObject().apply {
                        for ((bucket, sni) in preferredSni) {
                            put(bucket.id, sni)
                        }
                    }
                )
                put(
                    "failedSniByNetwork",
                    JSONObject().apply {
                        for ((bucket, map) in failedSni) {
                            if (map.isNotEmpty()) {
                                put(
                                    bucket.id,
                                    JSONObject().apply {
                                        for ((domain, ts) in map) {
                                            put(domain, ts)
                                        }
                                    }
                                )
                            }
                        }
                    }
                )
                if (savedRecipes.isNotEmpty()) {
                    put(
                        "savedRecipesByProfile",
                        JSONObject().apply {
                            for ((key, recipe) in savedRecipes) {
                                put(key, recipeToJson(recipe))
                            }
                        }
                    )
                }
            }
            val bytes = root.toString().toByteArray(Charsets.UTF_8)
            FileOutputStream(tempFile).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            try {
                Files.move(
                    tempFile.toPath(),
                    statsFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempFile.toPath(),
                    statsFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: IOException) {
                Files.move(
                    tempFile.toPath(),
                    statsFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (_: Exception) {
            runCatching { tempFile.delete() }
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

    private fun recipeToJson(recipe: SavedNetworkRecipe): JSONObject = JSONObject().apply {
        put("profileKey", recipe.profileKey)
        put("networkLabel", recipe.networkLabel)
        put("recipeName", recipe.recipeName)
        put("variant", recipe.variant)
        put("junkPresetId", recipe.junkPresetId)
        put("awg3ModeId", recipe.awg3ModeId)
        put("mtu", recipe.mtu)
        put("ipv6Enabled", recipe.ipv6Enabled)
        put("keepaliveEnabled", recipe.keepaliveEnabled)
        put("keepaliveSeconds", recipe.keepaliveSeconds)
        put("serverId", recipe.serverId)
        put("dnsId", recipe.dnsId)
        put("endpoint", recipe.endpoint)
        put("sni", recipe.sni ?: JSONObject.NULL)
        put("latencyMs", recipe.latencyMs)
        put("savedAtMillis", recipe.savedAtMillis)
    }

    private fun recipeFromJson(key: String, obj: JSONObject): SavedNetworkRecipe? {
        val profileKey = obj.optString("profileKey").trim().ifBlank { key }
        val endpoint = obj.optString("endpoint").trim()
        if (profileKey.isBlank() || endpoint.isBlank()) return null
        val rawSni = if (obj.has("sni") && !obj.isNull("sni")) {
            obj.optString("sni").trim().takeIf { it.isNotBlank() && it != "null" }
        } else {
            null
        }
        return SavedNetworkRecipe(
            profileKey = profileKey,
            networkLabel = obj.optString("networkLabel", profileKey),
            recipeName = obj.optString("recipeName", "Рецепт"),
            variant = obj.optInt("variant", 2).coerceIn(1, 4),
            junkPresetId = obj.optString("junkPresetId", "std"),
            awg3ModeId = obj.optString("awg3ModeId", "standard"),
            mtu = obj.optString("mtu", ""),
            ipv6Enabled = obj.optBoolean("ipv6Enabled", false),
            keepaliveEnabled = obj.optBoolean("keepaliveEnabled", false),
            keepaliveSeconds = obj.optString("keepaliveSeconds", ""),
            serverId = obj.optString("serverId", "def"),
            dnsId = obj.optString("dnsId", "cf"),
            endpoint = endpoint,
            sni = rawSni,
            latencyMs = obj.optLong("latencyMs", 0L).coerceAtLeast(0L),
            savedAtMillis = obj.optLong("savedAtMillis", 0L).coerceAtLeast(0L)
        )
    }

    companion object {
        private const val FILE_NAME = "endpoint_stats.json"
        internal const val MAX_ENTRIES = 100
        internal const val MAX_SAVED_RECIPES = 16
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

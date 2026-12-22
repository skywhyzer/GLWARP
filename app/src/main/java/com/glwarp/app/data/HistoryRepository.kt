package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.core.QuicMaskGenerator
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.VpnProvider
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

/**
 * Persists up to [MAX_ENTRIES] newest [GeneratedConfig] entries in internal storage.
 */
class HistoryRepository internal constructor(
    private val historyFile: File
) {

    constructor(context: Context) : this(File(context.applicationContext.filesDir, FILE_NAME))

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val initialLoadDeferred = CompletableDeferred<Unit>()
    private var initialLoadCompleted = false
    private var clearedBeforeLoad = false
    private val removedIdsBeforeLoad = mutableSetOf<String>()

    private val _history = MutableStateFlow<List<GeneratedConfig>>(emptyList())
    val history: StateFlow<List<GeneratedConfig>> = _history.asStateFlow()

    init {
        ioScope.launch {
            try {
                val loaded = load()
                synchronized(lock) {
                    initialLoadCompleted = true
                    if (!clearedBeforeLoad) {
                        val filteredLoaded = if (removedIdsBeforeLoad.isEmpty()) {
                            loaded
                        } else {
                            loaded.filterNot { it.id in removedIdsBeforeLoad }
                        }
                        val removedFromDisk = filteredLoaded.size != loaded.size
                        val merged = (_history.value + filteredLoaded)
                            .distinctBy { it.id }
                            .take(MAX_ENTRIES)
                        _history.value = merged
                        if (removedFromDisk) {
                            scheduleSave()
                        }
                    }
                    removedIdsBeforeLoad.clear()
                }
            } finally {
                initialLoadDeferred.complete(Unit)
            }
        }
    }

    suspend fun awaitLoaded() {
        initialLoadDeferred.await()
    }

    internal suspend fun awaitIdleForTest() {
        initialLoadDeferred.await()
        val barrier = CompletableDeferred<Unit>()
        ioScope.launch { barrier.complete(Unit) }
        barrier.await()
    }

    fun add(config: GeneratedConfig) {
        synchronized(lock) {
            removedIdsBeforeLoad.remove(config.id)
            val updated = (listOf(config) + _history.value.filterNot { it.id == config.id })
                .take(MAX_ENTRIES)
            _history.value = updated
            scheduleSave()
        }
    }

    /**
     * Replaces an existing profile in place (same id, same history position) so mutating a
     * concrete config (SNI/endpoint rotation) does not spawn duplicate profiles. Falls back to
     * [add] when the profile is not present yet.
     */
    fun update(config: GeneratedConfig) {
        synchronized(lock) {
            val index = _history.value.indexOfFirst { it.id == config.id }
            if (index < 0) {
                add(config)
                return
            }
            val updated = _history.value.toMutableList().apply { set(index, config) }
            _history.value = updated
            scheduleSave()
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            if (!initialLoadCompleted) {
                removedIdsBeforeLoad.add(id)
            }
            val updated = _history.value.filterNot { it.id == id }
            if (updated.size != _history.value.size) {
                _history.value = updated
                scheduleSave()
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            if (!initialLoadCompleted) {
                clearedBeforeLoad = true
            }
            removedIdsBeforeLoad.clear()
            _history.value = emptyList()
            scheduleSave()
        }
    }

    private fun scheduleSave() {
        ioScope.launch {
            val snapshot = synchronized(lock) { _history.value }
            save(snapshot)
        }
    }

    private fun load(): List<GeneratedConfig> {
        if (!historyFile.exists()) return emptyList()
        return try {
            val raw = historyFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until minOf(array.length(), MAX_ENTRIES)) {
                    val obj = array.optJSONObject(i) ?: continue
                    fromJson(obj)?.let(::add)
                }
            }
        } catch (_: Exception) {
            runCatching {
                val backupFile = File(historyFile.parentFile, "${historyFile.name}.bak")
                historyFile.copyTo(backupFile, overwrite = true)
            }
            emptyList()
        }
    }

    private fun save(entries: List<GeneratedConfig>) {
        val tempFile = File(historyFile.parentFile, "${historyFile.name}.tmp")
        try {
            historyFile.parentFile?.mkdirs()
            val array = JSONArray().apply {
                entries.take(MAX_ENTRIES).forEach { put(toJson(it)) }
            }
            val bytes = array.toString().toByteArray(Charsets.UTF_8)
            FileOutputStream(tempFile).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            try {
                Files.move(
                    tempFile.toPath(),
                    historyFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempFile.toPath(),
                    historyFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: IOException) {
                Files.move(
                    tempFile.toPath(),
                    historyFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (_: Exception) {
            runCatching { tempFile.delete() }
            // Keep in-memory state consistent even if disk write fails.
        }
    }

    private fun toJson(config: GeneratedConfig): JSONObject = JSONObject().apply {
        put("id", config.id)
        put("fileName", config.fileName)
        put("content", config.content)
        put("target", config.target.name)
        put("createdAtMillis", config.createdAtMillis)
        put("summary", config.summary)
        put("usedSniDomain", config.usedSniDomain ?: JSONObject.NULL)
        put("provider", config.provider.id)
        put("serverName", config.serverName ?: JSONObject.NULL)
        put("countryCode", config.countryCode ?: JSONObject.NULL)
        put("city", config.city ?: JSONObject.NULL)
        put("customTitle", config.customTitle ?: JSONObject.NULL)
    }

    private fun fromJson(obj: JSONObject): GeneratedConfig? {
        val id = obj.optString("id")
        val fileName = obj.optString("fileName")
        val content = obj.optString("content")
        if (id.isBlank() || fileName.isBlank()) return null
        val target = GeneratorTarget.fromNameOrNull(obj.optString("target")) ?: return null
        val usedSniDomain = if (obj.has("usedSniDomain") && !obj.isNull("usedSniDomain")) {
            obj.optString("usedSniDomain").takeIf { it.isNotBlank() && it != "null" }
        } else {
            null
        } ?: QuicMaskGenerator.extractSniFromConfig(content)
        val providerRaw = if (obj.has("provider") && !obj.isNull("provider")) {
            obj.optString("provider")
        } else {
            null
        }
        val serverName = if (obj.has("serverName") && !obj.isNull("serverName")) {
            obj.optString("serverName").takeIf { it.isNotBlank() && it != "null" }
        } else {
            null
        }
        val countryCode = if (obj.has("countryCode") && !obj.isNull("countryCode")) {
            obj.optString("countryCode").takeIf { it.isNotBlank() && it != "null" }
        } else {
            null
        }
        val city = if (obj.has("city") && !obj.isNull("city")) {
            obj.optString("city").takeIf { it.isNotBlank() && it != "null" }
        } else {
            null
        }
        val customTitle = if (obj.has("customTitle") && !obj.isNull("customTitle")) {
            obj.optString("customTitle").takeIf { it.isNotBlank() && it != "null" }
        } else {
            null
        }
        return GeneratedConfig(
            id = id,
            fileName = fileName,
            content = content,
            target = target,
            createdAtMillis = obj.optLong("createdAtMillis", 0L),
            summary = obj.optString("summary", ""),
            usedSniDomain = usedSniDomain,
            provider = VpnProvider.fromId(providerRaw),
            serverName = serverName,
            countryCode = countryCode,
            city = city,
            customTitle = customTitle
        )
    }

    companion object {
        private const val FILE_NAME = "history.json"
        private const val MAX_ENTRIES = 50
    }
}

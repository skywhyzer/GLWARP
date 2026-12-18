package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persists up to [MAX_ENTRIES] newest [GeneratedConfig] entries in internal storage.
 */
class HistoryRepository(context: Context) {

    private val historyFile = File(context.applicationContext.filesDir, FILE_NAME)
    private val lock = Any()

    private val _history = MutableStateFlow(load())
    val history: StateFlow<List<GeneratedConfig>> = _history.asStateFlow()

    fun add(config: GeneratedConfig) {
        synchronized(lock) {
            val updated = (listOf(config) + _history.value.filterNot { it.id == config.id })
                .take(MAX_ENTRIES)
            save(updated)
            _history.value = updated
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            val updated = _history.value.filterNot { it.id == id }
            if (updated.size != _history.value.size) {
                save(updated)
                _history.value = updated
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            if (_history.value.isNotEmpty() || historyFile.exists()) {
                save(emptyList())
                _history.value = emptyList()
            }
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
            emptyList()
        }
    }

    private fun save(entries: List<GeneratedConfig>) {
        try {
            historyFile.parentFile?.mkdirs()
            val array = JSONArray().apply {
                entries.take(MAX_ENTRIES).forEach { put(toJson(it)) }
            }
            historyFile.writeText(array.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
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
    }

    private fun fromJson(obj: JSONObject): GeneratedConfig? {
        val id = obj.optString("id")
        val fileName = obj.optString("fileName")
        val content = obj.optString("content")
        if (id.isBlank() || fileName.isBlank()) return null
        return GeneratedConfig(
            id = id,
            fileName = fileName,
            content = content,
            target = GeneratorTarget.fromName(obj.optString("target")),
            createdAtMillis = obj.optLong("createdAtMillis", 0L),
            summary = obj.optString("summary", "")
        )
    }

    companion object {
        private const val FILE_NAME = "history.json"
        private const val MAX_ENTRIES = 50
    }
}

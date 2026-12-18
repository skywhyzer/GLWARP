package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.model.ProtonSessionStore
import com.glwarp.app.model.ProtonStoredCredentials
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Persists Proton VPN session credentials to SharedPreferences as JSON. Reads synchronously on
 * creation; writes are serialized asynchronously on a single IO dispatcher.
 */
class ProtonSessionRepository(context: Context) : ProtonSessionStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _credentials = MutableStateFlow(load())
    val credentials: StateFlow<ProtonStoredCredentials> = _credentials.asStateFlow()

    override fun current(): ProtonStoredCredentials = synchronized(lock) { _credentials.value }

    override fun update(transform: (ProtonStoredCredentials) -> ProtonStoredCredentials) {
        synchronized(lock) {
            val next = transform(_credentials.value)
            if (next != _credentials.value) {
                _credentials.value = next
                scheduleSave(next)
            }
        }
    }

    fun clearSession() {
        update { ProtonStoredCredentials() }
    }

    private fun scheduleSave(value: ProtonStoredCredentials) {
        ioScope.launch {
            try {
                save(value)
            } catch (_: Exception) {
                // Ignore transient persistence failures; in-memory state remains authoritative.
            }
        }
    }

    private fun load(): ProtonStoredCredentials {
        val raw = try {
            prefs.getString(KEY_CREDENTIALS, null)
        } catch (_: Exception) {
            null
        } ?: return ProtonStoredCredentials()
        return try {
            val obj = JSONObject(raw)
            ProtonStoredCredentials(
                sessionJson = if (obj.has("sessionJson") && !obj.isNull("sessionJson")) {
                    obj.optString("sessionJson", "")
                } else {
                    ""
                },
                sessionCreatedAtMillis = obj.optLong("sessionCreatedAtMillis", 0L)
                    .coerceAtLeast(0L),
                sessionExpiresAtMillis = obj.optLong("sessionExpiresAtMillis", 0L)
                    .coerceAtLeast(0L),
                wgPrivateKeyBase64 = if (obj.has("wgPrivateKeyBase64") && !obj.isNull("wgPrivateKeyBase64")) {
                    obj.optString("wgPrivateKeyBase64", "")
                } else {
                    ""
                },
                certificateRegistered = obj.optBoolean("certificateRegistered", false)
            )
        } catch (_: Exception) {
            ProtonStoredCredentials()
        }
    }

    private fun save(value: ProtonStoredCredentials) {
        val json = JSONObject().apply {
            put("sessionJson", value.sessionJson)
            put("sessionCreatedAtMillis", value.sessionCreatedAtMillis)
            put("sessionExpiresAtMillis", value.sessionExpiresAtMillis)
            put("wgPrivateKeyBase64", value.wgPrivateKeyBase64)
            put("certificateRegistered", value.certificateRegistered)
        }
        prefs.edit().putString(KEY_CREDENTIALS, json.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "glwarp_proton_prefs"
        private const val KEY_CREDENTIALS = "proton_credentials_json"
    }
}

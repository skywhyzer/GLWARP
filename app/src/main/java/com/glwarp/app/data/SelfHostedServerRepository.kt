package com.glwarp.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.glwarp.app.model.SelfHostedServerConfig
import com.glwarp.app.model.SelfHostedServerStore
import com.glwarp.app.model.ServerStatusSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists self-hosted VPS management API credentials encrypted via Android Keystore (AES-256-GCM)
 * in a dedicated SharedPreferences file, and stores non-secret status cache and monthly traffic
 * limit separately. All writes are serialized asynchronously on a single IO dispatcher.
 */
class SelfHostedServerRepository(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
) : SelfHostedServerStore {

    private val appContext = context.applicationContext
    private val securePrefs by lazy {
        appContext.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val cachePrefs by lazy {
        appContext.getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private var configModifiedBeforeLoad = false
    private var statusModifiedBeforeLoad = false

    private val _config = MutableStateFlow(SelfHostedServerConfig())
    val config: StateFlow<SelfHostedServerConfig> = _config.asStateFlow()
    val configFlow: StateFlow<SelfHostedServerConfig> get() = config

    private val _cachedStatus = MutableStateFlow<ServerStatusSnapshot?>(null)
    val cachedStatus: StateFlow<ServerStatusSnapshot?> = _cachedStatus.asStateFlow()
    val cachedStatusFlow: StateFlow<ServerStatusSnapshot?> get() = cachedStatus

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    init {
        ioScope.launch {
            val loadedConfig = loadConfig()
            val loadedStatus = loadCachedStatus()
            synchronized(lock) {
                if (!configModifiedBeforeLoad) {
                    _config.value = loadedConfig
                }
                if (!statusModifiedBeforeLoad) {
                    _cachedStatus.value = loadedStatus
                }
                _isLoaded.value = true
            }
        }
    }

    override fun currentConfig(): SelfHostedServerConfig = synchronized(lock) { _config.value }

    override fun updateConfig(transform: (SelfHostedServerConfig) -> SelfHostedServerConfig) {
        synchronized(lock) {
            val next = transform(_config.value)
            if (!_isLoaded.value) {
                configModifiedBeforeLoad = true
                _config.value = next
                scheduleSaveConfig(next)
            } else if (next != _config.value) {
                _config.value = next
                scheduleSaveConfig(next)
            }
        }
    }

    override fun currentCachedStatus(): ServerStatusSnapshot? =
        synchronized(lock) { _cachedStatus.value }

    override fun saveCachedStatus(snapshot: ServerStatusSnapshot?) {
        synchronized(lock) {
            if (!_isLoaded.value) {
                statusModifiedBeforeLoad = true
                _cachedStatus.value = snapshot
                scheduleSaveStatus(snapshot)
            } else if (_cachedStatus.value != snapshot) {
                _cachedStatus.value = snapshot
                scheduleSaveStatus(snapshot)
            }
        }
    }

    private fun scheduleSaveConfig(value: SelfHostedServerConfig) {
        ioScope.launch {
            try {
                saveConfig(value)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist self-hosted server config: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private fun scheduleSaveStatus(snapshot: ServerStatusSnapshot?) {
        ioScope.launch {
            try {
                val editor = cachePrefs.edit()
                if (snapshot == null) {
                    editor.remove(KEY_CACHED_STATUS_JSON)
                } else {
                    editor.putString(KEY_CACHED_STATUS_JSON, snapshot.toJson().toString())
                }
                editor.apply()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist cached server status: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private fun loadConfig(): SelfHostedServerConfig {
        val monthlyLimitGb = try {
            if (cachePrefs.contains(KEY_MONTHLY_LIMIT_GB)) {
                cachePrefs.getInt(KEY_MONTHLY_LIMIT_GB, 0).takeIf { it > 0 }
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read monthly traffic limit: ${e.javaClass.simpleName}")
            null
        }

        val encryptedPayload = try {
            securePrefs.getString(KEY_ENCRYPTED_CONFIG, null)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read encrypted server config: ${e.javaClass.simpleName}")
            null
        }

        if (encryptedPayload.isNullOrBlank()) {
            return SelfHostedServerConfig(monthlyLimitGb = monthlyLimitGb)
        }

        return try {
            val decryptedJson = decryptSecret(encryptedPayload) ?: return SelfHostedServerConfig(
                monthlyLimitGb = monthlyLimitGb
            )
            val obj = JSONObject(decryptedJson)
            SelfHostedServerConfig(
                apiBaseUrl = obj.optSafeString("apiBaseUrl"),
                apiToken = obj.optSafeString("apiToken"),
                certSha256Pin = obj.optSafeString("certSha256Pin"),
                monthlyLimitGb = monthlyLimitGb
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decrypt self-hosted server config via Keystore: ${e.javaClass.simpleName}: ${e.message}")
            SelfHostedServerConfig(monthlyLimitGb = monthlyLimitGb)
        }
    }

    private fun saveConfig(value: SelfHostedServerConfig) {
        val cacheEditor = cachePrefs.edit()
        val validLimit = value.monthlyLimitGb?.takeIf { it > 0 }
        if (validLimit == null) {
            cacheEditor.remove(KEY_MONTHLY_LIMIT_GB)
        } else {
            cacheEditor.putInt(KEY_MONTHLY_LIMIT_GB, validLimit)
        }
        cacheEditor.apply()

        val hasSecretFields = value.apiBaseUrl.isNotBlank() ||
            value.apiToken.isNotBlank() ||
            value.certSha256Pin.isNotBlank()

        if (!hasSecretFields) {
            securePrefs.edit().remove(KEY_ENCRYPTED_CONFIG).apply()
            return
        }

        val json = JSONObject().apply {
            put("apiBaseUrl", value.apiBaseUrl)
            put("apiToken", value.apiToken)
            put("certSha256Pin", value.certSha256Pin)
        }.toString()

        val encrypted = encryptSecret(json)
        securePrefs.edit().putString(KEY_ENCRYPTED_CONFIG, encrypted).apply()
    }

    private fun loadCachedStatus(): ServerStatusSnapshot? {
        val raw = try {
            cachePrefs.getString(KEY_CACHED_STATUS_JSON, null)
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            ServerStatusSnapshot.fromJson(JSONObject(raw))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse cached server status JSON: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getKey(KEY_ALIAS, null)
        if (existingKey is SecretKey) {
            return existingKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptSecret(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        return "$ivB64:$ctB64"
    }

    private fun decryptSecret(payload: String): String? {
        val parts = payload.split(':')
        if (parts.size != 2) return null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
        if (iv.size != GCM_IV_LENGTH_BYTES || ciphertext.isEmpty()) return null

        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = keyStore.getKey(KEY_ALIAS, null) as? SecretKey ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, key, spec)
        val plaintextBytes = cipher.doFinal(ciphertext)
        return String(plaintextBytes, StandardCharsets.UTF_8)
    }

    private fun JSONObject.optSafeString(key: String): String =
        if (has(key) && !isNull(key)) optString(key, "") else ""

    companion object {
        private const val TAG = "SelfHostedServerRepo"
        private const val KEY_ALIAS = "glwarp_self_hosted_api_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_IV_LENGTH_BYTES = 12

        private const val SECURE_PREFS_NAME = "glwarp_self_hosted_secure_prefs"
        private const val CACHE_PREFS_NAME = "glwarp_self_hosted_cache_prefs"
        private const val KEY_ENCRYPTED_CONFIG = "encrypted_config"
        private const val KEY_MONTHLY_LIMIT_GB = "monthly_limit_gb"
        private const val KEY_CACHED_STATUS_JSON = "cached_status_json"
    }
}

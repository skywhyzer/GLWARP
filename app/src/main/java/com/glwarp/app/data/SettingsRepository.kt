package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.Awg3Params
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SplitTunnelSite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists [GeneratorSettings] to SharedPreferences as JSON.
 */
class SettingsRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<GeneratorSettings> = _settings.asStateFlow()

    fun update(transform: (GeneratorSettings) -> GeneratorSettings) {
        synchronized(lock) {
            val next = transform(_settings.value)
            if (next != _settings.value) {
                save(next)
                _settings.value = next
            }
        }
    }

    fun resetToDefaults() {
        synchronized(lock) {
            val defaults = GeneratorSettings()
            save(defaults)
            _settings.value = defaults
        }
    }

    private fun load(): GeneratorSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return GeneratorSettings()
        return try {
            fromJson(JSONObject(raw))
        } catch (_: Exception) {
            GeneratorSettings()
        }
    }

    private fun save(value: GeneratorSettings) {
        prefs.edit().putString(KEY_SETTINGS, toJson(value).toString()).apply()
    }

    private fun toJson(s: GeneratorSettings): JSONObject = JSONObject().apply {
        put("dns", s.dns.id)
        put("server", s.server.id)
        put("excludeLan", s.excludeLan)
        put("selectedSites", JSONArray().apply {
            s.selectedSites.forEach { put(it.id) }
        })
        put("mtu", s.mtu)
        put("ipv6Enabled", s.ipv6Enabled)
        put("keepaliveEnabled", s.keepaliveEnabled)
        put("keepaliveSeconds", s.keepaliveSeconds)
        put("customI1Enabled", s.customI1Enabled)
        put("customI1Domain", s.customI1Domain)
        put("awg3Enabled", s.awg3Enabled)
        put("awg3Params", awg3ParamsToJson(s.awg3Params))
        put("awg31Enabled", s.awg31Enabled)
        put("awg31RandomTrailers", s.awg31RandomTrailers)
        put("awg31DisableCookies", s.awg31DisableCookies)
        put("junkPreset", s.junkPreset.id)
        put("customJc", s.customJc)
        put("customJmin", s.customJmin)
        put("customJmax", s.customJmax)
        put("customEndpoint", s.customEndpoint)
        put("quickConnectVariant", s.quickConnectVariant)
        put("clashForeignServers", s.clashForeignServers)
        put("clashCombineMasque", s.clashCombineMasque)
        put("clashMtu", s.clashMtu)
        put("clashAwg3Enabled", s.clashAwg3Enabled)
        put("clashAwg3Params", awg3ParamsToJson(s.clashAwg3Params))
        put("clashAwg31Enabled", s.clashAwg31Enabled)
        put("clashAwg31RandomTrailers", s.clashAwg31RandomTrailers)
        put("clashAwg31DisableCookies", s.clashAwg31DisableCookies)
        put("themeMode", s.themeMode.name)
        put("dynamicColor", s.dynamicColor)
    }

    private fun fromJson(obj: JSONObject): GeneratorSettings {
        val defaults = GeneratorSettings()
        val sitesArray = obj.optJSONArray("selectedSites")
        val sites = buildSet {
            if (sitesArray != null) {
                for (i in 0 until sitesArray.length()) {
                    SplitTunnelSite.fromId(sitesArray.optString(i))?.let(::add)
                }
            }
        }
        return GeneratorSettings(
            dns = DnsOption.fromId(obj.optStringOrDefault("dns", defaults.dns.id)),
            server = ServerOption.fromId(obj.optStringOrDefault("server", defaults.server.id)),
            excludeLan = obj.optBoolean("excludeLan", defaults.excludeLan),
            selectedSites = sites,
            mtu = obj.optStringOrDefault("mtu", defaults.mtu),
            ipv6Enabled = obj.optBoolean("ipv6Enabled", defaults.ipv6Enabled),
            keepaliveEnabled = obj.optBoolean("keepaliveEnabled", defaults.keepaliveEnabled),
            keepaliveSeconds = obj.optStringOrDefault("keepaliveSeconds", defaults.keepaliveSeconds),
            customI1Enabled = obj.optBoolean("customI1Enabled", defaults.customI1Enabled),
            customI1Domain = obj.optStringOrDefault("customI1Domain", defaults.customI1Domain),
            awg3Enabled = obj.optBoolean("awg3Enabled", defaults.awg3Enabled),
            awg3Params = jsonToAwg3Params(obj.optJSONObject("awg3Params")),
            awg31Enabled = obj.optBoolean("awg31Enabled", defaults.awg31Enabled),
            awg31RandomTrailers = obj.optBoolean("awg31RandomTrailers", defaults.awg31RandomTrailers),
            awg31DisableCookies = obj.optBoolean("awg31DisableCookies", defaults.awg31DisableCookies),
            junkPreset = JunkPreset.fromId(obj.optStringOrDefault("junkPreset", defaults.junkPreset.id)),
            customJc = obj.optStringOrDefault("customJc", defaults.customJc),
            customJmin = obj.optStringOrDefault("customJmin", defaults.customJmin),
            customJmax = obj.optStringOrDefault("customJmax", defaults.customJmax),
            customEndpoint = obj.optStringOrDefault("customEndpoint", defaults.customEndpoint),
            quickConnectVariant = obj.optInt("quickConnectVariant", defaults.quickConnectVariant).coerceIn(1, 3),
            clashForeignServers = obj.optBoolean("clashForeignServers", defaults.clashForeignServers),
            clashCombineMasque = obj.optBoolean("clashCombineMasque", defaults.clashCombineMasque),
            clashMtu = obj.optStringOrDefault("clashMtu", defaults.clashMtu),
            clashAwg3Enabled = obj.optBoolean("clashAwg3Enabled", defaults.clashAwg3Enabled),
            clashAwg3Params = jsonToAwg3Params(obj.optJSONObject("clashAwg3Params")),
            clashAwg31Enabled = obj.optBoolean("clashAwg31Enabled", defaults.clashAwg31Enabled),
            clashAwg31RandomTrailers = obj.optBoolean("clashAwg31RandomTrailers", defaults.clashAwg31RandomTrailers),
            clashAwg31DisableCookies = obj.optBoolean("clashAwg31DisableCookies", defaults.clashAwg31DisableCookies),
            themeMode = AppThemeMode.fromName(obj.optStringOrDefault("themeMode", defaults.themeMode.name)),
            dynamicColor = obj.optBoolean("dynamicColor", defaults.dynamicColor)
        )
    }

    private fun awg3ParamsToJson(params: Awg3Params): JSONObject = JSONObject().apply {
        put("contentPaddingAddition", params.contentPaddingAddition)
        put("maxHandshakeAttempts", params.maxHandshakeAttempts)
        put("keepaliveTimeout", params.keepaliveTimeout)
        put("rejectAfterTime", params.rejectAfterTime)
        put("rekeyAfterTime", params.rekeyAfterTime)
        put("rekeyTimeout", params.rekeyTimeout)
    }

    private fun jsonToAwg3Params(obj: JSONObject?): Awg3Params {
        if (obj == null) return Awg3Params()
        return Awg3Params(
            contentPaddingAddition = obj.optStringOrDefault("contentPaddingAddition", ""),
            maxHandshakeAttempts = obj.optStringOrDefault("maxHandshakeAttempts", ""),
            keepaliveTimeout = obj.optStringOrDefault("keepaliveTimeout", ""),
            rejectAfterTime = obj.optStringOrDefault("rejectAfterTime", ""),
            rekeyAfterTime = obj.optStringOrDefault("rekeyAfterTime", ""),
            rekeyTimeout = obj.optStringOrDefault("rekeyTimeout", "")
        )
    }

    private fun JSONObject.optStringOrDefault(key: String, default: String): String =
        if (has(key) && !isNull(key)) getString(key) else default

    companion object {
        private const val PREFS_NAME = "glwarp_prefs"
        private const val KEY_SETTINGS = "generator_settings_json"
    }
}

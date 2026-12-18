package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.AppThemeMode
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.VpnProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists [GeneratorSettings] to SharedPreferences as JSON.
 */
class SettingsRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<GeneratorSettings> = _settings.asStateFlow()

    fun update(transform: (GeneratorSettings) -> GeneratorSettings) {
        synchronized(lock) {
            val next = transform(_settings.value)
            if (next != _settings.value) {
                _settings.value = next
                scheduleSave(next)
            }
        }
    }

    fun resetToDefaults() {
        synchronized(lock) {
            val defaults = GeneratorSettings()
            _settings.value = defaults
            scheduleSave(defaults)
        }
    }

    private fun scheduleSave(value: GeneratorSettings) {
        ioScope.launch {
            save(value)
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
        put("junkPreset", s.junkPreset.id)
        put("customJc", s.customJc)
        put("customJmin", s.customJmin)
        put("customJmax", s.customJmax)
        put("awg3Mode", s.awg3Mode.id)
        put("customContentPadding", s.customContentPadding)
        put("customRekeyAfterTime", s.customRekeyAfterTime)
        put("customDisableCookies", s.customDisableCookies)
        put("customEndpoint", s.customEndpoint)
        put("quickConnectVariant", s.quickConnectVariant)
        put("themeMode", s.themeMode.name)
        put("dynamicColor", s.dynamicColor)
        put("selectedConfigId", s.selectedConfigId ?: JSONObject.NULL)
        put("appSplitMode", s.appSplitMode.id)
        put("splitAppPackages", JSONArray().apply {
            s.splitAppPackages.sorted().forEach { put(it) }
        })
        put("provider", s.provider.id)
        put(
            "protonPort",
            s.protonPort.takeIf { it in ProtonDefaults.PORTS } ?: ProtonDefaults.DEFAULT_PORT
        )
        put("protonVariant", s.protonVariant.coerceIn(1, 4))
        put("autoFailoverEnabled", s.autoFailoverEnabled)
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
        val splitAppsArray = obj.optJSONArray("splitAppPackages")
        val splitApps = buildSet {
            if (splitAppsArray != null) {
                for (i in 0 until splitAppsArray.length()) {
                    val pkg = splitAppsArray.optString(i).trim()
                    if (pkg.isNotBlank()) add(pkg)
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
            junkPreset = JunkPreset.fromId(obj.optStringOrDefault("junkPreset", defaults.junkPreset.id)),
            customJc = obj.optStringOrDefault("customJc", defaults.customJc),
            customJmin = obj.optStringOrDefault("customJmin", defaults.customJmin),
            customJmax = obj.optStringOrDefault("customJmax", defaults.customJmax),
            awg3Mode = Awg3Mode.fromId(obj.optStringOrDefault("awg3Mode", defaults.awg3Mode.id)),
            customContentPadding = obj.optStringOrDefault("customContentPadding", defaults.customContentPadding),
            customRekeyAfterTime = obj.optStringOrDefault("customRekeyAfterTime", defaults.customRekeyAfterTime),
            customDisableCookies = obj.optBoolean("customDisableCookies", defaults.customDisableCookies),
            customEndpoint = obj.optStringOrDefault("customEndpoint", defaults.customEndpoint),
            quickConnectVariant = obj.optInt("quickConnectVariant", defaults.quickConnectVariant).coerceIn(1, 4),
            themeMode = AppThemeMode.fromName(obj.optStringOrDefault("themeMode", defaults.themeMode.name)),
            dynamicColor = obj.optBoolean("dynamicColor", defaults.dynamicColor),
            selectedConfigId = if (obj.has("selectedConfigId") && !obj.isNull("selectedConfigId")) {
                obj.optString("selectedConfigId").takeIf { it.isNotBlank() && it != "null" }
            } else {
                null
            },
            appSplitMode = AppSplitMode.fromId(obj.optStringOrDefault("appSplitMode", defaults.appSplitMode.id)),
            splitAppPackages = splitApps,
            provider = VpnProvider.fromId(obj.optStringOrDefault("provider", defaults.provider.id)),
            protonPort = obj.optInt("protonPort", defaults.protonPort)
                .takeIf { it in ProtonDefaults.PORTS }
                ?: ProtonDefaults.DEFAULT_PORT,
            protonVariant = obj.optInt("protonVariant", defaults.protonVariant).coerceIn(1, 4),
            autoFailoverEnabled = obj.optBoolean("autoFailoverEnabled", defaults.autoFailoverEnabled)
        )
    }

    private fun JSONObject.optStringOrDefault(key: String, default: String): String =
        if (has(key) && !isNull(key)) getString(key) else default

    companion object {
        private const val PREFS_NAME = "glwarp_prefs"
        private const val KEY_SETTINGS = "generator_settings_json"
    }
}

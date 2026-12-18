package com.glwarp.app.core

import android.content.Context
import com.glwarp.app.model.SplitTunnelSite
import org.json.JSONObject

/**
 * Provides CIDR lists for split-tunneling (`AllowedIPs`).
 */
interface SplitTunnelProvider {
    fun getExcludeLanCidrs(): String
    fun getSiteCidrs(site: SplitTunnelSite): String
}

/**
 * Reads and caches split-tunnel CIDR ranges from `assets/split_tunnel_ips.json`.
 */
class AssetSplitTunnelRepository(private val context: Context) : SplitTunnelProvider {

    private data class SplitTunnelData(
        val excludeLan: String,
        val sites: Map<String, String>
    )

    private val data: SplitTunnelData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val rawJson = context.assets.open(ASSET_FILE_NAME).bufferedReader().use { it.readText() }
        val root = JSONObject(rawJson)
        val excludeLan = root.getString("excludeLan")
        val sitesJson = root.getJSONObject("sites")
        val siteMap = buildMap {
            val keys = sitesJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, sitesJson.getString(key))
            }
        }
        SplitTunnelData(excludeLan = excludeLan, sites = siteMap)
    }

    override fun getExcludeLanCidrs(): String = data.excludeLan

    override fun getSiteCidrs(site: SplitTunnelSite): String =
        data.sites[site.id].orEmpty()

    companion object {
        private const val ASSET_FILE_NAME = "split_tunnel_ips.json"
    }
}

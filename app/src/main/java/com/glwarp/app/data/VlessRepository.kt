package com.glwarp.app.data

import android.content.Context
import com.glwarp.app.model.VlessCascadeMode
import com.glwarp.app.model.VlessNode
import com.glwarp.app.model.VlessSubscription
import com.glwarp.app.model.VlessUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class VlessRepository(context: Context) {

    private val file = File(context.applicationContext.filesDir, "vless_state_v1.json")

    @OptIn(ExperimentalCoroutinesApi::class)
    private val ioDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val ioScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    fun load(): VlessUiState {
        if (!file.isFile) return VlessUiState()
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val subsArray = root.optJSONArray("subscriptions") ?: JSONArray()
            val subs = ArrayList<VlessSubscription>(subsArray.length())
            for (i in 0 until subsArray.length()) {
                val obj = subsArray.optJSONObject(i) ?: continue
                subs.add(parseSubscription(obj))
            }
            VlessUiState(
                subscriptions = subs,
                selectedNodeId = root.optString("selectedNodeId").takeIf { it.isNotBlank() },
                cascadeMode = VlessCascadeMode.fromId(root.optString("cascadeMode")),
                warpBridgeConfigId = root.optString("warpBridgeConfigId").takeIf { it.isNotBlank() }
            )
        } catch (_: Exception) {
            VlessUiState()
        }
    }

    fun saveAsync(state: VlessUiState) {
        val snapshot = serialize(state)
        ioScope.launch {
            try {
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.writeText(snapshot, Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    file.writeText(snapshot, Charsets.UTF_8)
                    tmp.delete()
                }
            } catch (_: Exception) {
                // Ignore disk write failure to keep UI responsive
            }
        }
    }

    private fun serialize(state: VlessUiState): String {
        val root = JSONObject()
        root.put("selectedNodeId", state.selectedNodeId ?: "")
        root.put("cascadeMode", state.cascadeMode.id)
        root.put("warpBridgeConfigId", state.warpBridgeConfigId ?: "")
        val subsArr = JSONArray()
        for (sub in state.subscriptions) {
            val sObj = JSONObject()
            sObj.put("id", sub.id)
            sObj.put("name", sub.name)
            sObj.put("url", sub.url)
            sObj.put("updatedAtMillis", sub.updatedAtMillis)
            sObj.put("uploadBytes", sub.uploadBytes)
            sObj.put("downloadBytes", sub.downloadBytes)
            sObj.put("totalBytes", sub.totalBytes)
            sObj.put("expireSeconds", sub.expireSeconds)
            val nodesArr = JSONArray()
            for (node in sub.nodes) {
                val nObj = JSONObject()
                nObj.put("id", node.id)
                nObj.put("subscriptionId", node.subscriptionId)
                nObj.put("name", node.name)
                nObj.put("rawUri", node.rawUri)
                nObj.put("uuid", node.uuid)
                nObj.put("host", node.host)
                nObj.put("port", node.port)
                nObj.put("security", node.security)
                nObj.put("sni", node.sni)
                nObj.put("fingerprint", node.fingerprint)
                nObj.put("publicKey", node.publicKey)
                nObj.put("shortId", node.shortId)
                nObj.put("flow", node.flow)
                nObj.put("encryption", node.encryption)
                nObj.put("network", node.network)
                nObj.put("path", node.path)
                nObj.put("hostHeader", node.hostHeader)
                nObj.put("serviceName", node.serviceName)
                nObj.put("xhttpMode", node.xhttpMode)
                val alpnArr = JSONArray()
                node.alpn.forEach { alpnArr.put(it) }
                nObj.put("alpn", alpnArr)
                nObj.put("allowInsecure", node.allowInsecure)
                if (node.pingMs != null) nObj.put("pingMs", node.pingMs)
                nodesArr.put(nObj)
            }
            sObj.put("nodes", nodesArr)
            subsArr.put(sObj)
        }
        root.put("subscriptions", subsArr)
        return root.toString()
    }

    private fun parseSubscription(obj: JSONObject): VlessSubscription {
        val nodesArr = obj.optJSONArray("nodes") ?: JSONArray()
        val nodes = ArrayList<VlessNode>(nodesArr.length())
        for (i in 0 until nodesArr.length()) {
            val nObj = nodesArr.optJSONObject(i) ?: continue
            val alpnArr = nObj.optJSONArray("alpn") ?: JSONArray()
            val alpn = ArrayList<String>(alpnArr.length())
            for (j in 0 until alpnArr.length()) {
                val a = alpnArr.optString(j)
                if (a.isNotBlank()) alpn.add(a)
            }
            nodes.add(
                VlessNode(
                    id = nObj.optString("id"),
                    subscriptionId = nObj.optString("subscriptionId"),
                    name = nObj.optString("name"),
                    rawUri = nObj.optString("rawUri"),
                    uuid = nObj.optString("uuid"),
                    host = nObj.optString("host"),
                    port = nObj.optInt("port", 443),
                    security = nObj.optString("security", "none"),
                    sni = nObj.optString("sni"),
                    fingerprint = nObj.optString("fingerprint", "chrome"),
                    publicKey = nObj.optString("publicKey"),
                    shortId = nObj.optString("shortId"),
                    flow = nObj.optString("flow"),
                    encryption = nObj.optString("encryption", "none"),
                    network = nObj.optString("network", "tcp"),
                    path = nObj.optString("path"),
                    hostHeader = nObj.optString("hostHeader"),
                    serviceName = nObj.optString("serviceName"),
                    xhttpMode = nObj.optString("xhttpMode", "auto"),
                    alpn = alpn,
                    allowInsecure = nObj.optBoolean("allowInsecure", false),
                    pingMs = if (nObj.has("pingMs")) nObj.optInt("pingMs") else null
                )
            )
        }
        return VlessSubscription(
            id = obj.optString("id"),
            name = obj.optString("name"),
            url = obj.optString("url"),
            updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
            uploadBytes = obj.optLong("uploadBytes", 0L),
            downloadBytes = obj.optLong("downloadBytes", 0L),
            totalBytes = obj.optLong("totalBytes", 0L),
            expireSeconds = obj.optLong("expireSeconds", 0L),
            nodes = nodes
        )
    }
}

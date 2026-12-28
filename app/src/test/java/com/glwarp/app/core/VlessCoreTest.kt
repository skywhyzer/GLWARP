package com.glwarp.app.core

import com.glwarp.app.model.VlessCascadeMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class VlessCoreTest {

    private val sampleWarpConf = """
        [Interface]
        PrivateKey = IFGjQoq+BBxH6JnkMOvmdX9uP062lLLL6oZIGOLSSX4=
        Address = 172.16.0.2/32, 2606:4700:110:8a36::2/128
        DNS = 1.1.1.1
        MTU = 1280
        Jc = 3
        Jmin = 10
        Jmax = 50
        I1 = <b 0xc000000001>

        [Peer]
        PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = 162.159.192.10:1701
        PersistentKeepalive = 15
    """.trimIndent()

    @Test
    fun parsesRealityVisionAndXhttpLinks() {
        val realityUri =
            "vless://11111111-2222-3333-4444-555555555555@nl.example.com:443" +
                "?type=tcp&security=reality&pbk=AbCdEf123456&fp=chrome&sni=www.microsoft.com&sid=a1b2&flow=xtls-rprx-vision#%F0%9F%87%B3%F0%9F%87%B1%20NL%201"
        val xhttpUri =
            "vless://aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee@de.example.com:8443" +
                "?type=xhttp&mode=auto&path=%2Fapi&host=cdn.example.com&security=tls&sni=cdn.example.com&fp=firefox#DE%20XHTTP"

        val b64 = Base64.getEncoder().encodeToString("$realityUri\n$xhttpUri\nvless://0000@0.0.0.0:443#Stub".toByteArray())
        val nodes = VlessUriParser.parseSubscriptionPayload(b64, "sub-1")
        assertEquals(2, nodes.size)

        val n1 = nodes[0]
        assertEquals("nl.example.com", n1.host)
        assertEquals(443, n1.port)
        assertEquals("reality", n1.security)
        assertEquals("xtls-rprx-vision", n1.flow)
        assertEquals("AbCdEf123456", n1.publicKey)
        assertEquals("a1b2", n1.shortId)
        assertTrue(n1.name.contains("NL 1"))

        val n2 = nodes[1]
        assertEquals("xhttp", n2.network)
        assertEquals("/api", n2.path)
        assertEquals("cdn.example.com", n2.hostHeader)
        assertEquals("tls", n2.security)
    }

    @Test
    fun buildsDirectVlessConfigWithoutWarpEndpoint() {
        val node = VlessUriParser.parseVlessUri(
            "vless://11111111-2222-3333-4444-555555555555@1.2.3.4:443?type=tcp&security=reality&pbk=PUBKEY&sni=google.com&flow=xtls-rprx-vision#NL",
            "sub-1"
        )!!
        val json = JSONObject(
            VlessSingBoxConfigBuilder.buildVpnConfig(
                node = node,
                cascadeMode = VlessCascadeMode.DIRECT,
                warpConfigContent = null
            )
        )
        assertFalse(json.has("endpoints"))
        val out = json.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("vless", out.getString("type"))
        assertFalse(out.has("detour"))
        assertEquals("PUBKEY", out.getJSONObject("tls").getJSONObject("reality").getString("public_key"))
    }

    @Test
    fun buildsWarpToVlessCascadeConfigWithAmneziaObfuscation() {
        val node = VlessUriParser.parseVlessUri(
            "vless://11111111-2222-3333-4444-555555555555@vless.example.com:443?type=xhttp&mode=auto&path=/x&security=tls&sni=vless.example.com#NL",
            "sub-1"
        )!!
        val json = JSONObject(
            VlessSingBoxConfigBuilder.buildVpnConfig(
                node = node,
                cascadeMode = VlessCascadeMode.VIA_WARP,
                warpConfigContent = sampleWarpConf
            )
        )

        val endpoints = json.getJSONArray("endpoints")
        assertEquals(1, endpoints.length())
        val wg = endpoints.getJSONObject(0)
        assertEquals("wireguard", wg.getString("type"))
        assertEquals(VlessSingBoxConfigBuilder.TAG_WARP_BRIDGE, wg.getString("tag"))
        assertEquals(3, wg.getJSONObject("amnezia").getInt("jc"))
        assertEquals("<b 0xc000000001>", wg.getJSONObject("amnezia").getString("i1"))

        val vlessOut = json.getJSONArray("outbounds").getJSONObject(0)
        assertEquals(VlessSingBoxConfigBuilder.TAG_WARP_BRIDGE, vlessOut.getString("detour"))
        assertEquals("dns-warp", vlessOut.getString("domain_resolver"))
        assertEquals("xhttp", vlessOut.getJSONObject("transport").getString("type"))
    }

    @Test
    fun parsesUserInfoAndBase64Title() {
        val info = VlessUriParser.parseUserInfoHeader("upload=100; download=200; total=1000; expire=1800000000")
        assertNotNull(info)
        assertEquals(100L, info!!.uploadBytes)
        assertEquals(200L, info.downloadBytes)
        assertEquals(1000L, info.totalBytes)

        val title = VlessUriParser.decodeHeaderTitle("base64:" + Base64.getEncoder().encodeToString("GhostNode".toByteArray()))
        assertEquals("GhostNode", title)
        assertNull(VlessUriParser.parseUserInfoHeader(""))
    }

    @Test
    fun stripsFlowOnXhttpAndPreservesHostHeaderWhenPreResolved() {
        val node = VlessUriParser.parseVlessUri(
            "vless://11111111-2222-3333-4444-555555555555@app.example.com:443?type=xhttp&mode=auto&path=/seg&security=tls&sni=app.example.com&flow=xtls-rprx-vision#XHTTP",
            "sub-1"
        )!!
        val json = JSONObject(
            VlessSingBoxConfigBuilder.buildVpnConfig(
                node = node,
                cascadeMode = VlessCascadeMode.DIRECT,
                warpConfigContent = null,
                forUrlTest = false,
                resolvedHostIp = "95.128.157.216"
            )
        )
        assertEquals("mozilla", json.getJSONObject("certificate").getString("store"))
        val out = json.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("95.128.157.216", out.getString("server"))
        assertFalse(out.has("flow"))
        assertEquals("app.example.com", out.getJSONObject("tls").getString("server_name"))
        assertEquals("app.example.com", out.getJSONObject("transport").getString("host"))
    }
}

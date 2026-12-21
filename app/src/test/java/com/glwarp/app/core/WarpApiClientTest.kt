package com.glwarp.app.core

import com.glwarp.app.model.WarpKeySource
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.amnezia.awg.crypto.KeyPair
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class WarpApiClientTest {

    private fun buildClient(handler: (okhttp3.Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()

    private fun jsonResponse(
        request: okhttp3.Request,
        code: Int,
        body: String
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private fun cloudflareSuccessJson(
        peerPub: String = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
        v4: String = "172.16.0.2",
        v6: String = "2606:4700:110:8a36:df8f:3b7f:214c:1234"
    ): String = """
        {
          "config": {
            "peers": [
              {
                "public_key": "$peerPub"
              }
            ],
            "interface": {
              "addresses": {
                "v4": "$v4",
                "v6": "$v6"
              }
            }
          }
        }
    """.trimIndent()

    private fun mirrorSuccessJson(
        privKey: String = "mirror_priv_key=",
        peerPub: String = "mirror_peer_pub=",
        v4: String = "172.16.0.99",
        v6: String = "2606:4700:110::99"
    ): String = """
        {
          "privKey": "$privKey",
          "peer_pub": "$peerPub",
          "client_ipv4": "$v4",
          "client_ipv6": "$v6"
        }
    """.trimIndent()

    @Test
    fun `local Cloudflare registration succeeds with expected headers and never sends private key`() = runTest {
        val fixedKeyPair = KeyPair()
        val expectedPrivKey = fixedKeyPair.privateKey.toBase64()
        val expectedPubKey = fixedKeyPair.publicKey.toBase64()

        var capturedRequest: okhttp3.Request? = null
        var capturedBodyText: String? = null

        val client = buildClient { request ->
            capturedRequest = request
            val buffer = Buffer()
            request.body?.writeTo(buffer)
            capturedBodyText = buffer.readUtf8()
            jsonResponse(request, 200, cloudflareSuccessJson())
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test"),
            keyPairFactory = { fixedKeyPair }
        )

        val creds = apiClient.fetchWarpConfig()

        val req = requireNotNull(capturedRequest)
        assertEquals("POST", req.method)
        assertEquals("https://mock.cloudflare.test/reg", req.url.toString())
        assertEquals("okhttp/3.12.1", req.header("User-Agent"))
        assertEquals("a-6.11-2223", req.header("CF-Client-Version"))
        assertEquals("application/json", req.header("Content-Type"))
        assertEquals("application/json", req.header("Accept"))

        val rawBody = requireNotNull(capturedBodyText)
        assertFalse("Private key must never be sent in registration request", rawBody.contains(expectedPrivKey))

        val payload = JSONObject(rawBody)
        assertEquals(expectedPubKey, payload.getString("key"))
        assertEquals("", payload.getString("install_id"))
        assertEquals("", payload.getString("fcm_token"))
        assertEquals("Android", payload.getString("type"))
        assertEquals("en_US", payload.getString("locale"))
        assertTrue(
            "tos must be UTC ISO-8601 timestamp with millis",
            payload.getString("tos").matches(Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z$"))
        )

        assertEquals(WarpKeySource.LOCAL_CLOUDFLARE, creds.source)
        assertEquals(expectedPrivKey, creds.privKey)
        assertEquals("bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=", creds.peerPub)
        assertEquals("172.16.0.2", creds.clientIpv4)
        assertEquals("2606:4700:110:8a36:df8f:3b7f:214c:1234", creds.clientIpv6)
    }

    @Test
    fun `falls back to mirrors when Cloudflare returns 403 and skips failing first mirror`() = runTest {
        val visitedUrls = mutableListOf<String>()
        val client = buildClient { request ->
            val url = request.url.toString().trimEnd('/')
            visitedUrls += url
            when (url) {
                "https://mock.cloudflare.test/reg" -> jsonResponse(request, 403, """{"error":"forbidden"}""")
                "https://mirror1.test" -> jsonResponse(request, 502, "bad gateway")
                "https://mirror2.test" -> {
                    assertEquals("WARP", request.header("X-Client"))
                    jsonResponse(request, 200, mirrorSuccessJson())
                }
                else -> error("Unexpected URL: $url")
            }
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test", "https://mirror2.test")
        )

        val creds = apiClient.fetchWarpConfig()

        assertEquals(
            listOf(
                "https://mock.cloudflare.test/reg",
                "https://mirror1.test",
                "https://mirror2.test"
            ),
            visitedUrls
        )
        assertEquals(WarpKeySource.MIRROR, creds.source)
        assertEquals("mirror_priv_key=", creds.privKey)
        assertEquals("mirror_peer_pub=", creds.peerPub)
        assertEquals("172.16.0.99", creds.clientIpv4)
        assertEquals("2606:4700:110::99", creds.clientIpv6)
    }

    @Test
    fun `falls back to mirror when Cloudflare throws IOException`() = runTest {
        val progress = mutableListOf<String>()
        val client = buildClient { request ->
            when (request.url.toString().trimEnd('/')) {
                "https://mock.cloudflare.test/reg" -> throw IOException("simulated TLS reset")
                "https://mirror1.test" -> jsonResponse(request, 200, mirrorSuccessJson())
                else -> error("Unexpected URL: ${request.url}")
            }
        }
        val splitClient = buildClient { request ->
            when (request.url.toString().trimEnd('/')) {
                "https://mock.cloudflare.test/reg" -> throw IOException("split also reset")
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test"),
            tlsSplitClient = splitClient
        )

        val creds = apiClient.fetchWarpConfig(onProgress = { progress += it })
        assertEquals(WarpKeySource.MIRROR, creds.source)
        assertEquals("mirror_priv_key=", creds.privKey)
        assertTrue(progress.any { it.contains("TLS-split") })
    }

    @Test
    fun `retries Cloudflare with TLS-split client on network error and succeeds without mirrors`() = runTest {
        val progress = mutableListOf<String>()
        var primaryCalls = 0
        var splitCalls = 0
        var mirrorCalls = 0

        val client = buildClient { request ->
            when (request.url.toString().trimEnd('/')) {
                "https://mock.cloudflare.test/reg" -> {
                    primaryCalls++
                    throw IOException("connection reset by DPI")
                }
                "https://mirror1.test" -> {
                    mirrorCalls++
                    jsonResponse(request, 200, mirrorSuccessJson())
                }
                else -> error("Unexpected URL: ${request.url}")
            }
        }
        val splitClient = buildClient { request ->
            splitCalls++
            jsonResponse(request, 200, cloudflareSuccessJson())
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test"),
            tlsSplitClient = splitClient
        )

        val creds = apiClient.fetchWarpConfig(onProgress = { progress += it })
        assertEquals(WarpKeySource.LOCAL_CLOUDFLARE, creds.source)
        assertEquals(1, primaryCalls)
        assertEquals(1, splitCalls)
        assertEquals(0, mirrorCalls)
        assertTrue(progress.any { it.contains("TLS-split") })
    }

    @Test
    fun `HTTP 403 skips TLS-split retry and falls back directly to mirrors`() = runTest {
        var splitCalls = 0
        val client = buildClient { request ->
            when (request.url.toString().trimEnd('/')) {
                "https://mock.cloudflare.test/reg" -> jsonResponse(request, 403, """{"error":"forbidden"}""")
                "https://mirror1.test" -> jsonResponse(request, 200, mirrorSuccessJson())
                else -> error("Unexpected URL: ${request.url}")
            }
        }
        val splitClient = buildClient { request ->
            splitCalls++
            jsonResponse(request, 200, cloudflareSuccessJson())
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test"),
            tlsSplitClient = splitClient
        )

        val creds = apiClient.fetchWarpConfig()
        assertEquals(WarpKeySource.MIRROR, creds.source)
        assertEquals(0, splitCalls)
    }

    @Test
    fun `retries mirror request with TLS-split client on network error and succeeds`() = runTest {
        val progress = mutableListOf<String>()
        var mirror1PrimaryCalls = 0
        var mirror2PrimaryCalls = 0
        var mirrorSplitCalls = 0

        val client = buildClient { request ->
            when (request.url.toString().trimEnd('/')) {
                "https://mock.cloudflare.test/reg" -> jsonResponse(request, 403, """{"error":"forbidden"}""")
                "https://mirror1.test" -> {
                    mirror1PrimaryCalls++
                    throw IOException("mirror reset by DPI")
                }
                "https://mirror2.test" -> {
                    mirror2PrimaryCalls++
                    jsonResponse(request, 200, mirrorSuccessJson())
                }
                else -> error("Unexpected URL: ${request.url}")
            }
        }
        val splitClient = buildClient { request ->
            mirrorSplitCalls++
            assertEquals("https://mirror1.test", request.url.toString().trimEnd('/'))
            jsonResponse(request, 200, mirrorSuccessJson())
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test", "https://mirror2.test"),
            tlsSplitClient = splitClient
        )

        val creds = apiClient.fetchWarpConfig(onProgress = { progress += it })
        assertEquals(WarpKeySource.MIRROR, creds.source)
        assertEquals(1, mirror1PrimaryCalls)
        assertEquals(1, mirrorSplitCalls)
        assertEquals(0, mirror2PrimaryCalls)
        assertTrue(progress.any { it.contains("TLS-split") })
    }

    @Test
    fun `HTTP 500 or 403 on mirror skips TLS-split client and moves to next mirror`() = runTest {
        for (statusCode in listOf(500, 403)) {
            var mirror1PrimaryCalls = 0
            var mirror2PrimaryCalls = 0
            var mirrorSplitCalls = 0

            val client = buildClient { request ->
                when (request.url.toString().trimEnd('/')) {
                    "https://mock.cloudflare.test/reg" -> jsonResponse(request, 403, """{"error":"forbidden"}""")
                    "https://mirror1.test" -> {
                        mirror1PrimaryCalls++
                        jsonResponse(request, statusCode, "mirror error")
                    }
                    "https://mirror2.test" -> {
                        mirror2PrimaryCalls++
                        jsonResponse(request, 200, mirrorSuccessJson())
                    }
                    else -> error("Unexpected URL: ${request.url}")
                }
            }
            val splitClient = buildClient { request ->
                mirrorSplitCalls++
                jsonResponse(request, 200, mirrorSuccessJson())
            }

            val apiClient = WarpApiClient(
                client = client,
                cloudflareRegUrl = "https://mock.cloudflare.test/reg",
                mirrorEndpoints = listOf("https://mirror1.test", "https://mirror2.test"),
                tlsSplitClient = splitClient
            )

            val creds = apiClient.fetchWarpConfig()
            assertEquals(WarpKeySource.MIRROR, creds.source)
            assertEquals(1, mirror1PrimaryCalls)
            assertEquals(0, mirrorSplitCalls)
            assertEquals(1, mirror2PrimaryCalls)
        }
    }

    @Test
    fun `falls back from mirror 1 to mirror 2 when both primary and TLS-split fail with IOException`() = runTest {
        val logs = mutableListOf<Pair<String, String?>>()
        var mirror1PrimaryCalls = 0
        var mirror1SplitCalls = 0
        var mirror2PrimaryCalls = 0

        val client = buildClient { request ->
            when (request.url.toString().trimEnd('/')) {
                "https://mock.cloudflare.test/reg" -> jsonResponse(request, 403, """{"error":"forbidden"}""")
                "https://mirror1.test" -> {
                    mirror1PrimaryCalls++
                    throw IOException("mirror1 reset")
                }
                "https://mirror2.test" -> {
                    mirror2PrimaryCalls++
                    jsonResponse(request, 200, mirrorSuccessJson())
                }
                else -> error("Unexpected URL: ${request.url}")
            }
        }
        val splitClient = buildClient { request ->
            mirror1SplitCalls++
            throw IOException("mirror1 split reset")
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test", "https://mirror2.test"),
            tlsSplitClient = splitClient,
            onLog = { title, detail -> logs += title to detail }
        )

        val creds = apiClient.fetchWarpConfig()
        assertEquals(WarpKeySource.MIRROR, creds.source)
        assertEquals(1, mirror1PrimaryCalls)
        assertEquals(1, mirror1SplitCalls)
        assertEquals(1, mirror2PrimaryCalls)
        assertTrue(logs.any { (it.second ?: "").contains("mirror1 reset") && (it.second ?: "").contains("mirror1 split reset") })
    }

    @Test
    fun `default mirror list excludes dead warp-sub and prioritizes fastest live mirrors`() {
        assertFalse(WarpApiClient.WARP_ENDPOINTS.any { it.contains("warp-sub.warp-api.cfd") })
        assertEquals(
            listOf(
                "https://warp-vercel-murex.warp-api.cfd",
                "https://warp-netlify.warp-api.cfd",
                "https://warp-vercel-chi.warp-api.cfd",
                "https://warp-workers.warp-api.cfd"
            ),
            WarpApiClient.WARP_ENDPOINTS
        )
        assertEquals(4L, WarpApiClient.DIRECT_CF_TIMEOUT_SECONDS)
    }

    @Test
    fun `malformed Cloudflare JSON response triggers fallback to mirrors`() = runTest {
        val visitedUrls = mutableListOf<String>()
        val client = buildClient { request ->
            val url = request.url.toString().trimEnd('/')
            visitedUrls += url
            when (url) {
                "https://mock.cloudflare.test/reg" -> jsonResponse(request, 200, """{"config": {"peers": []}}""")
                "https://mirror1.test" -> jsonResponse(request, 200, mirrorSuccessJson())
                else -> error("Unexpected URL: $url")
            }
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test")
        )

        val creds = apiClient.fetchWarpConfig()

        assertEquals(listOf("https://mock.cloudflare.test/reg", "https://mirror1.test"), visitedUrls)
        assertEquals(WarpKeySource.MIRROR, creds.source)
    }

    @Test
    fun `cache behavior respects hasCachedKeys cachedKeySource forceRefresh and clearCache`() = runTest {
        var callCount = 0
        var failCloudflare = false

        val client = buildClient { request ->
            callCount++
            when (request.url.toString().trimEnd('/')) {
                "https://mock.cloudflare.test/reg" -> {
                    if (failCloudflare) {
                        jsonResponse(request, 500, "cf down")
                    } else {
                        jsonResponse(request, 200, cloudflareSuccessJson())
                    }
                }
                "https://mirror1.test" -> jsonResponse(request, 200, mirrorSuccessJson())
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test")
        )

        assertFalse(apiClient.hasCachedKeys())
        assertNull(apiClient.cachedKeySource())

        val first = apiClient.fetchWarpConfig()
        assertTrue(apiClient.hasCachedKeys())
        assertEquals(WarpKeySource.LOCAL_CLOUDFLARE, apiClient.cachedKeySource())
        assertEquals(WarpKeySource.LOCAL_CLOUDFLARE, first.source)
        assertEquals(1, callCount)

        // Subsequent call uses cache without network traffic
        val second = apiClient.fetchWarpConfig()
        assertEquals(first, second)
        assertEquals(1, callCount)

        // forceRefresh bypasses cache and updates cachedKeySource when fallback happens
        failCloudflare = true
        val refreshed = apiClient.fetchWarpConfig(forceRefresh = true)
        assertEquals(WarpKeySource.MIRROR, refreshed.source)
        assertEquals(WarpKeySource.MIRROR, apiClient.cachedKeySource())
        assertEquals(3, callCount)

        apiClient.clearCache()
        assertFalse(apiClient.hasCachedKeys())
        assertNull(apiClient.cachedKeySource())
    }

    @Test
    fun `total failure when Cloudflare and all mirrors fail reports both errors`() = runTest {
        val client = buildClient { request ->
            when (request.url.toString().trimEnd('/')) {
                "https://mock.cloudflare.test/reg" -> jsonResponse(request, 503, "cf unavailable")
                "https://mirror1.test" -> throw IOException("mirror1 timeout")
                "https://mirror2.test" -> jsonResponse(request, 500, "mirror2 error")
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val apiClient = WarpApiClient(
            client = client,
            cloudflareRegUrl = "https://mock.cloudflare.test/reg",
            mirrorEndpoints = listOf("https://mirror1.test", "https://mirror2.test")
        )

        try {
            apiClient.fetchWarpConfig()
            fail("Expected IOException when Cloudflare and all mirrors fail")
        } catch (e: IOException) {
            val msg = e.message.orEmpty()
            assertTrue("Error message should mention Cloudflare error: $msg", msg.contains("HTTP 503"))
            assertTrue("Error message should mention mirror1 error: $msg", msg.contains("mirror1 timeout"))
            assertTrue("Error message should mention mirror2 error: $msg", msg.contains("HTTP 500"))
        }
    }
}

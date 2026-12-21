package com.glwarp.app.core

import com.glwarp.app.model.GitHubReleaseAsset
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

class GitHubUpdateClientTest {

    private fun buildClient(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()

    private fun jsonResponse(
        request: Request,
        code: Int,
        body: String
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private fun releaseJson(
        tag: String = "v1.2.0",
        name: String = "GLWARP 1.2.0",
        body: String = "Что нового",
        prerelease: Boolean = false,
        draft: Boolean = false,
        htmlUrl: String = "https://github.com/skywhyzer/GLWARP/releases/tag/$tag",
        apkUrl: String = "https://github.com/skywhyzer/GLWARP/releases/download/$tag/glwarp.apk",
        digest: String = "sha256:deadbeef"
    ): String = """
        {
          "tag_name": "$tag",
          "name": "$name",
          "body": "$body",
          "html_url": "$htmlUrl",
          "published_at": "2026-12-19T10:00:00Z",
          "prerelease": $prerelease,
          "draft": $draft,
          "assets": [
            {
              "name": "glwarp.apk",
              "browser_download_url": "$apkUrl",
              "size": 123456,
              "digest": "$digest"
            }
          ]
        }
    """.trimIndent()

    private fun client(
        currentVersion: String = "1.0.0",
        handler: (Request) -> Response
    ): GitHubUpdateClient = GitHubUpdateClient(
        client = buildClient(handler),
        currentVersionName = currentVersion,
        apiBaseUrl = "https://api.test"
    )

    @Test
    fun `newer release is parsed and apk asset becomes download url`() = runTest {
        var capturedRequest: Request? = null
        val updateClient = client { request ->
            capturedRequest = request
            assertEquals("/repos/skywhyzer/GLWARP/releases", request.url.encodedPath)
            assertEquals("per_page=10", request.url.query)
            assertEquals("application/vnd.github+json", request.header("Accept"))
            assertEquals("2022-11-28", request.header("X-GitHub-Api-Version"))
            assertEquals("GLWARP/1.0.0", request.header("User-Agent"))
            jsonResponse(request, 200, "[${releaseJson()}]")
        }

        val result = updateClient.checkForUpdates()

        assertTrue(capturedRequest != null)
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals("1.0.0", available.currentVersion)
        assertEquals("v1.2.0", available.release.tagName)
        assertEquals("1.2.0", available.release.version)
        assertEquals("GLWARP 1.2.0", available.release.title)
        assertEquals("Что нового", available.release.notes)
        assertEquals(
            "https://github.com/skywhyzer/GLWARP/releases/download/v1.2.0/glwarp.apk",
            available.release.downloadUrl
        )
        assertEquals(
            "https://github.com/skywhyzer/GLWARP/releases/tag/v1.2.0",
            available.release.htmlUrl
        )
        assertEquals(1, available.release.assets.size)
        assertEquals("sha256:deadbeef", available.release.assets.first().digest)
        assertFalse(available.release.fromTagFallback)
    }

    @Test
    fun `same version is reported up to date with release url`() = runTest {
        val updateClient = client(currentVersion = "1.2.0") { request ->
            jsonResponse(request, 200, "[${releaseJson()}]")
        }

        val result = updateClient.checkForUpdates()

        assertTrue(result is UpdateCheckResult.UpToDate)
        val upToDate = result as UpdateCheckResult.UpToDate
        assertEquals("1.2.0", upToDate.currentVersion)
        assertEquals("1.2.0", upToDate.latestVersion)
        assertEquals("https://github.com/skywhyzer/GLWARP/releases/tag/v1.2.0", upToDate.releaseUrl)
    }

    @Test
    fun `draft and prerelease entries are skipped when stable release exists`() = runTest {
        val json = """
            [
              ${releaseJson(tag = "v2.0.0-beta", prerelease = true)},
              ${releaseJson(tag = "v1.9.0", draft = true)},
              ${releaseJson(tag = "v1.5.0", name = "Stable")}
            ]
        """.trimIndent()
        val updateClient = client { request -> jsonResponse(request, 200, json) }

        val result = updateClient.checkForUpdates() as UpdateCheckResult.UpdateAvailable

        assertEquals("v1.5.0", result.release.tagName)
        assertEquals("1.5.0", result.release.version)
        assertFalse(result.release.isPrerelease)
    }

    @Test
    fun `empty releases fall back to latest repository tag`() = runTest {
        val updateClient = client { request ->
            when (request.url.encodedPath) {
                "/repos/skywhyzer/GLWARP/releases" -> jsonResponse(request, 200, "[]")
                "/repos/skywhyzer/GLWARP/tags" -> jsonResponse(
                    request,
                    200,
                    """[{"name":"v1.3.0"}]"""
                )
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val result = updateClient.checkForUpdates()

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals("v1.3.0", available.release.tagName)
        assertEquals("1.3.0", available.release.version)
        assertTrue(available.release.fromTagFallback)
        assertEquals(
            "https://github.com/skywhyzer/GLWARP/releases",
            available.release.downloadUrl
        )
    }

    @Test
    fun `no releases and no tags reports up to date without latest version`() = runTest {
        val updateClient = client { request ->
            when (request.url.encodedPath) {
                "/repos/skywhyzer/GLWARP/releases" -> jsonResponse(request, 200, "[]")
                "/repos/skywhyzer/GLWARP/tags" -> jsonResponse(request, 200, "[]")
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val result = updateClient.checkForUpdates() as UpdateCheckResult.UpToDate

        assertEquals("1.0.0", result.currentVersion)
        assertNull(result.latestVersion)
        assertEquals("https://github.com/skywhyzer/GLWARP/releases", result.releaseUrl)
    }

    @Test
    fun `downloadApk streams file, reports progress and verifies sha256 digest`() = runTest {
        val payload = "fake-glwarp-apk-bytes".toByteArray()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }
        val tempDir = Files.createTempDirectory("glwarp-update-download").toFile()
        val targetFile = File(tempDir, "update.apk")
        val progress = mutableListOf<Pair<Long, Long>>()
        val updateClient = client { request ->
            assertEquals("/skywhyzer/GLWARP/download/glwarp.apk", request.url.encodedPath)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                .build()
        }

        try {
            val result = updateClient.downloadApk(
                asset = GitHubReleaseAsset(
                    name = "GLWARP v0.0.1.apk",
                    downloadUrl = "https://api.test/skywhyzer/GLWARP/download/glwarp.apk",
                    sizeBytes = payload.size.toLong(),
                    digest = "sha256:$digest"
                ),
                targetFile = targetFile,
                onProgress = { downloaded, total -> progress += downloaded to total }
            )

            assertEquals(targetFile, result)
            assertArrayEquals(payload, targetFile.readBytes())
            assertFalse(File(tempDir, "${targetFile.name}.part").exists())
            assertEquals(payload.size.toLong() to payload.size.toLong(), progress.last())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `downloadApk rejects mismatched digest and deletes partial file`() = runTest {
        val payload = "fake-glwarp-apk-bytes".toByteArray()
        val tempDir = Files.createTempDirectory("glwarp-update-digest").toFile()
        val targetFile = File(tempDir, "update.apk")
        val updateClient = client { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                .build()
        }

        try {
            val error = runCatching {
                updateClient.downloadApk(
                    asset = GitHubReleaseAsset(
                        name = "GLWARP v0.0.1.apk",
                        downloadUrl = "https://api.test/skywhyzer/GLWARP/download/glwarp.apk",
                        sizeBytes = payload.size.toLong(),
                        digest = "sha256:0000000000000000000000000000000000000000000000000000000000000000"
                    ),
                    targetFile = targetFile
                )
            }.exceptionOrNull()

            assertTrue(error is IOException)
            assertEquals("Контрольная сумма обновления не совпала", error?.message)
            assertFalse(targetFile.exists())
            assertFalse(File(tempDir, "${targetFile.name}.part").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `rate limit response produces readable russian error`() = runTest {
        val updateClient = client { request ->
            jsonResponse(request, 403, """{"message":"API rate limit exceeded"}""")
        }

        val error = runCatching { updateClient.checkForUpdates() }.exceptionOrNull()

        assertTrue(error is IOException)
        assertEquals(
            "GitHub ограничил частоту запросов. Попробуйте позже.",
            error?.message
        )
    }

    @Test
    fun `checkForUpdates falls back to tlsSplitClient on network IOException`() = runTest {
        var primaryCalls = 0
        var splitCalls = 0
        val updateClient = GitHubUpdateClient(
            client = buildClient {
                primaryCalls++
                throw IOException("simulated reset")
            },
            currentVersionName = "1.0.0",
            apiBaseUrl = "https://api.test",
            tlsSplitClient = buildClient { request ->
                splitCalls++
                jsonResponse(request, 200, "[${releaseJson()}]")
            }
        )

        val result = updateClient.checkForUpdates()

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals(1, primaryCalls)
        assertEquals(1, splitCalls)
    }

    @Test
    fun `checkForUpdates HTTP 404 does not call tlsSplitClient`() = runTest {
        var splitCalls = 0
        val updateClient = GitHubUpdateClient(
            client = buildClient { request ->
                jsonResponse(request, 404, """{"message":"Not Found"}""")
            },
            currentVersionName = "1.0.0",
            apiBaseUrl = "https://api.test",
            tlsSplitClient = buildClient { request ->
                splitCalls++
                jsonResponse(request, 200, "[${releaseJson()}]")
            }
        )

        val error = runCatching { updateClient.checkForUpdates() }.exceptionOrNull()

        assertTrue(error is IOException)
        assertEquals(0, splitCalls)
    }

    @Test
    fun `downloadApk falls back to tlsSplitDownloadClient on network IOException and verifies sha256`() = runTest {
        val payload = "split-download-apk-bytes".toByteArray()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }
        val tempDir = Files.createTempDirectory("glwarp-update-split-dl").toFile()
        val targetFile = File(tempDir, "update.apk")
        var primaryCalls = 0
        var splitCalls = 0

        val updateClient = GitHubUpdateClient(
            client = buildClient { error("unused") },
            currentVersionName = "1.0.0",
            apiBaseUrl = "https://api.test",
            downloadClient = buildClient {
                primaryCalls++
                throw IOException("download reset by DPI")
            },
            tlsSplitDownloadClient = buildClient { request ->
                splitCalls++
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
        )

        try {
            val result = updateClient.downloadApk(
                asset = GitHubReleaseAsset(
                    name = "GLWARP.apk",
                    downloadUrl = "https://api.test/download/glwarp.apk",
                    sizeBytes = payload.size.toLong(),
                    digest = "sha256:$digest"
                ),
                targetFile = targetFile
            )

            assertEquals(targetFile, result)
            assertArrayEquals(payload, targetFile.readBytes())
            assertEquals(1, primaryCalls)
            assertEquals(1, splitCalls)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `downloadApk does not call tlsSplitDownloadClient on HTTP 404 or mismatched sha256`() = runTest {
        val payload = "bad-digest-bytes".toByteArray()
        val tempDir = Files.createTempDirectory("glwarp-update-no-split-dl").toFile()
        val targetFile = File(tempDir, "update.apk")

        try {
            // Case 1: HTTP 404
            var splitCalls404 = 0
            val client404 = GitHubUpdateClient(
                client = buildClient { error("unused") },
                currentVersionName = "1.0.0",
                apiBaseUrl = "https://api.test",
                downloadClient = buildClient { request ->
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("missing".toResponseBody("text/plain".toMediaType()))
                        .build()
                },
                tlsSplitDownloadClient = buildClient { request ->
                    splitCalls404++
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                        .build()
                }
            )

            val err404 = runCatching {
                client404.downloadApk(
                    asset = GitHubReleaseAsset(
                        name = "GLWARP.apk",
                        downloadUrl = "https://api.test/download/glwarp.apk",
                        sizeBytes = payload.size.toLong()
                    ),
                    targetFile = targetFile
                )
            }.exceptionOrNull()
            assertTrue(err404 is IOException)
            assertEquals(0, splitCalls404)

            // Case 2: SHA-256 mismatch
            var splitCallsDigest = 0
            val clientDigest = GitHubUpdateClient(
                client = buildClient { error("unused") },
                currentVersionName = "1.0.0",
                apiBaseUrl = "https://api.test",
                downloadClient = buildClient { request ->
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                        .build()
                },
                tlsSplitDownloadClient = buildClient { request ->
                    splitCallsDigest++
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                        .build()
                }
            )

            val errDigest = runCatching {
                clientDigest.downloadApk(
                    asset = GitHubReleaseAsset(
                        name = "GLWARP.apk",
                        downloadUrl = "https://api.test/download/glwarp.apk",
                        sizeBytes = payload.size.toLong(),
                        digest = "sha256:0000000000000000000000000000000000000000000000000000000000000000"
                    ),
                    targetFile = targetFile
                )
            }.exceptionOrNull()
            assertTrue(errDigest is IOException)
            assertEquals("Контрольная сумма обновления не совпала", errDigest?.message)
            assertEquals(0, splitCallsDigest)
            assertFalse(targetFile.exists())
            assertFalse(File(tempDir, "${targetFile.name}.part").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

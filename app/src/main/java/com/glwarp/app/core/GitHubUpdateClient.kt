package com.glwarp.app.core

import com.glwarp.app.model.AppVersionComparator
import com.glwarp.app.model.GitHubRelease
import com.glwarp.app.model.GitHubReleaseAsset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface UpdateCheckResult {
    data class UpdateAvailable(
        val release: GitHubRelease,
        val currentVersion: String
    ) : UpdateCheckResult

    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String?,
        val releaseUrl: String?
    ) : UpdateCheckResult
}

/**
 * Checks the public GitHub Releases API (`skywhyzer/GLWARP`) for a newer version.
 * Falls back to repository tags when no GitHub Release has been published yet.
 */
class GitHubUpdateClient(
    private val client: OkHttpClient = defaultClient(),
    private val owner: String = DEFAULT_OWNER,
    private val repo: String = DEFAULT_REPO,
    private val currentVersionName: String = DEFAULT_CURRENT_VERSION,
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val downloadClient: OkHttpClient = defaultDownloadClient(client),
    private val tlsSplitClient: OkHttpClient = defaultTlsSplitClient(client),
    private val tlsSplitDownloadClient: OkHttpClient = defaultTlsSplitClient(downloadClient)
) {

    private class HttpStatusException(val code: Int, message: String) : IOException(message)
    private class IntegrityException(message: String) : IOException(message)

    suspend fun downloadApk(
        asset: GitHubReleaseAsset,
        targetFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(ioDispatcher) {
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val partFile = File(parent, "${targetFile.name}.part")
        if (partFile.exists()) partFile.delete()
        val request = Request.Builder()
            .url(asset.downloadUrl)
            .header("User-Agent", "GLWARP/$currentVersionName")
            .header("Accept", "application/octet-stream")
            .get()
            .build()
        try {
            try {
                downloadApkWithClient(downloadClient, request, partFile, targetFile, asset, onProgress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                throw e
            } catch (e: IntegrityException) {
                throw e
            } catch (_: IOException) {
                if (partFile.exists()) partFile.delete()
                runCatching { downloadClient.connectionPool.evictAll() }
                downloadApkWithClient(tlsSplitDownloadClient, request, partFile, targetFile, asset, onProgress)
            }
        } catch (e: Exception) {
            partFile.delete()
            throw e
        }
        targetFile
    }

    private suspend fun downloadApkWithClient(
        httpClient: OkHttpClient,
        request: Request,
        partFile: File,
        targetFile: File,
        asset: GitHubReleaseAsset,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code, "Не удалось скачать APK (HTTP ${response.code})")
            }
            val body = response.body ?: throw IOException("Пустой ответ при загрузке APK")
            val totalBytes = body.contentLength().takeIf { it > 0L } ?: asset.sizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var downloadedBytes = 0L
            body.byteStream().use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloadedBytes += read
                        onProgress(downloadedBytes, totalBytes)
                    }
                }
            }
            val expectedDigest = asset.digest
                .removePrefix("sha256:")
                .removePrefix("SHA256:")
                .trim()
            if (expectedDigest.isNotBlank()) {
                val actualDigest = digest.digest().joinToString("") { byte ->
                    "%02x".format(byte)
                }
                if (!actualDigest.equals(expectedDigest, ignoreCase = true)) {
                    throw IntegrityException("Контрольная сумма обновления не совпала")
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
        }
    }

    suspend fun checkForUpdates(): UpdateCheckResult = withContext(ioDispatcher) {
        val releases = fetchReleases()
        val release = selectRelease(releases)
        if (release != null) {
            val latestVersion = release.version.ifBlank {
                AppVersionComparator.normalize(release.tagName)
            }
            return@withContext if (AppVersionComparator.isNewerVersion(latestVersion, currentVersionName)) {
                UpdateCheckResult.UpdateAvailable(
                    release = release,
                    currentVersion = currentVersionName
                )
            } else {
                UpdateCheckResult.UpToDate(
                    currentVersion = currentVersionName,
                    latestVersion = latestVersion,
                    releaseUrl = release.htmlUrl
                )
            }
        }

        val latestTag = fetchLatestTag()
        if (latestTag != null) {
            val latestVersion = AppVersionComparator.normalize(latestTag)
            val releasesUrl = releasesPageUrl()
            val fallbackRelease = GitHubRelease(
                tagName = latestTag,
                version = latestVersion,
                title = latestTag,
                notes = "",
                htmlUrl = releasesUrl,
                downloadUrl = releasesUrl,
                fromTagFallback = true
            )
            return@withContext if (AppVersionComparator.isNewerVersion(latestVersion, currentVersionName)) {
                UpdateCheckResult.UpdateAvailable(
                    release = fallbackRelease,
                    currentVersion = currentVersionName
                )
            } else {
                UpdateCheckResult.UpToDate(
                    currentVersion = currentVersionName,
                    latestVersion = latestVersion,
                    releaseUrl = releasesUrl
                )
            }
        }

        UpdateCheckResult.UpToDate(
            currentVersion = currentVersionName,
            latestVersion = null,
            releaseUrl = releasesPageUrl()
        )
    }

    private fun fetchReleases(): List<JSONObject> {
        val url = "$apiBaseUrl/repos/$owner/$repo/releases?per_page=10"
        val body = executeGet(url)
        val array = try {
            JSONArray(body)
        } catch (e: Exception) {
            throw IOException("Некорректный ответ GitHub со списком релизов", e)
        }
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let(::add)
            }
        }
    }

    private fun selectRelease(releases: List<JSONObject>): GitHubRelease? {
        val parsed = releases
            .filterNot { it.optBoolean("draft", false) }
            .mapNotNull(::parseRelease)
        return parsed.firstOrNull { !it.isPrerelease } ?: parsed.firstOrNull()
    }

    private fun parseRelease(obj: JSONObject): GitHubRelease? {
        val tagName = obj.optTrimmedString("tag_name").ifBlank {
            obj.optTrimmedString("name")
        }
        if (tagName.isBlank()) return null

        val assets = parseAssets(obj.optJSONArray("assets"))
        val apkAsset = assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
        val htmlUrl = obj.optTrimmedString("html_url").ifBlank { releasesPageUrl() }
        val title = obj.optTrimmedString("name").ifBlank { tagName }
        val notes = obj.optTrimmedString("body")
        val publishedAt = obj.optTrimmedString("published_at").ifBlank {
            obj.optTrimmedString("created_at")
        }

        return GitHubRelease(
            tagName = tagName,
            version = AppVersionComparator.normalize(tagName),
            title = title,
            notes = notes,
            htmlUrl = htmlUrl,
            downloadUrl = apkAsset?.downloadUrl ?: htmlUrl,
            publishedAt = publishedAt,
            isPrerelease = obj.optBoolean("prerelease", false),
            assets = assets
        )
    }

    private fun parseAssets(array: JSONArray?): List<GitHubReleaseAsset> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val name = item.optTrimmedString("name")
                val url = item.optTrimmedString("browser_download_url")
                if (name.isNotBlank() && url.isNotBlank()) {
                    add(
                        GitHubReleaseAsset(
                            name = name,
                            downloadUrl = url,
                            sizeBytes = item.optLong("size", 0L),
                            digest = item.optTrimmedString("digest")
                        )
                    )
                }
            }
        }
    }

    private fun fetchLatestTag(): String? {
        val url = "$apiBaseUrl/repos/$owner/$repo/tags?per_page=1"
        val body = runCatching { executeGet(url) }.getOrNull() ?: return null
        val array = runCatching { JSONArray(body) }.getOrNull() ?: return null
        val first = array.optJSONObject(0) ?: return null
        return first.optTrimmedString("name").ifBlank { null }
    }

    private fun executeGet(url: String): String = try {
        executeGetWithClient(client, url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpStatusException) {
        throw e
    } catch (_: IOException) {
        runCatching { client.connectionPool.evictAll() }
        executeGetWithClient(tlsSplitClient, url)
    }

    private fun executeGetWithClient(httpClient: OkHttpClient, url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "GLWARP/$currentVersionName")
            .header("Cache-Control", "no-cache")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code, httpErrorMessage(response.code))
            }
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) {
                throw IOException("Пустой ответ GitHub")
            }
            return body
        }
    }

    private fun httpErrorMessage(code: Int): String = when (code) {
        403, 429 -> "GitHub ограничил частоту запросов. Попробуйте позже."
        404 -> "Релизы GLWARP на GitHub не найдены (HTTP 404)."
        else -> "GitHub вернул ошибку HTTP $code"
    }

    private fun releasesPageUrl(): String = "https://github.com/$owner/$repo/releases"

    private fun JSONObject.optTrimmedString(key: String): String =
        if (has(key) && !isNull(key)) optString(key).trim() else ""

    companion object {
        const val DEFAULT_OWNER = "skywhyzer"
        const val DEFAULT_REPO = "GLWARP"
        const val DEFAULT_CURRENT_VERSION = "0.0.1"
        const val DEFAULT_API_BASE_URL = "https://api.github.com"

        val RELEASES_PAGE_URL = "https://github.com/$DEFAULT_OWNER/$DEFAULT_REPO/releases"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(ResilientDns())
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        fun defaultDownloadClient(base: OkHttpClient = defaultClient()): OkHttpClient =
            base.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(true)
                .build()

        fun defaultTlsSplitClient(base: OkHttpClient): OkHttpClient {
            val builder = base.newBuilder()
                .socketFactory(TlsSplitSocketFactory())
            val baseDns = base.dns
            if (baseDns is ResilientDns) {
                builder.dns(baseDns.asDohPreferred())
            }
            return builder.build()
        }
    }
}

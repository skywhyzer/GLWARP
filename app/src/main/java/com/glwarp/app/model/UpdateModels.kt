package com.glwarp.app.model

data class GitHubReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long = 0L,
    val digest: String = ""
)

data class GitHubRelease(
    val tagName: String,
    val version: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val downloadUrl: String,
    val publishedAt: String = "",
    val isPrerelease: Boolean = false,
    val assets: List<GitHubReleaseAsset> = emptyList(),
    val fromTagFallback: Boolean = false
)

sealed interface UpdateInstallState {
    data object Idle : UpdateInstallState
    data class Downloading(
        val version: String,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateInstallState {
        val progress: Float?
            get() = totalBytes.takeIf { it > 0L }?.let { total ->
                (downloadedBytes.toFloat() / total).coerceIn(0f, 1f)
            }
    }
    data class WaitingForPermission(val version: String) : UpdateInstallState
    data class ReadyToInstall(val version: String) : UpdateInstallState
    data class Error(val message: String) : UpdateInstallState
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String? = null,
        val releaseUrl: String? = null
    ) : UpdateCheckState
    data class UpdateAvailable(
        val release: GitHubRelease,
        val currentVersion: String
    ) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

/**
 * Compares app/release versions without external dependencies. Tags like `v1.2.3`,
 * `1.2.3-beta` and `release-1.2` are supported; build metadata (`+...`) is ignored.
 */
object AppVersionComparator {

    private val versionToken = Regex("""\d+(?:\.\d+)*""")

    fun normalize(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    fun isNewerVersion(candidate: String, current: String): Boolean =
        compare(candidate, current) > 0

    fun compare(a: String, b: String): Int {
        val parsedA = parse(a) ?: return -1
        val parsedB = parse(b) ?: return 1
        val maxParts = maxOf(parsedA.core.size, parsedB.core.size)
        for (i in 0 until maxParts) {
            val partA = parsedA.core.getOrElse(i) { 0L }
            val partB = parsedB.core.getOrElse(i) { 0L }
            if (partA != partB) return partA.compareTo(partB)
        }
        return when {
            parsedA.prerelease == null && parsedB.prerelease == null -> 0
            parsedA.prerelease == null -> 1
            parsedB.prerelease == null -> -1
            else -> parsedA.prerelease.compareTo(parsedB.prerelease)
        }
    }

    private data class ParsedVersion(
        val core: List<Long>,
        val prerelease: String?
    )

    private fun parse(raw: String): ParsedVersion? {
        val text = normalize(raw)
        val match = versionToken.find(text) ?: return null
        val core = match.value.split('.').map { part -> part.toLongOrNull() ?: 0L }
        val suffix = text.substring(match.range.last + 1)
        // SemVer build metadata after '+' does not affect precedence.
        val prerelease = suffix
            .substringBefore('+')
            .trimStart('-', '.', '_')
            .takeIf { it.isNotBlank() }
        return ParsedVersion(core, prerelease)
    }
}

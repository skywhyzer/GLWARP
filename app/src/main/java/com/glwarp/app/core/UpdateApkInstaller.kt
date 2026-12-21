package com.glwarp.app.core

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Validates a downloaded update APK (package, version code, signing certificate) and hands it
 * to the system package installer. Installing still requires user confirmation and the
 * "Install unknown apps" permission on Android 8+; Android does not allow silent self-update.
 */
object UpdateApkInstaller {

    const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    fun canRequestPackageInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun validateApk(context: Context, apkFile: File): Result<Unit> = runCatching {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            throw IOException("Файл обновления не найден или повреждён")
        }
        val pm = context.packageManager
        val flags = signingFlags()
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: throw IOException("Не удалось прочитать APK обновления")
        if (archiveInfo.packageName != context.packageName) {
            throw IOException("APK относится к другому приложению")
        }
        val currentInfo = try {
            pm.getPackageInfo(context.packageName, flags)
        } catch (e: PackageManager.NameNotFoundException) {
            throw IOException("Не удалось определить установленную версию", e)
        }
        val newVersionCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        val currentVersionCode = PackageInfoCompat.getLongVersionCode(currentInfo)
        if (newVersionCode <= currentVersionCode) {
            throw IOException(
                "Версия в APK не новее установленной (${archiveInfo.versionName ?: "?"})"
            )
        }
        val newSigners = signerDigests(archiveInfo)
        val currentSigners = signerDigests(currentInfo)
        if (newSigners.isEmpty() || currentSigners.isEmpty() || newSigners != currentSigners) {
            throw IOException(
                "APK подписан другим ключом. Удалите старую версию GLWARP и установите новую вручную, затем обновления будут ставиться автоматически."
            )
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Result<Unit> = runCatching {
        if (!apkFile.isFile) {
            throw IOException("APK обновления не найден")
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        // Best-effort grant for AOSP and Google system package installers.
        listOf(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller"
        ).forEach { installerPackage ->
            runCatching {
                context.grantUriPermission(
                    installerPackage,
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            clipData = ClipData.newRawUri(apkFile.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return signatures.orEmpty().map { signature ->
            val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
            digest.joinToString("") { byte -> "%02x".format(byte) }
        }.toSet()
    }
}

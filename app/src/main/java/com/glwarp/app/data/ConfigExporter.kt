package com.glwarp.app.data

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.glwarp.app.model.GeneratedConfig
import java.io.File
import java.io.IOException

/**
 * Handles clipboard copy, Downloads export, and system share sheet actions for [GeneratedConfig].
 */
object ConfigExporter {

    private const val DOWNLOADS_SUBDIR = "GLWARP"
    private const val SHARE_CACHE_DIR = "configs"

    fun copyText(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
    }

    fun copyToClipboard(context: Context, config: GeneratedConfig) {
        copyText(context, config.fileName, config.content)
    }

    fun saveToDownloads(context: Context, config: GeneratedConfig): Result<String> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, config.fileName)
                put(MediaStore.Downloads.MIME_TYPE, config.target.format.mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOADS_SUBDIR"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Не удалось создать файл в Загрузках")
            try {
                resolver.openOutputStream(uri)?.use { stream ->
                    stream.write(config.content.toByteArray(Charsets.UTF_8))
                } ?: throw IOException("Не удалось открыть поток для записи")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, DOWNLOADS_SUBDIR)
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw IOException("Не удалось создать каталог ${targetDir.absolutePath}")
            }
            val outFile = File(targetDir, config.fileName)
            outFile.writeText(config.content, Charsets.UTF_8)
        }
        "Загрузки/$DOWNLOADS_SUBDIR/${config.fileName}"
    }

    fun prepareShareIntent(context: Context, config: GeneratedConfig): Result<Intent> = runCatching {
        val shareDir = File(context.cacheDir, SHARE_CACHE_DIR).apply { mkdirs() }
        val file = File(shareDir, config.fileName)
        file.writeText(config.content, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = config.target.format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, config.fileName)
            clipData = ClipData.newRawUri(config.fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(sendIntent, config.fileName).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun shareConfigFile(context: Context, config: GeneratedConfig): Result<Unit> =
        prepareShareIntent(context, config).mapCatching { context.startActivity(it) }
}

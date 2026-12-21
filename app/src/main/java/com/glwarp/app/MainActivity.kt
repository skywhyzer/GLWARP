package com.glwarp.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glwarp.app.data.ConfigExporter
import com.glwarp.app.ui.GlwarpApp
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.viewmodel.GlwarpViewModel
import com.glwarp.app.vpn.GlwarpTileService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

class MainActivity : ComponentActivity() {

    private var requestedNotificationPermission = false

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val vm = ViewModelProvider(
            this,
            GlwarpViewModel.Factory(application)
        )[GlwarpViewModel::class.java]
        vm.onVpnPermissionResult(result.resultCode == Activity.RESULT_OK)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // VPN connection proceeds regardless of notification permission outcome.
    }

    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        val vm = ViewModelProvider(
            this,
            GlwarpViewModel.Factory(application)
        )[GlwarpViewModel::class.java]
        vm.onInstallPermissionResult()
    }

    private val importConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val vm = ViewModelProvider(
            this,
            GlwarpViewModel.Factory(application)
        )[GlwarpViewModel::class.java]

        lifecycleScope.launch(Dispatchers.IO) {
            val readResult = runCatching {
                var displayName: String? = null
                var reportedSize: Long? = null
                contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                            displayName = cursor.getString(nameIndex)
                        }
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                            reportedSize = cursor.getLong(sizeIndex)
                        }
                    }
                }

                if (reportedSize != null && reportedSize!! > MAX_IMPORT_FILE_BYTES) {
                    throw IllegalArgumentException("Файл слишком большой (максимум 256 КБ)")
                }

                val bytes = contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(8192)
                    val out = ByteArrayOutputStream()
                    var totalRead = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count <= 0) break
                        totalRead += count
                        if (totalRead > MAX_IMPORT_FILE_BYTES) {
                            throw IllegalArgumentException("Файл слишком большой (максимум 256 КБ)")
                        }
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                } ?: throw IOException("Не удалось открыть выбранный файл")

                decodeConfigBytes(bytes) to displayName
            }

            withContext(Dispatchers.Main) {
                readResult
                    .onSuccess { (content, fileName) ->
                        vm.onImportConfig(content, fileName)
                    }
                    .onFailure { error ->
                        vm.notifyMessage(
                            message = error.message ?: "Не удалось прочитать файл конфигурации",
                            isError = true
                        )
                    }
            }
        }
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !requestedNotificationPermission) {
            requestedNotificationPermission = true
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun handleTileConnectIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(GlwarpTileService.EXTRA_QUICK_TOGGLE_CONNECT, false) == true) {
            intent.removeExtra(GlwarpTileService.EXTRA_QUICK_TOGGLE_CONNECT)
            val vm = ViewModelProvider(
                this,
                GlwarpViewModel.Factory(application)
            )[GlwarpViewModel::class.java]
            if (vm.uiState.value.vpnStatus.state == com.glwarp.app.model.VpnConnectionState.DISCONNECTED ||
                vm.uiState.value.vpnStatus.state == com.glwarp.app.model.VpnConnectionState.ERROR
            ) {
                ensureNotificationPermission()
                vm.onToggleQuickConnect()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTileConnectIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleTileConnectIntent(intent)

        setContent {
            val viewModel: GlwarpViewModel = viewModel(
                factory = GlwarpViewModel.Factory(application)
            )
            val themeSettings by viewModel.themeSettings.collectAsState()
            val context = LocalContext.current

            GlwarpTheme(
                themeMode = themeSettings.first,
                dynamicColor = themeSettings.second
            ) {
                val uiState by viewModel.uiState.collectAsState()

                GlwarpApp(
                    uiState = uiState,
                    viewModel = viewModel,
                    onCopyConfig = { config ->
                        ConfigExporter.copyToClipboard(context, config)
                        viewModel.notifyMessage("Конфиг скопирован в буфер обмена")
                    },
                    onCopyText = { label, text, toastMessage ->
                        ConfigExporter.copyText(context, label, text)
                        viewModel.notifyMessage(toastMessage)
                    },
                    onCopyWgUri = { config ->
                        val uri = viewModel.buildWgUri(config)
                        if (uri != null) {
                            ConfigExporter.copyText(context, "wg://", uri)
                            viewModel.notifyMessage("Ссылка wg:// скопирована")
                        } else {
                            viewModel.notifyMessage(
                                message = "Формат не поддерживает wg://",
                                isError = true
                            )
                        }
                    },
                    onSaveConfig = { config ->
                        lifecycleScope.launch(Dispatchers.IO) {
                            ConfigExporter.saveToDownloads(context, config)
                                .onSuccess { savedPath ->
                                    viewModel.notifyMessage("Сохранено: $savedPath")
                                }
                                .onFailure { error ->
                                    viewModel.notifyMessage(
                                        message = error.message ?: "Не удалось сохранить файл",
                                        isError = true
                                    )
                                }
                        }
                    },
                    onShareConfig = { config ->
                        lifecycleScope.launch(Dispatchers.IO) {
                            val intentResult = ConfigExporter.prepareShareIntent(context, config)
                            withContext(Dispatchers.Main) {
                                intentResult
                                    .onSuccess { chooserIntent ->
                                        runCatching { context.startActivity(chooserIntent) }
                                            .onFailure { error ->
                                                viewModel.notifyMessage(
                                                    message = error.message ?: "Не удалось поделиться файлом",
                                                    isError = true
                                                )
                                            }
                                    }
                                    .onFailure { error ->
                                        viewModel.notifyMessage(
                                            message = error.message ?: "Не удалось поделиться файлом",
                                            isError = true
                                        )
                                    }
                            }
                        }
                    },
                    onRequestVpnPermission = { intent ->
                        vpnPermissionLauncher.launch(intent)
                    },
                    onRequestInstallPermission = { intent ->
                        runCatching { installPermissionLauncher.launch(intent) }
                            .onFailure {
                                viewModel.notifyMessage(
                                    "Не удалось открыть настройки разрешения установки",
                                    isError = true
                                )
                            }
                    },
                    onEnsureNotificationPermission = {
                        ensureNotificationPermission()
                    },
                    onPickConfigFile = {
                        importConfigLauncher.launch(arrayOf("*/*"))
                    }
                )
            }
        }
    }

    private fun decodeConfigBytes(bytes: ByteArray): String {
        val raw = when {
            bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte() -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 &&
                bytes[0] == 0xFE.toByte() &&
                bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> String(bytes, Charsets.UTF_8)
        }
        return raw.removePrefix("\uFEFF")
    }

    private companion object {
        private const val MAX_IMPORT_FILE_BYTES = 256L * 1024L
    }
}

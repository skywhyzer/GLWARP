package com.glwarp.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.glwarp.app.data.ConfigExporter
import com.glwarp.app.ui.GlwarpApp
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.viewmodel.GlwarpViewModel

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val viewModel: GlwarpViewModel = viewModel(
                factory = GlwarpViewModel.Factory(application)
            )
            val uiState by viewModel.uiState.collectAsState()
            val context = LocalContext.current

            GlwarpTheme(
                themeMode = uiState.settings.themeMode,
                dynamicColor = uiState.settings.dynamicColor
            ) {
                GlwarpApp(
                    uiState = uiState,
                    viewModel = viewModel,
                    onCopyConfig = { config ->
                        ConfigExporter.copyToClipboard(context, config)
                        viewModel.notifyMessage("Конфиг скопирован в буфер обмена")
                    },
                    onSaveConfig = { config ->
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
                    },
                    onShareConfig = { config ->
                        ConfigExporter.shareConfigFile(context, config)
                            .onFailure { error ->
                                viewModel.notifyMessage(
                                    message = error.message ?: "Не удалось поделиться файлом",
                                    isError = true
                                )
                            }
                    },
                    onRequestVpnPermission = { intent ->
                        vpnPermissionLauncher.launch(intent)
                    },
                    onEnsureNotificationPermission = {
                        ensureNotificationPermission()
                    }
                )
            }
        }
    }
}

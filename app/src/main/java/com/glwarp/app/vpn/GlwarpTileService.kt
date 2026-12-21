package com.glwarp.app.vpn

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.glwarp.app.MainActivity
import com.glwarp.app.data.HistoryRepository
import com.glwarp.app.data.SettingsRepository
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.v2LocationCardTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android Quick Settings tile allowing one-tap VPN connect/disconnect directly from the
 * notification shade without opening the app.
 */
class GlwarpTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusObserveJob: Job? = null
    private var toggleJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        val vpnManager = GlwarpVpnManager.getInstance(applicationContext)
        renderTile(vpnManager.vpnStatus.value)
        statusObserveJob?.cancel()
        statusObserveJob = serviceScope.launch {
            vpnManager.vpnStatus.collect { status ->
                renderTile(status)
            }
        }
    }

    override fun onStopListening() {
        statusObserveJob?.cancel()
        statusObserveJob = null
        super.onStopListening()
    }

    override fun onDestroy() {
        statusObserveJob?.cancel()
        toggleJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val vpnManager = GlwarpVpnManager.getInstance(applicationContext)
        val currentState = vpnManager.vpnStatus.value.state

        when (currentState) {
            VpnConnectionState.CONNECTED,
            VpnConnectionState.CONNECTING,
            VpnConnectionState.RECOVERING -> {
                vpnManager.disconnectAsync()
            }

            VpnConnectionState.DISCONNECTING -> {
                // Already disconnecting; ignore duplicate tap.
            }

            VpnConnectionState.DISCONNECTED,
            VpnConnectionState.ERROR -> {
                val permIntent = runCatching { VpnService.prepare(applicationContext) }.getOrNull()
                if (permIntent != null) {
                    launchMainActivityToConnect()
                    return
                }
                toggleJob?.cancel()
                toggleJob = serviceScope.launch(Dispatchers.IO) {
                    val settingsRepo = SettingsRepository(applicationContext)
                    val historyRepo = HistoryRepository(applicationContext)
                    historyRepo.awaitLoaded()
                    val settings = settingsRepo.settings.value
                    val history = historyRepo.history.value
                    val targetConfig = history.firstOrNull {
                        it.id == settings.selectedConfigId && it.target.supportsBuiltInVpn
                    } ?: history.firstOrNull {
                        it.provider == settings.provider && it.target.supportsBuiltInVpn
                    } ?: history.firstOrNull {
                        it.target.supportsBuiltInVpn
                    }

                    if (targetConfig == null) {
                        serviceScope.launch(Dispatchers.Main.immediate) {
                            launchMainActivityToConnect()
                        }
                        return@launch
                    }

                    val fallbacks = history.filter {
                        it.id != targetConfig.id &&
                            it.provider == targetConfig.provider &&
                            it.target.supportsBuiltInVpn
                    }.take(3)

                    vpnManager.connect(
                        config = targetConfig,
                        appSplitMode = settings.appSplitMode,
                        splitAppPackages = settings.splitAppPackages,
                        enableAutoRecovery = settings.autoFailoverEnabled,
                        fallbackConfigs = fallbacks
                    )
                }
            }
        }
    }

    private fun renderTile(status: VpnStatus) {
        val tile = qsTile ?: return
        tile.label = "GLWARP"
        when (status.state) {
            VpnConnectionState.CONNECTED -> {
                tile.state = Tile.STATE_ACTIVE
                setTileSubtitle(
                    tile,
                    status.activeConfig?.v2LocationCardTitle()
                        ?: status.endpoint.ifBlank { "Подключён" }
                )
            }

            VpnConnectionState.CONNECTING -> {
                tile.state = Tile.STATE_ACTIVE
                setTileSubtitle(tile, "Подключение…")
            }

            VpnConnectionState.RECOVERING -> {
                tile.state = Tile.STATE_ACTIVE
                setTileSubtitle(tile, "Восстановление…")
            }

            VpnConnectionState.DISCONNECTING -> {
                tile.state = Tile.STATE_INACTIVE
                setTileSubtitle(tile, "Отключение…")
            }

            VpnConnectionState.DISCONNECTED -> {
                tile.state = Tile.STATE_INACTIVE
                setTileSubtitle(tile, "Отключён")
            }

            VpnConnectionState.ERROR -> {
                tile.state = Tile.STATE_INACTIVE
                setTileSubtitle(tile, "Ошибка")
            }
        }
        runCatching { tile.updateTile() }
    }

    private fun setTileSubtitle(tile: Tile, subtitle: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle
        }
    }

    private fun launchMainActivityToConnect() {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_QUICK_TOGGLE_CONNECT, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                TILE_PENDING_INTENT_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            runCatching { startActivityAndCollapse(pendingIntent) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { startActivityAndCollapse(intent) }
        }
    }

    companion object {
        const val EXTRA_QUICK_TOGGLE_CONNECT = "com.glwarp.app.EXTRA_QUICK_TOGGLE_CONNECT"
        private const val TILE_PENDING_INTENT_REQUEST_CODE = 4201

        fun requestListeningState(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, GlwarpTileService::class.java)
                )
            }
        }
    }
}

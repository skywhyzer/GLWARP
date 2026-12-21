package com.glwarp.app.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import com.glwarp.app.data.HistoryRepository
import com.glwarp.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Restores the last active VPN tunnel after device reboot or app update when the user explicitly
 * opted in via `autoStartOnBoot` and the tunnel was connected before shutdown.
 */
class GlwarpBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val appContext = context.applicationContext
        val settingsRepo = SettingsRepository(appContext)
        val settings = settingsRepo.settings.value
        if (!settings.autoStartOnBoot) return
        if (!SettingsRepository.wasVpnConnected(appContext)) return
        if (runCatching { VpnService.prepare(appContext) }.getOrNull() != null) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val historyRepo = HistoryRepository(appContext)
                historyRepo.awaitLoaded()
                val history = historyRepo.history.value
                val targetConfig = history.firstOrNull {
                    it.id == settings.selectedConfigId && it.target.supportsBuiltInVpn
                } ?: history.firstOrNull {
                    it.provider == settings.provider && it.target.supportsBuiltInVpn
                } ?: history.firstOrNull {
                    it.target.supportsBuiltInVpn
                } ?: return@launch

                val fallbacks = history.filter {
                    it.id != targetConfig.id &&
                        it.provider == targetConfig.provider &&
                        it.target.supportsBuiltInVpn
                }.take(3)

                GlwarpVpnManager.getInstance(appContext).connect(
                    config = targetConfig,
                    appSplitMode = settings.appSplitMode,
                    splitAppPackages = settings.splitAppPackages,
                    enableAutoRecovery = settings.autoFailoverEnabled,
                    fallbackConfigs = fallbacks,
                    persistConnectionState = true
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to auto-start VPN on $action: ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "GlwarpBootReceiver"
    }
}

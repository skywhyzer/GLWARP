package com.glwarp.app.vpn

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.glwarp.app.model.AppSplitMode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.glwarp.box.BoxLogCallback
import org.glwarp.box.GlBoxNative

/**
 * Runs in the dedicated `:glbox` process so `libglbox.so` (sing-box-forkop Go runtime)
 * never shares a process or POSIX signal handlers with `libwg-go.so` (AmneziaWG Go runtime).
 */
class GlBoxControlService : Service() {

    private val binder = object : IGlBoxService.Stub() {

        override fun startVpn(
            configJson: String,
            mtu: Int,
            appSplitModeId: String,
            validPackages: Array<out String>?,
            excludedRoutes: Array<out String>?,
            callback: IGlBoxCallback?
        ): String? {
            if (!GlBoxNative.ensureLoaded()) {
                return "Не удалось загрузить нативное ядро VLESS (libglbox.so)"
            }

            val readyDeferred = GlBoxVpnService.prepareDeferred()
            startService(Intent(applicationContext, GlBoxVpnService::class.java))

            val vpnService = runBlocking {
                withTimeoutOrNull(5_000L) { readyDeferred.await() }
            } ?: GlBoxVpnService.activeInstance
                ?: return "Не удалось запустить VLESS VPN-сервис"

            val logCb = if (callback != null) {
                object : BoxLogCallback {
                    override fun onLog(level: Int, message: String) {
                        runCatching { callback.onLog(level, message) }
                    }
                }
            } else {
                null
            }

            return vpnService.startBox(
                configJson = configJson,
                mtu = mtu,
                appSplitMode = AppSplitMode.fromId(appSplitModeId),
                validPackages = validPackages?.toSet().orEmpty(),
                excludedRoutes = excludedRoutes?.toList().orEmpty(),
                logCallback = logCb,
                onRevoked = {
                    runCatching { callback?.onRevoked() }
                }
            )
        }

        override fun stopVpn() {
            runCatching { GlBoxVpnService.activeInstance?.stopBox() }
        }

        override fun getStats(): LongArray {
            if (!GlBoxNative.ensureLoaded()) return longArrayOf(0L, 0L)
            return runCatching { GlBoxNative.getStats() }.getOrElse { longArrayOf(0L, 0L) }
        }

        override fun urlTest(
            configJson: String,
            outboundTag: String,
            testUrl: String,
            timeoutMs: Int
        ): Int {
            if (!GlBoxNative.ensureLoaded()) return -1
            return runCatching {
                GlBoxNative.urlTest(configJson, outboundTag, testUrl, timeoutMs)
            }.getOrDefault(-1)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        runCatching { GlBoxVpnService.activeInstance?.stopBox() }
        super.onDestroy()
    }
}

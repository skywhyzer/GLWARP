package com.glwarp.app.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * IPC client in the main process for talking to [GlBoxControlService] in the isolated `:glbox` process.
 * Ensures the main process never loads `libglbox.so` alongside `libwg-go.so`.
 */
class GlBoxClient(private val appContext: Context) {

    private val bindMutex = Mutex()

    @Volatile
    private var service: IGlBoxService? = null

    @Volatile
    private var pendingBind: CompletableDeferred<IGlBoxService?>? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = IGlBoxService.Stub.asInterface(binder)
            service = svc
            pendingBind?.complete(svc)
            pendingBind = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            pendingBind?.complete(null)
            pendingBind = null
        }

        override fun onBindingDied(name: ComponentName?) {
            service = null
            pendingBind?.complete(null)
            pendingBind = null
        }
    }

    suspend fun getService(): IGlBoxService? {
        service?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
        val deferred = bindMutex.withLock {
            service?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
            val existing = pendingBind
            if (existing != null && !existing.isCompleted) {
                existing
            } else {
                val d = CompletableDeferred<IGlBoxService?>()
                pendingBind = d
                val intent = Intent(appContext, GlBoxControlService::class.java)
                val bound = runCatching {
                    appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                }.getOrDefault(false)
                if (!bound) {
                    pendingBind = null
                    d.complete(null)
                }
                d
            }
        }
        return withTimeoutOrNull(5_000L) { deferred.await() } ?: service
    }

    fun stopVpnIfConnected() {
        val svc = service ?: return
        runCatching {
            if (svc.asBinder().isBinderAlive) {
                svc.stopVpn()
            }
        }
    }

    fun getStatsIfConnected(): LongArray? {
        val svc = service ?: return null
        return runCatching {
            if (svc.asBinder().isBinderAlive) svc.getStats() else null
        }.getOrNull()
    }
}

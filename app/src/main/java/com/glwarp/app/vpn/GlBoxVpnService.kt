package com.glwarp.app.vpn

import android.content.Intent
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.glwarp.app.model.AppSplitMode
import kotlinx.coroutines.CompletableDeferred
import org.glwarp.box.BoxLogCallback
import org.glwarp.box.GlBoxNative
import org.glwarp.box.SocketProtector
import java.net.InetAddress

class GlBoxVpnService : VpnService() {

    @Volatile
    private var tunInterface: ParcelFileDescriptor? = null

    @Volatile
    private var onRevokedCallback: (() -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        serviceReadyDeferred?.complete(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = this
        serviceReadyDeferred?.complete(this)
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        val cb = onRevokedCallback
        stopBox()
        cb?.invoke()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopBox()
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onDestroy()
    }

    fun startBox(
        configJson: String,
        mtu: Int,
        appSplitMode: AppSplitMode,
        validPackages: Set<String>,
        excludedRoutes: List<String>,
        logCallback: BoxLogCallback?,
        onRevoked: () -> Unit
    ): String? {
        if (!GlBoxNative.ensureLoaded()) {
            return "Не удалось загрузить нативное ядро VLESS (libglbox.so)"
        }
        stopBox()
        onRevokedCallback = onRevoked

        val builder = Builder()
            .setSession("GLWARP VLESS")
            .setMtu(mtu)
            .addAddress(TUN_ADDR_V4, 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(TUN_DNS_V4)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        when (appSplitMode) {
            AppSplitMode.ALL -> {
                runCatching { builder.addDisallowedApplication(packageName) }
            }
            AppSplitMode.EXCLUDE -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                validPackages.forEach { pkg ->
                    if (pkg != packageName) {
                        runCatching { builder.addDisallowedApplication(pkg) }
                    }
                }
            }
            AppSplitMode.INCLUDE -> {
                val filtered = validPackages.filter { it != packageName }
                if (filtered.isEmpty()) {
                    runCatching { builder.addDisallowedApplication(packageName) }
                } else {
                    filtered.forEach { pkg ->
                        runCatching { builder.addAllowedApplication(pkg) }
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && excludedRoutes.isNotEmpty()) {
            for (cidr in excludedRoutes) {
                val slash = cidr.indexOf('/')
                if (slash <= 0) continue
                val ipStr = cidr.substring(0, slash).trim()
                val prefixLen = cidr.substring(slash + 1).trim().toIntOrNull() ?: continue
                runCatching {
                    val addr = InetAddress.getByName(ipStr)
                    builder.excludeRoute(IpPrefix(addr, prefixLen))
                }
            }
        }

        val pfd = builder.establish()
            ?: return "Не удалось создать VPN-интерфейс (разрешение не выдано)"

        // Hand a duplicated fd to Go so Go's tun.Close() and Android's pfd.close() never double-close the same fd.
        val dupFd = runCatching { ParcelFileDescriptor.dup(pfd.fileDescriptor).detachFd() }.getOrNull()
        if (dupFd == null) {
            runCatching { pfd.close() }
            return "Не удалось подготовить TUN-дескриптор"
        }
        tunInterface = pfd

        val protector = object : SocketProtector {
            override fun protect(fd: Int): Boolean = this@GlBoxVpnService.protect(fd)
        }

        val err = GlBoxNative.start(
            configJson = configJson,
            tunFd = dupFd,
            mtu = mtu,
            tunAddressV4 = "$TUN_ADDR_V4/30",
            protector = protector,
            logCallback = logCallback
        )
        if (err != null) {
            stopBox()
            return err
        }
        return null
    }

    fun stopBox() {
        onRevokedCallback = null
        runCatching {
            if (GlBoxNative.ensureLoaded()) {
                GlBoxNative.stop()
            }
        }
        val pfd = tunInterface
        tunInterface = null
        runCatching { pfd?.close() }
    }

    companion object {
        const val TUN_ADDR_V4 = "172.19.0.1"
        const val TUN_DNS_V4 = "172.19.0.2"

        @Volatile
        var activeInstance: GlBoxVpnService? = null
            private set

        @Volatile
        private var serviceReadyDeferred: CompletableDeferred<GlBoxVpnService>? = null

        fun prepareDeferred(): CompletableDeferred<GlBoxVpnService> {
            activeInstance?.let { existing ->
                return CompletableDeferred(existing)
            }
            val deferred = CompletableDeferred<GlBoxVpnService>()
            serviceReadyDeferred = deferred
            return deferred
        }
    }
}

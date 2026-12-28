package org.glwarp.box

interface SocketProtector {
    fun protect(fd: Int): Boolean
}

interface BoxLogCallback {
    fun onLog(level: Int, message: String)
}

object GlBoxNative {
    @Volatile
    private var loaded: Boolean = false

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        return synchronized(this) {
            if (loaded) return@synchronized true
            try {
                System.loadLibrary("glbox")
                loaded = true
                true
            } catch (_: UnsatisfiedLinkError) {
                false
            }
        }
    }

    /**
     * Starts sing-box-forkop + gVisor TUN stack on [tunFd].
     * Returns null on success, or a human-readable error message.
     */
    external fun start(
        configJson: String,
        tunFd: Int,
        mtu: Int,
        tunAddressV4: String,
        protector: SocketProtector,
        logCallback: BoxLogCallback?
    ): String?

    /** Stops the active sing-box-forkop instance and TUN stack. */
    external fun stop()

    /** Returns `[rxBytes, txBytes]` for the active session. */
    external fun getStats(): LongArray

    /**
     * Runs an ephemeral HTTP/204 latency test without touching VpnService/TUN.
     * Returns latency in ms, or -1 on failure.
     */
    external fun urlTest(
        configJson: String,
        outboundTag: String,
        testUrl: String,
        timeoutMs: Int
    ): Int

    /** Returns embedded sing-box-forkop version string. */
    external fun version(): String?
}

package com.glwarp.app.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.glwarp.app.model.NetworkBucket

/**
 * Classifies the device's current underlying internet transport into a [NetworkBucket]
 * so Wi-Fi and cellular networks keep isolated endpoint and SNI memories.
 */
object NetworkBucketResolver {

    fun currentBucket(context: Context): NetworkBucket = runCatching {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching NetworkBucket.OTHER

        val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        if (activeCaps != null) {
            if (activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return@runCatching NetworkBucket.WIFI
            if (activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return@runCatching NetworkBucket.MOBILE
        }

        var foundMobile = false
        @Suppress("DEPRECATION")
        val networks = cm.allNetworks
        for (network in networks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            ) {
                continue
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return@runCatching NetworkBucket.WIFI
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                foundMobile = true
            }
        }
        if (foundMobile) NetworkBucket.MOBILE else NetworkBucket.OTHER
    }.getOrDefault(NetworkBucket.OTHER)
}

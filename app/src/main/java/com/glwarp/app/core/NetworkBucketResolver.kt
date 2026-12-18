package com.glwarp.app.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import com.glwarp.app.model.CarrierHint
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.NetworkIdentity
import java.util.Locale

/**
 * Classifies the device's current underlying internet transport into a [NetworkBucket]
 * and [NetworkIdentity] so Wi-Fi and cellular operators keep isolated memories and recipes.
 */
object NetworkBucketResolver {

    private val T2_TOKEN_REGEX = Regex("(^|[^a-z0-9])t2([^a-z0-9]|$)")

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

    fun resolveIdentity(context: Context): NetworkIdentity {
        val bucket = currentBucket(context)
        if (bucket != NetworkBucket.MOBILE) {
            return when (bucket) {
                NetworkBucket.WIFI -> NetworkIdentity(
                    bucket = NetworkBucket.WIFI,
                    profileKey = NetworkBucket.WIFI.id,
                    displayLabel = NetworkBucket.WIFI.label,
                    carrierHint = CarrierHint.UNKNOWN
                )
                else -> NetworkIdentity(
                    bucket = NetworkBucket.OTHER,
                    profileKey = NetworkBucket.OTHER.id,
                    displayLabel = NetworkBucket.OTHER.label,
                    carrierHint = CarrierHint.UNKNOWN
                )
            }
        }

        val (operatorCode, operatorName) = runCatching {
            val tm = context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            val code = tm?.networkOperator?.takeIf { it.isNotBlank() } ?: tm?.simOperator
            val name = tm?.networkOperatorName?.takeIf { it.isNotBlank() } ?: tm?.simOperatorName
            code to name
        }.getOrDefault(null to null)

        val carrier = classifyCarrier(operatorCode, operatorName)
        return if (carrier != CarrierHint.UNKNOWN) {
            NetworkIdentity(
                bucket = NetworkBucket.MOBILE,
                profileKey = "mobile:${carrier.id}",
                displayLabel = "Мобильная сеть • ${carrier.label}",
                carrierHint = carrier
            )
        } else {
            NetworkIdentity(
                bucket = NetworkBucket.MOBILE,
                profileKey = "mobile:other",
                displayLabel = "Мобильная сеть",
                carrierHint = CarrierHint.UNKNOWN
            )
        }
    }

    internal fun classifyCarrier(operatorCode: String?, operatorName: String?): CarrierHint {
        val code = operatorCode?.trim().orEmpty()
        when (code) {
            "25001" -> return CarrierHint.MTS
            "25002", "25011" -> return CarrierHint.MEGAFON
            "25099" -> return CarrierHint.BEELINE
            "25020", "25017" -> return CarrierHint.T2
        }

        val name = operatorName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (name.isEmpty()) return CarrierHint.UNKNOWN

        return when {
            name.contains("mts") || name.contains("мтс") ||
                name.contains("mgts") || name.contains("мгтс") -> CarrierHint.MTS
            name.contains("megafon") || name.contains("мегафон") ||
                name.contains("yota") -> CarrierHint.MEGAFON
            name.contains("beeline") || name.contains("билайн") -> CarrierHint.BEELINE
            name.contains("tele2") || name.contains("теле2") ||
                T2_TOKEN_REGEX.containsMatchIn(name) -> CarrierHint.T2
            else -> CarrierHint.UNKNOWN
        }
    }
}

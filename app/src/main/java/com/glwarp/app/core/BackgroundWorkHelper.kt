package com.glwarp.app.core

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.util.Locale

/**
 * Helper for Android battery optimization checks and OEM autostart settings screens.
 */
object BackgroundWorkHelper {

    private data class OemComponent(
        val packageName: String,
        val className: String
    )

    private val AGGRESSIVE_OEMS = setOf(
        "xiaomi", "redmi", "poco",
        "huawei", "honor",
        "oppo", "realme", "oneplus",
        "vivo", "iqoo",
        "meizu",
        "asus",
        "tecno", "infinix"
    )

    private val OEM_AUTOSTART_COMPONENTS = listOf(
        // Xiaomi / Redmi / POCO (MIUI / HyperOS)
        OemComponent("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        OemComponent("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
        // Huawei / Honor
        OemComponent("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        OemComponent("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
        OemComponent("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        // OPPO / Realme / OnePlus (ColorOS / OxygenOS)
        OemComponent("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
        OemComponent("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
        OemComponent("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
        OemComponent("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
        OemComponent("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
        // vivo / iQOO
        OemComponent("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
        OemComponent("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
        OemComponent("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        // Meizu
        OemComponent("com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity"),
        // Asus
        OemComponent("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"),
        // Tecno / Infinix
        OemComponent("com.transsion.phonemaster", "com.transsion.phonemaster.power.PowerSaveActivity")
    )

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return true
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizationsIntent(context: Context): Intent {
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (directIntent.resolveActivity(context.packageManager) != null) {
            return directIntent
        }
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun isAggressiveOem(): Boolean {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.US)
        val brand = Build.BRAND.orEmpty().lowercase(Locale.US)
        return AGGRESSIVE_OEMS.any { oem -> manufacturer.contains(oem) || brand.contains(oem) }
    }

    /**
     * Returns the first genuinely exported OEM autostart / background-restriction screen available
     * on the current device, or `null` if none exists.
     */
    fun autostartIntent(context: Context): Intent? {
        val pm = context.packageManager
        for (candidate in OEM_AUTOSTART_COMPONENTS) {
            val intent = Intent().apply {
                component = ComponentName(candidate.packageName, candidate.className)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val resolveInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.resolveActivity(intent, 0)
                }
            }.getOrNull()
            if (resolveInfo?.activityInfo?.exported == true) {
                return intent
            }
        }
        return null
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val intent = requestIgnoreBatteryOptimizationsIntent(context)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            }.getOrDefault(false)
        }
    }

    fun openAutostartSettings(context: Context): Boolean {
        val intent = autostartIntent(context) ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

package com.glwarp.app.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.glwarp.app.model.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Catalog and detector for Russian regional apps (banking, marketplaces, gov services, media, etc.)
 * so users can exclude them from VPN in one tap.
 */
object RussianAppsCatalog {

    private val EXCLUDED_FROM_MATCH = listOf(
        "com.glwarp.app",
        "org.telegram.",
        "com.whatsapp",
        "com.discord",
        "com.google."
    )

    private val RUSSIAN_PACKAGE_PREFIXES = listOf(
        "ru.",
        "com.vkontakte.",
        "com.vk.",
        "com.uma.musicvk",
        "com.yandex.",
        "com.avito.",
        "com.wildberries.",
        "com.ozon.",
        "com.idamob.tinkoff",
        "com.tinkoff.",
        "com.sberbank.",
        "com.alfabank.",
        "com.vtb.",
        "com.gazprombank.",
        "com.openbank",
        "com.cdek.",
        "com.lamoda.",
        "com.allgoritm.youla",
        "com.delimobil.",
        "com.punicapp.whoosh",
        "com.gnivc.",
        "com.my.mail",
        "com.wink.",
        "com.russianpost.",
        "com.mts.",
        "com.megafon.",
        "com.beeline.",
        "com.tele2.",
        "com.dns.",
        "com.mvideo.",
        "com.citilink.",
        "com.magnit.",
        "com.samokat.",
        "com.vkusvill.",
        "com.2gis.",
        "com.kinopoisk.",
        "com.ivi.",
        "com.okko.",
        "tv.okko.",
        "pyaterochka.",
        "goldapple.",
        "com.kaspersky.",
        "com.drweb."
    )

    private val RUSSIAN_EXACT_PACKAGES = setOf(
        "com.vkontakte.android",
        "com.avito.android",
        "com.wildberries.ru",
        "com.idamob.tinkoff.android",
        "com.openbank",
        "com.allgoritm.youla",
        "com.my.mail",
        "com.uma.musicvk",
        "com.yandex.browser",
        "com.yandex.searchapp",
        "com.yandex.maps",
        "com.yandex.taxi",
        "com.yandex.eda",
        "com.yandex.lavka",
        "com.yandex.market",
        "com.yandex.music",
        "com.yandex.kinopoisk",
        "com.yandex.pay",
        "com.ozon.app"
    )

    /**
     * Returns true if [packageName] belongs to a known Russian service/app.
     */
    fun isRussianPackage(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase(Locale.US)
        if (pkg.isBlank()) return false
        if (EXCLUDED_FROM_MATCH.any { pkg == it || pkg.startsWith(it) }) {
            return false
        }
        if (pkg in RUSSIAN_EXACT_PACKAGES) return true
        return RUSSIAN_PACKAGE_PREFIXES.any { pkg.startsWith(it) }
    }

    /**
     * Enumerates installed applications on [Dispatchers.IO], excluding GLWARP itself.
     */
    suspend fun loadInstalledApps(context: Context): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        apps.asSequence()
            .filter { it.packageName != selfPkg }
            .map { info ->
                val label = runCatching { info.loadLabel(pm).toString().trim() }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: info.packageName
                val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                InstalledAppInfo(
                    packageName = info.packageName,
                    label = label,
                    isSystem = isSystem,
                    isRussian = isRussianPackage(info.packageName)
                )
            }
            .sortedWith(
                compareBy<InstalledAppInfo> { it.isSystem }
                    .thenBy { it.label.lowercase(Locale.getDefault()) }
            )
            .toList()
    }
}

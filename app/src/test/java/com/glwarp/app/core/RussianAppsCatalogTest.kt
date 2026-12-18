package com.glwarp.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RussianAppsCatalogTest {

    @Test
    fun `recognizes major Russian banking, gov, marketplace, and social apps`() {
        val russianPackages = listOf(
            "ru.sberbankmobile",
            "com.sberbank.online",
            "com.idamob.tinkoff.android",
            "com.tinkoff.investing",
            "ru.alfabank.mobile.android",
            "com.alfabank.mobile",
            "ru.vtb24.mobilebanking.android",
            "com.vtb.mobile",
            "ru.rostel",
            "ru.ozon.app.android",
            "com.ozon.app",
            "com.wildberries.ru",
            "ru.yandex.searchplugin",
            "com.yandex.browser",
            "com.vkontakte.android"
        )

        russianPackages.forEach { pkg ->
            assertTrue("Expected $pkg to be recognized as Russian app", RussianAppsCatalog.isRussianPackage(pkg))
        }
    }

    @Test
    fun `does not flag Telegram, WhatsApp, Discord, YouTube, or GLWARP`() {
        val excludedPackages = listOf(
            "org.telegram.messenger",
            "com.whatsapp",
            "com.whatsapp.w4b",
            "com.discord",
            "com.google.android.youtube",
            "com.glwarp.app"
        )

        excludedPackages.forEach { pkg ->
            assertFalse("Expected $pkg NOT to be flagged as Russian app", RussianAppsCatalog.isRussianPackage(pkg))
        }
    }
}

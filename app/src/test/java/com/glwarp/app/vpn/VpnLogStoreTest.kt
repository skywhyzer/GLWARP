package com.glwarp.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnLogStoreTest {

    @Test
    fun `ring buffer keeps latest entries up to maxEntries and clears cleanly`() {
        var now = 1_000L
        val store = VpnLogStore(maxEntries = 3, clock = { now })

        store.info("Шаг 1")
        now += 1_000L
        store.warning("Шаг 2", "деталь 2")
        now += 1_000L
        store.success("Шаг 3")
        now += 1_000L
        store.error("Шаг 4")

        val entries = store.logs.value
        assertEquals(3, entries.size)
        assertEquals(listOf("Шаг 2", "Шаг 3", "Шаг 4"), entries.map { it.title })
        assertEquals(listOf(VpnLogLevel.WARNING, VpnLogLevel.SUCCESS, VpnLogLevel.ERROR), entries.map { it.level })

        store.clear()
        assertTrue(store.logs.value.isEmpty())
    }

    @Test
    fun `sanitizes secrets and formats export report`() {
        val store = VpnLogStore(clock = { 1_700_000_000_000L })
        store.info(
            title = "Старт WARP · 188.114.96.4:2408",
            detail = "PrivateKey=SUPER_SECRET_KEY Bearer=TOP_TOKEN"
        )
        store.success("Канал работает · 116 мс", "188.114.96.4:2408 · ARN")

        val export = store.formatExportText(
            deviceInfo = "Xiaomi 2311DRK48G (Android 16)",
            networkLabel = "Мобильная сеть (LTE/5G)",
            providerLabel = "Cloudflare WARP"
        )

        assertTrue(export.contains("GLWARP Журнал подключения"))
        assertTrue(export.contains("Xiaomi 2311DRK48G"))
        assertTrue(export.contains("Cloudflare WARP"))
        assertTrue(export.contains("188.114.96.4:2408"))
        assertTrue(export.contains("PrivateKey=[скрыто]"))
        assertTrue(export.contains("Bearer=[скрыто]"))
        assertFalse(export.contains("SUPER_SECRET_KEY"))
        assertFalse(export.contains("TOP_TOKEN"))
    }
}

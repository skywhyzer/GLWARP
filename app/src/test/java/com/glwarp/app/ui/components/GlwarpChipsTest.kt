package com.glwarp.app.ui.components

import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.ConfigHealthState
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset
import org.junit.Assert.assertEquals
import org.junit.Test

class GlwarpChipsTest {

    @Test
    fun `health badge labels stay short and uniform for every state`() {
        assertEquals("Не проверен", configHealthBadgeText(ConfigHealthState.UNKNOWN))
        assertEquals("Проверка…", configHealthBadgeText(ConfigHealthState.CHECKING))
        assertEquals("Работает", configHealthBadgeText(ConfigHealthState.WORKING))
        assertEquals("Работает • 1170 мс", configHealthBadgeText(ConfigHealthState.WORKING, 1170L))
        assertEquals("Работает", configHealthBadgeText(ConfigHealthState.WORKING, 0L))
        assertEquals("Нет ТГ", configHealthBadgeText(ConfigHealthState.PARTIAL))
        assertEquals("Не отвечает", configHealthBadgeText(ConfigHealthState.FAILED))
    }

    @Test
    fun `junk preset short labels fit profile tiles without truncation`() {
        assertEquals("Стандарт", junkPresetShortLabel(JunkPreset.STANDARD))
        assertEquals("Декабрь", junkPresetShortLabel(JunkPreset.BALANCED))
        assertEquals("Большой", junkPresetShortLabel(JunkPreset.HEAVY))
        assertEquals("МГТС/МТС", junkPresetShortLabel(JunkPreset.LIGHT))
        assertEquals("Мин", junkPresetShortLabel(JunkPreset.MINIMAL))
        assertEquals("Без мусора", junkPresetShortLabel(JunkPreset.NONE))
        assertEquals("Свой", junkPresetShortLabel(JunkPreset.CUSTOM))
    }

    @Test
    fun `split tunnel short labels show mode and package count`() {
        assertEquals(
            "Все",
            splitTunnelShortLabel(
                GeneratorSettings(appSplitMode = AppSplitMode.ALL, splitAppPackages = setOf("a"))
            )
        )
        assertEquals(
            "Искл. 2",
            splitTunnelShortLabel(
                GeneratorSettings(
                    appSplitMode = AppSplitMode.EXCLUDE,
                    splitAppPackages = setOf("a", "b")
                )
            )
        )
        assertEquals(
            "Только 1",
            splitTunnelShortLabel(
                GeneratorSettings(
                    appSplitMode = AppSplitMode.INCLUDE,
                    splitAppPackages = setOf("a")
                )
            )
        )
    }
}

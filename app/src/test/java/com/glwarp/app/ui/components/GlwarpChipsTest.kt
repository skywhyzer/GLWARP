package com.glwarp.app.ui.components

import androidx.compose.ui.unit.dp
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.ConfigHealthState
import com.glwarp.app.model.ConfigHealthStatus
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.model.TunnelVerificationState
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.effectiveConfigHealthStatus
import com.glwarp.app.ui.theme.GlwarpTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlwarpChipsTest {

    private val activeConfig = GeneratedConfig(
        id = "cfg-active",
        fileName = "Proton_NL_Amsterdam_1_51820.conf",
        content = "[Interface]\n",
        target = GeneratorTarget.AWG_V2,
        createdAtMillis = 100L,
        summary = "Proton VPN • AWG 3.1 • NL, Amsterdam • NL-FREE-1",
        serverName = "NL-FREE-1",
        countryCode = "NL",
        city = "Amsterdam"
    )

    @Test
    fun `health badge labels stay short and uniform for every state`() {
        assertEquals("Не проверен", configHealthBadgeText(ConfigHealthState.UNKNOWN))
        assertEquals("Подключение…", configHealthBadgeText(ConfigHealthState.CONNECTING))
        assertEquals("Проверка…", configHealthBadgeText(ConfigHealthState.CHECKING))
        assertEquals("Подбор канала…", configHealthBadgeText(ConfigHealthState.RECOVERING))
        assertEquals("Работает", configHealthBadgeText(ConfigHealthState.WORKING))
        assertEquals("Работает • 1170 мс", configHealthBadgeText(ConfigHealthState.WORKING, 1170L))
        assertEquals("Работает", configHealthBadgeText(ConfigHealthState.WORKING, 0L))
        assertEquals("Нет ТГ", configHealthBadgeText(ConfigHealthState.PARTIAL))
        assertEquals("Нет трафика", configHealthBadgeText(ConfigHealthState.NO_TRAFFIC))
        assertEquals("Не отвечает", configHealthBadgeText(ConfigHealthState.FAILED))
    }

    @Test
    fun `all chip metrics share one fixed geometry`() {
        assertEquals(28.dp, GlwarpTokens.ChipHeight)
        assertEquals(10.dp, GlwarpTokens.ChipRadius)
        assertEquals(10.dp, GlwarpTokens.ChipHorizontalPadding)
    }

    @Test
    fun `active connected profile never falls back to unchecked badge`() {
        val storedUnknown = ConfigHealthStatus(configId = activeConfig.id)

        val checking = VpnStatus(
            state = VpnConnectionState.CONNECTED,
            activeConfig = activeConfig,
            verificationState = TunnelVerificationState.CHECKING
        )
        assertEquals(
            ConfigHealthState.CHECKING,
            effectiveConfigHealthStatus(activeConfig.id, storedUnknown, checking)?.state
        )

        val verified = checking.copy(
            verificationState = TunnelVerificationState.VERIFIED,
            exitCountryCode = "NL"
        )
        val verifiedStatus = effectiveConfigHealthStatus(activeConfig.id, storedUnknown, verified)
        assertEquals(ConfigHealthState.WORKING, verifiedStatus?.state)
        assertEquals("NL", verifiedStatus?.countryCode)

        val telegramBlocked = checking.copy(
            verificationState = TunnelVerificationState.TELEGRAM_UNREACHABLE
        )
        assertEquals(
            ConfigHealthState.PARTIAL,
            effectiveConfigHealthStatus(activeConfig.id, storedUnknown, telegramBlocked)?.state
        )

        val noTraffic = checking.copy(verificationState = TunnelVerificationState.NO_TRAFFIC)
        assertEquals(
            ConfigHealthState.NO_TRAFFIC,
            effectiveConfigHealthStatus(activeConfig.id, storedUnknown, noTraffic)?.state
        )

        val connecting = VpnStatus(
            state = VpnConnectionState.CONNECTING,
            activeConfig = activeConfig
        )
        assertEquals(
            ConfigHealthState.CONNECTING,
            effectiveConfigHealthStatus(activeConfig.id, storedUnknown, connecting)?.state
        )
    }

    @Test
    fun `inactive profile keeps its stored health status`() {
        val stored = ConfigHealthStatus(
            configId = "other",
            state = ConfigHealthState.WORKING,
            latencyMs = 120L
        )
        val connected = VpnStatus(
            state = VpnConnectionState.CONNECTED,
            activeConfig = activeConfig,
            verificationState = TunnelVerificationState.VERIFIED
        )
        assertEquals(stored, effectiveConfigHealthStatus("other", stored, connected))
        assertNull(effectiveConfigHealthStatus(null, null, connected))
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

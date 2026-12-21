package com.glwarp.app.data

import com.glwarp.app.model.GeneratorSettings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRepositoryTest {

    @Test
    fun `GeneratorSettings defaults ipv6Enabled to false`() {
        assertFalse(GeneratorSettings().ipv6Enabled)
    }

    @Test
    fun `toJson and fromJson round-trip ipv6Enabled for true and false`() {
        val enabled = GeneratorSettings(ipv6Enabled = true)
        val enabledJson = SettingsRepository.toJson(enabled)
        assertTrue(enabledJson.getBoolean("ipv6Enabled"))
        assertEquals(true, SettingsRepository.fromJson(enabledJson).ipv6Enabled)

        val disabled = GeneratorSettings(ipv6Enabled = false)
        val disabledJson = SettingsRepository.toJson(disabled)
        assertFalse(disabledJson.getBoolean("ipv6Enabled"))
        assertEquals(false, SettingsRepository.fromJson(disabledJson).ipv6Enabled)
    }

    @Test
    fun `fromJson preserves legacy ipv6Enabled true when key is absent`() {
        val legacyJson = JSONObject().apply {
            put("dns", "cf")
            put("mtu", "1280")
        }
        assertFalse(legacyJson.has("ipv6Enabled"))
        assertTrue(SettingsRepository.fromJson(legacyJson).ipv6Enabled)
    }
}

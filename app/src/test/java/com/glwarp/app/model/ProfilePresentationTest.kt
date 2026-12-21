package com.glwarp.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfilePresentationTest {

    private fun config(
        fileName: String = "Proton_NL_Amsterdam_1_51820.conf",
        summary: String = "",
        provider: VpnProvider = VpnProvider.PROTON_VPN,
        serverName: String? = null,
        countryCode: String? = null,
        city: String? = null
    ) = GeneratedConfig(
        id = "cfg",
        fileName = fileName,
        content = "[Interface]\n",
        target = GeneratorTarget.AWG_V2,
        createdAtMillis = 1L,
        summary = summary,
        provider = provider,
        serverName = serverName,
        countryCode = countryCode,
        city = city
    )

    @Test
    fun `new proton profile shows flag russian country and russian city`() {
        val profile = config(
            summary = "Proton VPN • AWG 3.1 • NL, Amsterdam • NL-FREE-1",
            serverName = "NL-FREE-1",
            countryCode = "NL",
            city = "Amsterdam"
        )
        assertEquals("🇳🇱 Нидерланды · Амстердам", profile.displayTitle())
        assertEquals(
            "Proton VPN · NL-FREE-1 · Proton_NL_Amsterdam_1_51820.conf",
            profile.displayMetaLine()
        )
    }

    @Test
    fun `legacy proton profile falls back to summary and filename metadata`() {
        val fromSummary = config(
            summary = "Proton VPN • AWG 3.1 • NL, Amsterdam • NL-FREE-1",
            serverName = "NL-FREE-1"
        )
        assertEquals("NL", fromSummary.resolvedCountryCode())
        assertEquals("Amsterdam", fromSummary.resolvedCity())
        assertEquals("🇳🇱 Нидерланды · Амстердам", fromSummary.displayTitle())

        val fromFileName = config(
            fileName = "Proton_DE_Frankfurt_500.conf",
            summary = "",
            serverName = null
        )
        assertEquals("DE", fromFileName.resolvedCountryCode())
        assertEquals("Frankfurt", fromFileName.resolvedCity())
        assertEquals("🇩🇪 Германия · Франкфурт", fromFileName.displayTitle())
    }

    @Test
    fun `legacy warp profile resolves country from summary label`() {
        val warp = config(
            fileName = "WARPv2_123.conf",
            summary = "AWG 3.1 • 🇳🇱 Нидерланды",
            provider = VpnProvider.CLOUDFLARE_WARP
        )
        assertEquals("NL", warp.resolvedCountryCode())
        assertEquals("☁️ Cloudflare WARP · Нидерланды", warp.displayTitle())
    }

    @Test
    fun `warp profile uses cloud icon instead of flag emoji`() {
        val defaultWarp = config(
            fileName = "WARPv2_13.conf",
            summary = "AWG 3.1 • Стандартный",
            provider = VpnProvider.CLOUDFLARE_WARP
        )
        assertEquals("☁️ Cloudflare WARP · Стандартный", defaultWarp.displayTitle())

        val locatedWarp = config(
            fileName = "WARPv2_55.conf",
            summary = "AWG 3.1 • Стандартный",
            provider = VpnProvider.CLOUDFLARE_WARP,
            countryCode = "NL",
            city = "Amsterdam"
        )
        assertEquals("☁️ Cloudflare WARP · Нидерланды · Амстердам", locatedWarp.displayTitle())
        assertEquals(false, locatedWarp.displayTitle().contains("🇳🇱"))
    }

    @Test
    fun `proton profile without country metadata still has readable title`() {
        val profile = config(
            fileName = "Proton_custom.conf",
            summary = "",
            serverName = "NL-FREE-9"
        )
        assertEquals("Proton VPN · NL-FREE-9", profile.displayTitle())
        assertNull(profile.resolvedCountryCode())
    }

    @Test
    fun `quick port picker offers provider specific presets`() {
        assertEquals(ProtonDefaults.PORTS, availableEndpointPorts(VpnProvider.PROTON_VPN))
        val warpPorts = availableEndpointPorts(VpnProvider.CLOUDFLARE_WARP)
        org.junit.Assert.assertTrue(warpPorts.contains(443))
        org.junit.Assert.assertTrue(warpPorts.contains(500))
        org.junit.Assert.assertTrue(warpPorts.contains(51820))
    }

    @Test
    fun `country catalog normalizes codes and city names`() {
        assertEquals("🇳🇱", CountryCatalog.flagEmoji("nl"))
        assertEquals("", CountryCatalog.flagEmoji("XX"))
        assertEquals("Нидерланды", CountryCatalog.countryNameRu("NL"))
        assertEquals("Амстердам", CountryCatalog.cityNameRu("Amsterdam"))
        assertEquals("🇳🇱 Нидерланды · Амстердам", CountryCatalog.locationTitle("NL", "Amsterdam"))
        assertNull(CountryCatalog.normalizeCode("T1"))
    }

    @Test
    fun `v2 location card title and protocol summary match v2 UI spec`() {
        val warpDefault = config(
            fileName = "WARPv2_97.conf",
            summary = "AWG 3.1 • Стандартный",
            provider = VpnProvider.CLOUDFLARE_WARP
        ).copy(content = "[Interface]\nContentPaddingAddition = 16-64\n")
        assertEquals("Cloudflare WARP · Авто", warpDefault.v2LocationCardTitle())
        assertEquals("WARP · Стандарт 3.1", warpDefault.protocolSummaryLabel())

        val protonCanada = config(
            fileName = "Proton_CA_Toronto_23_51820.conf",
            summary = "Proton VPN • AWG 3.1 • CA, Toronto • CA-FREE-23",
            provider = VpnProvider.PROTON_VPN,
            serverName = "CA-FREE-23",
            countryCode = "CA",
            city = "Toronto"
        )
        assertEquals("🇨🇦 Proton VPN · Канада (CA 23)", protonCanada.v2LocationCardTitle())
        assertEquals("Proton · WG + QUIC", protonCanada.protocolSummaryLabel())
    }

    @Test
    fun `self-hosted profile presentation labels and ports match AWG 3_1 max spec`() {
        val vpsWithHpk = config(
            fileName = "VPS_203.0.113.10_443.conf",
            summary = "Свой сервер • AWG 3.1 • 203.0.113.10:443",
            provider = VpnProvider.SELF_HOSTED,
            serverName = "203.0.113.10"
        ).copy(
            content = """
                [Interface]
                PrivateKey = cGFzc3dvcmQxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
                HeaderProtectionKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
                RandomTrailers = 1
                ContentPaddingAddition = 16-64

                [Peer]
                PublicKey = bm90YXJlYWxrZXkxMjM0NTY3ODkwMTIzNDU2Nzg5MDEyMzQ=
                Endpoint = 203.0.113.10:443
            """.trimIndent()
        )

        assertEquals("🖥️ Свой сервер · 203.0.113.10", vpsWithHpk.displayTitle())
        assertEquals("Свой сервер · 203.0.113.10", vpsWithHpk.v2LocationCardTitle())
        assertEquals(
            "Свой сервер · 203.0.113.10 · VPS_203.0.113.10_443.conf",
            vpsWithHpk.displayMetaLine()
        )
        assertEquals("AWG 3.1 Макс", vpsWithHpk.awgPresetShortLabel())
        assertEquals("VPS · AWG 3.1 Макс", vpsWithHpk.protocolSummaryLabel())

        val vpsRandomTrailersOnly = vpsWithHpk.copy(
            content = "[Interface]\nRandomTrailers = 1\n[Peer]\nEndpoint = 203.0.113.10:443"
        )
        assertEquals("AWG 3.1 Макс", vpsRandomTrailersOnly.awgPresetShortLabel())
        assertEquals("VPS · AWG 3.1 Макс", vpsRandomTrailersOnly.protocolSummaryLabel())

        val vpsPorts = availableEndpointPorts(VpnProvider.SELF_HOSTED)
        org.junit.Assert.assertTrue(vpsPorts.contains(443))
        org.junit.Assert.assertTrue(vpsPorts.contains(8443))
        org.junit.Assert.assertTrue(vpsPorts.contains(51820))
    }
}

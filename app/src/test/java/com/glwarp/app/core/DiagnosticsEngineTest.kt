package com.glwarp.app.core

import com.glwarp.app.model.DiagnosticCheckItem
import com.glwarp.app.model.DiagnosticCheckStatus
import com.glwarp.app.model.DiagnosticReport
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpnStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class DiagnosticsEngineTest {

    private suspend fun evaluateWith(
        vpnState: VpnConnectionState = VpnConnectionState.DISCONNECTED,
        networkStatus: DiagnosticCheckStatus = DiagnosticCheckStatus.OK,
        ruOk: Boolean = true,
        exampleOk: Boolean = true,
        cfOk: Boolean = true,
        googleOk: Boolean = true,
        largeOk: Boolean = true,
        onProbe: ((String) -> Unit)? = null
    ): DiagnosticsEngine.WhitelistProbeResult = DiagnosticsEngine.evaluateWhitelistMode(
        vpnState = vpnState,
        networkStatus = networkStatus,
        tcpProbe = { host, _, _ ->
            onProbe?.invoke(host)
            when (host) {
                "1.1.1.1" -> cfOk
                "8.8.8.8" -> googleOk
                else -> false
            }
        },
        smallHttpProbe = { url ->
            onProbe?.invoke(url)
            when {
                url.contains("ya.ru") || url.contains("gosuslugi.ru") -> ruOk
                url.contains("example.com") -> exampleOk
                else -> false
            }
        },
        largeDownloadProbe = { url ->
            onProbe?.invoke(url)
            largeOk
        }
    )

    @Test
    fun `blocking only 1_1_1_1 and 8_8_8_8 with working ya ru and example com is not full whitelist`() = runTest {
        val result = evaluateWith(
            ruOk = true,
            exampleOk = true,
            cfOk = false,
            googleOk = false,
            largeOk = true
        )

        assertFalse(result.suspected)
        assertFalse(result.detail.contains("Вероятен полный белый список"))
        assertTrue(result.detail.contains("не подтверждён"))
        assertTrue(result.detail.contains("1.1.1.1:443"))
    }

    @Test
    fun `ya ru working with all foreign targets dead is classified as full whitelist`() = runTest {
        val probesList = mutableListOf<String>()
        val result = evaluateWith(
            ruOk = true,
            exampleOk = false,
            cfOk = false,
            googleOk = false,
            largeOk = false,
            onProbe = { probesList += it }
        )

        assertEquals(DiagnosticCheckStatus.WARNING, result.status)
        assertTrue(result.suspected)
        assertTrue(result.detail.contains("полный белый список"))
        assertTrue(result.detail.contains("AWG/WARP/Proton"))
        assertTrue(probesList.any { it.contains("ya.ru") })
        assertTrue(probesList.any { it.contains("gosuslugi.ru") })
        assertTrue(probesList.any { it.contains("example.com") })
        assertTrue(probesList.contains("1.1.1.1"))
        assertTrue(probesList.contains("8.8.8.8"))
        assertTrue(probesList.any { it.contains("__down?bytes=") })
    }

    @Test
    fun `small requests passing but large download breaking is partial filtering`() = runTest {
        val probes = DiagnosticsEngine.WhitelistProbes(
            ruControlOk = true,
            exampleOk = true,
            cfTcpOk = true,
            googleTcpOk = true,
            largeDownloadOk = false
        )
        val result = DiagnosticsEngine.classifyWhitelistProbes(probes)

        assertEquals(DiagnosticCheckStatus.WARNING, result.status)
        assertFalse(result.suspected)
        assertTrue(result.detail.contains("Частичная фильтрация"))
        assertTrue(result.detail.contains("обрыв"))
        assertFalse(result.detail.contains("Вероятен полный белый список"))
    }

    @Test
    fun `no internet when even RU control sites are unreachable`() = runTest {
        val result = evaluateWith(
            ruOk = false,
            exampleOk = false,
            cfOk = false,
            googleOk = false,
            largeOk = false
        )

        assertFalse(result.suspected)
        assertTrue(result.detail.contains("Нет интернета"))
    }

    @Test
    fun `no whitelist when everything works`() = runTest {
        val result = evaluateWith()

        assertEquals(DiagnosticCheckStatus.OK, result.status)
        assertFalse(result.suspected)
        assertTrue(result.detail.contains("БС не обнаружен"))
    }

    @Test
    fun `evaluateWhitelistMode warns without probing when network is unavailable or VPN active`() = runTest {
        var probed = false

        val errorResult = evaluateWith(
            networkStatus = DiagnosticCheckStatus.ERROR,
            onProbe = { probed = true }
        )
        assertFalse(probed)
        assertEquals(DiagnosticCheckStatus.WARNING, errorResult.status)
        assertFalse(errorResult.suspected)
        assertTrue(errorResult.detail.contains("Нет активной сети"))

        val warningResult = evaluateWith(
            networkStatus = DiagnosticCheckStatus.WARNING,
            onProbe = { probed = true }
        )
        assertFalse(probed)
        assertEquals(DiagnosticCheckStatus.WARNING, warningResult.status)
        assertFalse(warningResult.suspected)
        assertTrue(warningResult.detail.contains("проверка БС пропущена"))

        val connectedResult = evaluateWith(
            vpnState = VpnConnectionState.CONNECTED,
            onProbe = { probed = true }
        )
        assertFalse(probed)
        assertEquals(DiagnosticCheckStatus.OK, connectedResult.status)
        assertFalse(connectedResult.suspected)
        assertTrue(connectedResult.detail.contains("пропускается при активном VPN"))
    }

    @Test
    fun `Telegram reachability requires IPv4 DC2 or DC4 and DC5 alone is not enough`() {
        assertFalse(
            DiagnosticsEngine.isTelegramReachable(
                DiagnosticsEngine.TelegramDcProbeResult(dc5Ok = true)
            )
        )
        assertTrue(
            DiagnosticsEngine.isTelegramReachable(
                DiagnosticsEngine.TelegramDcProbeResult(dc2Ok = true)
            )
        )
        assertTrue(
            DiagnosticsEngine.isTelegramReachable(
                DiagnosticsEngine.TelegramDcProbeResult(dc4Ok = true)
            )
        )
        assertFalse(
            DiagnosticsEngine.isTelegramReachable(
                DiagnosticsEngine.TelegramDcProbeResult()
            )
        )
    }

    @Test
    fun `neutral connectivity probes use fast non-Telegram 204 endpoints`() {
        val probes = DiagnosticsEngine.NEUTRAL_CONNECTIVITY_PROBES
        assertTrue(probes.size >= 2)
        for ((url, timeoutSec) in probes) {
            assertTrue(url.startsWith("https://"))
            assertTrue(url.contains("generate_204"))
            assertFalse(url.contains("telegram", ignoreCase = true))
            assertTrue(timeoutSec in 2L..4L)
        }
    }

    @Test
    fun `buildSummary prioritizes whitelistSuspected over other summary branches`() {
        val report = DiagnosticReport(
            checks = listOf(
                DiagnosticCheckItem("network", "Сеть устройства", DiagnosticCheckStatus.OK, "Wi-Fi"),
                DiagnosticCheckItem("whitelist", "Режим белых списков (БС)", DiagnosticCheckStatus.WARNING, "Недоступно"),
                DiagnosticCheckItem("mirrors", "Серверы ключей WARP", DiagnosticCheckStatus.ERROR, "0 из 3")
            ),
            whitelistSuspected = true
        )

        val (title, advice) = DiagnosticsEngine.buildSummary(
            report = report,
            vpnStatus = VpnStatus(state = VpnConnectionState.DISCONNECTED)
        )

        assertEquals("Возможен полный режим белых списков (БС)", title)
        assertTrue(advice.contains("полным БС"))
        assertTrue(advice.contains("ya.ru"))
    }

    @Test
    fun `buildSummary flags Telegram failure when connected with working handshake`() {
        val report = DiagnosticReport(
            checks = listOf(
                DiagnosticCheckItem("network", "Сеть устройства", DiagnosticCheckStatus.OK, "Мобильная сеть + VPN"),
                DiagnosticCheckItem("whitelist", "Режим белых списков (БС)", DiagnosticCheckStatus.OK, "Пропущено"),
                DiagnosticCheckItem("tunnel", "Туннель и Handshake", DiagnosticCheckStatus.OK, "Подключён"),
                DiagnosticCheckItem("telegram", "Доступ к Telegram", DiagnosticCheckStatus.ERROR, "Не отвечает")
            ),
            whitelistSuspected = false
        )

        val (title, advice) = DiagnosticsEngine.buildSummary(
            report = report,
            vpnStatus = VpnStatus(state = VpnConnectionState.CONNECTED)
        )

        assertEquals("Туннель поднят, но трафик/Telegram не проходит", title)
        assertTrue(advice.contains("Сменить SNI"))
    }

    @Test
    fun `DNS_FAIL and TCP_FAIL are distinguished honestly`() {
        val dnsFail = DiagnosticsEngine.TunnelTrafficCheckResult(
            httpsOk = true,
            telegramOk = false,
            warpActive = false,
            payload48kOk = false,
            dnsOk = false
        )
        assertEquals("DNS_FAIL", dnsFail.failureType)

        val tcpFail = DiagnosticsEngine.TunnelTrafficCheckResult(
            httpsOk = false,
            telegramOk = false,
            warpActive = false,
            payload48kOk = false,
            dnsOk = false
        )
        assertEquals("TCP_FAIL", tcpFail.failureType)

        val ok = DiagnosticsEngine.TunnelTrafficCheckResult(
            httpsOk = true,
            telegramOk = true,
            warpActive = true,
            payload48kOk = true,
            dnsOk = true
        )
        assertNull(ok.failureType)

        val addresses = listOf(InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)))
        assertTrue(DiagnosticsEngine.probeDnsResolution("cloudflare.com") { addresses })
        assertFalse(
            DiagnosticsEngine.probeDnsResolution("cloudflare.com") {
                throw java.net.UnknownHostException("dns blocked")
            }
        )
        assertFalse(DiagnosticsEngine.probeDnsResolution("cloudflare.com") { emptyList() })
    }

    @Test
    fun `UDP endpoint check honestly reports not verified instead of false OK`() {
        val (status, detail) = DiagnosticsEngine.evaluateUdpEndpointStatus(
            endpoint = "162.159.192.1:2408",
            resolvedHostAddress = "162.159.192.1"
        )
        assertEquals(DiagnosticCheckStatus.WARNING, status)
        assertTrue(detail.contains("Не проверено (UDP)"))
        assertFalse(detail.contains("сокет готов"))

        val (invalidStatus, _) = DiagnosticsEngine.evaluateUdpEndpointStatus("not-an-endpoint")
        assertEquals(DiagnosticCheckStatus.ERROR, invalidStatus)
    }

    @Test
    fun `countryCodeToFlagEmoji and formatExitBadge handle valid and invalid codes`() {
        assertEquals("\uD83C\uDDF3\uD83C\uDDF1", DiagnosticsEngine.countryCodeToFlagEmoji("NL"))
        assertEquals("\uD83C\uDDFA\uD83C\uDDF8", DiagnosticsEngine.countryCodeToFlagEmoji("us"))
        assertEquals("", DiagnosticsEngine.countryCodeToFlagEmoji("XX"))
        assertEquals("", DiagnosticsEngine.countryCodeToFlagEmoji("T1"))
        assertEquals("", DiagnosticsEngine.countryCodeToFlagEmoji(""))
        assertEquals("", DiagnosticsEngine.countryCodeToFlagEmoji(null))
        assertEquals("", DiagnosticsEngine.countryCodeToFlagEmoji("USA"))

        assertEquals(
            "\uD83C\uDDF3\uD83C\uDDF1 Нидерланды • AMS",
            DiagnosticsEngine.formatExitBadge("nl", "ams")
        )
        assertEquals(
            "\uD83C\uDDF3\uD83C\uDDF1 Нидерланды (NL)",
            DiagnosticsEngine.formatCountry("NL")
        )
    }

    @Test
    fun `coloCountry maps cloudflare edge codes to their ISO country`() {
        assertEquals("NL", DiagnosticsEngine.coloCountry("AMS"))
        assertEquals("SE", DiagnosticsEngine.coloCountry("ARN"))
        assertEquals("DE", DiagnosticsEngine.coloCountry("FRA"))
        assertEquals("FI", DiagnosticsEngine.coloCountry("HEL"))
        assertEquals("GB", DiagnosticsEngine.coloCountry("LHR"))
        assertEquals("NL", DiagnosticsEngine.coloCountry(" ams "))
        assertNull(DiagnosticsEngine.coloCountry("XYZ"))
        assertNull(DiagnosticsEngine.coloCountry(""))
        assertNull(DiagnosticsEngine.coloCountry(null))
    }

    @Test
    fun `resolveExitCountry prefers colo for WARP and loc for Proton`() {
        // WARP exits through Cloudflare, so the colo datacenter is more trustworthy than trace loc
        assertEquals("SE", DiagnosticsEngine.resolveExitCountry(loc = "RU", colo = "ARN", preferColo = true))
        // Proton reports the real exit via loc, the colo is only a fallback
        assertEquals("NL", DiagnosticsEngine.resolveExitCountry(loc = "NL", colo = "ARN", preferColo = false))
        // Missing colo falls back to loc even when colo is preferred
        assertEquals("DE", DiagnosticsEngine.resolveExitCountry(loc = "DE", colo = null, preferColo = true))
        // Missing loc falls back to colo even when loc is preferred
        assertEquals("FI", DiagnosticsEngine.resolveExitCountry(loc = null, colo = "HEL", preferColo = false))
        // Placeholder loc values are ignored
        assertEquals("GB", DiagnosticsEngine.resolveExitCountry(loc = "t1", colo = "LHR", preferColo = false))
        assertNull(DiagnosticsEngine.resolveExitCountry(loc = "XX", colo = null, preferColo = false))
        assertNull(DiagnosticsEngine.resolveExitCountry(loc = " ", colo = "", preferColo = true))
        assertNull(DiagnosticsEngine.resolveExitCountry(loc = null, colo = null, preferColo = true))
    }

    @Test
    fun `resolveExitCountryForProvider handles WARP PROTON and SELF_HOSTED geo mismatches`() {
        // WARP prefers colo over loc
        assertEquals("SE", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.CLOUDFLARE_WARP, loc = "RU", colo = "ARN"))
        assertEquals("DE", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.CLOUDFLARE_WARP, loc = "DE", colo = null))
        // Proton prefers loc over colo
        assertEquals("NL", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.PROTON_VPN, loc = "NL", colo = "ARN"))
        assertEquals("FI", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.PROTON_VPN, loc = null, colo = "HEL"))
        // Self-hosted overrides RU/BY trace loc when Cloudflare colo is foreign
        assertEquals("NL", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.SELF_HOSTED, loc = "RU", colo = "AMS"))
        assertEquals("NL", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.SELF_HOSTED, loc = "by", colo = "ams"))
        // Self-hosted keeps real non-RU/BY loc even when colo differs
        assertEquals("DE", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.SELF_HOSTED, loc = "DE", colo = "AMS"))
        // Self-hosted keeps RU when colo is also RU or unknown
        assertEquals("RU", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.SELF_HOSTED, loc = "RU", colo = "DME"))
        assertEquals("RU", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.SELF_HOSTED, loc = "RU", colo = null))
        // Placeholder loc falls back to colo
        assertEquals("GB", DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.SELF_HOSTED, loc = "XX", colo = "LHR"))
        assertNull(DiagnosticsEngine.resolveExitCountryForProvider(VpnProvider.SELF_HOSTED, loc = "T1", colo = null))
    }

    @Test
    fun `formatExitBadge falls back to the raw code and keeps colo for unknown countries`() {
        assertEquals("", DiagnosticsEngine.formatExitBadge(null, "AMS"))
        assertEquals("", DiagnosticsEngine.formatExitBadge("  ", "AMS"))
        assertEquals("XX • AMS", DiagnosticsEngine.formatExitBadge("XX", "AMS"))
        assertEquals("T1 • AMS", DiagnosticsEngine.formatExitBadge("t1", "ams"))
        assertEquals("\uD83C\uDDF3\uD83C\uDDF1 Нидерланды", DiagnosticsEngine.formatExitBadge("nl", null))
    }
}

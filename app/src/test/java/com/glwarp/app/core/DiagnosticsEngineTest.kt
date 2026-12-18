package com.glwarp.app.core

import com.glwarp.app.model.DiagnosticCheckItem
import com.glwarp.app.model.DiagnosticCheckStatus
import com.glwarp.app.model.DiagnosticReport
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsEngineTest {

    @Test
    fun `evaluateWhitelistMode flags whitelist when disconnected with active network and both probes fail`() = runTest {
        val probedTargets = mutableListOf<Triple<String, Int, Int>>()

        val result = DiagnosticsEngine.evaluateWhitelistMode(
            vpnState = VpnConnectionState.DISCONNECTED,
            networkStatus = DiagnosticCheckStatus.OK
        ) { host, port, timeoutMs ->
            probedTargets += Triple(host, port, timeoutMs)
            false
        }

        assertEquals(DiagnosticCheckStatus.WARNING, result.status)
        assertTrue(result.suspected)
        assertTrue(result.detail.contains("режим белых списков"))
        assertEquals(
            setOf(Triple("1.1.1.1", 443, 2500), Triple("8.8.8.8", 443, 2500)),
            probedTargets.toSet()
        )
    }

    @Test
    fun `evaluateWhitelistMode returns OK and not suspected when both probes succeed`() = runTest {
        val result = DiagnosticsEngine.evaluateWhitelistMode(
            vpnState = VpnConnectionState.DISCONNECTED,
            networkStatus = DiagnosticCheckStatus.OK
        ) { _, _, _ -> true }

        assertEquals(DiagnosticCheckStatus.OK, result.status)
        assertFalse(result.suspected)
        assertTrue(result.detail.contains("признаков режима белых списков нет"))
    }

    @Test
    fun `evaluateWhitelistMode returns OK and not suspected when only one probe succeeds`() = runTest {
        val onlyCloudflare = DiagnosticsEngine.evaluateWhitelistMode(
            vpnState = VpnConnectionState.DISCONNECTED,
            networkStatus = DiagnosticCheckStatus.OK
        ) { host, _, _ -> host == "1.1.1.1" }

        assertEquals(DiagnosticCheckStatus.OK, onlyCloudflare.status)
        assertFalse(onlyCloudflare.suspected)
        assertTrue(onlyCloudflare.detail.contains("1.1.1.1:443 отвечает"))
        assertTrue(onlyCloudflare.detail.contains("8.8.8.8:443 недоступен"))

        val onlyGoogle = DiagnosticsEngine.evaluateWhitelistMode(
            vpnState = VpnConnectionState.DISCONNECTED,
            networkStatus = DiagnosticCheckStatus.OK
        ) { host, _, _ -> host == "8.8.8.8" }

        assertEquals(DiagnosticCheckStatus.OK, onlyGoogle.status)
        assertFalse(onlyGoogle.suspected)
        assertTrue(onlyGoogle.detail.contains("8.8.8.8:443 отвечает"))
        assertTrue(onlyGoogle.detail.contains("1.1.1.1:443 недоступен"))
    }

    @Test
    fun `evaluateWhitelistMode warns without flagging whitelist when network is ERROR or WARNING`() = runTest {
        var probed = false

        val errorResult = DiagnosticsEngine.evaluateWhitelistMode(
            vpnState = VpnConnectionState.DISCONNECTED,
            networkStatus = DiagnosticCheckStatus.ERROR
        ) { _, _, _ ->
            probed = true
            false
        }

        assertFalse(probed)
        assertEquals(DiagnosticCheckStatus.WARNING, errorResult.status)
        assertFalse(errorResult.suspected)
        assertTrue(errorResult.detail.contains("Нет активной сети"))

        val warningResult = DiagnosticsEngine.evaluateWhitelistMode(
            vpnState = VpnConnectionState.DISCONNECTED,
            networkStatus = DiagnosticCheckStatus.WARNING
        ) { _, _, _ ->
            probed = true
            false
        }

        assertFalse(probed)
        assertEquals(DiagnosticCheckStatus.WARNING, warningResult.status)
        assertFalse(warningResult.suspected)
        assertTrue(warningResult.detail.contains("проверка БС пропущена"))
    }

    @Test
    fun `evaluateWhitelistMode skips probe when VPN is connected`() = runTest {
        var probed = false

        val result = DiagnosticsEngine.evaluateWhitelistMode(
            vpnState = VpnConnectionState.CONNECTED,
            networkStatus = DiagnosticCheckStatus.OK
        ) { _, _, _ ->
            probed = true
            false
        }

        assertFalse(probed)
        assertEquals(DiagnosticCheckStatus.OK, result.status)
        assertFalse(result.suspected)
        assertTrue(result.detail.contains("пропускается при активном VPN"))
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

        assertEquals("Возможен режим белых списков (БС)", title)
        assertTrue(advice.contains("1.1.1.1:443 и 8.8.8.8:443"))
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
}

package com.glwarp.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppBackStackTest {

    @Test
    fun `full chain CONNECT to CONFIGS to GENERATOR to SETTINGS pops back step by step`() {
        var stack = AppBackStack.INITIAL
        assertEquals(listOf(AppRoute.CONNECT), stack)

        stack = AppBackStack.navigateTo(stack, AppRoute.CONFIGS)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.CONFIGS), stack)

        stack = AppBackStack.navigateTo(stack, AppRoute.GENERATOR)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.CONFIGS, AppRoute.GENERATOR), stack)

        stack = AppBackStack.navigateTo(stack, AppRoute.SETTINGS)
        assertEquals(
            listOf(AppRoute.CONNECT, AppRoute.CONFIGS, AppRoute.GENERATOR, AppRoute.SETTINGS),
            stack
        )

        stack = AppBackStack.popBack(stack)
        assertEquals(AppRoute.GENERATOR, stack.last())

        stack = AppBackStack.popBack(stack)
        assertEquals(AppRoute.CONFIGS, stack.last())

        stack = AppBackStack.popBack(stack)
        assertEquals(AppRoute.CONNECT, stack.last())
        assertEquals(AppBackStack.INITIAL, stack)
    }

    @Test
    fun `CONNECT to SETTINGS pops back to CONNECT`() {
        var stack = AppBackStack.navigateTo(AppBackStack.INITIAL, AppRoute.SETTINGS)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.SETTINGS), stack)

        stack = AppBackStack.popBack(stack)
        assertEquals(listOf(AppRoute.CONNECT), stack)
    }

    @Test
    fun `CONNECT to GENERATOR to SETTINGS pops back through GENERATOR to CONNECT`() {
        var stack = AppBackStack.navigateTo(AppBackStack.INITIAL, AppRoute.GENERATOR)
        stack = AppBackStack.navigateTo(stack, AppRoute.SETTINGS)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.GENERATOR, AppRoute.SETTINGS), stack)

        stack = AppBackStack.popBack(stack)
        assertEquals(AppRoute.GENERATOR, stack.last())

        stack = AppBackStack.popBack(stack)
        assertEquals(AppRoute.CONNECT, stack.last())
    }

    @Test
    fun `selecting CONFIGS tab from GENERATOR pops back to CONFIGS`() {
        val fromConfigs = listOf(AppRoute.CONNECT, AppRoute.CONFIGS, AppRoute.GENERATOR)
        val afterTabFromConfigs = AppBackStack.selectBottomTab(fromConfigs, AppRoute.CONFIGS)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.CONFIGS), afterTabFromConfigs)

        val directToGenerator = listOf(AppRoute.CONNECT, AppRoute.GENERATOR)
        val afterTabDirect = AppBackStack.selectBottomTab(directToGenerator, AppRoute.CONFIGS)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.CONFIGS), afterTabDirect)
    }

    @Test
    fun `navigating to already visited route avoids duplicates and keeps back navigation`() {
        var stack = AppBackStack.INITIAL
        stack = AppBackStack.navigateTo(stack, AppRoute.CONFIGS)
        stack = AppBackStack.navigateTo(stack, AppRoute.SETTINGS)
        stack = AppBackStack.navigateTo(stack, AppRoute.CONFIGS)

        assertEquals(stack.size, stack.distinct().size)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.SETTINGS, AppRoute.CONFIGS), stack)

        val popped = AppBackStack.popBack(stack)
        assertEquals(AppRoute.SETTINGS, popped.last())
    }

    @Test
    fun `extractEndpoint parses endpoint line and returns null when absent`() {
        val withEndpoint = GeneratedConfig(
            id = "cfg-1",
            fileName = "warp_test.conf",
            content = """
                [Interface]
                PrivateKey = abc=

                [Peer]
                PublicKey = def=
                Endpoint = 162.159.192.1:2408
                AllowedIPs = 0.0.0.0/0
            """.trimIndent(),
            target = GeneratorTarget.AWG_V2,
            createdAtMillis = 1_000L,
            summary = "test"
        )
        assertEquals("162.159.192.1:2408", withEndpoint.extractEndpoint())

        val withoutEndpoint = withEndpoint.copy(
            id = "cfg-2",
            content = """
                [Interface]
                PrivateKey = abc=

                [Peer]
                PublicKey = def=
                AllowedIPs = 0.0.0.0/0
            """.trimIndent()
        )
        assertNull(withoutEndpoint.extractEndpoint())
    }

    @Test
    fun `navigating to SETTINGS_TUNER from CONNECT and DIAGNOSTICS pops back cleanly`() {
        var fromConnect = AppBackStack.navigateTo(AppBackStack.INITIAL, AppRoute.SETTINGS_TUNER)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.SETTINGS_TUNER), fromConnect)
        fromConnect = AppBackStack.popBack(fromConnect)
        assertEquals(listOf(AppRoute.CONNECT), fromConnect)

        var fromDiagnostics = AppBackStack.navigateTo(AppBackStack.INITIAL, AppRoute.DIAGNOSTICS)
        fromDiagnostics = AppBackStack.navigateTo(fromDiagnostics, AppRoute.SETTINGS_TUNER)
        assertEquals(
            listOf(AppRoute.CONNECT, AppRoute.DIAGNOSTICS, AppRoute.SETTINGS_TUNER),
            fromDiagnostics
        )
        fromDiagnostics = AppBackStack.popBack(fromDiagnostics)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.DIAGNOSTICS), fromDiagnostics)
    }

    @Test
    fun `navigating to VPS_DEPLOY from CONNECT and CONFIGS pops back cleanly`() {
        var fromConnect = AppBackStack.navigateTo(AppBackStack.INITIAL, AppRoute.VPS_DEPLOY)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.VPS_DEPLOY), fromConnect)
        fromConnect = AppBackStack.popBack(fromConnect)
        assertEquals(listOf(AppRoute.CONNECT), fromConnect)

        var fromConfigs = AppBackStack.navigateTo(AppBackStack.INITIAL, AppRoute.CONFIGS)
        fromConfigs = AppBackStack.navigateTo(fromConfigs, AppRoute.VPS_DEPLOY)
        assertEquals(
            listOf(AppRoute.CONNECT, AppRoute.CONFIGS, AppRoute.VPS_DEPLOY),
            fromConfigs
        )
        fromConfigs = AppBackStack.popBack(fromConfigs)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.CONFIGS), fromConfigs)
    }

    @Test
    fun `MY_SERVER tab and VPS_DEPLOY back navigation work cleanly`() {
        var stack = AppBackStack.selectBottomTab(AppBackStack.INITIAL, AppRoute.MY_SERVER)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.MY_SERVER), stack)

        stack = AppBackStack.navigateTo(stack, AppRoute.VPS_DEPLOY)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.MY_SERVER, AppRoute.VPS_DEPLOY), stack)

        val poppedToMyServer = AppBackStack.selectBottomTab(stack, AppRoute.MY_SERVER)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.MY_SERVER), poppedToMyServer)

        val configsStack = listOf(AppRoute.CONNECT, AppRoute.CONFIGS, AppRoute.VPS_DEPLOY)
        val poppedToConfigs = AppBackStack.selectBottomTab(configsStack, AppRoute.CONFIGS)
        assertEquals(listOf(AppRoute.CONNECT, AppRoute.CONFIGS), poppedToConfigs)
    }
}

package com.glwarp.app.core

import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.VpsAuthMethod
import com.glwarp.app.model.VpsDeployRequest
import com.glwarp.app.model.VpsMaskOption
import com.glwarp.app.vpn.AwgConfigSanitizer
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.StringReader

class VpsDeployEngineTest {

    private fun buildFullAwg31ServerConf(
        privateKey: String = KeyPair().privateKey.toBase64(),
        publicKey: String = KeyPair().publicKey.toBase64(),
        headerProtectionKey: String = KeyPair().publicKey.toBase64(),
        endpoint: String = "203.0.113.10:443"
    ): String = """
        [Interface]
        PrivateKey = $privateKey
        Address = 10.66.66.2/32
        DNS = 1.1.1.1, 1.0.0.1
        MTU = 1280
        Jc = 6
        Jmin = 20
        Jmax = 70
        S1 = 24
        S2 = 42
        S3 = 18
        S4 = 16
        H1 = 123456789
        H2 = 623456789
        H3 = 1123456789
        H4 = 1623456789
        I1 = <b 0xc00000000108><r 32><t><r 24>
        HeaderProtectionKey = $headerProtectionKey
        RandomTrailers = 1
        ContentPaddingAddition = 16-64
        RekeyAfterTime = 110-140
        RekeyTimeout = 4-7
        RejectAfterTime = 165-195
        KeepaliveTimeout = 8-14
        MaxHandshakeAttempts = 18-24

        [Peer]
        PublicKey = $publicKey
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = $endpoint
        PersistentKeepalive = 25
    """.trimIndent()

    @Test
    fun `extractConfigFromOutput extracts conf between markers surrounded by noise`() {
        val sampleConf = buildFullAwg31ServerConf()
        val rawOutput = """
            Get:1 http://archive.ubuntu.com/ubuntu noble InRelease [256 kB]
            [GLWARP-STEP 2/7] Сборка amneziawg-go...
            go build -trimpath -o amneziawg-go .
            [GLWARP-STEP 7/7] Готово!
            ${VpsDeployEngine.CONFIG_BEGIN_MARKER}
            $sampleConf
            ${VpsDeployEngine.CONFIG_END_MARKER}
            ${VpsDeployEngine.URI_BEGIN_MARKER}
            wg://203.0.113.10:443?private_key=abc&public_key=def#glwarp-1
            ${VpsDeployEngine.URI_END_MARKER}
            Done.
        """.trimIndent()

        val extracted = VpsDeployEngine.extractConfigFromOutput(rawOutput)
        assertEquals(sampleConf, extracted)
    }

    @Test
    fun `extractConfigFromOutput supports both CRLF and LF line endings`() {
        val sampleConf = "[Interface]\nPrivateKey = abc=\nAddress = 10.66.66.2/32\n\n[Peer]\nPublicKey = def=\nEndpoint = 203.0.113.10:443"
        val crlfOutput = "noise\r\n" +
            "${VpsDeployEngine.CONFIG_BEGIN_MARKER}\r\n" +
            sampleConf.replace("\n", "\r\n") + "\r\n" +
            "${VpsDeployEngine.CONFIG_END_MARKER}\r\n" +
            "trailing noise\r\n"

        val lfOutput = "noise\n" +
            "${VpsDeployEngine.CONFIG_BEGIN_MARKER}\n" +
            sampleConf + "\n" +
            "${VpsDeployEngine.CONFIG_END_MARKER}\n" +
            "trailing noise\n"

        assertEquals(sampleConf, VpsDeployEngine.extractConfigFromOutput(crlfOutput))
        assertEquals(sampleConf, VpsDeployEngine.extractConfigFromOutput(lfOutput))
    }

    @Test
    fun `extractConfigFromOutput throws IllegalStateException when markers missing or content empty`() {
        val cases = listOf(
            "regular log output without markers",
            "${VpsDeployEngine.CONFIG_BEGIN_MARKER}\n[Interface]\nPrivateKey = abc",
            "${VpsDeployEngine.CONFIG_BEGIN_MARKER}\n   \n\t\n${VpsDeployEngine.CONFIG_END_MARKER}"
        )
        for (input in cases) {
            try {
                VpsDeployEngine.extractConfigFromOutput(input)
                fail("Expected IllegalStateException for input: $input")
            } catch (_: IllegalStateException) {
                // expected
            }
        }
    }

    @Test
    fun `extractUriFromOutput returns wg URI between markers and null when absent`() {
        val uri = "wg://203.0.113.10:443?private_key=abc&public_key=def#glwarp-1"
        val output = """
            [INFO] Done
            ${VpsDeployEngine.URI_BEGIN_MARKER}
            $uri
            ${VpsDeployEngine.URI_END_MARKER}
        """.trimIndent()

        assertEquals(uri, VpsDeployEngine.extractUriFromOutput(output))
        assertNull(VpsDeployEngine.extractUriFromOutput("no uri block here"))
        assertNull(
            VpsDeployEngine.extractUriFromOutput(
                "${VpsDeployEngine.URI_BEGIN_MARKER}\n   \n${VpsDeployEngine.URI_END_MARKER}"
            )
        )
    }

    @Test
    fun `parseStepLine parses valid step marker and returns null for regular lines`() {
        assertEquals(
            Triple(3, 7, "Установка amneziawg-tools..."),
            VpsDeployEngine.parseStepLine("[GLWARP-STEP 3/7] Установка amneziawg-tools...")
        )
        assertEquals(
            Triple(1, 7, "Проверка системы"),
            VpsDeployEngine.parseStepLine("  [GLWARP-STEP 1/7] Проверка системы  ")
        )
        assertNull(VpsDeployEngine.parseStepLine("Setting up build-essential (12.10)..."))
        assertNull(VpsDeployEngine.parseStepLine("[INFO] Все зависимости установлены"))
        assertNull(VpsDeployEngine.parseStepLine("[GLWARP-STEP 3/0] Некорректный шаг"))
        assertNull(VpsDeployEngine.parseStepLine(""))
    }

    @Test
    fun `applyClientMaskAndBuildProfile preserves full AWG 3_1 server params across all VpsMaskOptions`() {
        val privKey = KeyPair().privateKey.toBase64()
        val pubKey = KeyPair().publicKey.toBase64()
        val hpk = KeyPair().publicKey.toBase64()
        val rawConf = buildFullAwg31ServerConf(
            privateKey = privKey,
            publicKey = pubKey,
            headerProtectionKey = hpk,
            endpoint = "203.0.113.10:443"
        )

        fun assertServerAwg31Invariants(content: String) {
            val validation = AwgConfigValidator.validate(content)
            assertTrue("Validation failed: ${validation.errors}", validation.valid)
            val parsed = Config.parse(BufferedReader(StringReader(content)))
            assertNotNull(parsed)

            val lines = content.lines().map { it.trim() }
            assertTrue(lines.contains("HeaderProtectionKey = $hpk"))
            assertTrue(lines.contains("RandomTrailers = 1"))
            assertTrue(lines.contains("S1 = 24"))
            assertTrue(lines.contains("S2 = 42"))
            assertTrue(lines.contains("S3 = 18"))
            assertTrue(lines.contains("S4 = 16"))
            assertTrue(lines.contains("H1 = 123456789"))
            assertTrue(lines.contains("H2 = 623456789"))
            assertTrue(lines.contains("H3 = 1123456789"))
            assertTrue(lines.contains("H4 = 1623456789"))
            assertTrue(lines.contains("Jc = 6"))
            assertTrue(lines.contains("Jmin = 20"))
            assertTrue(lines.contains("Jmax = 70"))
            assertTrue(lines.contains("ContentPaddingAddition = 16-64"))
            assertTrue(lines.contains("RekeyAfterTime = 110-140"))
            assertTrue(lines.contains("RekeyTimeout = 4-7"))
            assertTrue(lines.contains("RejectAfterTime = 165-195"))
            assertTrue(lines.contains("KeepaliveTimeout = 8-14"))
            assertTrue(lines.contains("MaxHandshakeAttempts = 18-24"))
            assertEquals("203.0.113.10:443", AwgConfigSanitizer.extractEndpoint(content))
        }

        // 1. QUIC with custom SNI domain
        val quicCustom = VpsDeployEngine.applyClientMaskAndBuildProfile(
            rawServerClientConf = rawConf,
            maskOption = VpsMaskOption.QUIC,
            customSniDomain = "gosuslugi.ru",
            hostLabel = "203.0.113.10",
            profileName = "Мой VPS"
        )
        assertEquals(VpnProvider.SELF_HOSTED, quicCustom.provider)
        assertEquals("gosuslugi.ru", quicCustom.usedSniDomain)
        assertEquals("gosuslugi.ru", QuicMaskGenerator.extractSniFromConfig(quicCustom.content))
        assertEquals("Мой VPS", quicCustom.customTitle)
        assertServerAwg31Invariants(quicCustom.content)

        // 2. QUIC with auto SNI
        val quicAuto = VpsDeployEngine.applyClientMaskAndBuildProfile(
            rawServerClientConf = rawConf,
            maskOption = VpsMaskOption.QUIC,
            customSniDomain = "   ",
            hostLabel = "203.0.113.10",
            profileName = null
        )
        assertEquals(VpnProvider.SELF_HOSTED, quicAuto.provider)
        assertNotNull(quicAuto.usedSniDomain)
        assertTrue(quicAuto.usedSniDomain in ConfigGenerator.neutralRuDomains)
        assertEquals(quicAuto.usedSniDomain, QuicMaskGenerator.extractSniFromConfig(quicAuto.content))
        assertServerAwg31Invariants(quicAuto.content)

        // 3. STUN
        val stunProfile = VpsDeployEngine.applyClientMaskAndBuildProfile(
            rawServerClientConf = rawConf,
            maskOption = VpsMaskOption.STUN,
            customSniDomain = null,
            hostLabel = "203.0.113.10",
            profileName = null
        )
        assertEquals(VpnProvider.SELF_HOSTED, stunProfile.provider)
        assertNull(stunProfile.usedSniDomain)
        val stunI1 = stunProfile.content.lines().first { it.trim().startsWith("I1 =") }
        assertTrue("STUN magic cookie missing in: $stunI1", stunI1.lowercase().contains("2112a442"))
        assertServerAwg31Invariants(stunProfile.content)

        // 4. DNS
        val dnsProfile = VpsDeployEngine.applyClientMaskAndBuildProfile(
            rawServerClientConf = rawConf,
            maskOption = VpsMaskOption.DNS,
            customSniDomain = null,
            hostLabel = "203.0.113.10",
            profileName = null
        )
        assertEquals(VpnProvider.SELF_HOSTED, dnsProfile.provider)
        assertNull(dnsProfile.usedSniDomain)
        val dnsI1 = dnsProfile.content.lines().first { it.trim().startsWith("I1 =") }
        assertTrue("DNS flags 0120 missing in: $dnsI1", dnsI1.lowercase().contains("0120"))
        assertServerAwg31Invariants(dnsProfile.content)

        // 5. NONE
        val noneProfile = VpsDeployEngine.applyClientMaskAndBuildProfile(
            rawServerClientConf = rawConf,
            maskOption = VpsMaskOption.NONE,
            customSniDomain = null,
            hostLabel = "203.0.113.10",
            profileName = null
        )
        assertEquals(VpnProvider.SELF_HOSTED, noneProfile.provider)
        assertNull(noneProfile.usedSniDomain)
        assertTrue(noneProfile.content.contains("I1 = <b 0xc00000000108><r 32><t><r 24>"))
        assertServerAwg31Invariants(noneProfile.content)
    }

    @Test
    fun `scrubSecrets redacts password and passphrase`() {
        val secretPass = "SuperSecretPass!2026"
        val secretPhrase = "MyKeyPassphrase#99"
        val line = "sudo auth failed for password=$secretPass and passphrase=$secretPhrase"

        val scrubbed = VpsDeployEngine.scrubSecrets(line, listOf(secretPass, secretPhrase))
        assertFalse(scrubbed.contains(secretPass))
        assertFalse(scrubbed.contains(secretPhrase))
        assertEquals("sudo auth failed for password=*** and passphrase=***", scrubbed)
    }

    @Test
    fun `VpsDeployRequest toString redacts password privateKeyPem and privateKeyPassphrase`() {
        val password = "TopSecretPassword123!"
        val privateKeyPem = "-----BEGIN OPENSSH PRIVATE KEY-----\nSENSITIVE_KEY_BODY\n-----END OPENSSH PRIVATE KEY-----"
        val passphrase = "KeyUnlockPassphrase456!"

        val request = VpsDeployRequest(
            host = "203.0.113.10",
            sshPort = 2222,
            username = "root",
            authMethod = VpsAuthMethod.SSH_KEY,
            password = password,
            privateKeyPem = privateKeyPem,
            privateKeyPassphrase = passphrase,
            udpPort = 443,
            maskOption = VpsMaskOption.QUIC,
            customSniDomain = "yandex.ru",
            profileName = "DE-VPS"
        )

        val repr = request.toString()
        assertFalse(repr.contains(password))
        assertFalse(repr.contains("SENSITIVE_KEY_BODY"))
        assertFalse(repr.contains(passphrase))
        assertTrue(repr.contains("password=<redacted>"))
        assertTrue(repr.contains("privateKeyPem=<redacted>"))
        assertTrue(repr.contains("privateKeyPassphrase=<redacted>"))
        assertTrue(repr.contains("host='203.0.113.10'"))
    }

    @Test
    fun `buildManualInstallCommand builds port and random commands with curl`() {
        val cmd443 = VpsDeployEngine.buildManualInstallCommand(443)
        assertTrue(cmd443.contains("curl -fsSL"))
        assertTrue(cmd443.contains(VpsDeployEngine.DEFAULT_INSTALL_SCRIPT_URL))
        assertTrue(cmd443.contains("--port 443"))

        val cmdRandom = VpsDeployEngine.buildManualInstallCommand(null)
        assertTrue(cmdRandom.contains("curl -fsSL"))
        assertTrue(cmdRandom.contains(VpsDeployEngine.DEFAULT_INSTALL_SCRIPT_URL))
        assertTrue(cmdRandom.contains("--port random"))
    }

    @Test
    fun `buildRemoteDownloadCommand uses curl with wget fallback chmod 700 and raw github url`() {
        val cmd = VpsDeployEngine.buildRemoteDownloadCommand()
        assertTrue(cmd.contains("curl"))
        assertTrue(cmd.contains("wget"))
        assertTrue(cmd.contains("chmod 700"))
        assertTrue(
            cmd.contains("https://raw.githubusercontent.com/skywhyzer/GLWARP/master/scripts/install-awg31.sh")
        )
    }

    @Test
    fun `install-awg31 script exists with Unix LF required markers and no duplicate in assets`() {
        val scriptFile = File("scripts/install-awg31.sh").takeIf { it.exists() }
            ?: File("../scripts/install-awg31.sh")
        assertTrue("scripts/install-awg31.sh not found (cwd=${System.getProperty("user.dir")})", scriptFile.exists())

        val content = scriptFile.readText(Charsets.UTF_8)
        assertFalse("scripts/install-awg31.sh must use Unix LF only (no CR)", content.contains('\r'))
        assertTrue(content.contains("---GLWARP-CONFIG-BEGIN---"))
        assertTrue(content.contains("---GLWARP-CONFIG-END---"))
        assertTrue(content.contains("--add-client"))
        assertTrue(content.contains("HeaderProtectionKey"))
        assertTrue(
            content.contains("RandomTrailers = 1") ||
                (content.contains("RandomTrailers =") && content.contains("random_trailers=\"1\""))
        )
        assertTrue(content.contains("amneziawg-go"))
        assertTrue(content.contains("awg-quick@awg0"))

        val repoRoot = scriptFile.canonicalFile.parentFile!!.parentFile!!
        val duplicateAsset = File(repoRoot, "app/src/main/assets/install-awg31.sh")
        assertFalse(
            "Duplicate script must not exist in assets: ${duplicateAsset.path}",
            duplicateAsset.exists()
        )
    }

    @Test
    fun `extractApiCredentialsFromOutput parses valid block and rejects missing empty or malformed`() {
        val rawOutput = """
            [GLWARP-STEP 7/7] Готово!
            ${VpsDeployEngine.API_BEGIN_MARKER}
            {"api_base_url":"https://203.0.113.10/api/glwarp","api_token":"tok_abc123","cert_sha256":"AABBCC"}
            ${VpsDeployEngine.API_END_MARKER}
            All done.
        """.trimIndent()

        val extracted = VpsDeployEngine.extractApiCredentialsFromOutput(rawOutput)
        assertNotNull(extracted)
        assertEquals("https://203.0.113.10/api/glwarp", extracted!!.apiBaseUrl)
        assertEquals("tok_abc123", extracted.apiToken)
        assertEquals("AABBCC", extracted.certSha256Pin)
        assertTrue(extracted.isConfigured)

        assertNull(VpsDeployEngine.extractApiCredentialsFromOutput("no api block here"))
        assertNull(
            VpsDeployEngine.extractApiCredentialsFromOutput(
                "${VpsDeployEngine.API_BEGIN_MARKER}\n   \n${VpsDeployEngine.API_END_MARKER}"
            )
        )
        assertNull(
            VpsDeployEngine.extractApiCredentialsFromOutput(
                "${VpsDeployEngine.API_BEGIN_MARKER}\n{malformed json\n${VpsDeployEngine.API_END_MARKER}"
            )
        )
        assertNull(
            VpsDeployEngine.extractApiCredentialsFromOutput(
                "${VpsDeployEngine.API_BEGIN_MARKER}\n{\"api_base_url\":\"https://203.0.113.10/api/glwarp\"}\n${VpsDeployEngine.API_END_MARKER}"
            )
        )
    }

    @Test
    fun `install-awg31 script contains decoy API firewall hopping trailers cookies monitor and markers`() {
        val scriptFile = File("scripts/install-awg31.sh").takeIf { it.exists() }
            ?: File("../scripts/install-awg31.sh")
        assertTrue("scripts/install-awg31.sh not found (cwd=${System.getProperty("user.dir")})", scriptFile.exists())

        val content = scriptFile.readText(Charsets.UTF_8)
        assertFalse("scripts/install-awg31.sh must use Unix LF only (no CR)", content.contains('\r'))
        assertTrue(content.contains("glwarp-decoy"))
        assertTrue(content.contains("/api/glwarp/"))
        assertTrue(content.contains("api.token"))
        assertTrue(content.contains("nft"))
        assertTrue(content.contains("--hopping-range"))
        assertTrue(content.contains("--random-trailers"))
        assertTrue(content.contains("ENABLE_RANDOM_TRAILERS=0"))
        assertTrue(content.contains("DisableCookies = 1"))
        assertTrue(content.contains("glwarp-monitor.timer"))
        assertTrue(content.contains("---GLWARP-API-BEGIN---"))
        assertTrue(content.contains("---GLWARP-API-END---"))
        assertTrue(content.contains("--enable-ai-proxy"))
        assertTrue(content.contains("--ai-proxy-country"))
        assertTrue(content.contains("--update-api-only"))
        assertTrue(content.contains("/api/glwarp/ai-proxy/check"))
        assertTrue(content.contains("psiphon-tunnel-core"))
        assertTrue(content.contains("warp_tproxy"))
        assertTrue(content.contains("robinfrontend-pa.googleapis.com"))
    }

    @Test
    fun `buildInstallCommand supports enableAiProxy and buildUpdateApiOnlyCommand uses update-api-only`() {
        val aiCmd = VpsDeployEngine.buildInstallCommand(
            runnerPrefix = "",
            portArg = "443",
            endpointHost = "203.0.113.10",
            sshPort = 22,
            enableAiProxy = true,
            aiProxyCountry = "DE"
        )
        assertTrue(aiCmd.contains("--enable-ai-proxy --ai-proxy-country DE"))

        val updCmd = VpsDeployEngine.buildUpdateApiOnlyCommand(runnerPrefix = "sudo -n ")
        assertTrue(updCmd.contains("sudo -n bash /tmp/glwarp-install-awg31.sh --non-interactive --update-api-only"))
        assertTrue(updCmd.contains("rm -f /tmp/glwarp-install-awg31.sh"))
    }

    @Test
    fun `buildInstallCommand probes ssh-port support before passing flag`() {
        val rootCmd = VpsDeployEngine.buildInstallCommand(
            runnerPrefix = "",
            portArg = "443",
            endpointHost = "203.0.113.10",
            sshPort = 2222
        )
        assertTrue(rootCmd.contains("grep -q -- '--ssh-port'"))
        assertTrue(rootCmd.contains("extra_args='--ssh-port 2222'"))
        assertTrue(rootCmd.contains("bash /tmp/glwarp-install-awg31.sh --non-interactive --port 443 --endpoint '203.0.113.10' \$extra_args"))
        assertTrue(rootCmd.contains("rm -f /tmp/glwarp-install-awg31.sh"))

        val sudoCmd = VpsDeployEngine.buildInstallCommand(
            runnerPrefix = "sudo -S -p '' ",
            portArg = "random",
            endpointHost = "vpn.example.com",
            sshPort = 22
        )
        assertTrue(sudoCmd.contains("sudo -S -p '' bash /tmp/glwarp-install-awg31.sh"))
        assertTrue(sudoCmd.contains("extra_args='--ssh-port 22'"))
    }
}

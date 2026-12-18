package com.glwarp.app.core

import com.glwarp.app.model.Awg3Params
import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.WarpCredentials
import java.util.UUID
import kotlin.random.Random

/**
 * Generates AmneziaWG, Clash (AWG & MASQUE), WireSock, and Xray configurations
 * matching the exact templates, constants, and obfuscation rules of the web generator.
 */
class ConfigGenerator(
    private val splitTunnelProvider: SplitTunnelProvider,
    private val random: Random = Random.Default
) {

    /**
     * Generates an AmneziaWG `.conf` configuration for [variant] (1 = static I1, 2 = QUIC mask,
     * 3 = SIP I1+I2).
     */
    fun generateAmneziaWg(
        variant: Int,
        settings: GeneratorSettings,
        creds: WarpCredentials,
        customI1Override: String? = null
    ): GeneratedConfig {
        require(variant in 1..3) { "Unsupported AmneziaWG variant: $variant" }

        val randomNumber = random.nextInt(10, 100)
        val endpoint = generateEndpoint(settings)
        val i1Value = when {
            settings.customI1Enabled && settings.customI1Domain.isNotBlank() ->
                customI1Override ?: QuicMaskGenerator.generateI1Line(settings.customI1Domain.trim())
            variant == 1 -> AWG_V1_I1
            variant == 2 -> QuicMaskGenerator.generateI1Line(wiresockDomains.random(random))
            else -> "$AWG_V3_I1\n$AWG_V3_I2"
        }

        val address = if (settings.ipv6Enabled) {
            "${creds.clientIpv4}, ${creds.clientIpv6}"
        } else {
            creds.clientIpv4
        }
        val dns = resolveDns(settings.dns, settings.ipv6Enabled)
        val mtuVal = resolveMtu(settings.mtu)
        val awg3Config = buildAwg3ConfSection(settings)
        val allowedIps = resolveAllowedIps(settings)
        val persistentKeepalive = resolvePersistentKeepalive(
            settings.keepaliveEnabled,
            settings.keepaliveSeconds
        )

        val content = buildString {
            appendLine("[Interface]")
            appendLine("PrivateKey = ${creds.privKey}")
            appendLine("Address = $address")
            appendLine("DNS = $dns")
            appendLine("MTU = $mtuVal")
            appendLine("S1 = 0")
            appendLine("S2 = 0")
            appendLine("S3 = 0")
            appendLine("S4 = 0")
            appendLine("Jc = ${settings.effectiveJc}")
            appendLine("Jmin = ${settings.effectiveJmin}")
            appendLine("Jmax = ${settings.effectiveJmax}")
            appendLine("H1 = 1")
            appendLine("H2 = 2")
            appendLine("H3 = 3")
            appendLine("H4 = 4")
            append(i1Value)
            append(awg3Config)
            appendLine()
            appendLine()
            appendLine("[Peer]")
            appendLine("PublicKey = ${creds.peerPub}")
            appendLine("AllowedIPs = $allowedIps")
            append("Endpoint = $endpoint")
            append(persistentKeepalive)
        }

        val target = when (variant) {
            1 -> GeneratorTarget.AWG_V1
            2 -> GeneratorTarget.AWG_V2
            else -> GeneratorTarget.AWG_V3
        }
        val fileName = buildConfigFilename("WARPv$variant", randomNumber, settings)
        return GeneratedConfig(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            content = content,
            target = target,
            createdAtMillis = System.currentTimeMillis(),
            summary = "AWG ${settings.awgVersionLabel} • ${settings.server.label}"
        )
    }

    /**
     * Generates a Clash Meta / Mihomo YAML configuration with 3 standard AWG profiles,
     * optional combined MASQUE proxies, and optional foreign llimonix servers.
     */
    fun generateClashAwg(
        settings: GeneratorSettings,
        warpCreds: WarpCredentials,
        masqueCreds: WarpCredentials? = null
    ): GeneratedConfig {
        val randomNumber = random.nextInt(10, 100)
        val i1Value = QuicMaskGenerator.generateI1Tag(wiresockDomains.random(random))
        val mtuVal = resolveMtu(settings.clashMtu)
        val awg3cConfig = buildAwg3ClashSection(settings)

        val includeMasque = settings.clashCombineMasque && masqueCreds != null
        val msqAnchor = if (includeMasque && masqueCreds != null) {
            buildClashMasqueAnchor(masqueCreds)
        } else {
            ""
        }
        val msqg = if (includeMasque) CLASH_MASQUE_GROUP_ENTRIES else ""
        val msqp = if (includeMasque) CLASH_MASQUE_PROXIES else ""

        val awgAnchor: String
        val foreignProxyBlock: String
        val proxyGroup: String

        if (settings.clashForeignServers) {
            awgAnchor = buildString {
                appendLine("awg: &awg")
                appendLine("  amnezia-wg-option:")
                appendLine("   version: 3")
                appendLine("   jc: ${settings.effectiveJc}")
                appendLine("   jmin: ${settings.effectiveJmin}")
                appendLine("   jmax: ${settings.effectiveJmax}")
                append("   i1: $AWGC_I1")
                append(awg3cConfig)
            }
            foreignProxyBlock = buildClashForeignProxies("[ *warp-common, *awg ]")
            proxyGroup = buildClashProxyGroup(
                groupName = "WARP + llimonix",
                baseProxies = listOf("\"Стандартный 1\"", "\"Стандартный 2\"", "\"Стандартный 3\""),
                msqg = msqg,
                includeForeign = true
            )
        } else {
            awgAnchor = ""
            foreignProxyBlock = ""
            proxyGroup = buildClashProxyGroup(
                groupName = "WARP",
                baseProxies = listOf("\"Стандартный 1\"", "\"Стандартный 2\"", "\"Стандартный 3\""),
                msqg = msqg,
                includeForeign = false
            )
        }

        val content = buildString {
            appendLine("warp-common: &warp-common")
            appendLine("  type: wireguard")
            appendLine("  ip: ${warpCreds.clientIpv4}")
            appendLine("  ipv6: ${warpCreds.clientIpv6}")
            appendLine("  private-key: ${warpCreds.privKey}")
            appendLine("  public-key: ${warpCreds.peerPub}")
            appendLine("  allowed-ips: ['0.0.0.0/0']")
            appendLine("  udp: true")
            appendLine("  mtu: $mtuVal")
            appendLine("  remote-dns-resolve: true")
            appendLine("  dns: [1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001]")
            if (awgAnchor.isNotEmpty()) appendLine(awgAnchor)
            if (msqAnchor.isNotEmpty()) appendLine(msqAnchor)
            appendLine("proxies:")
            appendLine("- name: \"Стандартный 1\"")
            appendLine("  <<: *warp-common")
            appendLine("  server: 162.159.192.1")
            appendLine("  port: 4500")
            appendLine("  amnezia-wg-option:")
            appendLine("   version: 3")
            appendLine("   jc: ${settings.effectiveJc}")
            appendLine("   jmin: ${settings.effectiveJmin}")
            appendLine("   jmax: ${settings.effectiveJmax}")
            append("   i1: $AWG_V1_TAG")
            appendLine(awg3cConfig)
            appendLine("- name: \"Стандартный 2\"")
            appendLine("  <<: *warp-common")
            appendLine("  server: 162.159.192.1")
            appendLine("  port: 4500")
            appendLine("  amnezia-wg-option:")
            appendLine("   version: 3")
            appendLine("   jc: ${settings.effectiveJc}")
            appendLine("   jmin: ${settings.effectiveJmin}")
            appendLine("   jmax: ${settings.effectiveJmax}")
            append("   i1: $i1Value")
            appendLine(awg3cConfig)
            appendLine("- name: \"Стандартный 3\"")
            appendLine("  <<: *warp-common")
            appendLine("  server: 162.159.192.1")
            appendLine("  port: 4500")
            appendLine("  amnezia-wg-option:")
            appendLine("   version: 3")
            appendLine("   jc: ${settings.effectiveJc}")
            appendLine("   jmin: ${settings.effectiveJmin}")
            appendLine("   jmax: ${settings.effectiveJmax}")
            appendLine("   i1: $AWG_V3_I1_TAG")
            append("   i2: $AWG_V3_I2_TAG")
            appendLine(awg3cConfig)
            if (msqp.isNotEmpty()) appendLine(msqp)
            if (foreignProxyBlock.isNotEmpty()) appendLine(foreignProxyBlock)
            append(proxyGroup)
        }

        val summarySuffix = buildList {
            add("AWG ${settings.clashAwgVersionLabel}")
            if (includeMasque) add("MASQUE")
            if (settings.clashForeignServers) add("Зарубежные")
        }.joinToString(" + ")

        return GeneratedConfig(
            id = UUID.randomUUID().toString(),
            fileName = "ClashWARP_${randomNumber}.yaml",
            content = content,
            target = GeneratorTarget.CLASH_AWG,
            createdAtMillis = System.currentTimeMillis(),
            summary = "Clash $summarySuffix"
        )
    }

    /**
     * Generates a Clash Meta / Mihomo YAML configuration for MASQUE, optionally adding
     * foreign WireGuard/AWG llimonix servers when [settings.clashForeignServers] is enabled.
     */
    fun generateClashMasque(
        settings: GeneratorSettings,
        masqueCreds: WarpCredentials,
        warpCreds: WarpCredentials? = null
    ): GeneratedConfig {
        val randomNumber = random.nextInt(10, 100)
        val mtuVal = resolveMtu(settings.clashMtu)
        val awg3cConfig = buildAwg3ClashSection(settings)

        val includeForeign = settings.clashForeignServers && warpCreds != null
        val proxySection: String
        val proxyGroup: String

        if (includeForeign && warpCreds != null) {
            proxySection = buildString {
                appendLine("warp-common: &warp-common")
                appendLine("  type: wireguard")
                appendLine("  ip: ${warpCreds.clientIpv4}")
                appendLine("  ipv6: ${warpCreds.clientIpv6}")
                appendLine("  private-key: ${warpCreds.privKey}")
                appendLine("  public-key: ${warpCreds.peerPub}")
                appendLine("  allowed-ips: ['0.0.0.0/0']")
                appendLine("  udp: true")
                appendLine("  mtu: $mtuVal")
                appendLine("  remote-dns-resolve: true")
                appendLine("  dns: [1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001]")
                appendLine("  amnezia-wg-option:")
                appendLine("   version: 3")
                appendLine("   jc: ${settings.effectiveJc}")
                appendLine("   jmin: ${settings.effectiveJmin}")
                appendLine("   jmax: ${settings.effectiveJmax}")
                append("   i1: $AWGC_I1")
                appendLine(awg3cConfig)
                appendLine()
                appendLine("proxies:")
                append(buildClashForeignProxies("[ *warp-common ]"))
            }
            proxyGroup = buildClashProxyGroup(
                groupName = "WARP + llimonix",
                baseProxies = listOf("\"MASQUE\"", "\"MASQUE h2\""),
                msqg = "",
                includeForeign = true
            )
        } else {
            proxySection = "proxies:"
            proxyGroup = buildClashProxyGroup(
                groupName = "WARP",
                baseProxies = listOf("\"MASQUE\"", "\"MASQUE h2\""),
                msqg = "",
                includeForeign = false
            )
        }

        val content = buildString {
            appendLine(buildClashMasqueAnchor(masqueCreds))
            appendLine()
            appendLine(proxySection)
            appendLine(CLASH_MASQUE_PROXIES)
            appendLine()
            append(proxyGroup)
        }

        return GeneratedConfig(
            id = UUID.randomUUID().toString(),
            fileName = "ClashWARP_${randomNumber}.yaml",
            content = content,
            target = GeneratorTarget.CLASH_MASQUE,
            createdAtMillis = System.currentTimeMillis(),
            summary = if (includeForeign) "Clash MASQUE + Зарубежные" else "Clash MASQUE"
        )
    }

    /**
     * Generates a WireSock `.conf` configuration with QUIC/curl protocol masking.
     */
    fun generateWireSock(
        settings: GeneratorSettings,
        creds: WarpCredentials
    ): GeneratedConfig {
        val randomNumber = random.nextInt(10, 100)
        val endpoint = generateEndpoint(settings)
        val address = if (settings.ipv6Enabled) {
            "${creds.clientIpv4}, ${creds.clientIpv6}"
        } else {
            creds.clientIpv4
        }
        val dns = resolveDns(settings.dns, settings.ipv6Enabled)
        val mtuVal = resolveMtu(settings.mtu)
        val allowedIps = resolveAllowedIps(settings)
        val persistentKeepalive = resolvePersistentKeepalive(
            settings.keepaliveEnabled,
            settings.keepaliveSeconds
        )
        val randomDomain = if (settings.customI1Enabled && settings.customI1Domain.isNotBlank()) {
            settings.customI1Domain.trim()
        } else {
            wiresockDomains.random(random)
        }

        val content = buildString {
            appendLine("[Interface]")
            appendLine("PrivateKey = ${creds.privKey}")
            appendLine("Address = $address")
            appendLine("DNS = $dns")
            appendLine("MTU = $mtuVal")
            appendLine("Jc = ${settings.effectiveJc}")
            appendLine("Jmin = ${settings.effectiveJmin}")
            appendLine("Jmax = ${settings.effectiveJmax}")
            appendLine()
            appendLine()
            appendLine("# Protocol masking")
            appendLine()
            appendLine("Id = $randomDomain")
            appendLine("Ip = quic")
            appendLine("Ib = curl")
            appendLine()
            appendLine("[Peer]")
            appendLine("PublicKey = ${creds.peerPub}")
            appendLine("AllowedIPs = $allowedIps")
            append("Endpoint = $endpoint")
            append(persistentKeepalive)
        }

        val fileName = buildConfigFilename("WARPw", randomNumber, settings)
        return GeneratedConfig(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            content = content,
            target = GeneratorTarget.WIRESOCK,
            createdAtMillis = System.currentTimeMillis(),
            summary = "WireSock • $randomDomain • ${settings.server.label}"
        )
    }

    /**
     * Generates an Xray-core JSON configuration with WireGuard outbound chained over a
     * `freedom` noise-out dialerProxy.
     */
    fun generateXray(
        settings: GeneratorSettings,
        creds: WarpCredentials
    ): GeneratedConfig {
        val randomNumber = random.nextInt(10, 100)
        val prefix = buildConfigPrefix(settings)
        val endpoint = generateEndpoint(settings)

        val i1Value = if (settings.customI1Enabled && settings.customI1Domain.isNotBlank()) {
            val i1Line = QuicMaskGenerator.generateI1Line(settings.customI1Domain.trim())
            HEX_EXTRACT_REGEX.find(i1Line)?.groupValues?.get(1).orEmpty()
        } else {
            XRAY_NOISE_OPTIONS.random(random)
        }

        val dnsList = resolveDns(settings.dns, settings.ipv6Enabled)
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val dnsServers = dnsList.joinToString(",\n") { "            \"$it\"" }

        val ipv6Addr = if (settings.ipv6Enabled) {
            ",\n                    \"${creds.clientIpv6}/128\""
        } else {
            ""
        }
        val ipv6Allowed = if (settings.ipv6Enabled) {
            ",\n                            \"::/0\""
        } else {
            ""
        }

        val mtuInt = resolveMtu(settings.mtu).toIntOrNull() ?: 1280
        val persistentKeepalive = if (settings.keepaliveEnabled) {
            val trimmed = settings.keepaliveSeconds.trim()
            when {
                trimmed.isNotEmpty() && trimmed.all { it.isDigit() } ->
                    "\n                        \"keepAlive\": $trimmed,"
                trimmed.isEmpty() ->
                    "\n                        \"keepAlive\": 25,"
                else -> ""
            }
        } else {
            ""
        }

        val content = """{
    "dns": {
        "servers": [
$dnsServers
        ]
    },
    "inbounds": [
        {
            "listen": "127.0.0.1",
            "port": 10808,
            "protocol": "socks",
            "settings": {
                "auth": "noauth",
                "udp": true
            },
            "sniffing": {
                "destOverride": [
                    "http",
                    "tls"
                ],
                "enabled": true
            },
            "tag": "socks-in"
        },
        {
            "listen": "127.0.0.1",
            "port": 10809,
            "protocol": "http",
            "settings": {
            },
             "sniffing": {
                "destOverride": [
                    "http",
                    "tls"
                ],
                "enabled": true
            },
            "tag": "http-in"
        }
    ],
    "log": {
        "loglevel": "warning"
    },
    "meta": null,
    "outbounds": [
        {
            "protocol": "wireguard",
            "settings": {
                "address": [
                    "${creds.clientIpv4}/32"$ipv6Addr
                ],
                "mtu": $mtuInt,
                "peers": [
                    {
                        "allowedIPs": [
                            "0.0.0.0/0"$ipv6Allowed
                        ],
                        "endpoint": "$endpoint",$persistentKeepalive
                        "publicKey": "${creds.peerPub}"
                    }
                ],
                "secretKey": "${creds.privKey}"
            },
            "streamSettings": {
                "sockopt": {
                    "dialerProxy": "noise-out"
                }
            },
            "tag": "warp"
        },
        {
            "protocol": "freedom",
            "settings": {
                "domainStrategy": "AsIs",
                "noises": [
                    {
                        "delay": "1-2",
                        "packet": "$i1Value",
                        "type": "hex"
                    },
                    {
                        "delay": "1-3",
                        "packet": "23-911",
                        "type": "rand"
                    },
                    {
                        "delay": "1-3",
                        "packet": "23-911",
                        "type": "rand"
                    },
                    {
                        "delay": "1-3",
                        "packet": "23-911",
                        "type": "rand"
                    },
                    {
                        "delay": "1-3",
                        "packet": "23-911",
                        "type": "rand"
                    },
                    {
                        "delay": "1-3",
                        "packet": "23-911",
                        "type": "rand"
                    },
                    {
                        "delay": "1-3",
                        "packet": "23-911",
                        "type": "rand"
                    },
                    {
                        "delay": "1-3",
                        "packet": "23-911",
                        "type": "rand"
                    },
                    {
                        "delay": "1-3",
                        "packet": "23-911",
                        "type": "rand"
                    }
                ]
            },
            "tag": "noise-out"
        }
    ],
    "remarks": "${prefix}WARP",
    "routing": {
        "domainStrategy": "IPIfNonMatch",
        "rules": [
            {
                "outboundTag": "noise-out",
                "port": "53",
                "type": "field"
            },
            {
                "network": "tcp,udp",
                "outboundTag": "warp",
                "type": "field"
            }
        ]
    }
}"""

        val fileName = buildConfigFilename("XrayWARP", randomNumber, settings, extension = "json")
        return GeneratedConfig(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            content = content,
            target = GeneratorTarget.XRAY,
            createdAtMillis = System.currentTimeMillis(),
            summary = "Xray AWG 2.0 • ${settings.server.label}"
        )
    }

    /**
     * Generates randomized AWG 3.0 range parameters matching `randomizeAwg3()` in `script.js`.
     */
    fun randomizeAwg3Params(): Awg3Params = Awg3Params(
        contentPaddingAddition = randomRange(5, 49, 50, 110),
        maxHandshakeAttempts = randomRange(5, 24, 25, 40),
        keepaliveTimeout = randomRange(5, 10, 11, 25),
        rejectAfterTime = randomRange(50, 99, 100, 200),
        rekeyAfterTime = randomRange(50, 99, 100, 150),
        rekeyTimeout = randomRange(3, 9, 10, 15)
    )

    /**
     * Returns the chat-recommended balanced AWG 3.0 range parameters.
     */
    fun chatRecommendedAwg3Params(): Awg3Params = Awg3Params(
        contentPaddingAddition = "10-100",
        maxHandshakeAttempts = "15-20",
        keepaliveTimeout = "7-13",
        rejectAfterTime = "150-180",
        rekeyAfterTime = "100-120",
        rekeyTimeout = "3-8"
    )

    /**
     * Rerolls the peer endpoint (or port when a custom endpoint is configured) on an existing
     * `.conf` configuration while preserving keys, obfuscation parameters, and keepalive lines.
     */
    fun rerollEndpoint(config: GeneratedConfig, settings: GeneratorSettings): GeneratedConfig {
        val currentEndpoint = ENDPOINT_LINE_REGEX.find(config.content)?.groupValues?.get(1)?.trim()
        val newEndpoint = if (settings.customEndpoint.isNotBlank()) {
            val host = extractHost(settings.customEndpoint.trim())
            val currentPort = currentEndpoint?.substringAfterLast(":", "")?.toIntOrNull()
            val candidatePorts = if (currentPort != null && ports.size > 1) {
                ports.filter { it != currentPort }
            } else {
                ports
            }
            "$host:${candidatePorts.random(random)}"
        } else {
            var candidate = generateEndpoint(settings)
            if (candidate == currentEndpoint) {
                candidate = generateEndpoint(settings)
            }
            candidate
        }

        val updatedContent = ENDPOINT_LINE_REGEX.replaceFirst(config.content, "Endpoint = $newEndpoint")
        return config.copy(
            id = UUID.randomUUID().toString(),
            content = updatedContent,
            createdAtMillis = System.currentTimeMillis(),
            summary = "${config.target.displayTitle} • $newEndpoint"
        )
    }

    /**
     * Computes the filename prefix from selected server and DNS options (`getConfigPrefix()`).
     */
    fun buildConfigPrefix(settings: GeneratorSettings): String {
        val isStandardDns = settings.dns == DnsOption.CLOUDFLARE || settings.dns == DnsOption.GOOGLE
        if (settings.server == ServerOption.DEFAULT && isStandardDns) {
            return ""
        }
        return buildString {
            if (settings.server != ServerOption.DEFAULT) {
                append(settings.server.filenamePrefix)
            }
            if (!isStandardDns) {
                append(settings.dns.filenamePrefix)
            }
        }
    }

    /**
     * Builds a clean config filename (`${prefix}${baseName}_${randomNumber}.${extension}`)
     * without trailing hyphens.
     */
    fun buildConfigFilename(
        baseName: String,
        randomNumber: Int,
        settings: GeneratorSettings,
        extension: String = "conf"
    ): String {
        val prefix = buildConfigPrefix(settings).trim().trimEnd('-')
        val cleanBase = baseName.trim().trimEnd('-')
        val cleanExt = extension.trim().trimStart('.')
        val stem = "${prefix}${cleanBase}_${randomNumber}".trimEnd('-')
        return "$stem.$cleanExt"
    }

    /**
     * Resolves an endpoint using [GeneratorSettings.customEndpoint] when provided (appending a
     * random WARP port if missing), or generates a random endpoint for [GeneratorSettings.server].
     */
    fun generateEndpoint(settings: GeneratorSettings): String {
        val custom = settings.customEndpoint.trim()
        if (custom.isNotEmpty()) {
            val hasPort = if (custom.startsWith("[")) {
                custom.contains("]:")
            } else {
                custom.contains(":")
            }
            return if (hasPort) custom else "$custom:${ports.random(random)}"
        }
        return generateRandomEndpoint(settings.server)
    }

    private fun extractHost(endpoint: String): String {
        return when {
            endpoint.startsWith("[") && endpoint.contains("]:") ->
                endpoint.substringBefore("]:") + "]"
            !endpoint.startsWith("[") && endpoint.contains(":") ->
                endpoint.substringBeforeLast(":")
            else -> endpoint
        }
    }

    internal fun generateRandomEndpoint(server: ServerOption): String {
        val port = ports.random(random)
        if (server == ServerOption.DEFAULT) {
            val prefix = prefixes.random(random)
            return if (prefix == "engage.cloudflareclient.com") {
                "$prefix:$port"
            } else {
                val octet = random.nextInt(1, 11)
                "$prefix$octet:$port"
            }
        }
        val host = server.host ?: "pl.llimonix.pw"
        return "$host:$port"
    }

    private fun randomRange(minLow: Int, minHigh: Int, maxLow: Int, maxHigh: Int): String {
        val min = random.nextInt(minLow, minHigh + 1)
        val max = random.nextInt(maxLow, maxHigh + 1)
        return "$min-$max"
    }

    private fun resolveMtu(mtu: String): String = mtu.trim().ifEmpty { "1280" }

    private fun resolveDns(dns: DnsOption, ipv6Enabled: Boolean): String {
        return if (ipv6Enabled) {
            dns.servers
        } else {
            dns.servers.split(",").filter { !it.contains(":") }.joinToString(",")
        }
    }

    private fun resolveAllowedIps(settings: GeneratorSettings): String {
        if (settings.excludeLan) {
            return splitTunnelProvider.getExcludeLanCidrs()
        }
        if (settings.selectedSites.isEmpty()) {
            return if (settings.ipv6Enabled) "0.0.0.0/0, ::/0" else "0.0.0.0/0"
        }
        return SplitTunnelSite.entries
            .filter { it in settings.selectedSites }
            .joinToString(", ") { splitTunnelProvider.getSiteCidrs(it) }
    }

    private fun resolvePersistentKeepalive(enabled: Boolean, seconds: String): String {
        if (!enabled) return ""
        val trimmed = seconds.trim()
        return when {
            trimmed.isNotEmpty() && trimmed.all { it.isDigit() } -> "\nPersistentKeepalive = $trimmed"
            trimmed.isEmpty() -> "\nPersistentKeepalive = 25"
            else -> ""
        }
    }

    private fun resolveAwg3Param(value: String, placeholder: String): String {
        val resolved = value.trim().ifEmpty { placeholder }
        if (resolved.isEmpty() || resolved.toDoubleOrNull() == 0.0) return ""
        return resolved
    }

    private fun buildAwg3ConfSection(settings: GeneratorSettings): String = buildString {
        if (settings.awg3Enabled) {
            val p = settings.awg3Params
            val cpa = resolveAwg3Param(p.contentPaddingAddition, Awg3Params.PLACEHOLDER_CPA)
            val rkat = resolveAwg3Param(p.rekeyAfterTime, Awg3Params.PLACEHOLDER_RKAT)
            val rt = resolveAwg3Param(p.rekeyTimeout, Awg3Params.PLACEHOLDER_RT)
            val rat = resolveAwg3Param(p.rejectAfterTime, Awg3Params.PLACEHOLDER_RAT)
            val kt = resolveAwg3Param(p.keepaliveTimeout, Awg3Params.PLACEHOLDER_KT)
            val mha = resolveAwg3Param(p.maxHandshakeAttempts, Awg3Params.PLACEHOLDER_MHA)

            if (cpa.isNotEmpty()) append("\nContentPaddingAddition = $cpa")
            if (rkat.isNotEmpty()) append("\nRekeyAfterTime = $rkat")
            if (rt.isNotEmpty()) append("\nRekeyTimeout = $rt")
            if (rat.isNotEmpty()) append("\nRejectAfterTime = $rat")
            if (kt.isNotEmpty()) append("\nKeepaliveTimeout = $kt")
            if (mha.isNotEmpty()) append("\nMaxHandshakeAttempts = $mha")
        }
        if (settings.awg31Enabled) {
            if (settings.awg31RandomTrailers) append("\nRandomTrailers = on")
            if (settings.awg31DisableCookies) append("\nDisableCookies = on")
        }
    }

    private fun buildAwg3ClashSection(settings: GeneratorSettings): String = buildString {
        if (settings.clashAwg3Enabled) {
            val p = settings.clashAwg3Params
            val cpa = resolveAwg3Param(p.contentPaddingAddition, Awg3Params.PLACEHOLDER_CPA)
            val rkat = resolveAwg3Param(p.rekeyAfterTime, Awg3Params.PLACEHOLDER_RKAT)
            val rt = resolveAwg3Param(p.rekeyTimeout, Awg3Params.PLACEHOLDER_RT)
            val rat = resolveAwg3Param(p.rejectAfterTime, Awg3Params.PLACEHOLDER_RAT)
            val kt = resolveAwg3Param(p.keepaliveTimeout, Awg3Params.PLACEHOLDER_KT)
            val mha = resolveAwg3Param(p.maxHandshakeAttempts, Awg3Params.PLACEHOLDER_MHA)

            if (cpa.isNotEmpty()) append("\n   content-padding-addition: $cpa")
            if (rkat.isNotEmpty()) append("\n   rekey-after-time: $rkat")
            if (rt.isNotEmpty()) append("\n   rekey-timeout: $rt")
            if (rat.isNotEmpty()) append("\n   reject-after-time: $rat")
            if (kt.isNotEmpty()) append("\n   keepalive-timeout: $kt")
            if (mha.isNotEmpty()) append("\n   max-handshake-attempts: $mha")
        }
        if (settings.clashAwg31Enabled) {
            if (settings.clashAwg31RandomTrailers) append("\n   random-trailers: true")
            if (settings.clashAwg31DisableCookies) append("\n   disable-cookies: true")
        }
    }

    private fun buildClashMasqueAnchor(masqueCreds: WarpCredentials): String = """msq: &msq
  type: masque
  private-key: ${masqueCreds.privKey}
  public-key: ${masqueCreds.peerPub}
  ip: ${masqueCreds.clientIpv4}
  ipv6: ${masqueCreds.clientIpv6}
  mtu: 1280
  udp: true
  remote-dns-resolve: true
  dns: [1.1.1.1, 1.0.0.1, 2606:4700:4700::1111, 2606:4700:4700::1001]"""

    private fun buildClashForeignProxies(anchorList: String): String = """- name: "🇵🇱 PL"
  <<: $anchorList
  server: pl.llimonix.pw
  port: 500
- name: "🇳🇱 NL"
  <<: $anchorList
  server: nl.llimonix.pw
  port: 500
- name: "🇫🇮 FI"
  <<: $anchorList
  server: fi.llimonix.pw
  port: 500
- name: "🇷🇺 RU"
  <<: $anchorList
  server: ru0.llimonix.pw
  port: 500
- name: "🇱🇻 LV"
  <<: $anchorList
  server: lv.llimonix.pw
  port: 500
- name: "🇩🇪 DE"
  <<: $anchorList
  server: de.llimonix.pw
  port: 500
- name: "🇪🇪 EE"
  <<: $anchorList
  server: ee.llimonix.pw
  port: 500
- name: "[LTE] 🇵🇱 PL"
  <<: $anchorList
  server: tel.pl.llimonix.pw
  port: 500
- name: "[LTE] 🇩🇪 DE"
  <<: $anchorList
  server: tel.de.llimonix.pw
  port: 500
- name: "[LTE] 🇫🇮 FI"
  <<: $anchorList
  server: tel.fi.llimonix.pw
  port: 500"""

    private fun buildClashProxyGroup(
        groupName: String,
        baseProxies: List<String>,
        msqg: String,
        includeForeign: Boolean
    ): String = buildString {
        appendLine("proxy-groups:")
        appendLine("- name: $groupName")
        appendLine("  type: select")
        appendLine("  icon: https://www.vectorlogo.zone/logos/cloudflare/cloudflare-icon.svg")
        appendLine("  proxies:")
        baseProxies.forEach { appendLine("    - $it") }
        if (msqg.isNotEmpty()) appendLine("    $msqg")
        if (includeForeign) {
            FOREIGN_PROXY_NAMES.forEach { appendLine("    - $it") }
        }
        appendLine("  url: 'http://speed.cloudflare.com/'")
        appendLine("  interval: 300")
        appendLine("rules:")
        append("- MATCH,$groupName")
    }

    companion object {
        private val HEX_EXTRACT_REGEX = Regex("0x([0-9a-fA-F]+)")
        private val ENDPOINT_LINE_REGEX = Regex("(?m)^Endpoint\\s*=\\s*([^\\r\\n]*)")

        val wiresockDomains = listOf(
            "akbars.ru",
            "babyblog.ru",
            "deepseek.com",
            "dnevnik.ru",
            "edimdoma.ru",
            "is74.ru",
            "ivi.ru",
            "kopilkaurokov.ru",
            "naked-science.ru",
            "nplus1.ru",
            "obrazovaka.ru",
            "pypi.org",
            "sdamgia.ru",
            "skyeng.ru",
            "uchi.ru",
            "videouroki.net",
            "cdnjs.cloudflare.com",
            "speed.cloudflare.com",
            "cloudflare.com",
            "microsoft.com",
            "youtube.com",
            "apple.com",
            "mail.ru",
            "ozon.ru",
            "dzen.ru",
            "wikipedia.org",
            "yandex.ru",
            "4pda.to",
            "cloudflare-dns.com",
            "vimeo.com",
            "chatgpt.com",
            "openai.com",
            "sourceforge.net",
            "hcaptcha.com",
            "claude.ai",
            "claude.com",
            "jquery.com",
            "grok.com"
        )

        val ports = listOf(
            500, 854, 859, 864, 878, 880, 890, 891, 894, 903,
            908, 928, 934, 939, 942, 943, 945, 946, 955, 968,
            987, 988, 1002, 1010, 1014, 1018, 1070, 1074, 1180, 1387,
            1701, 1843, 2371, 2408, 2506, 3138, 3476, 3581, 3854, 4177,
            4198, 4233, 4500, 5279, 5956, 7103, 7152, 7156, 7281, 7559,
            8319, 8742, 8854, 8886
        )

        val prefixes = listOf(
            "162.159.192.",
            "162.159.195.",
            "engage.cloudflareclient.com",
            "8.6.112.",
            "8.34.70.",
            "8.34.146.",
            "8.35.211.",
            "8.39.125.",
            "8.39.204.",
            "8.39.214.",
            "8.47.69.",
            "188.114.96.",
            "188.114.97.",
            "188.114.98.",
            "188.114.99."
        )

        private const val AWG_V1_HEX =
            "c5000000010826d86f66ad7ce163000044d0281711d7710685a10bafa4d241fe2c9bf06b04d70fe08bf8179abba90d0b6a9669fe8afae5600934c2da89bcbd3c5546914323abe59e17963d18214487c24351a70f9e249d46481879825301cd0e271277d7461827f2237b6ddfda7becd1402ab7520c61bf00089f5539dea5080f287906faa23ca79ed139baa90ca7362038477e9947194c2e7285e649bd4072f5caad7a09e18ccac98a8e5d128ceb389274ec4ec83ad2df56c7bcf6f31ac46915a7d793983af1a09e7c14857efcd67f66b7c6c7caec9bfb94ce69eda984acf7d03418ffde28dfc83564b0fbd9c87da81a7c3a7d92aefb99ce6b839fb034c68f35b5c9a1c65d14e1db5d8431224f4fc46f2ff65805c69d4e6fd63b7980a938f6338ab4f5716b17730e718128fd03023cbe67e8a2333a65b9136a1a546070f62e202cd65b000fa46d8c78161fc13d231c336116bc13bcc6af8b1bce505cb47541b0b4e92ba9bc6fc1e33be808d39c97d21722cb6d13a24ab2438c6527495bded7173337a96db10e7c7cb0dff3855dba80665ff5a8f371d4d4dcb8bfbc5d51c9c882b21381c0c18b95e5372138a4c21d52255528ce197fbeb16e2d582a47cc9e19bdb50ac8df0c8984a0b302bb6e3076c26532d264a73bd3fb169d16b0ce290ed1ccb0b7b8f9030e6631ddeb5f26c69a115c89535bdacb2ce8b452d1ced9f9a89c36592bfabf4d7d037f7ed1acc846e42a7649d2abe188b10a8f3bd5b85b22b0509cb4f5ce0d43895ce52b4ca13828210ef6cf71f6cd3b6372a54ee2a49c7eee576b79f9dec4547fe91fc156d57ab0ccbfd727ebe0a825e22ce4c1a002b148481e9654db6cd53b1c24a690772e23dcf5a4c5a4fb955adfc0532d7ca36ab577929db56865b1ecb89667f5289ff0a9824d4c28045b95c06edae09429d80d2d2badc30a19acbe7e82a56ba99fb3e3238ee1e72a2445910be5d28b59337194b29256288c3ad2808f435dd46bebd9b0ccd1e7c4d0f8df811c80baa0d2f6b351e793308498bc30e5dbcab406e23776e22d97ce4ab5e963d0676e376baa13ae43d25c0d3bea1b4798afabadd78709768b9de5deba8217d744f5958d44cacf42d7ea3733375df16cded5701c6c8e8db8416c440aa1cb5db684a1a4f39e24038b90ddd35b1e5fa2c10a79180023c81b4e6bdcce0ed63357005e180b1312e5d4b33d292ca2e9bdbbae747ba15b4fc17e79d01b0c9329d201d5a64f7967832b67a8c673ca8f125c12be31d4fc22104f3e0621fa50ccc228d6bb688c3d2deb56ce547a700100b010d84d90878dc51fe67247e732ec6db944c6cec4b1608d71b0f8d471772bde6a153768fe53c9d2bf5a33630e8bdddffe8ae90ce852fb5263bd6a61df140b0fe114cca39a292e82ef0a7e4f4638b999e465e22c875bbd0310e275bb70e4f66d8da235d93011208d7dec3ead4e826d53518b53b600d30fc40ba74ebff0f6e5b99756f594827b4c18fa54d7840156b485d1c4246a78fea594fad626fb6fb7a40ecb6e3a4957a051a43bdd34ffb576dea0c55b7227df74bdd71ad9f2e28b24bee3aaafe8123f1794e7b9d67093fc1bea931f54453d9e8ceec8d568052d99a1cb2ab051ff496eaa4122156a8dd261a9da2db64c0e9555ac657794c9ff46e6c3eb7ea57dfd762033fc094e2449baf2ae5772829d0cadd95565c74015ced5bc1d559c99ec28e2799e47f0a53589cc936ce094f5e18fccd7c97ad8cff05346cf5588cbb7afa1e3"

        private const val AWG_V1_TAG = "<b 0x$AWG_V1_HEX>"
        const val AWG_V1_I1 = "I1 = $AWG_V1_TAG"

        private const val AWG_V3_I1_TAG =
            "<b 0x494e56495445207369703a626f624062696c6f78692e636f6d205349502f322e300d0a5669613a205349502f322e302f55445020706333332e61746c616e74612e636f6d3b6272616e63683d7a39684734624b3737366173646864730d0a4d61782d466f7277617264733a2037300d0a546f3a20426f62203c7369703a626f624062696c6f78692e636f6d3e0d0a46726f6d3a20416c696365203c7369703a616c6963654061746c616e74612e636f6d3e3b7461673d313932383330313737340d0a43616c6c2d49443a20613834623463373665363637313040706333332e61746c616e74612e636f6d0d0a435365713a2033313431353920494e564954450d0a436f6e746163743a203c7369703a616c69636540706333332e61746c616e74612e636f6d3e0d0a436f6e74656e742d547970653a206170706c69636174696f6e2f7364700d0a436f6e74656e742d4c656e6774683a20300d0a0d0a>"
        private const val AWG_V3_I2_TAG =
            "<b 0x5349502f322e302031303020547279696e670d0a5669613a205349502f322e302f55445020706333332e61746c616e74612e636f6d3b6272616e63683d7a39684734624b3737366173646864730d0a546f3a20426f62203c7369703a626f624062696c6f78692e636f6d3e0d0a46726f6d3a20416c696365203c7369703a616c6963654061746c616e74612e636f6d3e3b7461673d313932383330313737340d0a43616c6c2d49443a20613834623463373665363637313040706333332e61746c616e74612e636f6d0d0a435365713a2033313431353920494e564954450d0a436f6e74656e742d4c656e6774683a20300d0a0d0a>"

        const val AWG_V3_I1 = "I1 = $AWG_V3_I1_TAG"
        const val AWG_V3_I2 = "I2 = $AWG_V3_I2_TAG"

        const val AWGC_I1 =
            "<b 0xc800000001018800002b45615e996de27ff5ec5f583061ab38eac69fd8fec356802847cd1c7c15a87402bb0a433d4054defedc066e>"

        val XRAY_NOISE_OPTIONS = listOf(
            "ca000000010192000040523d20151ea578688a48502d1b7d5ae46906ceb14547fec9aee98a407dab61b229ca5f6707be89c159f3cf9b73a3b8d906f7d3e307f8e39fdb0d35b23c0ffc635d285418cea8bfd98009d234e0e4f95891a7f4",
            "c400000001015c000040570b2e25e1a2fb2e1d5cf2bfdaeb0ca79c3255f6384628e6e6c22adb43440db63fa1d26ad16120d9cbdbf0dc2f7a8eb3525561b193c6b6a0ef44e8d118c3b04a3ae880c081a9b9e97321315915787938abd8b925506b830d",
            "cb0000000101d6000040500195593d5d325e28e7a9d879ff474b9a1a344d76a202d92776ceaee0e7f8d933ded8bc2f49a31d19cfa2f42a8b6e056c76c4d64b4f09d870f342e0872e69f5486b4e35e32314107a3937b8d3cf14cfc8",
            "ce0000000101a400004056160e0ac66b428015297d5e103316b68a89058b61bd795b8cdfd9e6f10e28626e7a4cdf5439f6f67a3b29b4a72361b99cd77343bcb2de18370bdb40b930b3720f46ac48c1833eea55caf480f801f7cbf2694c9860cb6b",
            AWG_V1_HEX
        )

        private const val CLASH_MASQUE_GROUP_ENTRIES = "- \"MASQUE\"\n    - \"MASQUE h2\""

        private const val CLASH_MASQUE_PROXIES = """- name: "MASQUE"
  server: 162.159.198.2
  port: 443
  sni: 4pda.to
  <<: *msq
- name: "MASQUE h2"
  server: 162.159.198.2
  port: 443
  sni: 4pda.to
  network: h2
  <<: *msq"""

        private val FOREIGN_PROXY_NAMES = listOf(
            "\"🇵🇱 PL\"",
            "\"🇳🇱 NL\"",
            "\"🇫🇮 FI\"",
            "\"🇷🇺 RU\"",
            "\"🇱🇻 LV\"",
            "\"🇩🇪 DE\"",
            "\"🇪🇪 EE\"",
            "\"[LTE] 🇵🇱 PL\"",
            "\"[LTE] 🇫🇮 FI\"",
            "\"[LTE] 🇩🇪 DE\""
        )
    }
}

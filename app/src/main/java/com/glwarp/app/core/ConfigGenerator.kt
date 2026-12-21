package com.glwarp.app.core

import com.glwarp.app.model.DnsOption
import com.glwarp.app.model.EndpointMemorySnapshot
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.CountryCatalog
import com.glwarp.app.model.ProtonDefaults
import com.glwarp.app.model.ProtonServer
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.SplitTunnelSite
import com.glwarp.app.model.VpnProvider
import com.glwarp.app.model.WarpCredentials
import com.glwarp.app.model.WarpKeySource
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.resolveSniDomain
import java.net.InetAddress
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/**
 * Generates AmneziaWG configurations matching the templates, constants, and obfuscation rules of
 * the web generator.
 */
class ConfigGenerator(
    private val splitTunnelProvider: SplitTunnelProvider,
    private val random: Random = Random.Default
) {

    /**
     * Generates an AmneziaWG `.conf` configuration for [variant] (1 = static I1, 2 = QUIC mask,
     * 3 = dynamic SIP OPTIONS, 4 = combined QUIC I1 + I2 + I3, 5 = STUN Binding Request,
     * 6 = DNS Query).
     */
    fun generateAmneziaWg(
        variant: Int,
        settings: GeneratorSettings,
        creds: WarpCredentials,
        customI1Override: String? = null,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        preferFreshSni: Boolean = false,
        excludeEndpoints: Set<String> = emptySet(),
        preferFreshEndpoint: Boolean = false
    ): GeneratedConfig {
        require(variant in 1..6) { "Unsupported AmneziaWG variant: $variant" }

        val randomNumber = random.nextInt(10, 100)
        val endpoint = generateEndpoint(
            settings = settings,
            endpointMemory = endpointMemory,
            excludeEndpoints = excludeEndpoints,
            preferFreshEndpoint = preferFreshEndpoint
        ) ?: throw IllegalStateException("Не удалось подобрать допустимый Endpoint для выбранного сервера")
        val mtuVal = resolveMtu(settings.mtu)
        val quicPadTo = QuicMaskGenerator.safePadToForMtu(
            mtu = mtuVal.toIntOrNull() ?: AwgConfigValidator.DEFAULT_MTU,
            ipv6Enabled = settings.ipv6Enabled
        )
        val (i1Value, selectedSni) = resolveI1Value(
            variant = variant,
            settings = settings,
            customI1Override = customI1Override,
            endpointMemory = endpointMemory,
            preferFreshSni = preferFreshSni,
            preferRuSni = false,
            quicPadTo = quicPadTo
        )

        val address = if (settings.ipv6Enabled && creds.clientIpv6.isNotBlank()) {
            "${creds.clientIpv4}, ${creds.clientIpv6}"
        } else {
            creds.clientIpv4
        }
        val dns = resolveEffectiveDns(settings)
        val allowedIps = resolveAllowedIps(settings)
        val persistentKeepalive = resolvePersistentKeepalive(
            settings.keepaliveEnabled,
            settings.keepaliveSeconds
        )

        val content = buildString {
            appendInterfaceBlock(
                privateKey = creds.privKey,
                address = address,
                dns = dns,
                mtuVal = mtuVal,
                settings = settings,
                i1Value = i1Value
            )
            appendLine()
            appendLine()
            appendLine("[Peer]")
            appendLine("PublicKey = ${creds.peerPub}")
            appendLine("AllowedIPs = $allowedIps")
            append("Endpoint = $endpoint")
            append(persistentKeepalive)
        }

        val target = variantToTarget(variant)
        val fileName = buildConfigFilename("WARPv$variant", randomNumber, settings)
        val awgLabel = if (settings.isAwg3Enabled) "AWG 3.1" else "AWG 2.0"
        AwgConfigValidator.validateOrThrow(content)
        return GeneratedConfig(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            content = content,
            target = target,
            createdAtMillis = System.currentTimeMillis(),
            summary = "$awgLabel • ${settings.server.label}",
            usedSniDomain = selectedSni,
            countryCode = settings.server.countryCode
        )
    }

    /**
     * Generates an AmneziaWG `.conf` configuration preconfigured for a Proton VPN WireGuard
     * server, reusing the same obfuscation, SNI selection, AWG 3.x, split-tunneling, MTU, and
     * keepalive rules as [generateAmneziaWg].
     */
    fun generateProton(
        variant: Int,
        settings: GeneratorSettings,
        wgPrivateKeyBase64: String,
        server: ProtonServer,
        port: Int = ProtonDefaults.DEFAULT_PORT,
        customI1Override: String? = null,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        preferFreshSni: Boolean = false
    ): GeneratedConfig {
        require(variant in 1..6) { "Неподдерживаемый вариант AmneziaWG: $variant" }
        require(wgPrivateKeyBase64.isNotBlank()) { "Не указан приватный ключ WireGuard" }
        require(server.entryIp.isNotBlank() && server.publicKey.isNotBlank()) {
            "Не указаны данные сервера Proton VPN"
        }

        val effectivePort = if (port in 1..65535) port else ProtonDefaults.DEFAULT_PORT
        val mtuVal = resolveMtu(settings.mtu)
        val quicPadTo = QuicMaskGenerator.safePadToForMtu(
            mtu = mtuVal.toIntOrNull() ?: AwgConfigValidator.DEFAULT_MTU,
            ipv6Enabled = settings.ipv6Enabled
        )
        val (i1Value, selectedSni) = resolveI1Value(
            variant = variant,
            settings = settings,
            customI1Override = customI1Override,
            endpointMemory = endpointMemory,
            preferFreshSni = preferFreshSni,
            preferRuSni = true,
            quicPadTo = quicPadTo
        )

        val address = if (settings.ipv6Enabled) {
            "${ProtonDefaults.ADDRESS_V4}, ${ProtonDefaults.ADDRESS_V6}"
        } else {
            ProtonDefaults.ADDRESS_V4
        }
        // Proton's internal 10.2.0.1 DNS is not reachable on all servers; use the user's
        // selected DNS option (Cloudflare 1.1.1.1 by default) routed through the tunnel.
        val dns = resolveEffectiveDns(settings)
        val allowedIps = resolveProtonAllowedIps(settings, dns)
        val persistentKeepalive = resolvePersistentKeepalive(
            settings.keepaliveEnabled,
            settings.keepaliveSeconds
        )
        val entryIp = server.entryIp.trim()
        val endpointHost = if (entryIp.contains(':') && !entryIp.startsWith("[")) {
            "[$entryIp]"
        } else {
            entryIp
        }

        val content = buildString {
            appendInterfaceBlock(
                privateKey = wgPrivateKeyBase64.trim(),
                address = address,
                dns = dns,
                mtuVal = mtuVal,
                settings = settings,
                i1Value = i1Value,
                allowDisableCookies = false
            )
            appendLine()
            appendLine()
            appendLine("[Peer]")
            appendLine("# Server: ${server.name}")
            appendLine("PublicKey = ${server.publicKey.trim()}")
            appendLine("Endpoint = $endpointHost:$effectivePort")
            append("AllowedIPs = $allowedIps")
            append(persistentKeepalive)
        }

        val country = server.exitCountry.trim().uppercase(Locale.US).ifEmpty { "XX" }
        val cityPart = sanitizeConfigFilePart(server.city)
        val serverToken = protonServerNameToken(server.name, country)
        val fileName = buildList {
            add("Proton")
            add(country)
            if (cityPart.isNotBlank()) add(cityPart)
            if (serverToken.isNotBlank()) add(serverToken)
            add(effectivePort.toString())
        }.joinToString("_") + ".conf"

        val awgLabel = if (settings.isAwg3Enabled) "AWG 3.1" else "AWG 2.0"
        val location = listOf(server.exitCountry.trim(), server.city.trim())
            .filter { it.isNotBlank() }
            .joinToString(", ")
        val summary = buildString {
            append("Proton VPN • $awgLabel")
            if (location.isNotEmpty()) append(" • $location")
            val serverLabel = server.name.trim()
            if (serverLabel.isNotEmpty()) append(" • $serverLabel")
        }

        AwgConfigValidator.validateOrThrow(content)
        return GeneratedConfig(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            content = content,
            target = variantToTarget(variant),
            createdAtMillis = System.currentTimeMillis(),
            summary = summary,
            usedSniDomain = selectedSni,
            provider = VpnProvider.PROTON_VPN,
            serverName = server.name,
            countryCode = CountryCatalog.normalizeCode(server.exitCountry),
            city = server.city.trim().takeIf { it.isNotBlank() }
        )
    }

    private fun variantToTarget(variant: Int): GeneratorTarget = when (variant) {
        1 -> GeneratorTarget.AWG_V1
        2 -> GeneratorTarget.AWG_V2
        3 -> GeneratorTarget.AWG_V3
        4 -> GeneratorTarget.AWG_V4
        5 -> GeneratorTarget.AWG_V5
        6 -> GeneratorTarget.AWG_V6
        else -> GeneratorTarget.AWG_V4
    }

    private fun resolveI1Value(
        variant: Int,
        settings: GeneratorSettings,
        customI1Override: String?,
        endpointMemory: EndpointMemorySnapshot,
        preferFreshSni: Boolean,
        preferRuSni: Boolean,
        quicPadTo: Int = QuicMaskGenerator.DEFAULT_PAD_TO
    ): Pair<String, String?> {
        val customDomain = settings.customI1Domain.trim()
        val blockedLower = BLOCKED_SNI_DOMAINS.mapTo(HashSet()) { it.lowercase(Locale.US) }
        val hasCustomI1 = settings.customI1Enabled &&
            customDomain.isNotBlank() &&
            customDomain.lowercase(Locale.US) !in blockedLower
        val selectedSni: String? = when {
            hasCustomI1 -> customDomain
            variant == 2 || variant == 4 -> {
                val effectivePreferred = if (preferFreshSni) null else endpointMemory.preferredSni
                val preferRu = preferRuSni || endpointMemory.networkBucket == NetworkBucket.MOBILE
                selectQuicSniDomain(
                    preferredSni = effectivePreferred,
                    excludeDomains = endpointMemory.recentlyFailedSni,
                    preferRuDomains = preferRu
                ) ?: throw IllegalStateException("Нет допустимого SNI-домена: все кандидаты заблокированы")
            }
            variant == 6 -> {
                selectQuicSniDomain(
                    preferredSni = null,
                    excludeDomains = emptySet(),
                    preferRuDomains = true,
                    ruDomains = neutralRuDomains,
                    cfDomains = emptyList()
                )
            }
            else -> null
        }
        val i1Value = when {
            hasCustomI1 -> {
                val baseI1 = customI1Override ?: QuicMaskGenerator.generateI1Line(selectedSni!!, padTo = quicPadTo)
                if (variant == 4) {
                    "$baseI1\n${generateVariant4I2Line()}\n${generateVariant4I3Line()}"
                } else {
                    baseI1
                }
            }
            variant == 1 -> AWG_V1_I1
            variant == 2 -> QuicMaskGenerator.generateI1Line(selectedSni!!, padTo = quicPadTo)
            variant == 3 -> ProtocolMaskGenerator.generateSipI1Line()
            variant == 5 -> ProtocolMaskGenerator.generateStunI1Line()
            variant == 6 -> ProtocolMaskGenerator.generateDnsI1Line(domain = selectedSni)
            else -> "${QuicMaskGenerator.generateI1Line(selectedSni!!, padTo = quicPadTo)}\n${generateVariant4I2Line()}\n${generateVariant4I3Line()}"
        }
        return i1Value to selectedSni
    }

    private fun StringBuilder.appendInterfaceBlock(
        privateKey: String,
        address: String,
        dns: String,
        mtuVal: String,
        settings: GeneratorSettings,
        i1Value: String,
        allowDisableCookies: Boolean = true
    ) {
        appendLine("[Interface]")
        appendLine("PrivateKey = $privateKey")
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
        if (settings.isAwg3Enabled) {
            settings.effectiveContentPadding?.let { append("\nContentPaddingAddition = $it") }
            settings.effectiveRekeyAfterTime?.let { append("\nRekeyAfterTime = $it") }
            settings.effectiveRekeyTimeout?.let { append("\nRekeyTimeout = $it") }
            settings.effectiveRejectAfterTime?.let { append("\nRejectAfterTime = $it") }
            settings.effectiveKeepaliveTimeout?.let { append("\nKeepaliveTimeout = $it") }
            settings.effectiveMaxHandshakeAttempts?.let { append("\nMaxHandshakeAttempts = $it") }
            if (allowDisableCookies && settings.effectiveDisableCookies) {
                append("\nDisableCookies = 1")
            }
        }
    }

    /**
     * Selects a clean QUIC SNI domain, prioritizing [preferredSni] when valid and not excluded,
     * otherwise choosing strictly from [neutralRuDomains] when [preferRuDomains] is true (e.g.
     * mobile LTE), or 70% from [neutralRuDomains] and 30% from [priorityCloudflareDomains].
     */
    internal fun selectQuicSniDomain(
        preferredSni: String? = null,
        excludeDomains: Set<String> = emptySet(),
        preferRuDomains: Boolean = false,
        ruDomains: List<String> = neutralRuDomains,
        cfDomains: List<String> = priorityCloudflareDomains
    ): String? {
        val blockedLower = BLOCKED_SNI_DOMAINS.mapTo(HashSet()) { it.trim().lowercase(Locale.US) }

        fun isAllowed(domain: String): Boolean {
            val clean = domain.trim().lowercase(Locale.US)
            return clean.isNotEmpty() && clean !in blockedLower
        }

        val cleanRu = ruDomains.map { it.trim() }.filter(::isAllowed).distinctBy { it.lowercase(Locale.US) }
        val cleanCf = cfDomains.map { it.trim() }.filter(::isAllowed).distinctBy { it.lowercase(Locale.US) }
        if (cleanRu.isEmpty() && cleanCf.isEmpty()) return null

        val temporaryExcluded = excludeDomains
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toSet()

        val preferred = preferredSni?.trim()?.takeIf {
            it.isNotBlank() &&
                it.lowercase(Locale.US) !in blockedLower &&
                it.lowercase(Locale.US) !in temporaryExcluded
        }
        if (preferred != null) return preferred

        var availableRu = cleanRu.filter { it.lowercase(Locale.US) !in temporaryExcluded }
        var availableCf = cleanCf.filter { it.lowercase(Locale.US) !in temporaryExcluded }

        // Temporary cooldown/failed history must never dead-lock selection. Once every clean
        // candidate is temporarily excluded, drop that temporary history and pick from the clean
        // pools (BLOCKED_SNI_DOMAINS still filters them in cleanRu/cleanCf above).
        if (availableRu.isEmpty() && availableCf.isEmpty()) {
            availableRu = cleanRu
            availableCf = cleanCf
        }

        if (preferRuDomains) {
            return when {
                availableRu.isNotEmpty() -> availableRu.random(random)
                availableCf.isNotEmpty() -> availableCf.random(random)
                cleanRu.isNotEmpty() -> cleanRu.random(random)
                cleanCf.isNotEmpty() -> cleanCf.random(random)
                else -> null
            }
        }

        return if (availableRu.isNotEmpty() && (availableCf.isEmpty() || random.nextInt(100) < 70)) {
            availableRu.random(random)
        } else {
            when {
                availableCf.isNotEmpty() -> availableCf.random(random)
                availableRu.isNotEmpty() -> availableRu.random(random)
                cleanRu.isNotEmpty() -> cleanRu.random(random)
                cleanCf.isNotEmpty() -> cleanCf.random(random)
                else -> null
            }
        }
    }

    /**
     * Converts a built-in AmneziaWG [config] to a `wg://` import URI, or returns `null` if
     * unsupported or missing required fields (`Endpoint`, `PrivateKey`, `PublicKey`).
     */
    fun toWgUri(config: GeneratedConfig): String? {
        if (!config.target.supportsBuiltInVpn) return null

        var section = ""
        val interfaceParams = mutableMapOf<String, String>()
        val peerParams = mutableMapOf<String, String>()

        for (rawLine in config.content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase(Locale.US)
                continue
            }
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue
            val key = line.substring(0, eqIdx).trim().lowercase(Locale.US)
            val value = line.substring(eqIdx + 1).trim()
            when (section) {
                "interface" -> interfaceParams[key] = value
                "peer" -> peerParams[key] = value
            }
        }

        val endpoint = peerParams["endpoint"]?.takeIf { it.isNotBlank() } ?: return null
        val privateKey = interfaceParams["privatekey"]?.takeIf { it.isNotBlank() } ?: return null
        val publicKey = peerParams["publickey"]?.takeIf { it.isNotBlank() } ?: return null

        val queryParams = buildList {
            add("private_key=${encodeUriComponent(privateKey)}")
            interfaceParams["address"]?.takeIf { it.isNotBlank() }?.let {
                add("local_address=${encodeUriComponent(it)}")
            }
            interfaceParams["dns"]?.takeIf { it.isNotBlank() }?.let {
                add("dns=${encodeUriComponent(it)}")
            }
            interfaceParams["mtu"]?.takeIf { it.isNotBlank() }?.let {
                add("mtu=${encodeUriComponent(it)}")
            }
            add("enable_amnezia=true")
            listOf("s1", "s2", "s3", "s4", "jc", "jmin", "jmax", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5").forEach { key ->
                interfaceParams[key]?.takeIf { it.isNotBlank() }?.let {
                    add("$key=${encodeUriComponent(it)}")
                }
            }
            AWG3_URI_KEY_MAP.forEach { (confKey, uriKey) ->
                interfaceParams[confKey]?.takeIf { it.isNotBlank() }?.let {
                    add("$uriKey=${encodeUriComponent(it)}")
                }
            }
            add("public_key=${encodeUriComponent(publicKey)}")
            peerParams["presharedkey"]?.takeIf { it.isNotBlank() }?.let {
                add("preshared_key=${encodeUriComponent(it)}")
            }
            peerParams["allowedips"]?.takeIf { it.isNotBlank() }?.let {
                add("allowed_ips=${encodeUriComponent(it)}")
            }
            peerParams["persistentkeepalive"]?.takeIf { it.isNotBlank() }?.let {
                add("persistent_keepalive_interval=${encodeUriComponent(it)}")
            }
        }.joinToString("&")

        val name = encodeUriComponent(config.fileName.substringBeforeLast("."))
        return "wg://$endpoint?$queryParams#$name"
    }

    private fun encodeUriComponent(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /**
     * Rerolls the peer endpoint (or port when a custom endpoint is configured) on an existing
     * `.conf` configuration while preserving keys, obfuscation parameters, SNI metadata, and
     * keepalive lines.
     */
    fun rerollEndpoint(
        config: GeneratedConfig,
        settings: GeneratorSettings,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        excludeEndpoints: Set<String> = emptySet(),
        preferFreshEndpoint: Boolean = false
    ): GeneratedConfig {
        val currentEndpoint = config.extractEndpoint()
        val effectiveExclusions = buildSet {
            addAll(excludeEndpoints)
            if (currentEndpoint != null) add(currentEndpoint)
        }
        val hardExcluded = effectiveExclusions.cleanEndpointSet()
        val tempExcluded = endpointMemory.recentlyFailedEndpoints.cleanEndpointSet()
        val newEndpoint = if (settings.customEndpoint.isNotBlank()) {
            val host = parseCustomEndpoint(settings.customEndpoint).formattedHost
            val verifiedMatch = if (preferFreshEndpoint) {
                null
            } else {
                endpointMemory.verifiedEndpoints.firstOrNull {
                    extractHost(it).equals(host, ignoreCase = true) &&
                        it !in hardExcluded &&
                        it !in tempExcluded
                } ?: endpointMemory.verifiedEndpoints.firstOrNull {
                    extractHost(it).equals(host, ignoreCase = true) && it !in hardExcluded
                }
            }
            if (verifiedMatch != null) {
                verifiedMatch
            } else {
                val candidatePorts = ports.filter { port ->
                    val candidate = "$host:$port"
                    candidate !in hardExcluded && candidate !in tempExcluded
                }.ifEmpty {
                    ports.filter { port -> "$host:$port" !in hardExcluded }
                }
                if (candidatePorts.isEmpty()) {
                    throw IllegalStateException("Не удалось подобрать допустимый Endpoint: все кандидаты исключены")
                }
                "$host:${candidatePorts.random(random)}"
            }
        } else {
            generateEndpoint(
                settings = settings,
                endpointMemory = endpointMemory,
                excludeEndpoints = effectiveExclusions,
                preferFreshEndpoint = preferFreshEndpoint
            ) ?: throw IllegalStateException("Не удалось подобрать допустимый Endpoint: все кандидаты исключены")
        }

        return replaceEndpoint(config, newEndpoint)
    }

    /**
     * Replaces the `Endpoint` line in [config] with [newEndpoint], preserving all other fields
     * including [GeneratedConfig.usedSniDomain].
     */
    fun replaceEndpoint(config: GeneratedConfig, newEndpoint: String): GeneratedConfig {
        val cleanEndpoint = newEndpoint.trim()
        val replacement = Regex.escapeReplacement("Endpoint = $cleanEndpoint")
        val updatedContent = if (ENDPOINT_LINE_REGEX.containsMatchIn(config.content)) {
            ENDPOINT_LINE_REGEX.replaceFirst(config.content, replacement)
        } else {
            "${config.content.trimEnd()}\nEndpoint = $cleanEndpoint"
        }
        return config.copy(
            content = updatedContent,
            summary = "${config.target.displayTitle} • $cleanEndpoint"
        )
    }

    /**
     * Replaces or adds the QUIC `I1` obfuscation line in [config] using [explicitDomain] or a
     * freshly selected Russian `.ru` SNI domain, preserving keys, Endpoint, AWG 3.1 parameters,
     * Variant 4 `I2`/`I3` tags, and keepalive lines.
     */
    fun rerollSni(
        config: GeneratedConfig,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        excludeSni: Set<String> = emptySet(),
        explicitDomain: String? = null
    ): GeneratedConfig {
        val currentSni = config.resolveSniDomain()
        val allowedExplicit = explicitDomain?.trim()?.takeIf { domain ->
            domain.isNotBlank() &&
                domain.lowercase(Locale.US) !in BLOCKED_SNI_DOMAINS.map { it.lowercase(Locale.US) }
        }
        val newSni = allowedExplicit
            ?: selectQuicSniDomain(
                preferredSni = null,
                excludeDomains = buildSet {
                    addAll(excludeSni)
                    addAll(endpointMemory.recentlyFailedSni)
                    if (!currentSni.isNullOrBlank()) add(currentSni)
                },
                preferRuDomains = true
            )
            ?: throw IllegalStateException("Нет допустимого SNI-домена: все кандидаты заблокированы")
        val newI1Line = QuicMaskGenerator.generateI1Line(
            newSni,
            padTo = QuicMaskGenerator.safePadToForConfig(config.content)
        )
        val contentWithoutLegacySipI2 = removeExactLine(config.content, LEGACY_SIP_I2)
        val updatedContent = if (I1_LINE_REGEX.containsMatchIn(contentWithoutLegacySipI2)) {
            I1_LINE_REGEX.replaceFirst(contentWithoutLegacySipI2, Regex.escapeReplacement(newI1Line))
        } else {
            insertLineInInterface(contentWithoutLegacySipI2, newI1Line)
        }
        val endpoint = config.extractEndpoint()
        val summary = buildString {
            append(config.target.displayTitle)
            append(" • SNI: ")
            append(newSni)
            if (!endpoint.isNullOrBlank()) {
                append(" • ")
                append(endpoint)
            }
        }
        return config.copy(
            content = updatedContent,
            summary = summary,
            usedSniDomain = newSni
        )
    }

    /**
     * Generates up to [count] candidate SNI domains for auto-picking, prioritizing
     * [EndpointMemorySnapshot.preferredSni] (if not excluded), top Russian `.ru` domains, and
     * remaining clean domains.
     */
    fun generateCandidateSniDomains(
        currentSni: String?,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        count: Int = 6
    ): List<String> {
        if (count <= 0) return emptyList()
        fun buildCandidates(ignoreTemporaryFailures: Boolean): LinkedHashSet<String> {
            val excludedLower = buildSet {
                addAll(BLOCKED_SNI_DOMAINS.map { it.lowercase(Locale.US) })
                if (!ignoreTemporaryFailures) {
                    endpointMemory.recentlyFailedSni.forEach { add(it.trim().lowercase(Locale.US)) }
                }
                currentSni?.trim()?.takeIf { it.isNotBlank() }?.let { add(it.lowercase(Locale.US)) }
            }
            val result = LinkedHashSet<String>()

            endpointMemory.preferredSni?.trim()
                ?.takeIf { it.isNotBlank() && it.lowercase(Locale.US) !in excludedLower }
                ?.let { result.add(it) }

            val remainingTopRu = TOP_RU_SNI_DOMAINS.filter { it.lowercase(Locale.US) !in excludedLower }
            for (domain in remainingTopRu) {
                if (result.size >= count) break
                result.add(domain)
            }

            val otherRu = neutralRuDomains
                .filter { it !in TOP_RU_SNI_DOMAINS && it.lowercase(Locale.US) !in excludedLower }
                .shuffled(random)
            for (domain in otherRu) {
                if (result.size >= count) break
                result.add(domain)
            }

            for (domain in priorityCloudflareDomains.shuffled(random)) {
                if (result.size >= count) break
                if (domain.lowercase(Locale.US) !in excludedLower) {
                    result.add(domain)
                }
            }
            return result
        }

        val candidates = buildCandidates(ignoreTemporaryFailures = false)
        val finalCandidates = if (candidates.isEmpty()) {
            // Drop only temporary failed history; blocked domains remain excluded.
            buildCandidates(ignoreTemporaryFailures = true)
        } else {
            candidates
        }
        return finalCandidates.take(count).toList()
    }

    private fun removeExactLine(content: String, exactLine: String): String {
        val lineSep = if (content.contains("\r\n")) "\r\n" else "\n"
        return content.split('\n')
            .map { it.removeSuffix("\r") }
            .filterNot { it.trim() == exactLine }
            .joinToString(lineSep)
    }

    private fun insertLineInInterface(content: String, lineToInsert: String): String {
        val lineSep = if (content.contains("\r\n")) "\r\n" else "\n"
        val lines = content.split('\n').map { it.removeSuffix("\r") }.toMutableList()
        val peerIdx = lines.indexOfFirst { it.trim().equals("[Peer]", ignoreCase = true) }
        if (peerIdx >= 0) {
            var insertIdx = peerIdx
            while (insertIdx > 0 && lines[insertIdx - 1].isBlank()) {
                insertIdx--
            }
            lines.add(insertIdx, lineToInsert)
        } else {
            lines.add(lineToInsert)
        }
        return lines.joinToString(lineSep)
    }

    /**
     * Generates up to [count] unique candidate endpoints spanning diverse subnets and ports,
     * prioritizing up to 2 verified matching endpoints and avoiding [currentEndpoint] and
     * recently failed endpoints.
     */
    fun generateCandidateEndpoints(
        settings: GeneratorSettings,
        count: Int = 6,
        currentEndpoint: String? = null,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        excludeEndpoints: Set<String> = emptySet()
    ): List<String> {
        if (count <= 0) return emptyList()
        val excluded = buildSet {
            currentEndpoint?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
            addAll(endpointMemory.recentlyFailedEndpoints)
            addAll(excludeEndpoints)
        }
        val candidates = LinkedHashSet<String>()

        if (settings.customEndpoint.isNotBlank()) {
            val host = parseCustomEndpoint(settings.customEndpoint).formattedHost
            endpointMemory.verifiedEndpoints
                .asSequence()
                .filter { extractHost(it).equals(host, ignoreCase = true) && it !in excluded }
                .take(2)
                .forEach { if (candidates.size < count) candidates.add(it) }

            for (port in ports.shuffled(random)) {
                if (candidates.size >= count) break
                val endpoint = "$host:$port"
                if (endpoint !in excluded) {
                    candidates.add(endpoint)
                }
            }
            return candidates.toList()
        }

        endpointMemory.verifiedEndpoints
            .asSequence()
            .filter { endpointMatchesServer(it, settings.server) && it !in excluded }
            .take(2)
            .forEach { if (candidates.size < count) candidates.add(it) }

        val shuffledPrefixes = resilientLtePrefixes.shuffled(random) +
            prefixes.filter { it !in resilientLtePrefixes }.shuffled(random)
        val shuffledPorts = ports.shuffled(random)
        var prefixIndex = 0
        var portIndex = 0
        var attempts = 0
        val maxAttempts = maxOf(count * 8, prefixes.size * 2)
        while (candidates.size < count && attempts < maxAttempts) {
            val prefix = shuffledPrefixes[prefixIndex % shuffledPrefixes.size]
            val port = shuffledPorts[portIndex % shuffledPorts.size]
            val candidate = formatEndpointForPrefix(prefix, port)
            prefixIndex++
            portIndex++
            attempts++
            if (candidate !in excluded) {
                candidates.add(candidate)
            }
        }

        return candidates.toList()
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
     * verified or random WARP port if missing), or prioritizes verified seeds from [endpointMemory]
     * before falling back to a random endpoint for [GeneratorSettings.server], avoiding
     * [excludeEndpoints] and recently failed endpoints.
     */
    fun generateEndpoint(
        settings: GeneratorSettings,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        excludeEndpoints: Set<String> = emptySet(),
        preferFreshEndpoint: Boolean = false
    ): String? {
        val hardExcluded = excludeEndpoints.cleanEndpointSet()
        val tempExcluded = endpointMemory.recentlyFailedEndpoints.cleanEndpointSet()
        val custom = settings.customEndpoint.trim()
        if (custom.isNotEmpty()) {
            val parsed = parseCustomEndpoint(custom)
            if (parsed.port != null) {
                val fixed = "${parsed.formattedHost}:${parsed.port}"
                return fixed.takeIf { it !in hardExcluded && it !in tempExcluded }
                    ?: fixed.takeIf { it !in hardExcluded }
            }

            val verifiedCustom = if (preferFreshEndpoint) {
                null
            } else {
                endpointMemory.verifiedEndpoints.firstOrNull {
                    val candidate = it.trim()
                    extractHost(candidate).equals(parsed.formattedHost, ignoreCase = true) &&
                        candidate !in hardExcluded &&
                        candidate !in tempExcluded
                } ?: endpointMemory.verifiedEndpoints.firstOrNull {
                    val candidate = it.trim()
                    extractHost(candidate).equals(parsed.formattedHost, ignoreCase = true) &&
                        candidate !in hardExcluded
                }
            }
            if (verifiedCustom != null) return verifiedCustom.trim()

            val availablePorts = ports.filter { port ->
                val candidate = "${parsed.formattedHost}:$port"
                candidate !in hardExcluded && candidate !in tempExcluded
            }.ifEmpty {
                ports.filter { port -> "${parsed.formattedHost}:$port" !in hardExcluded }
            }
            if (availablePorts.isEmpty()) return null
            return "${parsed.formattedHost}:${availablePorts.random(random)}"
        }

        val verified = if (preferFreshEndpoint) {
            null
        } else {
            endpointMemory.verifiedEndpoints.firstOrNull {
                val candidate = it.trim()
                endpointMatchesServer(candidate, settings.server) &&
                    candidate !in hardExcluded &&
                    candidate !in tempExcluded
            } ?: endpointMemory.verifiedEndpoints.firstOrNull {
                val candidate = it.trim()
                endpointMatchesServer(candidate, settings.server) && candidate !in hardExcluded
            }
        }
        if (verified != null) return verified.trim()

        if (preferFreshEndpoint) {
            pickFreshEndpoint(settings, hardExcluded, tempExcluded)?.let { return it }
        }

        var tempCandidate: String? = null
        repeat(48) {
            val candidate = generateRandomEndpoint(settings.server)
            if (candidate in hardExcluded) return@repeat
            if (candidate !in tempExcluded) return candidate
            if (tempCandidate == null) tempCandidate = candidate
        }
        if (tempCandidate != null) return tempCandidate

        if (preferFreshEndpoint) {
            val fallbackVerified = endpointMemory.verifiedEndpoints.firstOrNull {
                val candidate = it.trim()
                endpointMatchesServer(candidate, settings.server) &&
                    candidate !in hardExcluded &&
                    candidate !in tempExcluded
            }
            if (fallbackVerified != null) return fallbackVerified.trim()
        }

        return null
    }

    /**
     * Picks a random endpoint for fresh configs, preferring WARP prefixes whose subnet is not
     * represented in the already excluded/known endpoints, and resilient LTE/WARP ports first.
     */
    private fun pickFreshEndpoint(
        settings: GeneratorSettings,
        hardExcluded: Set<String>,
        tempExcluded: Set<String>
    ): String? {
        val host = settings.server.host
        if (settings.server != ServerOption.DEFAULT && host != null) {
            val orderedPorts = ports.shuffled(random)
            return orderedPorts.firstOrNull { port ->
                val candidate = "$host:$port"
                candidate !in hardExcluded && candidate !in tempExcluded
            }?.let { "$host:$it" } ?: orderedPorts.firstOrNull { port ->
                "$host:$port" !in hardExcluded
            }?.let { "$host:$it" }
        }

        val excludedPrefixes = hardExcluded.mapNotNull { endpointPrefixOf(it) }.toSet()
        val freshPrefixes = if (excludedPrefixes.isNotEmpty()) {
            prefixes.filter { it !in excludedPrefixes }.ifEmpty { prefixes }
        } else {
            prefixes
        }
        val shuffledPrefixes = freshPrefixes.shuffled(random)
        val orderedPorts = (
            resilientLtePorts.shuffled(random) +
                ports.filter { it !in resilientLtePorts }.shuffled(random)
            )
        val maxAttempts = maxOf(shuffledPrefixes.size * 4, 64)
        var tempCandidate: String? = null
        for (attempt in 0 until maxAttempts) {
            val prefix = shuffledPrefixes[attempt % shuffledPrefixes.size]
            val port = orderedPorts[(attempt / shuffledPrefixes.size + attempt) % orderedPorts.size]
            val candidate = formatEndpointForPrefix(prefix, port)
            if (candidate in hardExcluded) continue
            if (candidate !in tempExcluded) return candidate
            if (tempCandidate == null) tempCandidate = candidate
        }
        return tempCandidate
    }

    private fun endpointPrefixOf(endpoint: String): String? {
        val host = extractHost(endpoint).trim('[', ']').lowercase(Locale.US)
        if (host.isBlank()) return null
        val matched = prefixes.firstOrNull { prefix ->
            val clean = prefix.lowercase(Locale.US)
            if (clean.endsWith(".")) {
                host.startsWith(clean)
            } else {
                host == clean || host.startsWith("$clean.")
            }
        }
        if (matched != null) return matched
        val parts = host.split('.')
        return if (parts.size == 4) "${parts[0]}.${parts[1]}." else host
    }

    /**
     * Picks an endpoint from [preferredSubnets] (e.g. `188.114.`, `8.39.`) when using
     * [ServerOption.DEFAULT], prioritizing [resilientLtePorts] and avoiding [excludeEndpoints]
     * and recently failed endpoints. Returns `null` instead of returning an excluded endpoint.
     */
    fun generateEndpointForSubnets(
        settings: GeneratorSettings,
        preferredSubnets: List<String>,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        excludeEndpoints: Set<String> = emptySet()
    ): String? {
        if (settings.server != ServerOption.DEFAULT || preferredSubnets.isEmpty()) {
            return generateEndpoint(settings, endpointMemory, excludeEndpoints)
        }
        val matchingPrefixes = prefixes.filter { prefix ->
            preferredSubnets.any { subnet -> prefix.startsWith(subnet) }
        }
        if (matchingPrefixes.isEmpty()) {
            return generateEndpoint(settings, endpointMemory, excludeEndpoints)
        }

        val hardExcluded = excludeEndpoints.cleanEndpointSet()
        val tempExcluded = endpointMemory.recentlyFailedEndpoints.cleanEndpointSet()
        val shuffledPrefixes = matchingPrefixes.shuffled(random)
        val prioritizedPorts = resilientLtePorts.shuffled(random) +
            ports.filter { it !in resilientLtePorts }.shuffled(random)

        fun pick(ignoreTemporaryFailures: Boolean): String? {
            val maxAttempts = maxOf(shuffledPrefixes.size * 6, 24)
            for (attempt in 0 until maxAttempts) {
                val prefix = shuffledPrefixes[attempt % shuffledPrefixes.size]
                val port = prioritizedPorts[(attempt + attempt / shuffledPrefixes.size) % prioritizedPorts.size]
                val candidate = formatEndpointForPrefix(prefix, port)
                if (candidate !in hardExcluded &&
                    (ignoreTemporaryFailures || candidate !in tempExcluded)
                ) {
                    return candidate
                }
            }
            return null
        }

        return pick(false) ?: pick(true) ?: generateEndpoint(settings, endpointMemory, excludeEndpoints)
    }

    /**
     * Picks a direct WARP endpoint prioritizing [resilientLtePorts] (`500`, `4500`, `1701`,
     * `2408`, etc.) before falling back to the full [ports] list. Returns `null` instead of
     * returning an excluded endpoint.
     */
    fun generateResilientEndpoint(
        settings: GeneratorSettings,
        endpointMemory: EndpointMemorySnapshot = EndpointMemorySnapshot(),
        excludeEndpoints: Set<String> = emptySet()
    ): String? {
        if (settings.server != ServerOption.DEFAULT || settings.customEndpoint.isNotBlank()) {
            return generateEndpoint(settings, endpointMemory, excludeEndpoints)
        }
        val hardExcluded = excludeEndpoints.cleanEndpointSet()
        val tempExcluded = endpointMemory.recentlyFailedEndpoints.cleanEndpointSet()
        val shuffledPrefixes = resilientLtePrefixes.shuffled(random) +
            prefixes.filter { it !in resilientLtePrefixes }.shuffled(random)
        val prioritizedPorts = resilientLtePorts.shuffled(random) +
            ports.filter { it !in resilientLtePorts }.shuffled(random)

        fun pick(ignoreTemporaryFailures: Boolean): String? {
            val maxAttempts = maxOf(shuffledPrefixes.size * 4, 32)
            for (attempt in 0 until maxAttempts) {
                val prefix = shuffledPrefixes[attempt % shuffledPrefixes.size]
                val port = prioritizedPorts[(attempt + attempt / shuffledPrefixes.size) % prioritizedPorts.size]
                val candidate = formatEndpointForPrefix(prefix, port)
                if (candidate !in hardExcluded &&
                    (ignoreTemporaryFailures || candidate !in tempExcluded)
                ) {
                    return candidate
                }
            }
            return null
        }

        return pick(false) ?: pick(true) ?: generateEndpoint(settings, endpointMemory, excludeEndpoints)
    }

    /**
     * Extracts [WarpCredentials] (`PrivateKey`, `Address`, `PublicKey`) from an existing
     * AmneziaWG/WireGuard `.conf` content so presets can be rebuilt locally without network calls.
     */
    fun extractWarpCredentials(configContent: String): WarpCredentials? {
        var section = ""
        var privKey = ""
        var peerPub = ""
        var addressRaw = ""

        for (rawLine in configContent.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase(Locale.US)
                continue
            }
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue
            val key = line.substring(0, eqIdx).trim().lowercase(Locale.US)
            val value = line.substring(eqIdx + 1).trim()
            when {
                section == "interface" && key == "privatekey" -> privKey = value
                section == "interface" && key == "address" -> addressRaw = value
                section == "peer" && key == "publickey" -> peerPub = value
            }
        }

        if (privKey.isBlank() || peerPub.isBlank() || addressRaw.isBlank()) return null

        val parts = addressRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val ipv4 = parts.firstOrNull { !it.contains(':') } ?: return null
        val ipv6 = parts.firstOrNull { it.contains(':') }.orEmpty()

        return WarpCredentials(
            privKey = privKey,
            peerPub = peerPub,
            clientIpv4 = ipv4,
            clientIpv6 = ipv6,
            source = WarpKeySource.LOCAL_CLOUDFLARE
        )
    }

    private fun endpointMatchesServer(endpoint: String, server: ServerOption): Boolean {
        val host = extractHost(endpoint)
        if (server != ServerOption.DEFAULT) {
            return server.host != null && host.equals(server.host, ignoreCase = true)
        }
        val nonDefaultHosts = ServerOption.entries.mapNotNull { it.host?.lowercase(Locale.US) }.toSet()
        if (host.lowercase(Locale.US) in nonDefaultHosts) return false
        return prefixes.any { prefix ->
            if (prefix.endsWith(".")) host.startsWith(prefix) else host.equals(prefix, ignoreCase = true)
        } || host.startsWith("162.159.")
    }

    private fun formatEndpointForPrefix(prefix: String, port: Int): String =
        if (!prefix.endsWith(".")) {
            "$prefix:$port"
        } else {
            val octet = random.nextInt(1, 11)
            "$prefix$octet:$port"
        }

    internal data class ParsedEndpoint(
        val formattedHost: String,
        val port: Int?
    )

    internal fun parseCustomEndpoint(raw: String): ParsedEndpoint {
        val s = raw.trim()
        if (s.isEmpty()) {
            throw IllegalArgumentException("Укажите корректный Endpoint")
        }
        if (s.any { it.isWhitespace() }) {
            throw IllegalArgumentException("Endpoint не должен содержать пробелы: $s")
        }
        if (s.startsWith("[")) {
            val closeIdx = s.indexOf(']')
            if (closeIdx <= 1) {
                throw IllegalArgumentException("Некорректный IPv6-адрес в Endpoint: $s")
            }
            val inner = s.substring(1, closeIdx)
            if (!inner.contains(':') || !isValidIpv6Literal(inner)) {
                throw IllegalArgumentException("Некорректный IPv6-адрес в Endpoint: $s")
            }
            val rest = s.substring(closeIdx + 1)
            return when {
                rest.isEmpty() -> ParsedEndpoint("[$inner]", null)
                rest.startsWith(":") -> {
                    val portStr = rest.substring(1)
                    val port = portStr.toIntOrNull()?.takeIf { it in 1..65535 }
                        ?: throw IllegalArgumentException("Некорректный порт в Endpoint (1–65535): $portStr")
                    ParsedEndpoint("[$inner]", port)
                }
                else -> throw IllegalArgumentException("Некорректный формат Endpoint: $s")
            }
        }
        if (s.contains(']')) {
            throw IllegalArgumentException("Некорректный формат Endpoint: $s")
        }
        val colonCount = s.count { it == ':' }
        return when {
            colonCount >= 2 -> {
                if (!isValidIpv6Literal(s)) {
                    throw IllegalArgumentException("Некорректный IPv6-адрес в Endpoint: $s")
                }
                ParsedEndpoint("[$s]", null)
            }
            colonCount == 1 -> {
                val host = s.substringBefore(':')
                val portStr = s.substringAfter(':')
                if (host.isBlank()) {
                    throw IllegalArgumentException("Не указан адрес в Endpoint: $s")
                }
                val port = portStr.toIntOrNull()?.takeIf { it in 1..65535 }
                    ?: throw IllegalArgumentException("Некорректный порт в Endpoint (1–65535): $portStr")
                ParsedEndpoint(host, port)
            }
            else -> ParsedEndpoint(s, null)
        }
    }

    private fun isValidIpv6Literal(value: String): Boolean =
        value.isNotEmpty() && value.all { ch ->
            ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' || ch == ':' || ch == '.'
        }

    private fun extractPort(endpoint: String?): Int? {
        val s = endpoint?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            s.startsWith("[") -> s.substringAfter("]:", "").toIntOrNull()
            s.count { it == ':' } == 1 -> s.substringAfter(':').toIntOrNull()
            else -> null
        }
    }

    private fun Set<String>.cleanEndpointSet(): Set<String> =
        mapNotNullTo(HashSet()) { raw ->
            raw.trim().takeIf { it.isNotEmpty() }
        }

    private fun extractHost(endpoint: String): String {
        val s = endpoint.trim()
        return when {
            s.startsWith("[") && s.contains("]:") -> s.substringBefore("]:") + "]"
            s.startsWith("[") && s.endsWith("]") -> s
            !s.startsWith("[") && s.count { it == ':' } >= 2 -> "[$s]"
            !s.startsWith("[") && s.contains(":") -> s.substringBeforeLast(":")
            else -> s
        }
    }

    internal fun generateRandomEndpoint(server: ServerOption): String {
        val port = ports.random(random)
        val host = server.host
        if (server == ServerOption.DEFAULT || host == null) {
            val prefix = prefixes.random(random)
            return formatEndpointForPrefix(prefix, port)
        }
        return "$host:$port"
    }

    private fun resolveMtu(mtu: String): String = mtu.trim().ifEmpty { "1280" }

    fun resolveEffectiveDns(settings: GeneratorSettings): String =
        resolveDns(settings.dns, settings.ipv6Enabled, settings.customDns)

    private fun resolveDns(dns: DnsOption, ipv6Enabled: Boolean, customDns: String = ""): String {
        if (dns == DnsOption.CUSTOM) {
            val sanitized = GeneratorSettings.sanitizeCustomDns(customDns, ipv6Enabled)
            if (!sanitized.isNullOrBlank()) return sanitized
            return resolveDns(DnsOption.CLOUDFLARE, ipv6Enabled)
        }
        return if (ipv6Enabled) {
            dns.servers
        } else {
            dns.servers.split(",").filter { !it.contains(":") }.joinToString(",")
        }
    }

    private fun resolveProtonAllowedIps(settings: GeneratorSettings, dnsServers: String): String {
        val tokens = resolveAllowedIps(settings)
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        // Keep configured DNS servers reachable through the tunnel even with split tunneling
        // ("Без LAN" or selected sites) enabled.
        dnsServers.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && (settings.ipv6Enabled || !it.contains(':')) }
            .forEach { server ->
                if (!isIpCoveredByCidrs(server, tokens)) {
                    val suffix = if (server.contains(':')) 128 else 32
                    tokens.add("$server/$suffix")
                }
            }
        return tokens.joinToString(", ")
    }

    private fun isIpCoveredByCidrs(ip: String, cidrs: List<String>): Boolean {
        val address = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return false
        val addressBytes = address.address
        for (cidr in cidrs) {
            val slashIdx = cidr.indexOf('/')
            if (slashIdx <= 0) continue
            val network = runCatching {
                InetAddress.getByName(cidr.substring(0, slashIdx))
            }.getOrNull() ?: continue
            val networkBytes = network.address
            if (networkBytes.size != addressBytes.size) continue
            val prefixLength = cidr.substring(slashIdx + 1).toIntOrNull() ?: continue
            if (prefixLength !in 0..(addressBytes.size * 8)) continue
            val fullBytes = prefixLength / 8
            val remainingBits = prefixLength % 8
            var matches = true
            for (i in 0 until fullBytes) {
                if (addressBytes[i] != networkBytes[i]) {
                    matches = false
                    break
                }
            }
            if (matches && remainingBits > 0) {
                val mask = (0xFF shl (8 - remainingBits)) and 0xFF
                matches = (addressBytes[fullBytes].toInt() and mask) ==
                    (networkBytes[fullBytes].toInt() and mask)
            }
            if (matches) return true
        }
        return false
    }

    private fun sanitizeConfigFilePart(raw: String): String =
        raw.trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '-', '.')
            .take(40)

    private fun protonServerNameToken(serverName: String, countryCode: String): String {
        val hashPart = serverName.substringAfter('#', "").trim()
        if (hashPart.isNotEmpty()) return sanitizeConfigFilePart(hashPart)
        val tokens = serverName
            .split(Regex("[-_\\s#]+"))
            .filter { it.isNotBlank() }
            .filterNot { token ->
                token.equals("FREE", ignoreCase = true) ||
                    token.equals("PROTON", ignoreCase = true) ||
                    token.equals(countryCode, ignoreCase = true)
            }
        val joined = tokens.joinToString("_")
        val fallback = joined.ifBlank { serverName }
        return sanitizeConfigFilePart(fallback)
    }

    private fun resolveAllowedIps(settings: GeneratorSettings): String {
        val raw = when {
            settings.excludeLan -> splitTunnelProvider.getExcludeLanCidrs()
            settings.selectedSites.isEmpty() -> if (settings.ipv6Enabled) "0.0.0.0/0, ::/0" else "0.0.0.0/0"
            else -> SplitTunnelSite.entries
                .filter { it in settings.selectedSites }
                .joinToString(", ") { splitTunnelProvider.getSiteCidrs(it) }
        }
        if (settings.ipv6Enabled) return raw
        return raw.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.contains(":") }
            .joinToString(", ")
            .ifEmpty { "0.0.0.0/0" }
    }

    private fun resolvePersistentKeepalive(enabled: Boolean, seconds: String): String {
        if (!enabled) return ""
        val trimmed = seconds.trim()
        if (trimmed.isEmpty()) return "\nPersistentKeepalive = 25"
        val valid = GeneratorSettings.sanitizeAwgRange(trimmed)
        return if (valid != null) "\nPersistentKeepalive = $valid" else ""
    }

    companion object {
        private val ENDPOINT_LINE_REGEX = Regex("(?im)^\\s*Endpoint\\s*=\\s*([^\\r\\n]*)")
        private val I1_LINE_REGEX = Regex("(?im)^\\s*I1\\s*=\\s*([^\\r\\n]*)")
        private val AWG3_URI_KEY_MAP = listOf(
            "headerprotectionkey" to "header_protection_key",
            "contentpaddingaddition" to "content_padding_addition",
            "rekeyaftertime" to "rekey_after_time",
            "rekeytimeout" to "rekey_timeout",
            "rejectaftertime" to "reject_after_time",
            "keepalivetimeout" to "keepalive_timeout",
            "maxhandshakeattempts" to "max_handshake_attempts",
            "randomtrailers" to "random_trailers",
            "disablecookies" to "disable_cookies"
        )

        private val BLOCKED_SNI_DOMAINS = setOf(
            "youtube.com",
            "chatgpt.com",
            "openai.com",
            "claude.ai",
            "claude.com",
            "grok.com",
            "vimeo.com",
            "hcaptcha.com",
            "deepseek.com",
            "4pda.to"
        )

        val priorityCloudflareDomains = listOf(
            "about.gitlab.com",
            "osu.ppy.sh",
            "code.blender.org",
            "cdnjs.cloudflare.com",
            "speed.cloudflare.com"
        )

        private val TOP_RU_SNI_DOMAINS = listOf(
            "dnevnik.ru",
            "ozon.ru",
            "yandex.ru",
            "vk.ru",
            "mail.ru",
            "gosuslugi.ru"
        )

        val neutralRuDomains = listOf(
            "dnevnik.ru",
            "ozon.ru",
            "yandex.ru",
            "vk.ru",
            "mail.ru",
            "gosuslugi.ru",
            "mos.ru",
            "rzd.ru",
            "kinopoisk.ru",
            "wildberries.ru",
            "avito.ru",
            "sberbank.ru",
            "dzen.ru",
            "akbars.ru",
            "ivi.ru",
            "edimdoma.ru",
            "is74.ru",
            "kopilkaurokov.ru",
            "naked-science.ru",
            "nplus1.ru",
            "obrazovaka.ru",
            "sdamgia.ru",
            "skyeng.ru",
            "uchi.ru",
            "videouroki.net",
            "babyblog.ru"
        )

        val wiresockDomains: List<String> = priorityCloudflareDomains + neutralRuDomains

        val ports = listOf(
            500, 854, 859, 864, 878, 880, 890, 891, 894, 903,
            908, 928, 934, 939, 942, 943, 945, 946, 955, 968,
            987, 988, 1002, 1010, 1014, 1018, 1070, 1074, 1180, 1387,
            1701, 1843, 2371, 2408, 2506, 3138, 3476, 3581, 3854, 4177,
            4198, 4233, 4500, 5279, 5956, 7103, 7152, 7156, 7281, 7559,
            8319, 8742, 8854, 8886
        )

        val resilientLtePorts = listOf(
            2408, 500, 4500, 1701, 854, 894, 7156, 859, 908, 1180
        )

        val resilientLtePrefixes = listOf(
            "188.114.96.",
            "188.114.97.",
            "188.114.98.",
            "188.114.99.",
            "162.159.192.",
            "162.159.193.",
            "162.159.195.",
            "162.159.204."
        )

        val prefixes = listOf(
            "162.159.192.",
            "162.159.193.",
            "162.159.195.",
            "162.159.204.",
            "engage.cloudflareclient.com",
            "8.39.125.125",
            "8.6.112.112",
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

        // Kept solely so rerollSni cleans up legacy static SIP I2 lines in older saved configs.
        private const val LEGACY_SIP_I2 =
            "I2 = <b 0x5349502f322e302031303020547279696e670d0a5669613a205349502f322e302f55445020706333332e61746c616e74612e636f6d3b6272616e63683d7a39684734624b3737366173646864730d0a546f3a20426f62203c7369703a626f624062696c6f78692e636f6d3e0d0a46726f6d3a20416c696365203c7369703a616c6963654061746c616e74612e636f6d3e3b7461673d313932383330313737340d0a43616c6c2d49443a20613834623463373665363637313040706333332e61746c616e74612e636f6d0d0a435365713a2033313431353920494e564954450d0a436f6e746163742d547970653a206170706c69636174696f6e2f7364700d0a436f6e74656e742d4c656e6774683a20300d0a0d0a>"

        private val secureRandom = SecureRandom()

        internal const val AWG_V4_I2_RAND_MIN = 16
        internal const val AWG_V4_I2_RAND_MAX = 48
        internal const val AWG_V4_I3_RAND_MIN = 32
        internal const val AWG_V4_I3_RAND_MAX = 96

        internal fun generateVariant4I2Line(random: SecureRandom = secureRandom): String {
            val len = AWG_V4_I2_RAND_MIN + random.nextInt(AWG_V4_I2_RAND_MAX - AWG_V4_I2_RAND_MIN + 1)
            return "I2 = <b 0xc00000000108><r $len>"
        }

        internal fun generateVariant4I3Line(random: SecureRandom = secureRandom): String {
            val len = AWG_V4_I3_RAND_MIN + random.nextInt(AWG_V4_I3_RAND_MAX - AWG_V4_I3_RAND_MIN + 1)
            return "I3 = <r $len>"
        }
    }
}

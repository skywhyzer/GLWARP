package com.glwarp.app.model

enum class CarrierHint(val id: String, val label: String) {
    UNKNOWN("other", "Мобильный оператор"),
    MTS("mts", "МТС / МГТС"),
    MEGAFON("megafon", "МегаФон / Yota"),
    BEELINE("beeline", "Билайн"),
    T2("t2", "T2 (Tele2)");

    companion object {
        fun fromId(id: String?): CarrierHint = entries.firstOrNull { it.id == id } ?: UNKNOWN
    }
}

data class NetworkIdentity(
    val bucket: NetworkBucket = NetworkBucket.OTHER,
    val profileKey: String = NetworkBucket.OTHER.id,
    val displayLabel: String = NetworkBucket.OTHER.label,
    val carrierHint: CarrierHint = CarrierHint.UNKNOWN
)

enum class TunerGoal(val id: String, val label: String, val description: String) {
    TELEGRAM_AND_WEB(
        id = "telegram_and_web",
        label = "Telegram и сайты",
        description = "Проверяет Handshake, 48 КБ поток, DNS и доступ к серверам Telegram"
    ),
    WEB_ONLY(
        id = "web_only",
        label = "Только интернет",
        description = "Проверяет Handshake, 48 КБ поток и выход в сеть без фильтрации по Telegram"
    );

    companion object {
        fun fromId(id: String?): TunerGoal = entries.firstOrNull { it.id == id } ?: TELEGRAM_AND_WEB
    }
}

enum class TunerMode(val id: String, val label: String, val description: String) {
    FAST(
        id = "fast",
        label = "Быстрый",
        description = "Останавливается на первом полностью рабочем рецепте"
    ),
    DEEP(
        id = "deep",
        label = "Глубокий",
        description = "Собирает до 3 рабочих связок и выбирает самую быструю по задержке"
    );

    companion object {
        fun fromId(id: String?): TunerMode = entries.firstOrNull { it.id == id } ?: FAST
    }
}

data class TunerRecipe(
    val id: String,
    val name: String,
    val shortNote: String,
    val variant: Int,
    val junkPreset: JunkPreset,
    val awg3Mode: Awg3Mode,
    val mtu: String,
    val ipv6Enabled: Boolean,
    val keepaliveEnabled: Boolean,
    val keepaliveSeconds: String,
    val server: ServerOption,
    val dns: DnsOption? = null,
    val preferredSubnets: List<String> = emptyList(),
    val pinnedEndpoint: String? = null,
    val pinnedSni: String? = null,
    val allowPortRetry: Boolean = false
) {
    /**
     * Converts this recipe to [GeneratorSettings], clearing custom endpoint/I1 overrides so
     * recipe parameters take effect cleanly while preserving split-tunneling and app preferences.
     */
    fun toGeneratorSettings(base: GeneratorSettings): GeneratorSettings {
        val resolvedDns = dns ?: base.dns
        val nextServer = if (resolvedDns.isBlocking) ServerOption.DEFAULT else server
        return base.copy(
            dns = resolvedDns,
            server = nextServer,
            mtu = mtu,
            ipv6Enabled = ipv6Enabled,
            keepaliveEnabled = keepaliveEnabled,
            keepaliveSeconds = keepaliveSeconds,
            customI1Enabled = false,
            customI1Domain = "",
            junkPreset = junkPreset,
            awg3Mode = awg3Mode,
            customEndpoint = "",
            quickConnectVariant = variant.coerceIn(1, 4)
        )
    }
}

data class SavedNetworkRecipe(
    val profileKey: String,
    val networkLabel: String,
    val recipeName: String,
    val variant: Int,
    val junkPresetId: String,
    val awg3ModeId: String,
    val mtu: String,
    val ipv6Enabled: Boolean,
    val keepaliveEnabled: Boolean,
    val keepaliveSeconds: String,
    val serverId: String,
    val dnsId: String,
    val endpoint: String,
    val sni: String?,
    val latencyMs: Long,
    val savedAtMillis: Long
) {
    fun toTunerRecipe(): TunerRecipe {
        val junk = JunkPreset.fromId(junkPresetId)
        val awg3 = Awg3Mode.fromId(awg3ModeId)
        val srv = ServerOption.fromId(serverId)
        val dns = DnsOption.fromId(dnsId)
        val normalizedVariant = variant.coerceIn(1, 4)
        return TunerRecipe(
            id = "saved_${profileKey}",
            name = "Сохранённый рецепт ($recipeName)",
            shortNote = "Ранее сработало для $networkLabel",
            variant = normalizedVariant,
            junkPreset = junk,
            awg3Mode = awg3,
            mtu = mtu,
            ipv6Enabled = ipv6Enabled,
            keepaliveEnabled = keepaliveEnabled,
            keepaliveSeconds = keepaliveSeconds,
            server = srv,
            dns = dns,
            pinnedEndpoint = endpoint.takeIf { it.isNotBlank() },
            pinnedSni = sni?.takeIf { it.isNotBlank() },
            allowPortRetry = true
        )
    }
}

enum class TunerStepStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    PARTIAL,
    FAILED,
    SKIPPED
}

data class TunerStepLog(
    val id: String,
    val title: String,
    val subtitle: String,
    val status: TunerStepStatus,
    val handshakeOk: Boolean? = null,
    val payload48kOk: Boolean? = null,
    val telegramOk: Boolean? = null,
    val latencyMs: Long? = null,
    val speedKbps: Int? = null,
    val detail: String = ""
)

enum class TunerPhase {
    IDLE,
    PREFLIGHT,
    RUNNING,
    COMPLETED,
    WHITELIST_BLOCKED,
    FAILED,
    CANCELLED
}

data class TunerWinner(
    val recipe: TunerRecipe,
    val config: GeneratedConfig,
    val endpoint: String,
    val sni: String?,
    val latencyMs: Long,
    val speedKbps: Int = 0,
    val exitColo: String? = null,
    val isCurrentProfile: Boolean = false,
    val appliedToDefaults: Boolean = false
)

data class TunerUiState(
    val phase: TunerPhase = TunerPhase.IDLE,
    val networkIdentity: NetworkIdentity = NetworkIdentity(),
    val selectedGoal: TunerGoal = TunerGoal.TELEGRAM_AND_WEB,
    val selectedMode: TunerMode = TunerMode.FAST,
    val allowLteRelays: Boolean = true,
    val savedRecipeForNetwork: SavedNetworkRecipe? = null,
    val currentStepIndex: Int = 0,
    val totalPlannedSteps: Int = 0,
    val statusMessage: String = "",
    val whitelistSuspected: Boolean = false,
    val steps: List<TunerStepLog> = emptyList(),
    val winner: TunerWinner? = null,
    val partialFallback: TunerWinner? = null,
    val workingCandidates: List<TunerWinner> = emptyList(),
    val currentProfileAlreadyWorking: Boolean = false,
    val errorMessage: String? = null
) {
    val isRunning: Boolean
        get() = phase == TunerPhase.PREFLIGHT || phase == TunerPhase.RUNNING
}

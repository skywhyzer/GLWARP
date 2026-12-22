package com.glwarp.app.model

enum class VpsAuthMethod(val label: String) {
    PASSWORD("Пароль"),
    SSH_KEY("SSH-ключ")
}

enum class VpsMaskOption(
    val id: String,
    val label: String,
    val description: String
) {
    QUIC(
        id = "quic",
        label = "QUIC (HTTP/3)",
        description = "Маскировка под трафик браузера (рекомендуется)"
    ),
    STUN(
        id = "stun",
        label = "STUN (звонки)",
        description = "Маскировка под WebRTC/голосовой трафик"
    ),
    DNS(
        id = "dns",
        label = "DNS (запросы)",
        description = "Маскировка под обычные DNS-запросы"
    ),
    NONE(
        id = "none",
        label = "Без замены",
        description = "Оставить стандартную маску сервера"
    )
}

data class VpsDeployRequest(
    val host: String,
    val sshPort: Int = 22,
    val username: String = "root",
    val authMethod: VpsAuthMethod = VpsAuthMethod.PASSWORD,
    val password: String = "",
    val privateKeyPem: String = "",
    val privateKeyPassphrase: String = "",
    val udpPort: Int? = 443,
    val maskOption: VpsMaskOption = VpsMaskOption.QUIC,
    val customSniDomain: String = "",
    val profileName: String = "",
    val enableAiProxy: Boolean = false,
    val aiProxyCountry: String = DEFAULT_AI_PROXY_COUNTRY
) {
    override fun toString(): String =
        "VpsDeployRequest(" +
            "host='$host', " +
            "sshPort=$sshPort, " +
            "username='$username', " +
            "authMethod=$authMethod, " +
            "password=<redacted>, " +
            "privateKeyPem=<redacted>, " +
            "privateKeyPassphrase=<redacted>, " +
            "udpPort=$udpPort, " +
            "maskOption=$maskOption, " +
            "customSniDomain='$customSniDomain', " +
            "profileName='$profileName', " +
            "enableAiProxy=$enableAiProxy, " +
            "aiProxyCountry='$aiProxyCountry'" +
            ")"
}

enum class VpsDeployPhase {
    IDLE,
    CONNECTING,
    UPLOADING_SCRIPT,
    INSTALLING,
    PARSING_CONFIG,
    SUCCESS,
    ERROR
}

data class VpsDeployUiState(
    val phase: VpsDeployPhase = VpsDeployPhase.IDLE,
    val currentStep: Int = 0,
    val totalSteps: Int = 7,
    val statusText: String = "",
    val logs: List<String> = emptyList(),
    val deployedConfig: GeneratedConfig? = null,
    val errorMessage: String? = null
) {
    val isRunning: Boolean
        get() = phase == VpsDeployPhase.CONNECTING ||
            phase == VpsDeployPhase.UPLOADING_SCRIPT ||
            phase == VpsDeployPhase.INSTALLING ||
            phase == VpsDeployPhase.PARSING_CONFIG
}

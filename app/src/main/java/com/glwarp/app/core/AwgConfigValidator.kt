package com.glwarp.app.core

import java.util.Locale

/**
 * Strict client-side validator for AmneziaWG/WireGuard configs before generation, import, or
 * applying a profile to the tunnel backend.
 *
 * Rules implemented (P0 Wave 1):
 * 1. `Jc + active I packets + 1 <= 128`.
 * 2. When `Jc > 0`: `Jmin >= 8` and `Jmin <= Jmax`.
 * 3. `Jmax + outer overhead < MTU` (28 bytes IPv4, 48 bytes IPv6).
 * 4. Every specified `I1..I5` packet length + outer overhead < MTU.
 * 5. `RejectAfterTime >= RekeyAfterTime` when both are set.
 * 6. For custom/imported AWG params: `S1 <= 1132`, `S2 <= 1188`, `S1 + 56 != S2`,
 *    `S2 != S4 + 4`.
 */
object AwgConfigValidator {

    data class Result(
        val valid: Boolean,
        val errors: List<String>
    ) {
        fun requireValid() {
            if (!valid) {
                throw IllegalArgumentException("Некорректный AWG-конфиг: ${errors.joinToString("; ")}")
            }
        }
    }

    private val TAG_REGEX = Regex("<([a-zA-Z]+)(?:\\s+([^>]+))?>")
    private val SPECIAL_JUNK_KEYS = listOf("i1", "i2", "i3", "i4", "i5")

    fun validate(configContent: String): Result {
        val errors = mutableListOf<String>()
        val interfaceParams = linkedMapOf<String, String>()
        val peerParams = linkedMapOf<String, String>()
        var section = ""

        for (rawLine in configContent.lineSequence()) {
            val line = rawLine.removePrefix("\uFEFF").trim()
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

        val mtu = interfaceParams["mtu"]?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_MTU
        val overhead = outerOverheadBytes(peerParams["endpoint"])
        val jc = interfaceParams["jc"]?.toIntOrNull() ?: 0
        val jmin = interfaceParams["jmin"]?.toIntOrNull() ?: 0
        val jmax = interfaceParams["jmax"]?.toIntOrNull() ?: 0

        val activeIPackets = SPECIAL_JUNK_KEYS.mapNotNull { key ->
            val value = interfaceParams[key]?.takeIf { it.isNotBlank() }
            value?.let { key.uppercase(Locale.US) to estimateSpecialJunkPacketLength(it) }
        }

        // 1) Jc + active I packets + 1 <= 128
        val packetBudget = jc + activeIPackets.size + 1
        if (packetBudget > MAX_JUNK_PACKET_BUDGET) {
            errors += "Jc ($jc) + активные I-пакеты (${activeIPackets.size}) + 1 = $packetBudget > " +
                "$MAX_JUNK_PACKET_BUDGET — уменьшите Jc до ${(MAX_JUNK_PACKET_BUDGET - activeIPackets.size - 1).coerceAtLeast(0)} или меньше"
        }

        // 2) Jmin >= 8 and Jmin <= Jmax when junk is enabled
        if (jc > 0) {
            if (jmin < MIN_JMIN) {
                errors += "Jmin ($jmin) должен быть ≥ $MIN_JMIN при Jc > 0"
            }
            if (jmin > jmax) {
                errors += "Jmin ($jmin) не может быть больше Jmax ($jmax)"
            }
        }

        // 3) Jmax + overhead < MTU
        if (jmax + overhead >= mtu) {
            errors += "Jmax ($jmax) + overhead ($overhead) ≥ MTU ($mtu) — уменьшите Jmax или увеличьте MTU"
        }

        // 4) Every I1..I5 packet + overhead < MTU
        for ((key, packetLength) in activeIPackets) {
            if (packetLength + overhead >= mtu) {
                errors += "Длина $key ($packetLength байт) + overhead ($overhead) ≥ MTU ($mtu) — " +
                    "уменьшите I-пакет или увеличьте MTU"
            }
        }

        // 5) RejectAfterTime >= RekeyAfterTime
        val rekeyAfter = parseAwgRange(interfaceParams["rekeyaftertime"])
        val rejectAfter = parseAwgRange(interfaceParams["rejectaftertime"])
        if (rekeyAfter != null && rejectAfter != null && rejectAfter.first < rekeyAfter.second) {
            errors += "RejectAfterTime (${interfaceParams["rejectaftertime"]}) должен быть ≥ " +
                "RekeyAfterTime (${interfaceParams["rekeyaftertime"]})"
        }

        // 6) Custom/imported S1..S4 constraints
        val s1 = interfaceParams["s1"]?.toIntOrNull()
        val s2 = interfaceParams["s2"]?.toIntOrNull()
        val s4 = interfaceParams["s4"]?.toIntOrNull()
        if (s1 != null && s1 > MAX_S1) {
            errors += "S1 ($s1) не может быть больше $MAX_S1"
        }
        if (s2 != null && s2 > MAX_S2) {
            errors += "S2 ($s2) не может быть больше $MAX_S2"
        }
        if (s1 != null && s2 != null && s1 + 56 == s2) {
            errors += "S1 + 56 не должно равняться S2 (S1=$s1, S2=$s2)"
        }
        if (s2 != null && s4 != null && s2 == s4 + 4) {
            errors += "S2 не должен равняться S4 + 4 (S2=$s2, S4=$s4)"
        }

        return Result(valid = errors.isEmpty(), errors = errors)
    }

    fun validateOrThrow(configContent: String): String {
        val result = validate(configContent)
        result.requireValid()
        return configContent
    }

    /**
     * Estimates the wire length of a single AmneziaWG special junk packet value such as
     * `<b 0x0102><r 5><rc 3><rd 4><t>`. Unknown tags are counted as zero bytes.
     */
    fun estimateSpecialJunkPacketLength(rawValue: String): Int {
        var total = 0
        for (match in TAG_REGEX.findAll(rawValue)) {
            val tag = match.groupValues[1].lowercase(Locale.US)
            val arg = match.groupValues[2].trim()
            total += when (tag) {
                "b" -> {
                    val hex = arg.removePrefix("0x").removePrefix("0X")
                    if (hex.isNotEmpty() && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                        (hex.length + 1) / 2
                    } else {
                        0
                    }
                }
                "r", "rc", "rd" -> arg.toIntOrNull()?.coerceAtLeast(0) ?: 0
                "t" -> 4
                "c" -> 1
                else -> 0
            }
        }
        return total
    }

    private fun parseAwgRange(raw: String?): Pair<Int, Int>? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        if (!clean.contains('-')) {
            val single = clean.toIntOrNull() ?: return null
            return single to single
        }
        val parts = clean.split('-')
        if (parts.size != 2) return null
        val min = parts[0].trim().toIntOrNull() ?: return null
        val max = parts[1].trim().toIntOrNull() ?: return null
        return min to max
    }

    private fun outerOverheadBytes(endpoint: String?): Int {
        val trimmed = endpoint?.trim().orEmpty()
        if (trimmed.isEmpty()) return IPV4_OVERHEAD_BYTES
        if (trimmed.startsWith("[")) return IPV6_OVERHEAD_BYTES
        if (trimmed.count { it == ':' } >= 2) return IPV6_OVERHEAD_BYTES
        val host = trimmed.substringBeforeLast(':')
        return if (host.contains(':')) IPV6_OVERHEAD_BYTES else IPV4_OVERHEAD_BYTES
    }

    const val DEFAULT_MTU = 1280
    const val IPV4_OVERHEAD_BYTES = 28
    const val IPV6_OVERHEAD_BYTES = 48
    const val MAX_JUNK_PACKET_BUDGET = 128
    const val MIN_JMIN = 8
    const val MAX_S1 = 1132
    const val MAX_S2 = 1188
}

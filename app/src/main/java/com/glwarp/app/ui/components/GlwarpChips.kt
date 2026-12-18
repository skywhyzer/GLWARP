package com.glwarp.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.ConfigHealthState
import com.glwarp.app.model.ConfigHealthStatus
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset

/**
 * Single chip/badge system for the whole app: same 10 dp radius, 10x5 dp padding and
 * labelMedium typography so status badges, metadata chips and profile tags align predictably.
 */
@Composable
fun CompactInfoChip(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null
) {
    val chipContent: @Composable () -> Unit = {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(10.dp),
            color = containerColor
        ) {
            chipContent()
        }
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(10.dp),
            color = containerColor
        ) {
            chipContent()
        }
    }
}

internal fun configHealthBadgeText(state: ConfigHealthState, latencyMs: Long? = null): String =
    when (state) {
        ConfigHealthState.WORKING -> {
            val latency = latencyMs?.takeIf { it > 0L }?.let { " • $it мс" }.orEmpty()
            "Работает$latency"
        }
        ConfigHealthState.PARTIAL -> "Нет ТГ"
        ConfigHealthState.FAILED -> "Не отвечает"
        ConfigHealthState.CHECKING -> "Проверка…"
        ConfigHealthState.UNKNOWN -> "Не проверен"
    }

@Composable
fun ConfigHealthBadge(
    status: ConfigHealthStatus?,
    modifier: Modifier = Modifier
) {
    val state = status?.state ?: ConfigHealthState.UNKNOWN
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val workingColor = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val partialColor = if (isDark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
    val failedColor = MaterialTheme.colorScheme.error

    val containerColor = when (state) {
        ConfigHealthState.WORKING -> workingColor.copy(alpha = 0.16f)
        ConfigHealthState.PARTIAL -> partialColor.copy(alpha = 0.18f)
        ConfigHealthState.FAILED -> failedColor.copy(alpha = 0.14f)
        ConfigHealthState.CHECKING -> MaterialTheme.colorScheme.primaryContainer
        ConfigHealthState.UNKNOWN -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (state) {
        ConfigHealthState.WORKING -> workingColor
        ConfigHealthState.PARTIAL -> partialColor
        ConfigHealthState.FAILED -> failedColor
        ConfigHealthState.CHECKING -> MaterialTheme.colorScheme.onPrimaryContainer
        ConfigHealthState.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    CompactInfoChip(
        text = configHealthBadgeText(state, status?.latencyMs),
        modifier = modifier,
        containerColor = containerColor,
        contentColor = contentColor
    )
}

@Composable
fun ConfigHealthCountryChip(status: ConfigHealthStatus?) {
    val countryCode = status?.countryCode
    if (!countryCode.isNullOrBlank()) {
        CompactInfoChip(
            text = DiagnosticsEngine.formatExitBadge(countryCode, status?.colo),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    }
}

internal fun junkPresetShortLabel(preset: JunkPreset): String = when (preset) {
    JunkPreset.NONE -> "Без мусора"
    JunkPreset.CUSTOM -> "Свой"
    else -> preset.label.substringBefore(" (")
}

internal fun splitTunnelShortLabel(settings: GeneratorSettings): String =
    when (settings.appSplitMode) {
        AppSplitMode.ALL -> "Все"
        AppSplitMode.EXCLUDE -> "Искл. ${settings.splitAppPackages.size}"
        AppSplitMode.INCLUDE -> "Только ${settings.splitAppPackages.size}"
    }

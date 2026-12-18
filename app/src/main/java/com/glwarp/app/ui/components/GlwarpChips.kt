package com.glwarp.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.glwarp.app.core.DiagnosticsEngine
import com.glwarp.app.model.AppSplitMode
import com.glwarp.app.model.ConfigHealthState
import com.glwarp.app.model.ConfigHealthStatus
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.JunkPreset
import com.glwarp.app.ui.theme.GlwarpTokens

/**
 * Single chip/badge system for the whole app: a fixed 28 dp minimum height, 10 dp radius,
 * 10 dp horizontal padding and labelMedium typography. Clickable and static chips share the
 * exact same geometry (no hidden Material minimum touch-target inflation), so status badges,
 * metadata chips and profile tags align predictably on device.
 */
@Composable
fun CompactInfoChip(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(GlwarpTokens.ChipRadius)
    val interactionModifier = if (onClick != null) {
        Modifier
            .clip(shape)
            .clickable(onClick = onClick)
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .heightIn(min = GlwarpTokens.ChipHeight)
            .clip(shape)
            .background(containerColor, shape)
            .then(interactionModifier)
            .padding(horizontal = GlwarpTokens.ChipHorizontalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal fun configHealthBadgeText(state: ConfigHealthState, latencyMs: Long? = null): String =
    when (state) {
        ConfigHealthState.WORKING -> {
            val latency = latencyMs?.takeIf { it > 0L }?.let { " • $it мс" }.orEmpty()
            "Работает$latency"
        }
        ConfigHealthState.PARTIAL -> "Нет ТГ"
        ConfigHealthState.NO_TRAFFIC -> "Нет трафика"
        ConfigHealthState.FAILED -> "Не отвечает"
        ConfigHealthState.CONNECTING -> "Подключение…"
        ConfigHealthState.RECOVERING -> "Подбор канала…"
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
        ConfigHealthState.NO_TRAFFIC,
        ConfigHealthState.FAILED -> failedColor.copy(alpha = 0.14f)
        ConfigHealthState.CONNECTING,
        ConfigHealthState.CHECKING,
        ConfigHealthState.RECOVERING -> MaterialTheme.colorScheme.primaryContainer
        ConfigHealthState.UNKNOWN -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (state) {
        ConfigHealthState.WORKING -> workingColor
        ConfigHealthState.PARTIAL -> partialColor
        ConfigHealthState.NO_TRAFFIC,
        ConfigHealthState.FAILED -> failedColor
        ConfigHealthState.CONNECTING,
        ConfigHealthState.CHECKING,
        ConfigHealthState.RECOVERING -> MaterialTheme.colorScheme.onPrimaryContainer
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

package com.glwarp.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.core.SettingsTunerEngine
import com.glwarp.app.model.Awg3Mode
import com.glwarp.app.model.NetworkBucket
import com.glwarp.app.model.SavedNetworkRecipe
import com.glwarp.app.model.ServerOption
import com.glwarp.app.model.TunerGoal
import com.glwarp.app.model.TunerMode
import com.glwarp.app.model.TunerPhase
import com.glwarp.app.model.TunerStepLog
import com.glwarp.app.model.TunerStepStatus
import com.glwarp.app.model.TunerUiState
import com.glwarp.app.model.TunerWinner
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic

@Composable
fun SettingsTunerScreen(
    state: TunerUiState,
    onRefreshNetwork: () -> Unit,
    onGoalSelected: (TunerGoal) -> Unit,
    onModeSelected: (TunerMode) -> Unit,
    onAllowLteRelaysChanged: (Boolean) -> Unit = {},
    onStartTuning: (ignoreWhitelist: Boolean) -> Unit,
    onSearchFasterDeep: () -> Unit = {},
    onSelectCandidate: (TunerWinner) -> Unit = {},
    onCancelTuning: () -> Unit,
    onApplyToDefaults: () -> Unit,
    onConnectSavedRecipe: () -> Unit,
    onGoToConnect: () -> Unit,
    onShowHelp: (HelpTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) {
        onRefreshNetwork()
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val okGreen = if (isDark) Color(0xFF5CE08E) else Color(0xFF1E7E45)
    val warnAmber = if (isDark) Color(0xFFFFB74D) else Color(0xFFB26A00)
    val errorRed = MaterialTheme.colorScheme.error

    val activeResult = state.winner ?: state.partialFallback

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "network_card") {
            TunerNetworkCard(
                state = state,
                onRefreshNetwork = onRefreshNetwork,
                onShowHelp = { onShowHelp(GlwarpHelpTopics.settingsTunerOverview) }
            )
        }

        if (state.savedRecipeForNetwork != null && !state.isRunning && activeResult == null) {
            item(key = "saved_recipe_card") {
                SavedRecipeCard(
                    saved = state.savedRecipeForNetwork,
                    okGreen = okGreen,
                    onConnectSavedRecipe = onConnectSavedRecipe
                )
            }
        }

        item(key = "options_card") {
            TunerOptionsCard(
                selectedGoal = state.selectedGoal,
                selectedMode = state.selectedMode,
                allowLteRelays = state.allowLteRelays,
                enabled = !state.isRunning,
                onGoalSelected = onGoalSelected,
                onModeSelected = onModeSelected,
                onAllowLteRelaysChanged = onAllowLteRelaysChanged
            )
        }

        item(key = "action_card") {
            TunerActionCard(
                state = state,
                onStart = { onStartTuning(false) },
                onCancel = onCancelTuning
            )
        }

        if (state.phase == TunerPhase.WHITELIST_BLOCKED) {
            item(key = "whitelist_card") {
                WhitelistBlockedCard(
                    detail = state.errorMessage.orEmpty(),
                    warnAmber = warnAmber,
                    onForceStart = { onStartTuning(true) }
                )
            }
        }

        if (state.phase == TunerPhase.FAILED && !state.errorMessage.isNullOrBlank()) {
            item(key = "failed_card") {
                TunerFailureCard(
                    message = state.errorMessage,
                    errorRed = errorRed
                )
            }
        }

        if (activeResult != null) {
            item(key = "result_card") {
                TunerResultCard(
                    winner = activeResult,
                    isPartial = state.winner == null,
                    hasMultipleCandidates = state.workingCandidates.size > 1,
                    okGreen = okGreen,
                    warnAmber = warnAmber,
                    onApplyToDefaults = onApplyToDefaults,
                    onSearchFasterDeep = onSearchFasterDeep,
                    onGoToConnect = onGoToConnect
                )
            }
        }

        if (state.workingCandidates.size > 1 && !state.isRunning) {
            item(key = "candidates_card") {
                TunerCandidatesComparisonCard(
                    candidates = state.workingCandidates,
                    activeConfigId = state.winner?.config?.id,
                    okGreen = okGreen,
                    onSelectCandidate = onSelectCandidate
                )
            }
        }

        if (state.steps.isNotEmpty()) {
            item(key = "log_header") {
                Text(
                    text = "Ход подбора",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                )
            }

            items(
                items = state.steps,
                key = { it.id }
            ) { step ->
                TunerStepCard(
                    step = step,
                    okGreen = okGreen,
                    warnAmber = warnAmber,
                    errorRed = errorRed
                )
            }
        }
    }
}

@Composable
private fun TunerNetworkCard(
    state: TunerUiState,
    onRefreshNetwork: () -> Unit,
    onShowHelp: () -> Unit
) {
    val icon = when (state.networkIdentity.bucket) {
        NetworkBucket.WIFI -> Icons.Rounded.Wifi
        NetworkBucket.MOBILE -> Icons.Rounded.CellTower
        NetworkBucket.OTHER -> Icons.Rounded.Public
    }
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp).size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Текущая сеть",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = state.networkIdentity.displayLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRefreshNetwork,
                    enabled = !state.isRunning
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Обновить сеть"
                    )
                }
                HelpIconButton(onClick = onShowHelp)
            }
            Text(
                text = "Сначала проверяет текущий профиль, затем подбирает прямой WARP (с полным MTU 1280, подсетями 8.x.x.x и фильтром 128 КБ + Telegram) и только при блокировке использует резервные релеи.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SavedRecipeCard(
    saved: SavedNetworkRecipe,
    okGreen: Color,
    onConnectSavedRecipe: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = okGreen.copy(alpha = 0.08f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = okGreen,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Найден сохранённый рецепт для этой сети",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            val meta = buildString {
                append(saved.recipeName)
                append(" • ")
                append(saved.endpoint)
                if (!saved.sni.isNullOrBlank()) {
                    append(" • SNI ")
                    append(saved.sni)
                }
                if (saved.latencyMs > 0L) {
                    append(" • ")
                    append(saved.latencyMs)
                    append(" мс")
                }
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(
                onClick = onConnectSavedRecipe,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Подключить по рецепту")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TunerOptionsCard(
    selectedGoal: TunerGoal,
    selectedMode: TunerMode,
    allowLteRelays: Boolean,
    enabled: Boolean,
    onGoalSelected: (TunerGoal) -> Unit,
    onModeSelected: (TunerMode) -> Unit,
    onAllowLteRelaysChanged: (Boolean) -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Цель проверки",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TunerGoal.entries.forEach { goal ->
                    FilterChip(
                        selected = selectedGoal == goal,
                        onClick = { onGoalSelected(goal) },
                        enabled = enabled,
                        label = { Text(goal.label) },
                        leadingIcon = if (selectedGoal == goal) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null
                    )
                }
            }
            Text(
                text = selectedGoal.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Text(
                text = "Режим подбора",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TunerMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { onModeSelected(mode) },
                        enabled = enabled,
                        label = { Text(mode.label) },
                        leadingIcon = if (selectedMode == mode) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null
                    )
                }
            }
            Text(
                text = selectedMode.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Разрешить LTE-релеи (llimonix)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Использовать как резерв, если прямой Cloudflare WARP полностью заблокирован оператором",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = allowLteRelays,
                    onCheckedChange = onAllowLteRelaysChanged,
                    enabled = enabled
                )
            }
        }
    }
}

@Composable
private fun TunerActionCard(
    state: TunerUiState,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (state.isRunning) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.isRunning) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (state.totalPlannedSteps > 0) {
                            "Подбор (${state.currentStepIndex}/${state.totalPlannedSteps})"
                        } else {
                            "Подготовка подбора…"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedButton(
                        onClick = onCancel,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Остановить")
                    }
                }
                if (state.totalPlannedSteps > 0 && state.phase == TunerPhase.RUNNING) {
                    LinearProgressIndicator(
                        progress = {
                            (state.currentStepIndex.toFloat() / state.totalPlannedSteps.toFloat())
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (state.statusMessage.isNotBlank()) {
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Button(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 13.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.steps.isEmpty()) "Запустить подбор" else "Запустить снова",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun WhitelistBlockedCard(
    detail: String,
    warnAmber: Color,
    onForceStart: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = warnAmber.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, warnAmber.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = warnAmber,
                    modifier = Modifier.padding(top = 1.dp).size(20.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Возможен режим белых списков (БС)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = detail.ifBlank {
                            "При активной сети 1.1.1.1:443 и 8.8.8.8:443 не отвечают. Обычный WARP/AWG не работает, пока оператор не отключит БС."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(
                onClick = onForceStart,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Всё равно попробовать подбор")
            }
        }
    }
}

@Composable
private fun TunerFailureCard(
    message: String,
    errorRed: Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = errorRed.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, errorRed.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = errorRed,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TunerResultCard(
    winner: TunerWinner,
    isPartial: Boolean,
    hasMultipleCandidates: Boolean,
    okGreen: Color,
    warnAmber: Color,
    onApplyToDefaults: () -> Unit,
    onSearchFasterDeep: () -> Unit,
    onGoToConnect: () -> Unit
) {
    val accent = if (isPartial) warnAmber else okGreen
    val recipe = winner.recipe
    val awgLabel = when (recipe.awg3Mode) {
        Awg3Mode.OFF -> "AWG 2.0"
        Awg3Mode.STANDARD -> "AWG 3.1"
        Awg3Mode.ENHANCED -> "AWG 3.1 усил."
        Awg3Mode.CUSTOM -> "AWG 3.1 свой"
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = accent.copy(alpha = 0.1f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isPartial) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            isPartial -> "Интернет работает (без Telegram)"
                            winner.isCurrentProfile && !hasMultipleCandidates ->
                                "Текущий профиль уже работает"
                            winner.isCurrentProfile ->
                                "Текущий профиль остался лучшим"
                            else -> "Подобрана рабочая связка"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = recipe.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TunerParamChip(
                    if (recipe.server == ServerOption.DEFAULT) "Прямой WARP" else recipe.server.label
                )
                TunerParamChip("Вариант ${recipe.variant}")
                TunerParamChip(recipe.junkPreset.label)
                TunerParamChip(awgLabel)
                TunerParamChip("MTU ${recipe.mtu.ifBlank { "1280" }}")
                TunerParamChip(if (recipe.ipv6Enabled) "IPv4+IPv6" else "IPv4-only")
                if (winner.endpoint.isNotBlank()) {
                    TunerParamChip(winner.endpoint)
                }
                if (!winner.sni.isNullOrBlank()) {
                    TunerParamChip("SNI: ${winner.sni}")
                }
                if (winner.latencyMs > 0L) {
                    TunerParamChip("${winner.latencyMs} мс")
                }
                if (winner.speedKbps > 0) {
                    TunerParamChip(SettingsTunerEngine.formatSpeed(winner.speedKbps))
                }
                if (!winner.exitColo.isNullOrBlank()) {
                    TunerParamChip("узел ${winner.exitColo}")
                }
            }

            if (winner.isCurrentProfile) {
                if (!hasMultipleCandidates) {
                    Button(
                        onClick = onSearchFasterDeep,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Найти вариант быстрее (Глубокий подбор)")
                    }
                }
            } else {
                Button(
                    onClick = onApplyToDefaults,
                    enabled = !winner.appliedToDefaults,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = if (winner.appliedToDefaults) Icons.Rounded.Check else Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (winner.appliedToDefaults) {
                            "Применено в настройки по умолчанию"
                        } else {
                            "Применить как настройки по умолчанию"
                        }
                    )
                }
            }

            OutlinedButton(
                onClick = onGoToConnect,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("На главный экран (VPN подключён)")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TunerCandidatesComparisonCard(
    candidates: List<TunerWinner>,
    activeConfigId: String?,
    okGreen: Color,
    onSelectCandidate: (TunerWinner) -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Сравнение рабочих вариантов (${candidates.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            candidates.forEachIndexed { index, candidate ->
                val isSelected = candidate.config.id == activeConfigId
                val isRelay = candidate.recipe.server != ServerOption.DEFAULT
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) {
                        okGreen.copy(alpha = 0.1f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = if (isSelected) BorderStroke(1.dp, okGreen.copy(alpha = 0.4f)) else null
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (index == 0) {
                                    "#1 Лучший • ${candidate.recipe.name}"
                                } else {
                                    "#${index + 1} • ${candidate.recipe.name}"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TunerParamChip(if (isRelay) "LTE-релей" else "Прямой WARP")
                            TunerParamChip("MTU ${candidate.recipe.mtu.ifBlank { "1280" }}")
                            if (candidate.latencyMs > 0L) {
                                TunerParamChip("${candidate.latencyMs} мс")
                            }
                            if (candidate.speedKbps > 0) {
                                TunerParamChip(SettingsTunerEngine.formatSpeed(candidate.speedKbps))
                            }
                        }

                        if (isSelected) {
                            Text(
                                text = "Активен сейчас ✓",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = okGreen
                            )
                        } else {
                            FilledTonalButton(
                                onClick = { onSelectCandidate(candidate) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                Text("Выбрать этот вариант")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TunerParamChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TunerStepCard(
    step: TunerStepLog,
    okGreen: Color,
    warnAmber: Color,
    errorRed: Color
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (step.status) {
                TunerStepStatus.SUCCESS -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Успешно",
                    tint = okGreen,
                    modifier = Modifier.padding(top = 2.dp).size(20.dp)
                )
                TunerStepStatus.PARTIAL -> Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = "Частично",
                    tint = warnAmber,
                    modifier = Modifier.padding(top = 2.dp).size(20.dp)
                )
                TunerStepStatus.FAILED -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Не удалось",
                    tint = errorRed,
                    modifier = Modifier.padding(top = 2.dp).size(20.dp)
                )
                TunerStepStatus.RUNNING -> CircularProgressIndicator(
                    modifier = Modifier.padding(top = 2.dp).size(18.dp),
                    strokeWidth = 2.5.dp
                )
                TunerStepStatus.PENDING,
                TunerStepStatus.SKIPPED -> Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "Ожидание",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp).size(20.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = step.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = step.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val hasMetrics = step.handshakeOk != null ||
                    step.payload48kOk != null ||
                    step.telegramOk != null ||
                    step.latencyMs != null ||
                    step.speedKbps != null
                if (hasMetrics) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        step.handshakeOk?.let { ok ->
                            StepMetricBadge("HS", ok, okGreen, errorRed)
                        }
                        step.payload48kOk?.let { ok ->
                            StepMetricBadge("Поток", ok, okGreen, warnAmber)
                        }
                        step.telegramOk?.let { ok ->
                            StepMetricBadge("TG", ok, okGreen, warnAmber)
                        }
                        step.latencyMs?.let { ms ->
                            TunerParamChip("$ms мс")
                        }
                        step.speedKbps?.let { kbps ->
                            TunerParamChip(SettingsTunerEngine.formatSpeed(kbps))
                        }
                    }
                }

                if (step.detail.isNotBlank()) {
                    Text(
                        text = step.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StepMetricBadge(
    label: String,
    ok: Boolean,
    okColor: Color,
    failColor: Color
) {
    val color = if (ok) okColor else failColor
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Text(
            text = if (ok) "$label ✓" else "$label ✕",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

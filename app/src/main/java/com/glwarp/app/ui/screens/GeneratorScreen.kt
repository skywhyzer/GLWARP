package com.glwarp.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.glwarp.app.model.GeneratorSettings
import com.glwarp.app.model.GeneratorTarget
import com.glwarp.app.model.SettingsSection
import com.glwarp.app.model.WarpKeySource
import com.glwarp.app.ui.components.GlwarpHelpTopics
import com.glwarp.app.ui.components.HelpIconButton
import com.glwarp.app.ui.components.HelpTopic

@Composable
fun GeneratorScreen(
    settings: GeneratorSettings,
    loadingTarget: GeneratorTarget?,
    generationStatusText: String = "",
    hasCachedKeys: Boolean,
    cachedKeySource: WarpKeySource? = null,
    onGenerateClick: (GeneratorTarget) -> Unit,
    onRefreshKeys: () -> Unit,
    onOpenSettingsFor: (SettingsSection) -> Unit,
    onShowHelp: (HelpTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val isBusy = loadingTarget != null

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "profile_summary") {
            ProfileSummaryCard(
                settings = settings,
                onClick = { onOpenSettingsFor(SettingsSection.AWG) }
            )
        }

        item(key = "card_awg") {
            GeneratorCard(
                icon = Icons.Rounded.Shield,
                title = "AmneziaWG",
                badge = if (settings.isAwg3Enabled) "AWG 3.1" else "AWG 2.0",
                onHelpClick = { onShowHelp(GlwarpHelpTopics.generatorOverview) },
                onSettingsClick = { onOpenSettingsFor(SettingsSection.AWG) }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnimatedVisibility(visible = loadingTarget != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Создание: ${loadingTarget?.displayTitle.orEmpty()}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)
                                )
                                Text(
                                    text = generationStatusText.ifBlank { "Подготовка конфигурации…" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                                )
                            }
                        }
                    }

                    GeneratorActionButton(
                        title = "2 вариант · QUIC",
                        recommendedBadge = "Рекомендуется",
                        subtitle = "Маскируется под обычный HTTPS/QUIC-трафик — лучше всего проходит современные блокировки.",
                        isLoading = loadingTarget == GeneratorTarget.AWG_V2,
                        enabled = !isBusy,
                        isPrimary = true,
                        onClick = { onGenerateClick(GeneratorTarget.AWG_V2) }
                    )
                    GeneratorActionButton(
                        title = "1 вариант · Статическая маска",
                        recommendedBadge = null,
                        subtitle = "Классический стабильный пресет — подойдёт, если QUIC не сработал.",
                        isLoading = loadingTarget == GeneratorTarget.AWG_V1,
                        enabled = !isBusy,
                        isPrimary = false,
                        onClick = { onGenerateClick(GeneratorTarget.AWG_V1) }
                    )
                    GeneratorActionButton(
                        title = "3 вариант · SIP маска",
                        recommendedBadge = null,
                        subtitle = "Маскировка под VoIP/SIP-пакеты — запасной вариант для жёстких провайдеров.",
                        isLoading = loadingTarget == GeneratorTarget.AWG_V3,
                        enabled = !isBusy,
                        isPrimary = false,
                        onClick = { onGenerateClick(GeneratorTarget.AWG_V3) }
                    )
                    GeneratorActionButton(
                        title = "4 вариант · Комби (I1–I3)",
                        recommendedBadge = "I1–I3",
                        subtitle = "Комбинированная обфускация: короткий QUIC-пакет (I1), фрагмент заголовка (I2) и энтропия <r 53> (I3) для жёсткого DPI.",
                        isLoading = loadingTarget == GeneratorTarget.AWG_V4,
                        enabled = !isBusy,
                        isPrimary = false,
                        onClick = { onGenerateClick(GeneratorTarget.AWG_V4) }
                    )
                }
            }
        }

        item(key = "warp_keys") {
            WarpKeysCard(
                hasCachedKeys = hasCachedKeys,
                cachedKeySource = cachedKeySource,
                enabled = !isBusy,
                onRefreshKeys = onRefreshKeys,
                onHelpClick = { onShowHelp(GlwarpHelpTopics.warpKeys) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileSummaryCard(
    settings: GeneratorSettings,
    onClick: () -> Unit
) {
    val serverText = if (settings.dns.isBlocking) {
        "Сервер: Стандартный (блокирующий DNS)"
    } else {
        "Сервер: ${settings.server.label}"
    }
    val splitText = when {
        settings.dns.isBlocking -> "Сайты: недоступно (DNS)"
        settings.selectedSites.isNotEmpty() -> "Сайты: ${settings.selectedSites.size}"
        settings.excludeLan -> "Без LAN"
        else -> "Весь трафик"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Текущие параметры профиля",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Изменить параметры профиля",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryChip(text = "Протокол: ${settings.awg3Mode.label}")
                SummaryChip(text = serverText)
                SummaryChip(text = "DNS: ${settings.dns.label}")
                SummaryChip(text = "Мусор: ${settings.junkPreset.label}")
                SummaryChip(text = if (settings.ipv6Enabled) "IPv6 вкл." else "IPv6 выкл.")
                SummaryChip(text = splitText)
            }
        }
    }
}

@Composable
private fun SummaryChip(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(10.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun GeneratorCard(
    icon: ImageVector,
    title: String,
    badge: String,
    onHelpClick: () -> Unit,
    onSettingsClick: () -> Unit,
    content: @Composable () -> Unit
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(8.dp)
                                .size(24.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    HelpIconButton(
                        onClick = onHelpClick,
                        contentDescription = "Справка о вариантах маскировки"
                    )
                    IconButton(onClick = onSettingsClick) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Настройки $title",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            content()
        }
    }
}

@Composable
private fun GeneratorActionButton(
    title: String,
    recommendedBadge: String?,
    subtitle: String,
    isLoading: Boolean,
    enabled: Boolean,
    isPrimary: Boolean,
    onClick: () -> Unit
) {
    val contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    val loadingColors = ButtonDefaults.buttonColors(
        disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
        disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
    if (isPrimary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            colors = if (isLoading) loadingColors else ButtonDefaults.buttonColors(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = contentPadding
        ) {
            ButtonInnerContent(
                title = title,
                recommendedBadge = recommendedBadge,
                subtitle = subtitle,
                isLoading = isLoading,
                badgeContainerColor = when {
                    enabled -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f)
                    isLoading -> MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                    else -> LocalContentColor.current.copy(alpha = 0.12f)
                },
                badgeContentColor = when {
                    enabled -> MaterialTheme.colorScheme.onPrimary
                    isLoading -> MaterialTheme.colorScheme.onSurface
                    else -> LocalContentColor.current.copy(alpha = 0.82f)
                }
            )
        }
    } else {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            colors = if (isLoading) loadingColors else ButtonDefaults.filledTonalButtonColors(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = contentPadding
        ) {
            ButtonInnerContent(
                title = title,
                recommendedBadge = recommendedBadge,
                subtitle = subtitle,
                isLoading = isLoading,
                badgeContainerColor = when {
                    enabled -> MaterialTheme.colorScheme.primaryContainer
                    isLoading -> MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                    else -> LocalContentColor.current.copy(alpha = 0.12f)
                },
                badgeContentColor = when {
                    enabled -> MaterialTheme.colorScheme.onPrimaryContainer
                    isLoading -> MaterialTheme.colorScheme.onSurface
                    else -> LocalContentColor.current.copy(alpha = 0.82f)
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonInnerContent(
    title: String,
    recommendedBadge: String?,
    subtitle: String,
    isLoading: Boolean,
    badgeContainerColor: Color,
    badgeContentColor: Color
) {
    val contentColor = LocalContentColor.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                if (!recommendedBadge.isNullOrBlank()) {
                    Surface(
                        color = badgeContainerColor,
                        contentColor = badgeContentColor,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text(
                            text = recommendedBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.82f)
            )
        }
        if (isLoading) {
            Spacer(modifier = Modifier.width(12.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.5.dp,
                color = contentColor
            )
        }
    }
}

@Composable
private fun WarpKeysCard(
    hasCachedKeys: Boolean,
    cachedKeySource: WarpKeySource? = null,
    enabled: Boolean,
    onRefreshKeys: () -> Unit,
    onHelpClick: () -> Unit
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = if (hasCachedKeys) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Ключи WARP",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (hasCachedKeys) {
                                when (cachedKeySource) {
                                    WarpKeySource.LOCAL_CLOUDFLARE -> "Ключи созданы локально • в кэше"
                                    WarpKeySource.MIRROR -> "Ключи через зеркало • в кэше"
                                    null -> "Регистрация Cloudflare в кэше"
                                }
                            } else {
                                "Ключи ещё не сохранены"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HelpIconButton(
                    onClick = onHelpClick,
                    contentDescription = "Справка о ключах WARP"
                )
            }

            Text(
                text = "Приложение создаёт ключи локально на устройстве (с резервным переключением на зеркала) и кэширует регистрацию Cloudflare, чтобы новые профили создавались мгновенно. Обновите ключи, если хотите получить новую пару ключей и внутренний адрес.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = onRefreshKeys,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Обновить ключи WARP")
            }
        }
    }
}

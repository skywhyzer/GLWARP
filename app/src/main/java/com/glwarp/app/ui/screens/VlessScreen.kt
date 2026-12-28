package com.glwarp.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.model.GeneratedConfig
import com.glwarp.app.model.VlessCascadeMode
import com.glwarp.app.model.VlessNode
import com.glwarp.app.model.VlessSubscription
import com.glwarp.app.model.VlessUiState
import com.glwarp.app.model.VpnConnectionState
import com.glwarp.app.model.VpnStatus
import com.glwarp.app.model.displayTitle
import com.glwarp.app.model.extractEndpoint
import com.glwarp.app.model.formatAddedDateTime
import com.glwarp.app.ui.components.GlwarpGroupedCard
import com.glwarp.app.ui.components.GlwarpInsetDivider
import com.glwarp.app.ui.components.GlwarpListRow
import com.glwarp.app.ui.components.GlwarpSectionHeader
import com.glwarp.app.ui.components.GlwarpSheetHeader
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.ui.theme.GlwarpTokens
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VlessScreen(
    state: VlessUiState,
    vpnStatus: VpnStatus,
    warpProfiles: List<GeneratedConfig>,
    onAddSubscriptionOrLinks: (input: String, customName: String) -> Unit,
    onRefreshSubscription: (subscriptionId: String) -> Unit,
    onDeleteSubscription: (subscriptionId: String) -> Unit,
    onSelectNode: (nodeId: String) -> Unit,
    onSetCascadeMode: (VlessCascadeMode) -> Unit,
    onSelectWarpBridge: (configId: String?) -> Unit,
    onTestNode: (nodeId: String) -> Unit,
    onTestAllNodes: () -> Unit,
    onConnectVless: (nodeId: String?) -> Unit,
    onDisconnectVpn: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showWarpBridgeSheet by remember { mutableStateOf(false) }

    val selectedNode = state.selectedNode
    val isVlessConnected = vpnStatus.state == VpnConnectionState.CONNECTED && vpnStatus.activeVlessNodeId != null
    val isVlessConnecting = vpnStatus.state == VpnConnectionState.CONNECTING && vpnStatus.activeVlessNodeId != null
    val activeWarpBridge = remember(warpProfiles, state.warpBridgeConfigId) {
        warpProfiles.firstOrNull { it.id == state.warpBridgeConfigId } ?: warpProfiles.firstOrNull()
    }
    val semantic = GlwarpTheme.colors

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = GlwarpTokens.ScreenPadding, vertical = 12.dp)
    ) {
        item(key = "vless_control_card") {
            GlwarpGroupedCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GlwarpTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Режим маршрута",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = state.cascadeMode == VlessCascadeMode.DIRECT,
                            onClick = { onSetCascadeMode(VlessCascadeMode.DIRECT) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            label = {
                                Text(
                                    text = "Обычный VLESS",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                        SegmentedButton(
                            selected = state.cascadeMode == VlessCascadeMode.VIA_WARP,
                            onClick = { onSetCascadeMode(VlessCascadeMode.VIA_WARP) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            label = {
                                Text(
                                    text = "WARP → VLESS",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }

                    Text(
                        text = if (state.cascadeMode == VlessCascadeMode.VIA_WARP) {
                            "Каскад: сначала трафик идёт через WARP (AmneziaWG), а внутри — в выбранный VLESS. Помогает при блокировке хостинга по ASN/DPI."
                        } else {
                            "Прямое подключение к VLESS-серверу. Если сервер не открывается — переключите на WARP → VLESS."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (state.cascadeMode == VlessCascadeMode.VIA_WARP) {
                    GlwarpInsetDivider(startIndent = 16.dp)
                    GlwarpListRow(
                        title = "Входной мост WARP",
                        subtitle = activeWarpBridge?.let {
                            val ep = it.extractEndpoint().orEmpty()
                            if (ep.isNotBlank()) "${it.displayTitle()} · $ep" else it.displayTitle()
                        } ?: "Будет создан автоматически при подключении",
                        icon = Icons.Rounded.Shield,
                        iconTint = semantic.teal,
                        iconBackground = semantic.tealContainer,
                        showChevron = true,
                        onClick = { showWarpBridgeSheet = true }
                    )
                }

                if (selectedNode != null) {
                    GlwarpInsetDivider(startIndent = 16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = GlwarpTokens.CardPadding, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isVlessConnected -> semantic.connected
                                        isVlessConnecting -> semantic.warning
                                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                    }
                                )
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = if (isVlessConnected) "Активный сервер" else "Выбранный сервер",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isVlessConnected) semantic.connected else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = selectedNode.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${selectedNode.transportSummary} · ${selectedNode.endpointLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = {
                                if (isVlessConnected || isVlessConnecting) {
                                    onDisconnectVpn()
                                } else {
                                    onConnectVless(selectedNode.id)
                                }
                            },
                            shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            colors = if (isVlessConnected) {
                                ButtonDefaults.buttonColors(
                                    containerColor = semantic.danger,
                                    contentColor = MaterialTheme.colorScheme.onError
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            }
                        ) {
                            if (isVlessConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Старт…", maxLines = 1)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PowerSettingsNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isVlessConnected) "Стоп" else "Пуск",
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "vless_actions_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }

        item(key = "vless_actions_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { showAddDialog = true },
                    enabled = !state.isLoadingSubscription,
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.isLoadingSubscription) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Подписка / vless://", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onTestAllNodes,
                    enabled = state.allNodes.isNotEmpty() && !state.isTestingAll,
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
                    modifier = Modifier.weight(0.75f)
                ) {
                    if (state.isTestingAll) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Speed, null, Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Пинг всех", maxLines = 1)
                }
            }
        }

        if (!state.lastError.isNullOrBlank()) {
            item(key = "vless_error") {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(GlwarpTokens.InnerRadius),
                    color = semantic.dangerContainer
                ) {
                    Text(
                        text = state.lastError,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.danger,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    )
                }
            }
        }

        item(key = "vless_list_top_spacer") {
            Spacer(modifier = Modifier.height(GlwarpTokens.SectionSpacing))
        }

        if (state.subscriptions.isEmpty()) {
            item(key = "vless_empty") {
                GlwarpGroupedCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = null,
                                modifier = Modifier.size(26.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "Нет VLESS-подписок",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Добавьте URL-подписку или вставьте ссылки vless:// — после этого сможете запускать их напрямую или каскадом WARP → VLESS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            state.subscriptions.forEachIndexed { subIndex, sub ->
                if (subIndex > 0) {
                    item(key = "sub_spacer_${sub.id}") {
                        Spacer(modifier = Modifier.height(GlwarpTokens.SectionSpacing))
                    }
                }
                item(key = "sub_header_${sub.id}") {
                    SubscriptionSectionHeader(
                        subscription = sub,
                        isLoading = state.isLoadingSubscription,
                        onRefresh = { onRefreshSubscription(sub.id) },
                        onDelete = { onDeleteSubscription(sub.id) }
                    )
                }
                itemsIndexed(
                    items = sub.nodes,
                    key = { _, node -> node.id }
                ) { nodeIndex, node ->
                    val isSelected = selectedNode?.id == node.id
                    val isActive = isVlessConnected && vpnStatus.activeVlessNodeId == node.id
                    val isTesting = node.id in state.testingNodeIds
                    VlessNodeRow(
                        node = node,
                        isSelected = isSelected,
                        isActive = isActive,
                        isTesting = isTesting,
                        isFirst = nodeIndex == 0,
                        isLast = nodeIndex == sub.nodes.lastIndex,
                        onClick = {
                            onSelectNode(node.id)
                            if (isVlessConnected && !isActive) {
                                onConnectVless(node.id)
                            }
                        },
                        onTest = { onTestNode(node.id) }
                    )
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (showAddDialog) {
        AddVlessDialog(
            onDismiss = { showAddDialog = false },
            onSubmit = { input, name ->
                showAddDialog = false
                onAddSubscriptionOrLinks(input, name)
            }
        )
    }

    if (showWarpBridgeSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showWarpBridgeSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = GlwarpTokens.ScreenPadding)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlwarpSheetHeader(
                    title = "WARP-мост для каскада",
                    subtitle = "Входной туннель AmneziaWG перед VLESS",
                    onDismiss = { showWarpBridgeSheet = false }
                )
                if (warpProfiles.isEmpty()) {
                    GlwarpGroupedCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        Text(
                            text = "Сохранённых WARP-профилей пока нет. При подключении в режиме WARP → VLESS приложение создаст WARP-мост автоматически.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    GlwarpGroupedCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        warpProfiles.forEachIndexed { index, cfg ->
                            val selected = activeWarpBridge?.id == cfg.id
                            GlwarpListRow(
                                title = cfg.displayTitle(),
                                subtitle = cfg.extractEndpoint().orEmpty().ifBlank { null },
                                icon = Icons.Rounded.Shield,
                                iconTint = if (selected) MaterialTheme.colorScheme.primary else semantic.teal,
                                iconBackground = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    semantic.tealContainer
                                },
                                trailing = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Выбран",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    onSelectWarpBridge(cfg.id)
                                    showWarpBridgeSheet = false
                                }
                            )
                            if (index < warpProfiles.lastIndex) {
                                GlwarpInsetDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionSectionHeader(
    subscription: VlessSubscription,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onDelete: () -> Unit
) {
    val meta = remember(subscription.id, subscription.usedBytes, subscription.totalBytes, subscription.updatedAtMillis) {
        buildList {
            if (subscription.totalBytes > 0L) {
                add("${formatBytesShort(subscription.usedBytes)} / ${formatBytesShort(subscription.totalBytes)}")
            }
            if (subscription.updatedAtMillis > 0L) {
                add(formatAddedDateTime(subscription.updatedAtMillis))
            }
        }.joinToString(" · ")
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        GlwarpSectionHeader(
            title = "${subscription.name} (${subscription.nodes.size})",
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!subscription.isManual) {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !isLoading,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Обновить подписку",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Удалить подписку",
                            tint = GlwarpTheme.colors.danger,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        )
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
            )
        }
    }
}

@Composable
private fun VlessNodeRow(
    node: VlessNode,
    isSelected: Boolean,
    isActive: Boolean,
    isTesting: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
    onTest: () -> Unit
) {
    val semantic = GlwarpTheme.colors
    val shape = when {
        isFirst && isLast -> RoundedCornerShape(GlwarpTokens.CardRadius)
        isFirst -> RoundedCornerShape(
            topStart = GlwarpTokens.CardRadius,
            topEnd = GlwarpTokens.CardRadius
        )
        isLast -> RoundedCornerShape(
            bottomStart = GlwarpTokens.CardRadius,
            bottomEnd = GlwarpTokens.CardRadius
        )
        else -> RectangleShape
    }
    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    Surface(
        shape = shape,
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isActive -> semantic.connected
                                isSelected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outlineVariant
                            }
                        )
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSelected || isActive) FontWeight.SemiBold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${node.transportSummary} · ${node.endpointLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isTesting) {
                    Box(
                        modifier = Modifier
                            .size(width = 62.dp, height = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    }
                } else {
                    val ping = node.pingMs
                    val pingText = when {
                        ping == null -> "Пинг"
                        ping < 0 -> "ошибка"
                        else -> "$ping мс"
                    }
                    val (pillBg, pillFg) = when {
                        ping == null -> MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurfaceVariant
                        ping < 0 -> semantic.dangerContainer to semantic.danger
                        ping < 250 -> semantic.connectedContainer to semantic.connected
                        ping < 600 -> semantic.warningContainer to semantic.warning
                        else -> semantic.dangerContainer to semantic.danger
                    }
                    Surface(
                        onClick = onTest,
                        shape = RoundedCornerShape(GlwarpTokens.ChipRadius),
                        color = pillBg
                    ) {
                        Text(
                            text = pingText,
                            style = MaterialTheme.typography.labelMedium,
                            color = pillFg,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
            if (!isLast) {
                GlwarpInsetDivider(startIndent = 36.dp)
            }
        }
    }
}

@Composable
private fun AddVlessDialog(
    onDismiss: () -> Unit,
    onSubmit: (input: String, customName: String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    var customName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(GlwarpTokens.CardRadius),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Text(
                text = "Добавить VLESS",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("URL подписки или vless:// ссылки") },
                    placeholder = { Text("https://... или vless://...") },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("Название (необязательно)") },
                    singleLine = true,
                    shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(input.trim(), customName.trim()) },
                enabled = input.isNotBlank(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius)
            ) {
                Text("Добавить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

private fun formatBytesShort(bytes: Long): String {
    if (bytes <= 0L) return "0 Б"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(Locale.US, "%.1f ГБ", gb)
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.0f МБ", mb)
}

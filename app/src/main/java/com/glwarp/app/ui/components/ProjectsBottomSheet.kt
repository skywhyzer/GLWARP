package com.glwarp.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glwarp.app.ui.theme.GlwarpTheme
import com.glwarp.app.ui.theme.GlwarpTokens

private const val GEN_LIBERTY_URL = "https://t.me/gen_liberty"

private data class ProjectItem(
    val title: String,
    val subtitle: String,
    val handle: String,
    val url: String,
    val icon: ImageVector,
    val accentColor: Color
)

/**
 * Модальный нижний лист со списком проектов Generation Liberty и исходным кодом GLWARP.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsBottomSheet(
    onDismiss: () -> Unit,
    onOpenUrlFailed: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uriHandler = LocalUriHandler.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val heartTint = if (isDark) Color(0xFFFF6B81) else Color(0xFFE53935)

    val openUrl: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }
            .onFailure { onOpenUrlFailed() }
    }

    val projects = listOf(
        ProjectItem(
            title = "Generation Liberty",
            subtitle = "Новости, обновления и анонсы проектов",
            handle = "@gen_liberty",
            url = GEN_LIBERTY_URL,
            icon = Icons.Rounded.Campaign,
            accentColor = MaterialTheme.colorScheme.primary
        ),
        ProjectItem(
            title = "GhostNodeVPN",
            subtitle = "VLESS VPN + обход белых списков (БС)",
            handle = "@ghostnode_vpnbot",
            url = "https://t.me/ghostnode_vpnbot",
            icon = Icons.Rounded.VpnLock,
            accentColor = if (isDark) Color(0xFFB39DFF) else Color(0xFF5E35B1)
        ),
        ProjectItem(
            title = "TurnPlus",
            subtitle = "Обход белых списков (БС) через звонки",
            handle = "@turnplusbot",
            url = "https://t.me/turnplusbot",
            icon = Icons.Rounded.PhoneInTalk,
            accentColor = GlwarpTheme.colors.connected
        ),
        ProjectItem(
            title = "GitHub · GLWARP",
            subtitle = "Исходный код, релизы и обратная связь",
            handle = "skywhyzer/GLWARP",
            url = "https://github.com/skywhyzer/GLWARP",
            icon = Icons.Rounded.Code,
            accentColor = MaterialTheme.colorScheme.onSurface
        )
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = GlwarpTokens.ScreenPadding)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlwarpSheetHeader(
                title = "Наши проекты",
                subtitle = "Сервисы Generation Liberty и исходный код",
                onDismiss = onDismiss
            )

            GlwarpGroupedCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                projects.forEachIndexed { index, project ->
                    ProjectRow(
                        project = project,
                        onClick = { openUrl(project.url) }
                    )
                    if (index < projects.lastIndex) {
                        GlwarpInsetDivider(startIndent = 68.dp)
                    }
                }
            }

            Surface(
                onClick = { openUrl(GEN_LIBERTY_URL) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GlwarpTokens.ButtonRadius),
                color = heartTint.copy(alpha = 0.09f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 11.dp, horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = heartTint,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Создано при поддержке Generation Liberty",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectRow(
    project: ProjectItem,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(
                horizontal = GlwarpTokens.ListRowHorizontalPadding,
                vertical = GlwarpTokens.ListRowVerticalPadding
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(12.dp),
            color = project.accentColor.copy(alpha = 0.14f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = project.icon,
                    contentDescription = null,
                    tint = project.accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = project.handle,
                    style = MaterialTheme.typography.labelSmall,
                    color = project.accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = project.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = "Открыть",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp)
        )
    }
}

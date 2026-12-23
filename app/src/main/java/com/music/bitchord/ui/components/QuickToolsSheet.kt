package com.music.bitchord.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.jukebox.JukeboxManager

/**
 * Shared state holder for the Quick Tools sheet, kept outside [MainActivity]'s root
 * composable to avoid growing its JVM method size.
 */
object QuickToolsState {
    var open by mutableStateOf(false)
}

/**
 * Single clean top-bar trigger replacing the row of extra feature icons on Home/Explore.
 * Displays a live indicator dot when QR Jukebox is active or requests are waiting.
 */
@Composable
fun QuickToolsTopBarButton(
    onClick: () -> Unit = { QuickToolsState.open = true },
    modifier: Modifier = Modifier,
) {
    val jukebox by JukeboxManager.state.collectAsStateWithLifecycle()
    val hasPending = jukebox.pendingRequests.isNotEmpty()
    val isLive = jukebox.isRunning

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.testTag("open_quick_tools_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.GridView,
                contentDescription = stringResource(R.string.quick_tools_title),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (hasPending || isLive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-10).dp, y = 10.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(
                        if (hasPending) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                    ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickToolsSheetHost(
    onOpenJukebox: () -> Unit,
    onOpenAiPlaylist: () -> Unit,
    onOpenMusicTinder: () -> Unit,
    onOpenListenTogether: () -> Unit,
    onOpenSongFinder: () -> Unit,
) {
    if (!QuickToolsState.open) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val jukebox by JukeboxManager.state.collectAsStateWithLifecycle()

    ModalBottomSheet(
        onDismissRequest = { QuickToolsState.open = false },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(
                    text = stringResource(R.string.quick_tools_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.quick_tools_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val launch: (() -> Unit) -> Unit = { action ->
                QuickToolsState.open = false
                action()
            }

            QuickToolCard(
                icon = Icons.Rounded.Mic,
                title = stringResource(R.string.song_finder_title),
                subtitle = stringResource(R.string.quick_tools_finder_desc),
                badge = "TOP 5",
                onClick = { launch(onOpenSongFinder) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_tool_song_finder"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                QuickToolCard(
                    icon = Icons.Rounded.QrCode2,
                    title = stringResource(R.string.jukebox_title),
                    subtitle = stringResource(R.string.quick_tools_jukebox_desc),
                    badge = when {
                        jukebox.pendingRequests.isNotEmpty() -> jukebox.pendingRequests.size.toString()
                        jukebox.isRunning -> stringResource(R.string.quick_tools_live_badge)
                        else -> null
                    },
                    onClick = { launch(onOpenJukebox) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_tool_jukebox"),
                )
                QuickToolCard(
                    icon = Icons.Rounded.AutoAwesome,
                    title = stringResource(R.string.ai_playlist_title),
                    subtitle = stringResource(R.string.quick_tools_ai_playlist_desc),
                    badge = null,
                    onClick = { launch(onOpenAiPlaylist) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_tool_ai_playlist"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                QuickToolCard(
                    icon = Icons.Rounded.Style,
                    title = stringResource(R.string.music_tinder),
                    subtitle = stringResource(R.string.quick_tools_tinder_desc),
                    badge = null,
                    onClick = { launch(onOpenMusicTinder) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_tool_music_tinder"),
                )
                QuickToolCard(
                    icon = Icons.Rounded.Groups,
                    title = stringResource(R.string.listen_together),
                    subtitle = stringResource(R.string.quick_tools_listen_together_desc),
                    badge = null,
                    onClick = { launch(onOpenListenTogether) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_tool_listen_together"),
                )
            }
        }
    }
}

@Composable
private fun QuickToolCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badge: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
                if (badge != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

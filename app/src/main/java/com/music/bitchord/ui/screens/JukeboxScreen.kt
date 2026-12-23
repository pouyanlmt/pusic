package com.music.bitchord.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.jukebox.JukeboxManager
import com.music.bitchord.data.jukebox.JukeboxNowPlaying
import com.music.bitchord.data.jukebox.JukeboxReaction
import com.music.bitchord.data.jukebox.JukeboxRequest
import com.music.bitchord.data.jukebox.JukeboxRequestStatus
import com.music.bitchord.data.jukebox.JukeboxState
import com.music.bitchord.data.jukebox.JukeboxTheme
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.ui.components.DoctorDoomBackdropCanvas
import com.music.bitchord.ui.components.DoomsdayEmblem
import com.music.bitchord.ui.components.DoomsdayEmblemArt
import com.music.bitchord.ui.components.DoomsdayThemeBackground
import com.music.bitchord.ui.components.IosSwitch
import com.music.bitchord.ui.components.QrCode
import com.music.bitchord.ui.theme.drawThemedCanvas
import com.music.bitchord.ui.theme.jukeboxColorScheme
import com.music.bitchord.ui.theme.jukeboxThemeSwatch

/**
 * Host control room for Live Link / QR Jukebox mode.
 *
 * Friends on the same Wi-Fi or hotspot scan the QR code in their phone browser
 * (no app install required), search songs, and send requests straight into this queue.
 */
@Composable
fun JukeboxScreen(
    contentPadding: PaddingValues,
    onOpenListenTogether: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by JukeboxManager.state.collectAsStateWithLifecycle()
    val effectiveScheme = jukeboxColorScheme(state.theme, MaterialTheme.colorScheme)

    MaterialTheme(colorScheme = effectiveScheme) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            JukeboxThemeBackdrop(
                theme = state.theme,
                isPlaying = state.nowPlaying.isPlaying,
                modifier = Modifier.fillMaxSize(),
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 10.dp,
                bottom = contentPadding.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "hero") {
                JukeboxHeroCard(
                    state = state,
                    onStart = { JukeboxManager.start(context) },
                    onStop = { JukeboxManager.stop() },
                    onRegenerate = { JukeboxManager.regenerateToken() },
                    onSelectIp = { JukeboxManager.selectIp(it) },
                    onCopy = {
                        copyText(context, state.joinUrl)
                        Toast.makeText(context, R.string.jukebox_link_copied, Toast.LENGTH_SHORT).show()
                    },
                    onCopyRoomCode = {
                        copyText(context, state.roomCode)
                        Toast.makeText(
                            context,
                            "${context.getString(R.string.jukebox_room_code_label)}: ${state.roomCode}",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    onOpenBrowser = { openUrlInBrowser(context, state.joinUrl) },
                    onShare = { shareJukeboxLink(context, state.joinUrl, state.baseUrl, state.roomCode) },
                )
            }

            item(key = "now_playing") {
                JukeboxNowPlayingCard(
                    nowPlaying = state.nowPlaying,
                    hypeCount = state.hypeCount,
                    latestReaction = state.recentReactions.firstOrNull(),
                    onSkip = { JukeboxManager.skipCurrent() },
                )
            }

            item(key = "controls_and_style") {
                JukeboxControlsAndStyleCard(
                    state = state,
                    onToggleAutoApprove = { JukeboxManager.setAutoApprove(it) },
                    onToggleAllowUpvotes = { JukeboxManager.setAllowUpvotes(it) },
                    onToggleSortByVotes = { JukeboxManager.setSortByVotes(it) },
                    onSelectTheme = { JukeboxManager.setTheme(it) },
                )
            }

            item(key = "pending_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, start = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${stringResource(R.string.jukebox_pending_title)} (${state.pendingRequests.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (state.pendingRequests.isNotEmpty()) {
                        TextButton(
                            onClick = { JukeboxManager.clearPending() },
                            modifier = Modifier.testTag("jukebox_clear_pending_button"),
                        ) {
                            Text(stringResource(R.string.jukebox_clear_pending))
                        }
                    }
                }
            }

            if (state.pendingRequests.isEmpty()) {
                item(key = "pending_empty") {
                    EmptyCard(
                        icon = Icons.Rounded.QueueMusic,
                        message = stringResource(R.string.jukebox_pending_empty),
                    )
                }
            } else {
                items(items = state.pendingRequests, key = { "pending_${it.id}" }) { req ->
                    PendingRequestCard(
                        request = req,
                        onApprove = { JukeboxManager.approveRequest(req.id) },
                        onPlayNext = { JukeboxManager.approvePlayNext(req.id) },
                        onReject = { JukeboxManager.rejectRequest(req.id) },
                    )
                }
            }

            item(key = "recent_header") {
                Text(
                    text = stringResource(R.string.jukebox_approved_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                )
            }

            if (state.recentRequests.isEmpty()) {
                item(key = "recent_empty") {
                    EmptyCard(
                        icon = Icons.Rounded.MusicNote,
                        message = stringResource(R.string.jukebox_approved_empty),
                    )
                }
            } else {
                items(items = state.recentRequests.take(12), key = { "recent_${it.id}" }) { req ->
                    RecentRequestCard(req)
                }
            }

            item(key = "listen_together_cta") {
                TextButton(
                    onClick = onOpenListenTogether,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("jukebox_open_listen_together_button"),
                ) {
                    Text(
                        text = stringResource(R.string.jukebox_listen_together_cta),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun JukeboxThemeBackdrop(
    theme: JukeboxTheme,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val swatch = jukeboxThemeSwatch(theme)
    val isDoomsday = theme == JukeboxTheme.DOOMSDAY

    Box(modifier = modifier) {
        if (isDoomsday) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawThemedCanvas(scheme)
                // Forged Latverian steel diagonal armor seams & subtle arc-gold counter-glow
                val seam = scheme.primary.copy(alpha = 0.07f)
                val step = 44.dp.toPx()
                var x = -size.height
                while (x < size.width + size.height) {
                    drawLine(
                        color = seam,
                        start = Offset(x, 0f),
                        end = Offset(x + size.height * 0.55f, size.height),
                        strokeWidth = 1.dp.toPx(),
                    )
                    x += step
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to scheme.tertiary.copy(alpha = 0.08f),
                        0.7f to Color.Transparent,
                        center = Offset(size.width * 0.88f, size.height * 0.78f),
                        radius = maxOf(size.width, size.height) * 0.45f,
                    ),
                )
            }
            DoomsdayThemeBackground(
                enabled = true,
                animate = true,
                isPlaying = isPlaying,
                darkTheme = true,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.radialGradient(
                        0f to swatch.copy(alpha = 0.16f),
                        0.68f to Color.Transparent,
                        center = Offset(size.width * 0.5f, size.height * 0.08f),
                        radius = maxOf(size.width, size.height) * 0.65f,
                    ),
                )
            }
        }
    }
}

@Composable
private fun JukeboxHeroCard(
    state: JukeboxState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRegenerate: () -> Unit,
    onSelectIp: (String) -> Unit,
    onCopy: () -> Unit,
    onCopyRoomCode: () -> Unit,
    onOpenBrowser: () -> Unit,
    onShare: () -> Unit,
) {
    val guestLabel = if (state.connectedGuestCount == 1) {
        stringResource(R.string.jukebox_guests_single)
    } else {
        stringResource(R.string.jukebox_guests_count, state.connectedGuestCount)
    }

    val hasError = !state.errorMessage.isNullOrBlank()
    val isNoWifi = state.errorMessage == "no_wifi"
    val isDoomsday = state.theme == JukeboxTheme.DOOMSDAY

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = if (isDoomsday) {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
        },
        border = BorderStroke(
            width = if (isDoomsday) 1.3.dp else 1.dp,
            color = if (isDoomsday) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (isDoomsday) {
                DoctorDoomBackdropCanvas(
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.matchParentSize(),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (state.isRunning || state.isStarting) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (state.isStarting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(10.dp),
                                    strokeWidth = 1.6.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (state.isRunning) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                        ),
                                )
                            }
                            Text(
                                text = stringResource(
                                    when {
                                        state.isStarting -> R.string.jukebox_starting
                                        state.isRunning -> R.string.jukebox_live_label
                                        else -> R.string.jukebox_offline_label
                                    },
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (state.isRunning || state.isStarting) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }

                    if (state.isRunning && state.serverVerified) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = stringResource(R.string.jukebox_verified),
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = stringResource(R.string.jukebox_verified),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                if (state.isRunning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.People,
                            contentDescription = guestLabel,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = guestLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (isDoomsday) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            DoomsdayEmblemArt(
                                emblem = DoomsdayEmblem.DOCTOR_DOOM,
                                contentDescription = stringResource(R.string.jukebox_doomsday_emblem_desc),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.jukebox_doomsday_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            AnimatedVisibility(visible = state.isRunning && state.joinUrl.isNotBlank(), enter = fadeIn(), exit = fadeOut()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White,
                        border = if (isDoomsday) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                        } else {
                            null
                        },
                    ) {
                        QrCode(
                            content = state.joinUrl,
                            size = 224.dp,
                            foreground = Color.Black,
                            background = Color.White,
                            quietZone = 16.dp,
                            modifier = Modifier.testTag("jukebox_qr_code"),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.jukebox_qr_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))

                    // Display the FULL working URL (including ?t=<token>) so copying/reading it works directly.
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SelectionContainer {
                            Text(
                                text = state.joinUrl,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("jukebox_full_url_text"),
                            )
                        }
                    }

                    if (state.roomCode.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            onClick = onCopyRoomCode,
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("jukebox_room_code_chip"),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.jukebox_room_code_label).uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = state.roomCode,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            letterSpacing = 3.sp,
                                        ),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = stringResource(R.string.jukebox_room_code_label),
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.jukebox_manual_hint,
                                        state.baseUrl,
                                        state.roomCode,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    if (state.isEmulatorNetwork) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp).padding(top = 1.dp),
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                Text(
                                    text = stringResource(R.string.jukebox_emulator_warning),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wifi,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(R.string.jukebox_same_wifi_tip),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    if (state.availableIps.size > 1) {
                        Spacer(Modifier.height(12.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.jukebox_network_label).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                state.availableIps.forEachIndexed { idx, addr ->
                                    val selected = addr.ip == state.localIp
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectIp(addr.ip) },
                                        label = {
                                            Text(
                                                text = "${addr.label} · ${addr.ip}",
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                            )
                                        },
                                        modifier = Modifier.testTag("jukebox_ip_$idx"),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onCopy,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("jukebox_copy_link_button"),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.jukebox_copy_link), maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = onShare,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("jukebox_share_link_button"),
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.jukebox_share_link), maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = onOpenBrowser,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("jukebox_open_browser_button"),
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.jukebox_open_browser), fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onRegenerate,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("jukebox_regenerate_qr_button"),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.jukebox_new_code), maxLines = 1)
                        }
                        Button(
                            onClick = onStop,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("jukebox_stop_button"),
                        ) {
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.jukebox_stop), maxLines = 1)
                        }
                    }
                }
            }

            if (!state.isRunning) {
                Surface(
                    shape = CircleShape,
                    color = if (hasError) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    },
                    border = if (isDoomsday && !hasError) {
                        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                    } else {
                        null
                    },
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.isStarting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(32.dp),
                                strokeWidth = 3.dp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        } else {
                            Icon(
                                imageVector = if (hasError) Icons.Rounded.WifiOff else Icons.Rounded.QrCode2,
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                tint = if (hasError) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.jukebox_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when {
                        state.isStarting -> stringResource(R.string.jukebox_starting)
                        isNoWifi -> stringResource(R.string.jukebox_error_no_wifi)
                        hasError -> stringResource(R.string.jukebox_error_generic, state.errorMessage.orEmpty())
                        else -> stringResource(R.string.jukebox_subtitle)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (hasError && !state.isStarting) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onStart,
                    enabled = !state.isStarting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("jukebox_start_button"),
                ) {
                    if (state.isStarting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.jukebox_starting), fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.jukebox_start), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun JukeboxNowPlayingCard(
    nowPlaying: JukeboxNowPlaying,
    hypeCount: Int,
    latestReaction: JukeboxReaction?,
    onSkip: () -> Unit,
) {
    val hasSong = nowPlaying.title.isNotBlank()
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!nowPlaying.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = nowPlaying.thumbnailUrl.artworkAt(ROW_ART_PX),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.jukebox_now_playing).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (hasSong) nowPlaying.title else stringResource(R.string.jukebox_nothing_playing),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasSong && nowPlaying.artist.isNotBlank()) {
                        Text(
                            text = nowPlaying.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (hasSong) {
                    FilledTonalButton(
                        onClick = onSkip,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("jukebox_skip_button"),
                    ) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.jukebox_skip_song))
                    }
                }
            }
            if (hypeCount > 0 || latestReaction != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    ) {
                        Text(
                            text = "🔥 ${stringResource(R.string.jukebox_hype_count, hypeCount)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    if (latestReaction != null) {
                        Text(
                            text = "${latestReaction.emoji} ${latestReaction.senderName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JukeboxControlsAndStyleCard(
    state: JukeboxState,
    onToggleAutoApprove: (Boolean) -> Unit,
    onToggleAllowUpvotes: (Boolean) -> Unit,
    onToggleSortByVotes: (Boolean) -> Unit,
    onSelectTheme: (com.music.bitchord.data.jukebox.JukeboxTheme) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.82f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.jukebox_controls_title).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )

            JukeboxToggleRow(
                title = stringResource(R.string.jukebox_auto_approve),
                subtitle = stringResource(R.string.jukebox_auto_approve_subtitle),
                checked = state.autoApprove,
                onToggle = onToggleAutoApprove,
                tag = "jukebox_auto_approve_switch",
            )
            JukeboxToggleRow(
                title = stringResource(R.string.jukebox_allow_upvotes),
                subtitle = stringResource(R.string.jukebox_allow_upvotes_subtitle),
                checked = state.allowUpvotes,
                onToggle = onToggleAllowUpvotes,
                tag = "jukebox_allow_upvotes_switch",
            )
            JukeboxToggleRow(
                title = stringResource(R.string.jukebox_sort_by_votes),
                subtitle = stringResource(R.string.jukebox_sort_by_votes_subtitle),
                checked = state.sortByVotes,
                onToggle = onToggleSortByVotes,
                tag = "jukebox_sort_by_votes_switch",
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.jukebox_theme_title),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(R.string.jukebox_theme_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    JukeboxTheme.entries.forEach { theme ->
                        val selected = state.theme == theme
                        val swatch = jukeboxThemeSwatch(theme)
                        Surface(
                            onClick = { onSelectTheme(theme) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) swatch.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                if (selected) 1.3.dp else 1.dp,
                                if (selected) swatch else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                            ),
                            modifier = Modifier
                                .widthIn(min = 82.dp)
                                .height(48.dp)
                                .testTag("jukebox_theme_${theme.id}"),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                if (theme == JukeboxTheme.DOOMSDAY) {
                                    DoomsdayEmblemArt(
                                        emblem = DoomsdayEmblem.DOCTOR_DOOM,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(swatch),
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = theme.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JukeboxToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IosSwitch(
            checked = checked,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun PendingRequestCard(
    request: JukeboxRequest,
    onApprove: () -> Unit,
    onPlayNext: () -> Unit,
    onReject: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("jukebox_pending_item_${request.id}"),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!request.song.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = request.song.artworkAt(ROW_ART_PX),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = request.song.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = request.song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.jukebox_requested_by, request.requesterName),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = "▲ ${stringResource(R.string.jukebox_votes_label, request.votes)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
                IconButton(
                    onClick = onReject,
                    modifier = Modifier.testTag("jukebox_reject_${request.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.jukebox_reject),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onPlayNext,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("jukebox_play_next_${request.id}"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.jukebox_play_next))
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("jukebox_approve_${request.id}"),
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.jukebox_approve))
                }
            }
        }
    }
}

@Composable
private fun RecentRequestCard(request: JukeboxRequest) {
    val statusText = when (request.status) {
        JukeboxRequestStatus.UP_NEXT -> stringResource(R.string.jukebox_status_next)
        JukeboxRequestStatus.QUEUED -> stringResource(R.string.jukebox_status_queued)
        JukeboxRequestStatus.DECLINED -> stringResource(R.string.jukebox_status_declined)
        JukeboxRequestStatus.PENDING -> stringResource(R.string.jukebox_pending_title)
    }
    val statusColor = when (request.status) {
        JukeboxRequestStatus.DECLINED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = request.song.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${request.song.artist} · ${request.requesterName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = CircleShape,
                color = statusColor.copy(alpha = 0.14f),
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun copyText(context: Context, text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Jukebox URL", text))
}

private fun openUrlInBrowser(context: Context, url: String) {
    if (url.isBlank()) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, R.string.couldnt_open_link, Toast.LENGTH_SHORT).show()
    }
}

private fun shareJukeboxLink(context: Context, url: String, baseUrl: String, roomCode: String) {
    if (url.isBlank()) return
    val message = if (baseUrl.isNotBlank() && roomCode.isNotBlank()) {
        "Join my Pusic QR Jukebox and request songs:\n$url\n\nOr open $baseUrl and enter code: $roomCode"
    } else {
        "Join my Pusic QR Jukebox and request songs: $url"
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, message)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.jukebox_title)))
    }
}

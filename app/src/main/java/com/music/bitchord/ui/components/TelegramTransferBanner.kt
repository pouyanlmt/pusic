package com.music.bitchord.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.telegram.TelegramBotService
import com.music.bitchord.data.telegram.TelegramTransferPhase
import com.music.bitchord.data.telegram.TelegramTransferState
import kotlinx.coroutines.delay
import java.util.Locale

private val TelegramAccent = Color(0xFF2AABEE)
private val TelegramSuccess = Color(0xFF4CAF50)

@Composable
fun TelegramTransferHost(
    modifier: Modifier = Modifier,
) {
    val state by TelegramBotService.transferState.collectAsStateWithLifecycle()
    TelegramTransferHost(state = state, modifier = modifier)
}

@Composable
fun TelegramTransferHost(
    state: TelegramTransferState?,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(state?.id, state?.phase) {
        if (state?.phase == TelegramTransferPhase.COMPLETED) {
            delay(5_000L)
            TelegramBotService.dismissTransfer()
        }
    }

    AnimatedVisibility(
        visible = state != null,
        enter = slideInVertically { it / 2 } + fadeIn(tween(200)),
        exit = slideOutVertically { it / 2 } + fadeOut(tween(180)),
        modifier = modifier,
    ) {
        if (state != null) {
            TelegramTransferBanner(
                state = state,
                onCancel = { TelegramBotService.cancelTransfer() },
                onDismiss = { TelegramBotService.dismissTransfer() },
                modifier = Modifier
                    .padding(horizontal = NAV_BAR_GUTTER)
                    .padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
fun TelegramTransferBanner(
    state: TelegramTransferState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActive = state.phase != TelegramTransferPhase.COMPLETED && state.phase != TelegramTransferPhase.FAILED
    val accentColor = when (state.phase) {
        TelegramTransferPhase.COMPLETED -> TelegramSuccess
        TelegramTransferPhase.FAILED -> MaterialTheme.colorScheme.error
        else -> TelegramAccent
    }
    val phaseIcon = when (state.phase) {
        TelegramTransferPhase.RESOLVING -> Icons.Rounded.CloudSync
        TelegramTransferPhase.DOWNLOADING -> Icons.Rounded.CloudDownload
        TelegramTransferPhase.TAGGING -> Icons.Rounded.AudioFile
        TelegramTransferPhase.UPLOADING -> Icons.Rounded.CloudUpload
        TelegramTransferPhase.COMPLETED -> Icons.Rounded.CheckCircle
        TelegramTransferPhase.FAILED -> Icons.Rounded.ErrorOutline
    }
    val phaseLabel = when (state.phase) {
        TelegramTransferPhase.RESOLVING -> stringResource(R.string.telegram_phase_resolving)
        TelegramTransferPhase.DOWNLOADING -> stringResource(R.string.telegram_phase_downloading)
        TelegramTransferPhase.TAGGING -> stringResource(R.string.telegram_phase_tagging)
        TelegramTransferPhase.UPLOADING -> stringResource(R.string.telegram_phase_uploading)
        TelegramTransferPhase.COMPLETED -> stringResource(R.string.telegram_phase_completed)
        TelegramTransferPhase.FAILED -> stringResource(R.string.telegram_phase_failed)
    }

    val pct = state.phaseProgress?.let { (it * 100f).toInt().coerceIn(0, 100) }
    val sizeSuffix = if (state.totalBytes > 0L && (state.phase == TelegramTransferPhase.DOWNLOADING || state.phase == TelegramTransferPhase.UPLOADING)) {
        " • ${formatMb(state.bytesDone)} / ${formatMb(state.totalBytes)} MB"
    } else {
        ""
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("telegram_transfer_banner"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!state.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = state.coverUrl.artworkAt(ROW_ART_PX),
                            contentDescription = state.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    } else {
                        Icon(
                            imageVector = phaseIcon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = accentColor.copy(alpha = 0.16f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = phaseIcon,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = if (pct != null && (state.phase == TelegramTransferPhase.DOWNLOADING || state.phase == TelegramTransferPhase.UPLOADING)) {
                                        "$phaseLabel $pct%"
                                    } else {
                                        phaseLabel
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = accentColor,
                                    maxLines = 1,
                                )
                            }
                        }

                        if (state.isAlbum && state.totalTracks > 1) {
                            Text(
                                text = stringResource(
                                    R.string.telegram_track_counter,
                                    state.currentTrack.coerceIn(0, state.totalTracks),
                                    state.totalTracks,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (state.isAlbum && state.currentTrack > 0 && state.phase != TelegramTransferPhase.COMPLETED) {
                            "${state.title} — ${state.currentTrackTitle}"
                        } else {
                            state.title
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.statusText + sizeSuffix,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = if (isActive) onCancel else onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(
                            if (isActive) "telegram_transfer_cancel_button" else "telegram_transfer_dismiss_button",
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(
                            if (isActive) R.string.telegram_cancel_transfer else R.string.telegram_dismiss_transfer,
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isActive) {
                val p = state.phaseProgress
                if (p != null) {
                    val animated by animateFloatAsState(
                        targetValue = p.coerceIn(0f, 1f),
                        animationSpec = tween(140),
                        label = "telegramPhaseProgress",
                    )
                    LinearProgressIndicator(
                        progress = { animated },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = accentColor,
                        trackColor = accentColor.copy(alpha = 0.18f),
                        strokeCap = StrokeCap.Round,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = accentColor,
                        trackColor = accentColor.copy(alpha = 0.18f),
                        strokeCap = StrokeCap.Round,
                    )
                }

                if (state.isAlbum && state.totalTracks > 1) {
                    val trackFraction = (state.currentTrack.toFloat() / state.totalTracks.toFloat()).coerceIn(0f, 1f)
                    val overallProgress by animateFloatAsState(
                        targetValue = trackFraction,
                        animationSpec = tween(220),
                        label = "telegramAlbumOverallProgress",
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { overallProgress },
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(CircleShape),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            strokeCap = StrokeCap.Round,
                        )
                        Text(
                            text = "${state.deliveredCount}/${state.totalTracks}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LinearProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = accentColor,
                    trackColor = accentColor.copy(alpha = 0.18f),
                    strokeCap = StrokeCap.Round,
                )
            }
        }
    }
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f", bytes.toFloat() / (1024f * 1024f))

package com.music.bitchord.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.PlaybackIssue
import com.music.bitchord.playback.PlaybackIssues
import kotlinx.coroutines.delay

private const val SKIP_NOTICE_AUTO_DISMISS_MS = 5_000L

/**
 * Floating banner for playback failures and auto-skipped tracks.
 * Shows a Retry button when playback stopped on a track, and auto-dismisses
 * brief skip notices after a few seconds so the UI stays clean.
 */
@Composable
fun PlaybackErrorBannerHost(
    hidden: Boolean = false,
    fromTop: Boolean = false,
    onRetry: (PlaybackIssue) -> Unit,
    modifier: Modifier = Modifier,
) {
    val issue by PlaybackIssues.current.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val visible = !hidden && issue != null

    LaunchedEffect(issue?.id, issue?.isSkipNotice) {
        val current = issue ?: return@LaunchedEffect
        if (current.isSkipNotice) {
            delay(SKIP_NOTICE_AUTO_DISMISS_MS)
            PlaybackIssues.dismiss(current.id)
        }
    }

    val enterTransition = if (reduceAnimation) {
        fadeIn(tween(120))
    } else {
        slideInVertically { height -> if (fromTop) -height / 2 else height / 2 } + fadeIn(tween(200))
    }
    val exitTransition = if (reduceAnimation) {
        fadeOut(tween(100))
    } else {
        slideOutVertically { height -> if (fromTop) -height / 2 else height / 2 } + fadeOut(tween(160))
    }

    AnimatedVisibility(
        visible = visible,
        enter = enterTransition,
        exit = exitTransition,
        modifier = modifier,
    ) {
        issue?.let { current ->
            PlaybackErrorBanner(
                issue = current,
                onRetry = { onRetry(current) },
                onDismiss = { PlaybackIssues.dismiss(current.id) },
                modifier = Modifier
                    .padding(horizontal = NAV_BAR_GUTTER)
                    .padding(bottom = if (fromTop) 0.dp else 8.dp),
            )
        }
    }
}

@Composable
private fun PlaybackErrorBanner(
    issue: PlaybackIssue,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (issue.isSkipNotice) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.error
    }
    val title = if (issue.isSkipNotice) {
        if (!issue.trackTitle.isNullOrBlank()) {
            stringResource(R.string.playback_skipped_track_title, issue.trackTitle)
        } else {
            stringResource(R.string.playback_skipped_title)
        }
    } else {
        if (!issue.trackTitle.isNullOrBlank()) {
            stringResource(R.string.playback_stopped_track_title, issue.trackTitle)
        } else {
            stringResource(R.string.playback_stopped_title)
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("playback_error_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (issue.isSkipNotice) Icons.Rounded.SkipNext else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = issue.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (issue.canRetry) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.testTag("playback_error_retry_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.playback_error_retry),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("playback_error_dismiss_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.playback_error_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

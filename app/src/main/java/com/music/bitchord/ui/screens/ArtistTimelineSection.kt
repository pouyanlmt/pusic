package com.music.bitchord.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.metadata.ArtistTimelineData
import com.music.bitchord.data.metadata.TimelineCategory
import com.music.bitchord.data.metadata.TimelineEvent
import com.music.bitchord.data.model.CARD_ART_PX
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.ui.components.PAGE_GUTTER
import com.music.bitchord.ui.theme.ArtworkPalette

enum class TimelineFilter(val labelRes: Int) {
    ALL(R.string.timeline_filter_all),
    ALBUMS(R.string.timeline_filter_albums),
    SINGLES(R.string.timeline_filter_singles),
    COLLABORATIONS(R.string.timeline_filter_collaborations),
    TOURS(R.string.timeline_filter_tours),
    ACHIEVEMENTS(R.string.timeline_filter_achievements),
}

private val TIMELINE_CARD_SHAPE = RoundedCornerShape(16.dp)
private val TIMELINE_ART_SHAPE = RoundedCornerShape(10.dp)

internal fun filterTimelineEvents(
    events: List<TimelineEvent>,
    selectedFilter: TimelineFilter,
    reverseChronological: Boolean,
): List<TimelineEvent> {
    val filtered = events.filter { event ->
        when (selectedFilter) {
            TimelineFilter.ALL -> true
            TimelineFilter.ALBUMS -> event.category == TimelineCategory.ALBUM
            TimelineFilter.SINGLES -> event.category == TimelineCategory.SINGLE_EP
            TimelineFilter.COLLABORATIONS -> event.category == TimelineCategory.COLLABORATION ||
                event.category == TimelineCategory.TRANSITION ||
                event.category == TimelineCategory.EARLY_CAREER
            TimelineFilter.TOURS -> event.category == TimelineCategory.TOUR
            TimelineFilter.ACHIEVEMENTS -> event.category == TimelineCategory.ACHIEVEMENT
        }
    }
    return if (reverseChronological) {
        filtered.sortedWith(
            compareBy<TimelineEvent> { it.year == null }
                .thenByDescending { it.sortDate }
                .thenBy { it.title },
        )
    } else {
        filtered
    }
}

internal fun LazyListScope.artistTimelineItems(
    loading: Boolean,
    timelineData: ArtistTimelineData?,
    filteredEvents: List<TimelineEvent>,
    selectedFilter: TimelineFilter,
    onSelectFilter: (TimelineFilter) -> Unit,
    reverseChronological: Boolean,
    onToggleOrder: () -> Unit,
    palette: ArtworkPalette,
    onOpenRelease: (TimelineEvent) -> Unit,
) {
    item(key = "timeline_controls", contentType = "timeline_controls") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.timeline_section_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.onBackground,
                    )
                    val spanLine = listOfNotNull(
                        timelineData?.originAndFormed,
                        timelineData?.activeSpan,
                    ).joinToString(" · ")
                    if (spanLine.isNotBlank()) {
                        Text(
                            text = spanLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onBackgroundVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    onClick = onToggleOrder,
                    color = palette.elevated,
                    shape = CircleShape,
                    modifier = Modifier.testTag("timeline_order_toggle"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Rounded.SwapVert,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(
                                if (reverseChronological) R.string.timeline_order_newest else R.string.timeline_order_oldest,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.onBackground,
                        )
                    }
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = TimelineFilter.entries,
                    key = { it.name },
                    contentType = { "timeline_filter_chip" },
                ) { filter ->
                    val selected = filter == selectedFilter
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectFilter(filter) },
                        label = { Text(stringResource(filter.labelRes)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.accent,
                            selectedLabelColor = Color.Black,
                            containerColor = palette.elevated,
                            labelColor = palette.onBackgroundVariant,
                        ),
                        border = null,
                        modifier = Modifier.testTag("timeline_filter_${filter.name.lowercase()}"),
                    )
                }
            }
        }
    }

    if (loading) {
        item(key = "timeline_loading", contentType = "timeline_loading") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 42.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.timeline_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.onBackgroundVariant,
                )
            }
        }
        return
    }

    if (filteredEvents.isEmpty()) {
        item(key = "timeline_empty", contentType = "timeline_empty") {
            Surface(
                color = palette.elevated,
                shape = TIMELINE_CARD_SHAPE,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PAGE_GUTTER, vertical = 14.dp),
            ) {
                Text(
                    text = stringResource(R.string.timeline_empty_category),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.onBackgroundVariant,
                    modifier = Modifier.padding(18.dp),
                )
            }
        }
        return
    }

    itemsIndexed(
        items = filteredEvents,
        key = { _, event -> event.id },
        contentType = { _, _ -> "timeline_event" },
    ) { index, event ->
        TimelineMilestoneRow(
            event = event,
            isFirst = index == 0,
            isLast = index == filteredEvents.lastIndex,
            palette = palette,
            onClick = if (event.browseId != null) { { onOpenRelease(event) } } else null,
        )
    }

    if (!timelineData?.verifiedSources.isNullOrEmpty()) {
        item(key = "timeline_sources", contentType = "timeline_sources") {
            Text(
                text = stringResource(
                    R.string.timeline_sources_footer,
                    timelineData!!.verifiedSources.joinToString(" · "),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = palette.onBackgroundVariant,
                modifier = Modifier.padding(horizontal = PAGE_GUTTER, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun TimelineMilestoneRow(
    event: TimelineEvent,
    isFirst: Boolean,
    isLast: Boolean,
    palette: ArtworkPalette,
    onClick: (() -> Unit)?,
) {
    val accent = categoryAccent(event.category, palette.accent)
    val icon = categoryIcon(event.category)
    val categoryLabel = stringResource(categoryTitleRes(event.category))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER),
    ) {
        // Left timeline spine + node matched to card height in a single measure pass.
        Box(modifier = Modifier.matchParentSize()) {
            Box(
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val centerX = size.width / 2f
                    val nodeCenterY = 24.dp.toPx()
                    if (!isFirst) {
                        drawLine(
                            color = palette.divider,
                            start = Offset(centerX, 0f),
                            end = Offset(centerX, nodeCenterY),
                            strokeWidth = 2.dp.toPx(),
                        )
                    }
                    if (!isLast) {
                        drawLine(
                            color = palette.divider,
                            start = Offset(centerX, nodeCenterY),
                            end = Offset(centerX, size.height),
                            strokeWidth = 2.dp.toPx(),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.22f))
                        .border(1.5.dp, accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = categoryLabel,
                        tint = accent,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        // Event card
        Surface(
            color = palette.elevated,
            shape = TIMELINE_CARD_SHAPE,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 44.dp, bottom = 12.dp)
                .border(0.5.dp, palette.divider, TIMELINE_CARD_SHAPE)
                .let { base ->
                    if (onClick != null) {
                        base.clip(TIMELINE_CARD_SHAPE)
                            .clickable(onClick = onClick)
                            .testTag("timeline_release_card_${event.browseId}")
                    } else {
                        base
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (!event.artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = event.artworkUrl.artworkAt(CARD_ART_PX),
                        contentDescription = event.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(TIMELINE_ART_SHAPE)
                            .background(palette.background),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${event.displayDate} · $categoryLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (onClick != null) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = stringResource(R.string.timeline_open_release),
                                tint = palette.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Text(
                        text = event.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (event.description.isNotBlank()) {
                        Text(
                            text = event.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onBackgroundVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Text(
                        text = event.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.onBackgroundVariant.copy(alpha = 0.72f),
                    )
                }
            }
        }
    }
}

private fun categoryAccent(category: TimelineCategory, defaultAccent: Color): Color = when (category) {
    TimelineCategory.EARLY_CAREER -> Color(0xFF38BDF8)
    TimelineCategory.ALBUM -> defaultAccent
    TimelineCategory.SINGLE_EP -> Color(0xFFA78BFA)
    TimelineCategory.COLLABORATION -> Color(0xFF34D399)
    TimelineCategory.TOUR -> Color(0xFFFB923C)
    TimelineCategory.ACHIEVEMENT -> Color(0xFFFBBF24)
    TimelineCategory.TRANSITION -> Color(0xFFF472B6)
}

private fun categoryIcon(category: TimelineCategory): ImageVector = when (category) {
    TimelineCategory.EARLY_CAREER -> Icons.Rounded.Flag
    TimelineCategory.ALBUM -> Icons.Rounded.Album
    TimelineCategory.SINGLE_EP -> Icons.Rounded.MusicNote
    TimelineCategory.COLLABORATION -> Icons.Rounded.Group
    TimelineCategory.TOUR -> Icons.Rounded.Event
    TimelineCategory.ACHIEVEMENT -> Icons.Rounded.EmojiEvents
    TimelineCategory.TRANSITION -> Icons.Rounded.AutoAwesome
}

private fun categoryTitleRes(category: TimelineCategory): Int = when (category) {
    TimelineCategory.EARLY_CAREER -> R.string.timeline_cat_early_career
    TimelineCategory.ALBUM -> R.string.timeline_cat_album
    TimelineCategory.SINGLE_EP -> R.string.timeline_cat_single_ep
    TimelineCategory.COLLABORATION -> R.string.timeline_cat_collaboration
    TimelineCategory.TOUR -> R.string.timeline_cat_tour
    TimelineCategory.ACHIEVEMENT -> R.string.timeline_cat_achievement
    TimelineCategory.TRANSITION -> R.string.timeline_cat_transition
}

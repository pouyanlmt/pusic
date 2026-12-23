package com.music.bitchord.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.metadata.AlbumBookletData
import com.music.bitchord.data.metadata.AlbumBookletRepository
import com.music.bitchord.data.metadata.BookletCreditGroup
import com.music.bitchord.data.metadata.BookletEditorialSection
import com.music.bitchord.data.metadata.BookletImage
import com.music.bitchord.data.metadata.BookletTrackEntry
import com.music.bitchord.data.metadata.BookletTrackLyricsState
import com.music.bitchord.data.model.HEADER_ART_PX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.ui.theme.ArtworkPalette
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookletCoverAndConceptPage(
    data: AlbumBookletData,
    palette: ArtworkPalette,
    onPlayAlbum: () -> Unit = {},
    onJumpToPage: (Int) -> Unit = {},
) {
    val totalRuntime = remember(data.tracks) { formatTotalRuntime(data.tracks.mapNotNull { it.song.durationText }) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            text = stringResource(R.string.booklet_digital_edition),
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 2.6.sp,
            color = palette.accent,
            fontWeight = FontWeight.Bold,
        )

        // Collector's Gatefold Sleeve + subtle peeking vinyl disc
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .height(262.dp),
        ) {
            // Peeking vinyl edge behind the sleeve
            Box(
                modifier = Modifier
                    .offset(x = 52.dp)
                    .size(216.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.sweepGradient(
                            listOf(
                                Color(0xFF1A1A1D),
                                Color(0xFF34343A),
                                Color(0xFF151518),
                                Color(0xFF2B2B30),
                                Color(0xFF1A1A1D),
                            ),
                        ),
                    )
                    .border(2.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .border(0.75.dp, Color.White.copy(alpha = 0.08f), CircleShape),
                )
                Box(
                    modifier = Modifier
                        .size(124.dp)
                        .border(0.75.dp, Color.White.copy(alpha = 0.08f), CircleShape),
                )
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.85f)),
                )
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(palette.background),
                )
            }

            // Main square album sleeve with spine crease & gloss highlight
            Box(
                modifier = Modifier
                    .offset(x = (-24).dp)
                    .size(236.dp)
                    .shadow(26.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.elevated)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .clickable(onClick = onPlayAlbum),
            ) {
                AsyncImage(
                    model = data.coverUrl.artworkAt(HEADER_ART_PX),
                    contentDescription = data.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Glossy sleeve foil sheen + left spine fold
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                0f to Color.White.copy(alpha = 0.16f),
                                0.32f to Color.Transparent,
                                0.72f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.24f),
                            ),
                        ),
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(12.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.38f),
                                    Color.White.copy(alpha = 0.14f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = data.title,
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                color = palette.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = listOfNotNull(data.artist.takeIf { it.isNotBlank() }, data.year).joinToString(" · "),
                style = MaterialTheme.typography.titleMedium,
                color = palette.onBackgroundVariant,
                textAlign = TextAlign.Center,
            )
        }

        // Metadata stat pills
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!data.year.isNullOrBlank()) {
                BookletMetaPill(label = data.year!!, palette = palette)
            }
            if (data.tracks.isNotEmpty()) {
                BookletMetaPill(label = "${data.tracks.size} tracks", palette = palette)
            }
            if (totalRuntime != null) {
                BookletMetaPill(label = totalRuntime, palette = palette)
            }
            data.releaseInfo.labels.firstOrNull()?.let { label ->
                BookletMetaPill(label = label, palette = palette)
            }
        }

        // Quick action row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onPlayAlbum,
                color = palette.accent,
                shape = CircleShape,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("booklet_cover_play_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = palette.background,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.play),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = palette.background,
                    )
                }
            }

            BookletQuickJumpChip(
                label = stringResource(R.string.booklet_page_cd_holder),
                icon = Icons.Rounded.Album,
                palette = palette,
                onClick = { onJumpToPage(1) },
            )
            BookletQuickJumpChip(
                label = stringResource(R.string.booklet_page_story),
                icon = Icons.Rounded.AutoStories,
                palette = palette,
                onClick = { onJumpToPage(2) },
            )
            BookletQuickJumpChip(
                label = stringResource(R.string.booklet_page_tracks),
                icon = Icons.Rounded.LibraryMusic,
                palette = palette,
                onClick = { onJumpToPage(5) },
            )
        }

        EditorialCard(
            title = stringResource(R.string.booklet_intro_concept_title),
            section = data.introductionConcept,
            unavailableText = stringResource(R.string.booklet_intro_unavailable),
            palette = palette,
            dropCap = true,
        )

        if (data.verifiedSources.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 6.dp),
            ) {
                data.verifiedSources.forEach { src ->
                    Surface(
                        color = palette.elevated.copy(alpha = 0.7f),
                        shape = CircleShape,
                    ) {
                        Text(
                            text = src,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.onBackgroundVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BookletMetaPill(
    label: String,
    palette: ArtworkPalette,
) {
    Surface(
        color = palette.elevated,
        shape = CircleShape,
        modifier = Modifier.border(0.75.dp, palette.divider, CircleShape),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun BookletQuickJumpChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    palette: ArtworkPalette,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = palette.elevated,
        shape = CircleShape,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .border(0.75.dp, palette.divider, CircleShape),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.onBackground,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookletStoryAndProductionPage(
    data: AlbumBookletData,
    palette: ArtworkPalette,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        EditorialCard(
            title = stringResource(R.string.booklet_creation_story_title),
            section = data.creationStory,
            unavailableText = stringResource(R.string.booklet_story_unavailable),
            palette = palette,
            dropCap = true,
        )

        EditorialCard(
            title = stringResource(R.string.booklet_recording_production_title),
            section = data.recordingProductionNotes,
            unavailableText = stringResource(R.string.booklet_recording_unavailable),
            palette = palette,
        )

        BookletSectionBox(
            title = stringResource(R.string.booklet_studios_title),
            palette = palette,
        ) {
            if (data.recordingStudios.isEmpty()) {
                UnavailableEditorialNote(stringResource(R.string.booklet_studios_unavailable), palette)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    data.recordingStudios.forEach { studio ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.background.copy(alpha = 0.45f))
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent.copy(alpha = 0.16f)),
                            ) {
                                Icon(
                                    Icons.Rounded.Mic,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = studio.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.onBackground,
                                )
                                val sub = listOfNotNull(studio.role, studio.location, studio.dates)
                                    .joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.onBackgroundVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        BookletSectionBox(
            title = stringResource(R.string.booklet_release_info_title),
            palette = palette,
        ) {
            val info = data.releaseInfo
            val rows = listOfNotNull(
                info.releaseDate?.let { stringResource(R.string.booklet_label_release_date) to it },
                info.labels.takeIf { it.isNotEmpty() }?.let {
                    stringResource(R.string.booklet_label_record_label) to it.joinToString(", ")
                },
                info.country?.let { stringResource(R.string.booklet_label_country) to it },
                info.formats.takeIf { it.isNotEmpty() }?.let {
                    stringResource(R.string.booklet_label_formats) to it.joinToString(", ")
                },
                info.catalogNumbers.takeIf { it.isNotEmpty() }?.let {
                    stringResource(R.string.booklet_label_catalog) to it.joinToString(", ")
                },
                info.barcode?.let { stringResource(R.string.booklet_label_barcode) to it },
                info.genres.takeIf { it.isNotEmpty() }?.let {
                    stringResource(R.string.booklet_label_genres) to it.joinToString(", ")
                },
                info.editionNote?.let { stringResource(R.string.booklet_label_edition) to it },
            )
            if (rows.isEmpty()) {
                UnavailableEditorialNote(stringResource(R.string.booklet_release_info_unavailable), palette)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEachIndexed { idx, (k, v) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = k,
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.onBackgroundVariant,
                                modifier = Modifier.weight(0.38f),
                            )
                            Text(
                                text = v,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = palette.onBackground,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.62f),
                            )
                        }
                        if (idx < rows.lastIndex) {
                            HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BookletGalleryPage(
    images: List<BookletImage>,
    palette: ArtworkPalette,
    onImageClick: (BookletImage) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.booklet_gallery_title),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            color = palette.onBackground,
        )
        Text(
            text = stringResource(R.string.booklet_gallery_copyright_note),
            style = MaterialTheme.typography.bodySmall,
            color = palette.onBackgroundVariant,
        )

        if (images.isEmpty()) {
            UnavailableEditorialNote(stringResource(R.string.booklet_gallery_unavailable), palette)
        } else {
            // Hero featured artwork plate
            BookletGalleryCard(
                img = images.first(),
                idx = 0,
                aspect = 1.08f,
                palette = palette,
                onClick = { onImageClick(images.first()) },
            )
            // Remaining gallery items in a sleek 2-column grid
            val rest = images.drop(1)
            rest.chunked(2).forEachIndexed { rowIdx, pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    pair.forEachIndexed { colIdx, img ->
                        Box(Modifier.weight(1f)) {
                            BookletGalleryCard(
                                img = img,
                                idx = 1 + rowIdx * 2 + colIdx,
                                aspect = 0.92f,
                                palette = palette,
                                onClick = { onImageClick(img) },
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun BookletGalleryCard(
    img: BookletImage,
    idx: Int,
    aspect: Float,
    palette: ArtworkPalette,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = palette.elevated,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.75.dp, palette.divider, RoundedCornerShape(16.dp))
            .testTag("booklet_gallery_image_$idx"),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect),
            ) {
                AsyncImage(
                    model = img.url,
                    contentDescription = img.caption,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.55f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.45f),
                            ),
                        ),
                )
                Surface(
                    color = Color.Black.copy(alpha = 0.52f),
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                ) {
                    Icon(
                        Icons.Rounded.ZoomIn,
                        contentDescription = stringResource(R.string.booklet_view_fullscreen),
                        tint = Color.White,
                        modifier = Modifier.padding(7.dp).size(16.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = img.caption,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = img.sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun BookletCreditsPage(
    data: AlbumBookletData,
    palette: ArtworkPalette,
) {
    var query by remember { mutableStateOf("") }
    val trimmed = query.trim().lowercase()

    fun filterGroups(groups: List<BookletCreditGroup>): List<BookletCreditGroup> {
        if (trimmed.isEmpty()) return groups
        return groups.mapNotNull { g ->
            val roleMatch = g.role.lowercase().contains(trimmed)
            val matchingNames = if (roleMatch) g.names else g.names.filter { it.lowercase().contains(trimmed) }
            if (matchingNames.isNotEmpty()) g.copy(names = matchingNames) else null
        }
    }

    val writers = remember(data.songwritersAndComposers, trimmed) { filterGroups(data.songwritersAndComposers) }
    val producers = remember(data.producersAndFeatured, trimmed) { filterGroups(data.producersAndFeatured) }
    val musicians = remember(data.musiciansAndInstrumentalists, trimmed) { filterGroups(data.musiciansAndInstrumentalists) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.booklet_liner_credits_title),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            color = palette.onBackground,
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("Search writers, producers, musicians…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.onBackgroundVariant) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                    }
                }
            },
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = palette.divider,
                focusedTextColor = palette.onBackground,
                unfocusedTextColor = palette.onBackground,
                focusedContainerColor = palette.elevated.copy(alpha = 0.7f),
                unfocusedContainerColor = palette.elevated.copy(alpha = 0.5f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("booklet_credits_search"),
        )

        CreditGroupCard(
            title = stringResource(R.string.booklet_songwriters_composers),
            groups = writers,
            unavailableText = stringResource(R.string.booklet_credits_unavailable),
            palette = palette,
        )

        CreditGroupCard(
            title = stringResource(R.string.booklet_producers_featured),
            groups = producers,
            unavailableText = stringResource(R.string.booklet_credits_unavailable),
            palette = palette,
        )

        CreditGroupCard(
            title = stringResource(R.string.booklet_musicians_instrumentalists),
            groups = musicians,
            unavailableText = stringResource(R.string.booklet_credits_unavailable),
            palette = palette,
        )
    }
}

@Composable
internal fun BookletTrackCompanionPage(
    data: AlbumBookletData,
    palette: ArtworkPalette,
    currentSong: Song?,
    isPlaying: Boolean,
    onPlayTrack: (List<Song>, Int) -> Unit,
) {
    val allSongs = remember(data.tracks) { data.tracks.map { it.song } }
    var search by remember { mutableStateOf("") }
    val trimmed = search.trim().lowercase()
    val filteredEntries = remember(data.tracks, trimmed) {
        if (trimmed.isEmpty()) data.tracks.mapIndexed { idx, entry -> idx to entry }
        else data.tracks.mapIndexedNotNull { idx, entry ->
            if (entry.song.title.lowercase().contains(trimmed) ||
                entry.song.artist.lowercase().contains(trimmed)
            ) idx to entry else null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.booklet_track_by_track_title),
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                color = palette.onBackground,
            )
            if (data.tracks.isNotEmpty()) {
                BookletMetaPill(label = "${data.tracks.size}", palette = palette)
            }
        }

        if (data.tracks.size > 4) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                placeholder = { Text("Filter tracks…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.onBackgroundVariant) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                        }
                    }
                },
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.divider,
                    focusedTextColor = palette.onBackground,
                    unfocusedTextColor = palette.onBackground,
                    focusedContainerColor = palette.elevated.copy(alpha = 0.7f),
                    unfocusedContainerColor = palette.elevated.copy(alpha = 0.5f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booklet_tracks_search"),
            )
        }

        if (filteredEntries.isEmpty()) {
            UnavailableEditorialNote(stringResource(R.string.booklet_tracks_unavailable), palette)
        } else {
            filteredEntries.forEach { (originalIdx, entry) ->
                BookletTrackCompanionCard(
                    entry = entry,
                    albumTitle = data.title,
                    palette = palette,
                    isCurrentPlaying = currentSong?.videoId == entry.song.videoId && isPlaying,
                    onPlay = { onPlayTrack(allSongs, originalIdx) },
                )
            }
        }
    }
}

@Composable
private fun BookletTrackCompanionCard(
    entry: BookletTrackEntry,
    albumTitle: String,
    palette: ArtworkPalette,
    isCurrentPlaying: Boolean,
    onPlay: () -> Unit,
) {
    var expanded by remember(entry.song.videoId) { mutableStateOf(false) }
    var lyricsState by remember(entry.song.videoId) { mutableStateOf<BookletTrackLyricsState?>(null) }
    var extraCredits by remember(entry.song.videoId) { mutableStateOf<List<BookletCreditGroup>?>(null) }
    var loadingExtras by remember(entry.song.videoId) { mutableStateOf(false) }

    LaunchedEffect(expanded) {
        if (expanded && lyricsState == null) {
            loadingExtras = true
            lyricsState = AlbumBookletRepository.loadTrackLyrics(entry.song, albumTitle)
            if (entry.credits.isEmpty()) {
                extraCredits = AlbumBookletRepository.loadTrackExtraCredits(entry.song)
            }
            loadingExtras = false
        }
    }

    val combinedCredits = entry.credits.ifEmpty { extraCredits.orEmpty() }

    Surface(
        color = if (isCurrentPlaying) palette.elevated else palette.elevated.copy(alpha = 0.88f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isCurrentPlaying) 1.5.dp else 0.75.dp,
                color = if (isCurrentPlaying) palette.accent else palette.divider,
                shape = RoundedCornerShape(18.dp),
            )
            .clickable { expanded = !expanded },
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            if (isCurrentPlaying) palette.accent.copy(alpha = 0.18f)
                            else palette.background.copy(alpha = 0.4f),
                        ),
                ) {
                    if (isCurrentPlaying) {
                        Icon(
                            Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Text(
                            text = "${entry.trackNumber}".padStart(2, '0'),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Serif,
                            color = palette.accent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.song.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCurrentPlaying) palette.accent else palette.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            entry.song.artist.takeIf { it.isNotBlank() },
                            entry.song.durationText,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onBackgroundVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onPlay,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("booklet_play_track_${entry.trackNumber}"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (isCurrentPlaying) palette.accent else palette.accent.copy(alpha = 0.16f)),
                    ) {
                        Icon(
                            imageVector = if (isCurrentPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.booklet_play_track, entry.song.title),
                            tint = if (isCurrentPlaying) palette.background else palette.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("booklet_expand_track_${entry.trackNumber}"),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(R.string.booklet_track_notes_toggle),
                        tint = palette.onBackgroundVariant,
                    )
                }
            }

            if (!entry.editorialDescription.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = entry.editorialDescription!!,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 20.sp,
                    color = palette.onBackground.copy(alpha = 0.88f),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(color = palette.divider)

                    if (loadingExtras) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = palette.accent,
                            )
                            Text(
                                text = stringResource(R.string.booklet_loading_track_details),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.onBackgroundVariant,
                            )
                        }
                    } else {
                        if (combinedCredits.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                combinedCredits.forEach { group ->
                                    Text(
                                        text = "${group.role}: ${group.names.joinToString(", ")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.onBackgroundVariant,
                                    )
                                }
                            }
                        } else {
                            UnavailableEditorialNote(stringResource(R.string.booklet_track_notes_unavailable), palette)
                        }

                        val lyr = lyricsState
                        if (lyr != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Lyrics,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (lyr.available && !lyr.sourceLabel.isNullOrBlank()) {
                                        stringResource(R.string.booklet_lyrics_heading_source, lyr.sourceLabel!!)
                                    } else {
                                        stringResource(R.string.booklet_lyrics_heading)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.onBackground,
                                )
                            }
                            if (lyr.available) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.background.copy(alpha = 0.5f))
                                        .padding(14.dp),
                                ) {
                                    Text(
                                        text = lyr.lines.joinToString("\n"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Serif,
                                        lineHeight = 23.sp,
                                        color = palette.onBackground.copy(alpha = 0.9f),
                                    )
                                }
                            } else {
                                UnavailableEditorialNote(
                                    stringResource(R.string.booklet_lyrics_unavailable),
                                    palette,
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
internal fun BookletImageLightbox(
    image: BookletImage,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = if (scale > 1.2f) 1f else 2.2f
                        if (scale == 1f) offset = Offset.Zero
                    },
                    onTap = {
                        if (scale <= 1.05f) onDismiss()
                    },
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 4f)
                    scale = next
                    offset = if (next > 1f) {
                        Offset(
                            x = (offset.x + pan.x).coerceIn(-600f, 600f),
                            y = (offset.y + pan.y).coerceIn(-800f, 800f),
                        )
                    } else {
                        Offset.Zero
                    }
                }
            }
            .padding(16.dp),
    ) {
        AsyncImage(
            model = image.url,
            contentDescription = image.caption,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .align(Alignment.Center)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )

        if (scale > 1.05f) {
            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 34.dp),
            ) {
                Text(
                    text = "${(scale * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 28.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f))
                .testTag("booklet_lightbox_close"),
        ) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.close),
                tint = Color.White,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black.copy(alpha = 0.56f))
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = image.caption,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Serif,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Text(
                text = image.sourceLabel,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun EditorialCard(
    title: String,
    section: BookletEditorialSection?,
    unavailableText: String,
    palette: ArtworkPalette,
    dropCap: Boolean = false,
) {
    BookletSectionBox(title = title, palette = palette, badge = section?.sourceLabel) {
        if (section == null || section.body.isBlank()) {
            UnavailableEditorialNote(unavailableText, palette)
        } else {
            val body = section.body.trim()
            if (dropCap && body.length > 1 && body.first().isLetter()) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 28.sp,
                                color = palette.accent,
                            ),
                        ) {
                            append(body.first())
                        }
                        append(body.substring(1))
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 25.sp,
                    color = palette.onBackground.copy(alpha = 0.92f),
                )
            } else {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 25.sp,
                    color = palette.onBackground.copy(alpha = 0.92f),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreditGroupCard(
    title: String,
    groups: List<BookletCreditGroup>,
    unavailableText: String,
    palette: ArtworkPalette,
) {
    val totalCount = remember(groups) { groups.sumOf { it.names.size } }
    BookletSectionBox(
        title = title,
        palette = palette,
        badge = totalCount.takeIf { it > 0 }?.toString(),
    ) {
        if (groups.isEmpty()) {
            UnavailableEditorialNote(unavailableText, palette)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                groups.forEach { group ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = group.role,
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.accent,
                            fontWeight = FontWeight.SemiBold,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            group.names.forEach { person ->
                                Surface(
                                    color = palette.background.copy(alpha = 0.55f),
                                    shape = CircleShape,
                                    modifier = Modifier.border(0.5.dp, palette.divider, CircleShape),
                                ) {
                                    Text(
                                        text = person,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.onBackground,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookletSectionBox(
    title: String,
    palette: ArtworkPalette,
    badge: String? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        color = palette.elevated,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.75.dp, palette.divider, RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(16.dp)
                            .clip(CircleShape)
                            .background(palette.accent),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        color = palette.onBackground,
                    )
                }
                if (!badge.isNullOrBlank()) {
                    Surface(
                        color = palette.accent.copy(alpha = 0.14f),
                        shape = CircleShape,
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = palette.divider)
            content()
        }
    }
}

@Composable
private fun UnavailableEditorialNote(
    text: String,
    palette: ArtworkPalette,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        fontStyle = FontStyle.Italic,
        color = palette.onBackgroundVariant,
    )
}

@Composable
internal fun BookletVintageCdHolderPage(
    data: AlbumBookletData,
    palette: ArtworkPalette,
    currentSong: Song?,
    isPlaying: Boolean,
    onPlayTrack: (Int) -> Unit,
) {
    val rotationAnim = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (isActive) {
                val startAngle = rotationAnim.value % 360f
                rotationAnim.snapTo(startAngle)
                rotationAnim.animateTo(
                    targetValue = startAngle + 360f,
                    animationSpec = tween(10000, easing = LinearEasing),
                )
            }
        }
    }

    val activeIndex = remember(data.tracks, currentSong) {
        data.tracks.indexOfFirst { it.song.videoId == currentSong?.videoId }.takeIf { it >= 0 } ?: 0
    }
    val featuredTrack = data.tracks.getOrNull(activeIndex)?.song

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.booklet_cd_holder_title),
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                color = palette.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.booklet_cd_holder_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onBackgroundVariant,
                textAlign = TextAlign.Center,
            )
        }

        // Deluxe Jewel Case Tray with hinge ribs & iridescent holographic spinning CD
        Box(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .aspectRatio(1f)
                .shadow(28.dp, RoundedCornerShape(18.dp))
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            palette.elevated,
                            palette.background.copy(alpha = 0.94f),
                            palette.elevated,
                        ),
                    ),
                )
                .border(1.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                .clickable { onPlayTrack(activeIndex) },
            contentAlignment = Alignment.Center,
        ) {
            // Left jewel case plastic hinge ribs
            Canvas(modifier = Modifier.fillMaxSize()) {
                val spineW = size.width * 0.065f
                drawRect(
                    color = Color.Black.copy(alpha = 0.25f),
                    size = androidx.compose.ui.geometry.Size(spineW, size.height),
                )
                for (i in 1..14) {
                    val y = size.height * (i / 15f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.10f),
                        start = Offset(4f, y),
                        end = Offset(spineW - 4f, y),
                        strokeWidth = 2f,
                    )
                }
            }

            // Spinning holographic Compact Disc
            Box(
                modifier = Modifier
                    .size(244.dp)
                    .graphicsLayer { rotationZ = rotationAnim.value }
                    .shadow(18.dp, CircleShape)
                    .clip(CircleShape)
                    .background(
                        Brush.sweepGradient(
                            listOf(
                                Color(0xFFD5DCE4),
                                Color(0xFFFFFFFF),
                                Color(0xFF8FB8DE),
                                Color(0xFFE7C2E8),
                                Color(0xFFF6E6AE),
                                Color(0xFFA0E4CC),
                                Color(0xFF7D8591),
                                Color(0xFFD5DCE4),
                            ),
                        ),
                    )
                    .border(2.5.dp, Color.White.copy(alpha = 0.72f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(214.dp).border(0.75.dp, Color.Black.copy(alpha = 0.14f), CircleShape))
                Box(Modifier.size(182.dp).border(0.75.dp, Color.White.copy(alpha = 0.24f), CircleShape))
                Box(Modifier.size(150.dp).border(0.75.dp, Color.Black.copy(alpha = 0.12f), CircleShape))
                Box(Modifier.size(120.dp).border(0.75.dp, Color.Black.copy(alpha = 0.10f), CircleShape))

                // Center Album Artwork Label
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .shadow(10.dp, CircleShape)
                        .clip(CircleShape)
                        .background(palette.elevated)
                        .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                ) {
                    AsyncImage(
                        model = data.coverUrl.artworkAt(HEADER_ART_PX),
                        contentDescription = data.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Clear Center Spindle Hub
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.35f))
                        .border(1.dp, Color.White.copy(alpha = 0.8f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(palette.background),
                    )
                }
            }

            // Floating Play / Active pill
            Surface(
                color = palette.accent,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = palette.background,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (isPlaying) "Spinning · Now Playing" else stringResource(R.string.booklet_cd_eject_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.background,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Featured track readout + quick disc track switcher
        if (featuredTrack != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = featuredTrack.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = palette.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = featuredTrack.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onBackgroundVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (data.tracks.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                data.tracks.forEachIndexed { idx, entry ->
                    val active = idx == activeIndex && currentSong != null
                    Surface(
                        onClick = { onPlayTrack(idx) },
                        color = if (active) palette.accent else palette.elevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(
                                width = if (active) 0.dp else 0.75.dp,
                                color = palette.divider,
                                shape = RoundedCornerShape(12.dp),
                            ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "${entry.trackNumber}".padStart(2, '0'),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (active) palette.background else palette.accent,
                            )
                            Text(
                                text = entry.song.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) palette.background else palette.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(88.dp),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        BookletSectionBox(
            title = stringResource(R.string.booklet_release_info_title),
            palette = palette,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val catalog = data.releaseInfo.catalogNumbers.firstOrNull()
                if (!catalog.isNullOrBlank()) {
                    Text(
                        text = "Catalog: $catalog",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onBackgroundVariant,
                    )
                }
                Text(
                    text = listOfNotNull(
                        data.year?.let { "Released $it" },
                        "Digital Collector's Edition",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onBackgroundVariant,
                )
                Text(
                    text = "${data.tracks.size} tracks",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onBackgroundVariant,
                )
            }
        }
    }
}

private fun formatTotalRuntime(durations: List<String>): String? {
    var totalSeconds = 0
    var parsedCount = 0
    for (raw in durations) {
        val parts = raw.trim().split(":").mapNotNull { it.toIntOrNull() }
        if (parts.size == 2) {
            totalSeconds += parts[0] * 60 + parts[1]
            parsedCount++
        } else if (parts.size == 3) {
            totalSeconds += parts[0] * 3600 + parts[1] * 60 + parts[2]
            parsedCount++
        }
    }
    if (parsedCount == 0 || totalSeconds <= 0) return null
    val hours = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    return if (hours > 0) "${hours}h ${mins}m" else "$mins min"
}

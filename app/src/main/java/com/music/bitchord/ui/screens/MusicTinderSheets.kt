package com.music.bitchord.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.SongInfo
import com.music.bitchord.data.SongInfoRepository
import com.music.bitchord.data.compactCount
import com.music.bitchord.data.model.CARD_ART_PX
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.tinder.MusicTinderRecommender
import com.music.bitchord.data.tinder.MusicTinderStore
import com.music.bitchord.data.tinder.TinderCardItem
import com.music.bitchord.data.tinder.TinderDiscoveryEntry
import com.music.bitchord.data.tinder.TinderEnergyLevel
import com.music.bitchord.data.tinder.TinderFilterPreferences
import com.music.bitchord.data.tinder.TinderSwipeAction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TinderTrackInfoSheet(
    card: TinderCardItem,
    onDismiss: () -> Unit,
    onPlayPreview: (Song) -> Unit,
    onOpenArtist: (String?, String) -> Unit,
    onOpenAlbum: (String, String, String, String?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var info by remember(card.song.videoId) { mutableStateOf<SongInfo?>(null) }
    var loading by remember(card.song.videoId) { mutableStateOf(true) }

    LaunchedEffect(card.song.videoId) {
        loading = true
        info = runCatching { SongInfoRepository.load(card.song) }.getOrNull()
        loading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AsyncImage(
                    model = card.song.thumbnailUrl.artworkAt(CARD_ART_PX),
                    contentDescription = card.song.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.song.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = card.song.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val albumLabel = info?.album ?: card.song.albumName
                    if (!albumLabel.isNullOrBlank()) {
                        Text(
                            text = albumLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = card.reason,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onPlayPreview(card.song) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("tinder_info_play_button"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tinder_play_preview))
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenArtist(card.song.artistId, card.song.artist)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("tinder_info_open_artist"),
                ) {
                    Icon(Icons.Rounded.Person, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tinder_open_artist), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            val albumId = card.song.albumId
            if (!albumId.isNullOrBlank()) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenAlbum(
                            albumId,
                            info?.album ?: card.song.albumName ?: card.song.title,
                            card.song.artist,
                            card.song.thumbnailUrl,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("tinder_info_open_album"),
                ) {
                    Icon(Icons.Rounded.Album, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.tinder_open_album))
                }
            }

            if (loading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.tinder_loading_track_info),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val stats = listOfNotNull(
                    card.genre?.let { stringResource(R.string.tinder_meta_genre) to it },
                    (info?.releaseDate ?: info?.releaseYear ?: card.releaseYear)?.let {
                        stringResource(R.string.tinder_meta_released) to it
                    },
                    card.song.durationText?.let { stringResource(R.string.tinder_meta_duration) to it },
                    info?.views?.let { stringResource(R.string.tinder_meta_plays) to compactCount(it) },
                    info?.likes?.let { stringResource(R.string.tinder_meta_likes) to compactCount(it) },
                )
                if (stats.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        stats.forEach { (k, v) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = k,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = v,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                val credits = info?.credits.orEmpty()
                if (credits.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = stringResource(R.string.tinder_credits_heading),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    credits.forEach { c ->
                        Column {
                            Text(
                                text = c.role,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = c.text,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TinderFiltersSheet(
    current: TinderFilterPreferences,
    onApply: (TinderFilterPreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var genres by remember(current) { mutableStateOf(current.genres) }
    var mood by remember(current) { mutableStateOf(current.mood) }
    var energy by remember(current) { mutableStateOf(current.energy) }
    var decade by remember(current) { mutableStateOf(current.decade) }
    var language by remember(current) { mutableStateOf(current.language) }
    var preferredArtists by remember(current) { mutableStateOf(current.preferredArtists) }
    var artistInput by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.tinder_filters_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(
                    onClick = {
                        genres = emptyList()
                        mood = null
                        energy = TinderEnergyLevel.ANY
                        decade = null
                        language = null
                        preferredArtists = emptyList()
                    },
                    modifier = Modifier.testTag("tinder_reset_filters_button"),
                ) {
                    Text(stringResource(R.string.tinder_reset))
                }
            }

            Text(stringResource(R.string.tinder_filter_genres), style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MusicTinderRecommender.POPULAR_GENRES.forEach { item ->
                    val selected = item in genres
                    FilterChip(
                        selected = selected,
                        onClick = {
                            genres = if (selected) genres - item else (genres + item).takeLast(4)
                        },
                        label = { Text(item) },
                    )
                }
            }

            Text(stringResource(R.string.tinder_filter_mood), style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MusicTinderRecommender.MOODS.forEach { item ->
                    val selected = mood == item
                    FilterChip(
                        selected = selected,
                        onClick = { mood = if (selected) null else item },
                        label = { Text(item) },
                    )
                }
            }

            Text(stringResource(R.string.tinder_filter_energy), style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TinderEnergyLevel.entries.forEach { level ->
                    FilterChip(
                        selected = energy == level,
                        onClick = { energy = level },
                        label = { Text(level.label) },
                    )
                }
            }

            Text(stringResource(R.string.tinder_filter_decade), style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MusicTinderRecommender.DECADES.forEach { item ->
                    val selected = decade == item
                    FilterChip(
                        selected = selected,
                        onClick = { decade = if (selected) null else item },
                        label = { Text(item) },
                    )
                }
            }

            Text(stringResource(R.string.tinder_filter_language), style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MusicTinderRecommender.LANGUAGES.forEach { item ->
                    val selected = language == item
                    FilterChip(
                        selected = selected,
                        onClick = { language = if (selected) null else item },
                        label = { Text(item) },
                    )
                }
            }

            Text(stringResource(R.string.tinder_filter_artists), style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = artistInput,
                    onValueChange = { artistInput = it },
                    placeholder = { Text(stringResource(R.string.tinder_artist_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val trimmed = artistInput.trim()
                        if (trimmed.isNotEmpty() && trimmed !in preferredArtists) {
                            preferredArtists = preferredArtists + trimmed
                            artistInput = ""
                        }
                    },
                    enabled = artistInput.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.tinder_add))
                }
            }
            if (preferredArtists.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    preferredArtists.forEach { artist ->
                        FilterChip(
                            selected = true,
                            onClick = { preferredArtists = preferredArtists - artist },
                            label = { Text(artist) },
                            trailingIcon = {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.remove_item),
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }
            }

            Button(
                onClick = {
                    onApply(
                        TinderFilterPreferences(
                            genres = genres,
                            mood = mood,
                            energy = energy,
                            decade = decade,
                            language = language,
                            preferredArtists = preferredArtists,
                        ),
                    )
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("tinder_apply_filters_button"),
            ) {
                Text(stringResource(R.string.tinder_apply_filters))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TinderCollectionsSheet(
    likedSongs: List<TinderDiscoveryEntry>,
    history: List<TinderDiscoveryEntry>,
    rejectedCount: Int,
    onDismiss: () -> Unit,
    onPlaySong: (Song) -> Unit,
    onCreatePlaylist: (List<Song>) -> Unit,
    onRemoveLiked: (String) -> Unit,
    onResetSkipped: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            SegmentedControl(
                options = listOf(
                    stringResource(R.string.tinder_liked_tab, likedSongs.size),
                    stringResource(R.string.tinder_history_tab, history.size),
                ),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tinder_collections_segmented"),
            )

            Spacer(Modifier.height(12.dp))

            if (selectedTab == 0) {
                if (likedSongs.isNotEmpty()) {
                    Button(
                        onClick = {
                            onCreatePlaylist(likedSongs.map { it.song.toSong() })
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("tinder_create_playlist_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.tinder_turn_into_playlist, likedSongs.size))
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (likedSongs.isEmpty()) {
                    EmptyTinderListNote(stringResource(R.string.tinder_no_liked_yet))
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                    ) {
                        items(likedSongs, key = { it.id }) { entry ->
                            TinderEntryRow(
                                entry = entry,
                                showDelete = true,
                                onPlay = { onPlaySong(entry.song.toSong()) },
                                onDelete = { onRemoveLiked(entry.song.videoId) },
                            )
                        }
                    }
                }
            } else {
                if (rejectedCount > 0 || history.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (rejectedCount > 0) {
                            OutlinedButton(
                                onClick = onResetSkipped,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("tinder_reset_skipped_button"),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.tinder_reset_skipped, rejectedCount),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (history.isNotEmpty()) {
                            TextButton(
                                onClick = { MusicTinderStore.clearHistory() },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.clear))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (history.isEmpty()) {
                    EmptyTinderListNote(stringResource(R.string.tinder_no_history_yet))
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                    ) {
                        items(history, key = { it.id }) { entry ->
                            TinderEntryRow(
                                entry = entry,
                                showDelete = false,
                                onPlay = { onPlaySong(entry.song.toSong()) },
                                onDelete = {},
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun EmptyTinderListNote(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TinderEntryRow(
    entry: TinderDiscoveryEntry,
    showDelete: Boolean,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
) {
    val song = entry.song
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onPlay)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = song.thumbnailUrl.artworkAt(ROW_ART_PX),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(song.artist.takeIf { it.isNotBlank() }, entry.genre).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = if (entry.action == TinderSwipeAction.LIKE) Icons.Rounded.Favorite else Icons.Rounded.Close,
            contentDescription = null,
            tint = if (entry.action == TinderSwipeAction.LIKE) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(18.dp),
        )
        if (showDelete) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.remove_item),
                )
            }
        }
    }
}

package com.music.bitchord.ui.screens

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.ai.AiPlaylistRepository
import com.music.bitchord.data.ai.GeneratedAiPlaylist
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.ui.components.PAGE_GUTTER
import com.music.bitchord.ui.components.SearchPlayingBars
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val TAG = "AiPlaylistViewModel"

sealed interface AiPlaylistUiState {
    data object Idle : AiPlaylistUiState
    data class Generating(val bytesReceived: Int) : AiPlaylistUiState
    data class ResolvingTracks(val playlistTitle: String, val trackCount: Int) : AiPlaylistUiState
    data class Success(val playlist: GeneratedAiPlaylist, val saved: Boolean = false) : AiPlaylistUiState
    data class Error(val message: String) : AiPlaylistUiState
}

class AiPlaylistViewModel : ViewModel() {
    private val _uiState = MutableStateFlow<AiPlaylistUiState>(AiPlaylistUiState.Idle)
    val uiState: StateFlow<AiPlaylistUiState> = _uiState.asStateFlow()

    fun generate(prompt: String, trackCount: Int) {
        val clean = prompt.trim()
        if (clean.isEmpty()) {
            _uiState.value = AiPlaylistUiState.Error("Please tell Pusic what kind of playlist you want.")
            return
        }
        viewModelScope.launch {
            _uiState.value = AiPlaylistUiState.Generating(0)
            try {
                val draft = AiPlaylistRepository.generateSuggestions(
                    userNeed = clean,
                    trackCount = trackCount,
                    onStreamChunk = { accumulated ->
                        _uiState.value = AiPlaylistUiState.Generating(accumulated.length)
                    },
                )
                _uiState.value = AiPlaylistUiState.ResolvingTracks(
                    playlistTitle = draft.title,
                    trackCount = draft.suggestions.size,
                )
                val resolved = AiPlaylistRepository.resolveTracks(draft)
                _uiState.value = AiPlaylistUiState.Success(resolved, saved = false)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI playlist generation timed out", e)
                _uiState.value = AiPlaylistUiState.Error("Playlist generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI playlist generation failed", e)
                _uiState.value = AiPlaylistUiState.Error(
                    e.localizedMessage ?: "Could not generate playlist right now.",
                )
            }
        }
    }

    fun removeTrack(videoId: String) {
        val current = _uiState.value as? AiPlaylistUiState.Success ?: return
        val remaining = current.playlist.tracks.filterNot { it.song.videoId == videoId }
        _uiState.value = current.copy(
            playlist = current.playlist.copy(tracks = remaining),
            saved = false,
        )
    }

    fun markSaved() {
        val current = _uiState.value as? AiPlaylistUiState.Success ?: return
        _uiState.value = current.copy(saved = true)
    }
}

private data class VibePreset(
    val prompt: String,
    val icon: ImageVector,
    val accent: Color,
)

private val PRESET_NEEDS = listOf(
    VibePreset(
        prompt = "Upbeat workout energy with driving rhythm",
        icon = Icons.Rounded.Bolt,
        accent = Color(0xFFFF7A59),
    ),
    VibePreset(
        prompt = "Cozy rainy evening acoustic & lo-fi calm",
        icon = Icons.Rounded.NightsStay,
        accent = Color(0xFF38BDF8),
    ),
    VibePreset(
        prompt = "Feel-good 90s nostalgia road trip sing-along",
        icon = Icons.Rounded.DirectionsCar,
        accent = Color(0xFFF59E0B),
    ),
    VibePreset(
        prompt = "Deep instrumental focus for studying or reading",
        icon = Icons.Rounded.AutoStories,
        accent = Color(0xFF10B981),
    ),
    VibePreset(
        prompt = "Warm nostalgic golden oldies for relaxing afternoon",
        icon = Icons.Rounded.Album,
        accent = Color(0xFFEC4899),
    ),
    VibePreset(
        prompt = "Late night synthwave & atmospheric chill drive",
        icon = Icons.Rounded.GraphicEq,
        accent = Color(0xFF8B5CF6),
    ),
)

private val TRACK_COUNT_OPTIONS = listOf(8, 12, 16, 20)
private val TelegramSky = Color(0xFF2AABEE)
private val StudioAmber = Color(0xFFFF7A59)
private val StudioViolet = Color(0xFF8B5CF6)

@Composable
fun AiPlaylistGeneratorScreen(
    currentSong: Song?,
    isPlaying: Boolean,
    onPlayTracks: (List<Song>, Int) -> Unit,
    onSavePlaylist: (title: String, songs: List<Song>, onSaved: () -> Unit) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onSendToTelegram: (title: String, songs: List<Song>) -> Unit = { _, _ -> },
    aiViewModel: AiPlaylistViewModel = viewModel(),
) {
    val uiState by aiViewModel.uiState.collectAsStateWithLifecycle()
    var promptInput by rememberSaveable { mutableStateOf("") }
    var selectedCount by rememberSaveable { mutableIntStateOf(12) }

    val isBusy = uiState is AiPlaylistUiState.Generating || uiState is AiPlaylistUiState.ResolvingTracks

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("ai_playlist_screen"),
        contentPadding = PaddingValues(
            start = PAGE_GUTTER,
            end = PAGE_GUTTER,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "hero") {
            StudioHeroHeader()
        }

        item(key = "prompt_box") {
            StudioComposerCard(
                promptInput = promptInput,
                onPromptChange = { promptInput = it },
                selectedCount = selectedCount,
                onSelectCount = { selectedCount = it },
                isBusy = isBusy,
                onGenerate = { aiViewModel.generate(promptInput, selectedCount) },
            )
        }

        when (val state = uiState) {
            AiPlaylistUiState.Idle -> Unit

            is AiPlaylistUiState.Generating -> {
                item(key = "generating_status") {
                    StudioStatusCard(
                        title = stringResource(R.string.ai_playlist_status_curating),
                        subtitle = if (state.bytesReceived > 0) {
                            stringResource(R.string.ai_playlist_status_streaming)
                        } else {
                            null
                        },
                    )
                }
            }

            is AiPlaylistUiState.ResolvingTracks -> {
                item(key = "resolving_status") {
                    StudioStatusCard(
                        title = state.playlistTitle,
                        subtitle = stringResource(R.string.ai_playlist_status_matching, state.trackCount),
                    )
                }
            }

            is AiPlaylistUiState.Error -> {
                item(key = "error_card") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_playlist_error_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            OutlinedButton(
                                onClick = { aiViewModel.generate(promptInput, selectedCount) },
                                enabled = promptInput.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                }
            }

            is AiPlaylistUiState.Success -> {
                val playlist = state.playlist
                val songs = playlist.tracks.map { it.song }

                item(key = "result_header") {
                    MixtapeResultCard(
                        playlist = playlist,
                        songs = songs,
                        saved = state.saved,
                        onPlayAll = { if (songs.isNotEmpty()) onPlayTracks(songs, 0) },
                        onSave = {
                            if (songs.isNotEmpty() && !state.saved) {
                                onSavePlaylist(playlist.title, songs) {
                                    aiViewModel.markSaved()
                                }
                            }
                        },
                        onSendToTelegram = {
                            if (songs.isNotEmpty()) {
                                onSendToTelegram(playlist.title, songs)
                            }
                        },
                    )
                }

                itemsIndexed(
                    items = playlist.tracks,
                    key = { _, item -> item.song.videoId },
                ) { index, item ->
                    val isCurrent = currentSong?.videoId == item.song.videoId
                    CuratedTrackRow(
                        index = index,
                        song = item.song,
                        reason = item.reason,
                        isCurrent = isCurrent,
                        isPlaying = isPlaying,
                        onClick = { onPlayTracks(songs, index) },
                        onRemove = { aiViewModel.removeTrack(item.song.videoId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioHeroHeader() {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    val heroBrush = Brush.linearGradient(
        colors = listOf(
            primary.copy(alpha = 0.24f),
            StudioViolet.copy(alpha = 0.20f),
            StudioAmber.copy(alpha = 0.16f),
        ),
    )
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = container,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(
                    primary.copy(alpha = 0.35f),
                    StudioViolet.copy(alpha = 0.25f),
                    StudioAmber.copy(alpha = 0.25f),
                ),
            ),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroBrush),
        ) {
            Canvas(
                modifier = Modifier
                    .matchParentSize(),
            ) {
                val vinylCenter = Offset(size.width * 0.90f, size.height * 0.22f)
                val baseRadius = size.minDimension * 0.45f
                drawCircle(
                    color = primary.copy(alpha = 0.12f),
                    radius = baseRadius * 1.45f,
                    center = vinylCenter,
                )
                drawCircle(
                    color = tertiary.copy(alpha = 0.14f),
                    radius = baseRadius,
                    center = vinylCenter,
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawCircle(
                    color = StudioAmber.copy(alpha = 0.18f),
                    radius = baseRadius * 0.58f,
                    center = vinylCenter,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = primary.copy(alpha = 0.22f),
                    radius = baseRadius * 0.22f,
                    center = vinylCenter,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = primary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, primary.copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.ai_playlist_studio_badge),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = primary,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.ai_playlist_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.ai_playlist_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioComposerCard(
    promptInput: String,
    onPromptChange: (String) -> Unit,
    selectedCount: Int,
    onSelectCount: (Int) -> Unit,
    isBusy: Boolean,
    onGenerate: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = promptInput,
                onValueChange = onPromptChange,
                label = { Text(stringResource(R.string.ai_playlist_prompt_label)) },
                placeholder = { Text(stringResource(R.string.ai_playlist_prompt_placeholder)) },
                minLines = 3,
                maxLines = 5,
                enabled = !isBusy,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f),
                ),
                trailingIcon = {
                    if (promptInput.isNotEmpty() && !isBusy) {
                        IconButton(
                            onClick = { onPromptChange("") },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.clear),
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_playlist_prompt_input"),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.ai_playlist_ideas_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PRESET_NEEDS.forEachIndexed { idx, preset ->
                        val selected = promptInput == preset.prompt
                        val pillContainer by animateColorAsState(
                            targetValue = if (selected) {
                                preset.accent.copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            label = "preset_pill_bg",
                        )
                        val pillBorderColor by animateColorAsState(
                            targetValue = if (selected) {
                                preset.accent.copy(alpha = 0.75f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            },
                            label = "preset_pill_border",
                        )
                        Surface(
                            onClick = { if (!isBusy) onPromptChange(preset.prompt) },
                            shape = RoundedCornerShape(16.dp),
                            color = pillContainer,
                            border = BorderStroke(1.dp, pillBorderColor),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("ai_playlist_idea_chip_$idx"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = preset.icon,
                                    contentDescription = null,
                                    tint = preset.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = preset.prompt,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.ai_playlist_length_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TRACK_COUNT_OPTIONS.forEach { count ->
                            val selected = selectedCount == count
                            Surface(
                                onClick = { if (!isBusy) onSelectCount(count) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) primary else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("ai_playlist_count_$count"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "$count",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val canGenerate = !isBusy && promptInput.isNotBlank()
            val ctaBrush = if (canGenerate) {
                Brush.horizontalGradient(listOf(primary, StudioViolet))
            } else {
                Brush.horizontalGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerHighest,
                        MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                )
            }
            val ctaContentColor = if (canGenerate) {
                Color.White
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            }
            Surface(
                onClick = onGenerate,
                enabled = canGenerate,
                shape = RoundedCornerShape(18.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ctaBrush)
                    .testTag("ai_playlist_generate_button"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(10.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = ctaContentColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = stringResource(
                            if (isBusy) R.string.ai_playlist_generating_btn else R.string.ai_playlist_generate_btn,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ctaContentColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioStatusCard(
    title: String,
    subtitle: String?,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MixtapeResultCard(
    playlist: GeneratedAiPlaylist,
    songs: List<Song>,
    saved: Boolean,
    onPlayAll: () -> Unit,
    onSave: () -> Unit,
    onSendToTelegram: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val headerBrush = Brush.linearGradient(
        listOf(
            primary.copy(alpha = 0.16f),
            StudioViolet.copy(alpha = 0.12f),
            MaterialTheme.colorScheme.surfaceContainer,
        ),
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBrush)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MixtapeArtworkCollage(songs = songs)

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = primary.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = playlist.vibeSummary.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = stringResource(R.string.ai_playlist_tracks_badge, songs.size),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Text(
                        text = playlist.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (playlist.description.isNotBlank()) {
                Text(
                    text = playlist.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onPlayAll,
                    enabled = songs.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ai_playlist_play_all_button"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.play_all), fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = onSave,
                    enabled = songs.isNotEmpty() && !saved,
                    shape = RoundedCornerShape(14.dp),
                    colors = if (saved) {
                        ButtonDefaults.outlinedButtonColors(
                            disabledContentColor = primary,
                        )
                    } else {
                        ButtonDefaults.outlinedButtonColors()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ai_playlist_save_button"),
                ) {
                    Icon(
                        imageVector = if (saved) Icons.Rounded.Check else Icons.Rounded.PlaylistAdd,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (saved) R.string.ai_playlist_saved_btn else R.string.ai_playlist_save_btn,
                        ),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Surface(
                onClick = onSendToTelegram,
                enabled = songs.isNotEmpty(),
                shape = RoundedCornerShape(14.dp),
                color = TelegramSky.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, TelegramSky.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("ai_playlist_telegram_button"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_telegram),
                        contentDescription = null,
                        tint = TelegramSky,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.telegram_send_playlist_to_bot),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = TelegramSky,
                    )
                }
            }
        }
    }
}

@Composable
private fun MixtapeArtworkCollage(songs: List<Song>) {
    val urls = songs.mapNotNull { it.thumbnailUrl?.takeIf { u -> u.isNotBlank() } }.distinct().take(4)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        modifier = Modifier.size(84.dp),
    ) {
        when {
            urls.size >= 4 -> {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        AsyncImage(
                            model = urls[0].artworkAt(ROW_ART_PX),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        AsyncImage(
                            model = urls[1].artworkAt(ROW_ART_PX),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        AsyncImage(
                            model = urls[2].artworkAt(ROW_ART_PX),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        AsyncImage(
                            model = urls[3].artworkAt(ROW_ART_PX),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
            urls.isNotEmpty() -> {
                AsyncImage(
                    model = urls.first().artworkAt(ROW_ART_PX),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                                    StudioViolet.copy(alpha = 0.3f),
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CuratedTrackRow(
    index: Int,
    song: Song,
    reason: String,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val containerColor = if (isCurrent) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (isCurrent) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = (index + 1).toString().padStart(2, '0'),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                },
                modifier = Modifier.width(26.dp),
            )

            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                AsyncImage(
                    model = song.thumbnailUrl.artworkAt(ROW_ART_PX),
                    contentDescription = song.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (isCurrent && isPlaying) {
                    SearchPlayingBars(Modifier.align(Alignment.Center))
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                AnimatedVisibility(
                    visible = reason.isNotBlank(),
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("ai_playlist_remove_$index"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.remove_item),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

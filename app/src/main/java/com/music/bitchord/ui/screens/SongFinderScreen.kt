package com.music.bitchord.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.music.bitchord.R
import com.music.bitchord.data.ai.SimilaritySearchResult
import com.music.bitchord.data.ai.SongSimilarityFinder
import com.music.bitchord.data.audio.VoiceClipRecorder
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class FinderInputTab { LYRICS, VOICE }

sealed interface SongFinderUiState {
    data object Idle : SongFinderUiState
    data class Analyzing(val isAudio: Boolean) : SongFinderUiState
    data class Success(val result: SimilaritySearchResult) : SongFinderUiState
    data class Error(val message: String, val lastLyricQuery: String? = null) : SongFinderUiState
}

class SongFinderViewModel : ViewModel() {
    private val _uiState = MutableStateFlow<SongFinderUiState>(SongFinderUiState.Idle)
    val uiState: StateFlow<SongFinderUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var lastAudioBytes: ByteArray? = null

    fun searchLyrics(query: String) {
        val cleaned = query.trim()
        if (cleaned.length < 3) {
            _uiState.value = SongFinderUiState.Error(
                message = "Please type at least a few words of a lyric.",
                lastLyricQuery = cleaned,
            )
            return
        }
        lastAudioBytes = null
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.value = SongFinderUiState.Analyzing(isAudio = false)
            SongSimilarityFinder.findByLyrics(cleaned).fold(
                onSuccess = { _uiState.value = SongFinderUiState.Success(it) },
                onFailure = { err ->
                    _uiState.value = SongFinderUiState.Error(
                        message = err.message ?: "Could not match lyrics right now. Please try again.",
                        lastLyricQuery = cleaned,
                    )
                },
            )
        }
    }

    fun searchAudio(bytes: ByteArray, mimeType: String = VoiceClipRecorder.AUDIO_MIME_TYPE) {
        lastAudioBytes = bytes
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.value = SongFinderUiState.Analyzing(isAudio = true)
            SongSimilarityFinder.findByAudio(bytes, mimeType).fold(
                onSuccess = { _uiState.value = SongFinderUiState.Success(it) },
                onFailure = { err ->
                    _uiState.value = SongFinderUiState.Error(
                        message = err.message ?: "Could not recognize that clip. Please try again.",
                        lastLyricQuery = null,
                    )
                },
            )
        }
    }

    fun retryLast() {
        val current = _uiState.value
        if (current is SongFinderUiState.Error && !current.lastLyricQuery.isNullOrBlank()) {
            searchLyrics(current.lastLyricQuery)
            return
        }
        val audio = lastAudioBytes
        if (audio != null) {
            searchAudio(audio)
        } else {
            _uiState.value = SongFinderUiState.Idle
        }
    }

    fun showError(message: String) {
        _uiState.value = SongFinderUiState.Error(message = message)
    }

    fun cancelAnalysis() {
        activeJob?.cancel()
        activeJob = null
        if (_uiState.value is SongFinderUiState.Analyzing) {
            _uiState.value = SongFinderUiState.Idle
        }
    }
}

private val VOICE_HINTS = listOf(
    "Sing a chorus line out loud",
    "Hum the melody you can't stop hearing",
    "Hold your phone near a speaker",
)

@Composable
fun SongFinderScreen(
    currentSong: Song?,
    isPlaying: Boolean,
    isTelegramConfigured: Boolean,
    onPlayMatch: (List<Song>, Int) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onSendToTelegram: (Song) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: SongFinderViewModel = viewModel(),
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var activeTab by rememberSaveable { mutableStateOf(FinderInputTab.LYRICS) }
    var lyricInput by rememberSaveable { mutableStateOf("") }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionDeniedOnce by rememberSaveable { mutableStateOf(false) }

    val recorder = remember(context) { VoiceClipRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var amplitude by remember { mutableFloatStateOf(0f) }

    val recordTooShortMessage = stringResource(R.string.song_finder_record_too_short)

    fun finishRecordingAndSearch() {
        if (!isRecording) return
        isRecording = false
        amplitude = 0f
        val recorded = recorder.stopAndRead()
        if (recorded == null || recorded.second < VoiceClipRecorder.MIN_RECORD_DURATION_MS || recorded.first.size < 1024) {
            viewModel.showError(recordTooShortMessage)
            return
        }
        viewModel.searchAudio(recorded.first, VoiceClipRecorder.AUDIO_MIME_TYPE)
    }

    fun startVoiceRecording() {
        recorder.start().fold(
            onSuccess = {
                isRecording = true
                elapsedSeconds = 0
                amplitude = 0.12f
            },
            onFailure = { err ->
                isRecording = false
                viewModel.showError(
                    context.getString(
                        R.string.song_finder_record_error,
                        err.message ?: "unknown error",
                    ),
                )
            },
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            permissionDeniedOnce = false
            startVoiceRecording()
        } else {
            permissionDeniedOnce = true
        }
    }

    LaunchedEffect(isRecording) {
        if (!isRecording) return@LaunchedEffect
        while (isRecording) {
            val elapsed = recorder.elapsedMs
            elapsedSeconds = (elapsed / 1000L).toInt().coerceIn(0, 15)
            amplitude = (amplitude * 0.42f) + (recorder.normalizedAmplitude() * 0.58f)
            if (elapsed >= VoiceClipRecorder.MAX_RECORD_DURATION_MS) {
                finishRecordingAndSearch()
                break
            }
            delay(75L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            recorder.cancel()
        }
    }

    val isAnalyzing = uiState is SongFinderUiState.Analyzing
    val allMatchedSongs = remember(uiState) {
        (uiState as? SongFinderUiState.Success)?.result?.matches?.map { it.song }.orEmpty()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Live drifting atmospheric stage lighting behind the entire screen
        FinderStageBackdrop(
            isActive = isAnalyzing || isRecording,
            isRecording = isRecording,
            modifier = Modifier.fillMaxSize(),
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("song_finder_screen"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 10.dp,
                bottom = contentPadding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    VinylRadarHeroHeader(
                        isSpinningFast = isAnalyzing || isRecording,
                        isRecording = isRecording,
                    )

                    FinderModeToggle(
                        activeTab = activeTab,
                        onSelect = { tab ->
                            if (isRecording && tab != FinderInputTab.VOICE) {
                                recorder.cancel()
                                isRecording = false
                                amplitude = 0f
                            }
                            activeTab = tab
                        },
                    )
                }
            }

            item(key = "deck") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp),
                ) {
                    AnimatedContent(
                        targetState = activeTab,
                        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                        label = "finder_deck_tab",
                    ) { tab ->
                        when (tab) {
                            FinderInputTab.LYRICS -> LyricStudioDeck(
                                lyricText = lyricInput,
                                onValueChange = { lyricInput = it },
                                isLoading = isAnalyzing,
                                onSearch = {
                                    keyboard?.hide()
                                    viewModel.searchLyrics(lyricInput)
                                },
                            )

                            FinderInputTab.VOICE -> VoiceRadarDeck(
                                isRecording = isRecording,
                                isAnalyzing = isAnalyzing,
                                elapsedSeconds = elapsedSeconds,
                                amplitude = amplitude,
                                hasMicPermission = hasMicPermission,
                                permissionDeniedOnce = permissionDeniedOnce,
                                onRecordClick = {
                                    if (isRecording) {
                                        finishRecordingAndSearch()
                                    } else if (hasMicPermission) {
                                        startVoiceRecording()
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                onCancelRecording = {
                                    recorder.cancel()
                                    isRecording = false
                                    amplitude = 0f
                                },
                                onRequestPermission = {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                            )
                        }
                    }
                }
            }

            when (val state = uiState) {
                SongFinderUiState.Idle -> {
                    item(key = "how_it_works") {
                        FinderHowItWorksStrip()
                    }
                }

                is SongFinderUiState.Analyzing -> {
                    item(key = "scanning") {
                        ScanningEqualizerCard(
                            isAudio = state.isAudio,
                            onCancel = { scope.launch { viewModel.cancelAnalysis() } },
                        )
                    }
                }

                is SongFinderUiState.Error -> {
                    item(key = "error") {
                        FinderErrorCard(
                            message = state.message,
                            onRetry = { viewModel.retryLast() },
                        )
                    }
                }

                is SongFinderUiState.Success -> {
                    val matches = state.result.matches
                    if (matches.isNotEmpty()) {
                        item(key = "results_banner") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 600.dp)
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "TOP ${matches.size} REVEAL",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 1.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.song_finder_ranked_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        // #1 Hero Spotlight Winner
                        item(key = "winner_${matches[0].song.videoId}") {
                            WinnerSpotlightCard(
                                match = matches[0],
                                resultSummary = state.result,
                                isCurrentlyPlaying = currentSong?.videoId == matches[0].song.videoId && isPlaying,
                                isTelegramConfigured = isTelegramConfigured,
                                onPlay = { onPlayMatch(allMatchedSongs, 0) },
                                onQueue = { onAddToQueue(matches[0].song) },
                                onSendTelegram = { onSendToTelegram(matches[0].song) },
                            )
                        }

                        // #2–#5 Magazine Chart Runner-Ups
                        if (matches.size > 1) {
                            itemsIndexed(
                                items = matches.drop(1),
                                key = { idx, match -> "${match.song.videoId}_${idx + 1}" },
                            ) { idx, match ->
                                val actualIndex = idx + 1
                                RunnerUpChartCard(
                                    rank = actualIndex + 1,
                                    match = match,
                                    isCurrentlyPlaying = currentSong?.videoId == match.song.videoId && isPlaying,
                                    isTelegramConfigured = isTelegramConfigured,
                                    onPlay = { onPlayMatch(allMatchedSongs, actualIndex) },
                                    onQueue = { onAddToQueue(match.song) },
                                    onSendTelegram = { onSendToTelegram(match.song) },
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
private fun FinderModeToggle(
    activeTab: FinderInputTab,
    onSelect: (FinderInputTab) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            ModeDeckTab(
                selected = activeTab == FinderInputTab.LYRICS,
                label = stringResource(R.string.song_finder_tab_lyrics),
                icon = Icons.Rounded.Lyrics,
                onClick = { onSelect(FinderInputTab.LYRICS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("finder_tab_lyrics"),
            )
            ModeDeckTab(
                selected = activeTab == FinderInputTab.VOICE,
                label = stringResource(R.string.song_finder_tab_voice),
                icon = Icons.Rounded.Mic,
                onClick = { onSelect(FinderInputTab.VOICE) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("finder_tab_voice"),
            )
        }
    }
}

@Composable
private fun ModeDeckTab(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(15.dp))
            .then(
                if (selected) {
                    Modifier.background(Brush.horizontalGradient(listOf(primary, tertiary)))
                } else {
                    Modifier.background(Color.Transparent)
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LyricStudioDeck(
    lyricText: String,
    onValueChange: (String) -> Unit,
    isLoading: Boolean,
    onSearch: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(primary.copy(alpha = 0.45f), tertiary.copy(alpha = 0.25f), Color.Transparent),
            ),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = lyricText,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("finder_lyric_input"),
                label = { Text(stringResource(R.string.song_finder_lyric_label)) },
                placeholder = { Text(stringResource(R.string.song_finder_lyric_placeholder)) },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (lyricText.trim().length >= 3) onSearch() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.28f),
                ),
                trailingIcon = {
                    if (lyricText.isNotEmpty()) {
                        IconButton(onClick = { onValueChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.song_finder_clear_input),
                            )
                        }
                    }
                },
            )

            Button(
                onClick = onSearch,
                enabled = lyricText.trim().length >= 3 && !isLoading,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag("finder_search_button"),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .then(
                            if (lyricText.trim().length >= 3 && !isLoading) {
                                Modifier.background(Brush.horizontalGradient(listOf(primary, tertiary)))
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Scan & Reveal Top 5",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceRadarDeck(
    isRecording: Boolean,
    isAnalyzing: Boolean,
    elapsedSeconds: Int,
    amplitude: Float,
    hasMicPermission: Boolean,
    permissionDeniedOnce: Boolean,
    onRecordClick: () -> Unit,
    onCancelRecording: () -> Unit,
    onRequestPermission: () -> Unit,
) {
    var hintIdx by remember { mutableIntStateOf(0) }
    LaunchedEffect(isRecording) {
        if (!isRecording) return@LaunchedEffect
        while (isRecording) {
            delay(2600L)
            hintIdx = (hintIdx + 1) % VOICE_HINTS.size
        }
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(
                    (if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary).copy(alpha = 0.50f),
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f),
                ),
            ),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!hasMicPermission && permissionDeniedOnce) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.song_finder_mic_permission_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = stringResource(R.string.song_finder_mic_permission_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        OutlinedButton(
                            onClick = onRequestPermission,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.song_finder_mic_allow_button))
                        }
                    }
                }
            }

            VoiceRadarVisualizerOrb(
                isRecording = isRecording,
                isAnalyzing = isAnalyzing,
                elapsedSeconds = elapsedSeconds,
                amplitude = amplitude,
                onRecordClick = onRecordClick,
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (isRecording) {
                        stringResource(R.string.song_finder_listening, elapsedSeconds)
                    } else {
                        "Tap the Orb to Scan"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (isRecording) VOICE_HINTS[hintIdx] else stringResource(R.string.song_finder_record_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            if (isRecording) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onCancelRecording,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.song_finder_record_cancel))
                    }
                    Button(
                        onClick = onRecordClick,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.song_finder_record_stop), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun FinderErrorCard(
    message: String,
    onRetry: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedButton(
                onClick = onRetry,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("finder_retry_button"),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.song_finder_retry), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

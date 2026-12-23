package com.music.bitchord.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.model.CARD_ART_PX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UserPlaylist
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.tinder.MusicTinderRecommender
import com.music.bitchord.data.tinder.MusicTinderStore
import com.music.bitchord.data.tinder.TinderCardItem
import com.music.bitchord.data.tinder.TinderDiscoveryMode
import com.music.bitchord.data.tinder.TinderSwipeAction
import com.music.bitchord.playback.PlaybackPosition
import com.music.bitchord.ui.components.topBarContentPadding
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.replay.year.BestPart
import com.music.bitchord.ui.replay.year.BestPartStart
import com.music.bitchord.ui.replay.year.BestParts
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

private val TINDER_FLAME_START = Color(0xFFFD297B)
private val TINDER_FLAME_MID = Color(0xFFFF5864)
private val TINDER_FLAME_END = Color(0xFFFF655B)
private val TINDER_FLAME_BRUSH = Brush.linearGradient(
    listOf(TINDER_FLAME_START, TINDER_FLAME_MID, TINDER_FLAME_END),
)
private val TINDER_LIKE_COLOR = Color(0xFF22C55E)
private val TINDER_NOPE_COLOR = Color(0xFFFF4D6D)
private val TINDER_INFO_COLOR = Color(0xFF60A5FA)
private val TINDER_GOLD_COLOR = Color(0xFFF5B82E)
private val TINDER_DARK_BG = Color(0xFF0A0C10)
private val TINDER_CARD_BG = Color(0xFF141720)
private val TINDER_ACTION_BG = Color(0xFF171A23)
private val CARD_SHAPE = RoundedCornerShape(22.dp)
private val CARD_SCRIM = Brush.verticalGradient(
    0.0f to Color.Black.copy(alpha = 0.34f),
    0.22f to Color.Transparent,
    0.54f to Color.Transparent,
    0.78f to Color(0xBD090B10),
    1.0f to Color(0xF2090B10),
)

@Composable
fun MusicTinderScreen(
    currentSong: Song?,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    playbackPosition: PlaybackPosition = remember { PlaybackPosition() },
    playbackDurationMs: Long = 0L,
    userPlaylists: List<UserPlaylist>,
    onPlayPreview: (Song) -> Unit,
    onPlayPreviewAt: (Song, Long) -> Unit = { song, _ -> onPlayPreview(song) },
    onSetMuted: (Boolean) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onOpenArtist: (String?, String) -> Unit,
    onOpenAlbum: (String, String, String, String?) -> Unit,
    onCreatePlaylist: (List<Song>) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    val mode by MusicTinderStore.mode.collectAsStateWithLifecycle()
    val filters by MusicTinderStore.filters.collectAsStateWithLifecycle()
    val likedSongs by MusicTinderStore.likedSongs.collectAsStateWithLifecycle()
    val history by MusicTinderStore.history.collectAsStateWithLifecycle()
    val rejectedIds by MusicTinderStore.rejectedIds.collectAsStateWithLifecycle()
    val undoStack by MusicTinderStore.undoStack.collectAsStateWithLifecycle()

    val deck = remember { mutableStateListOf<TinderCardItem>() }
    var loading by remember { mutableStateOf(false) }
    var reloadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var userPaused by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showFiltersSheet by remember { mutableStateOf(false) }
    var showCollectionsSheet by remember { mutableStateOf(false) }

    val topCard = deck.firstOrNull()
    val resolvedStarts = remember { mutableStateMapOf<String, BestPartStart>() }

    // Ensure main player volume is restored when leaving Music Tinder
    DisposableEffect(Unit) {
        onDispose {
            if (muted) onSetMuted(false)
        }
    }

    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    var animatingSwipe by remember { mutableStateOf(false) }

    val noMatchesMsg = stringResource(R.string.tinder_no_results_found)

    suspend fun ensureBestPart(song: Song): BestPartStart {
        resolvedStarts[song.videoId]?.let { return it }
        BestParts.known(song.videoId)?.let {
            resolvedStarts[song.videoId] = it
            return it
        }
        val resolved = runCatching { BestParts.startFor(context.applicationContext, song) }
            .getOrElse { BestPartStart(BestPart.fallbackMs(0L), BestPartStart.Source.FALLBACK) }
        resolvedStarts[song.videoId] = resolved
        return resolved
    }

    suspend fun loadInitialDeck() {
        loading = true
        errorMessage = null
        offsetX.snapTo(0f)
        offsetY.snapTo(0f)
        val batch = runCatching {
            MusicTinderRecommender.fetchRecommendations(
                mode = mode,
                filters = filters,
                userPlaylists = userPlaylists,
                limit = 26,
            )
        }.getOrElse { emptyList() }
        deck.clear()
        deck.addAll(batch)
        if (batch.isEmpty()) errorMessage = noMatchesMsg
        loading = false
    }

    suspend fun prefetchIfNeeded() {
        if (reloadingMore || deck.size > 5) return
        reloadingMore = true
        val existingIds = deck.mapTo(HashSet()) { it.song.videoId }
        val more = runCatching {
            MusicTinderRecommender.fetchRecommendations(
                mode = mode,
                filters = filters,
                userPlaylists = userPlaylists,
                alreadyQueuedIds = existingIds,
                limit = 18,
            )
        }.getOrDefault(emptyList())
        more.filter { it.song.videoId !in existingIds }.forEach { deck.add(it) }
        reloadingMore = false
    }

    LaunchedEffect(mode, filters) {
        loadInitialDeck()
    }

    // Play the active card's best part through the app's main player / Mini Player
    val headIds = deck.take(3).map { it.song.videoId }
    LaunchedEffect(topCard?.song?.videoId, loading) {
        if (loading) return@LaunchedEffect
        val active = topCard ?: return@LaunchedEffect
        val bestPart = ensureBestPart(active.song)
        if (topCard?.song?.videoId != active.song.videoId) return@LaunchedEffect
        val alreadyPlayingCard = currentSong?.videoId == active.song.videoId && isPlaying
        if (!userPaused && !alreadyPlayingCard) {
            onPlayPreviewAt(active.song, bestPart.startMs)
        }
    }

    LaunchedEffect(headIds, loading) {
        if (loading || deck.isEmpty()) return@LaunchedEffect
        val upcoming = deck.take(3).map { it.song }
        val gate = Semaphore(2)
        upcoming.forEach { song ->
            launch {
                if (song.videoId !in resolvedStarts) {
                    gate.withPermit {
                        ensureBestPart(song)
                    }
                }
            }
        }
    }

    fun triggerSwipe(action: TinderSwipeAction) {
        val card = deck.firstOrNull() ?: return
        if (animatingSwipe) return
        animatingSwipe = true
        haptics.play(if (action == TinderSwipeAction.LIKE) Haptic.ToggleOn else Haptic.ToggleOff)
        scope.launch {
            val targetX = if (action == TinderSwipeAction.LIKE) 1280f else -1280f
            offsetX.animateTo(targetX, animationSpec = tween(190))
            MusicTinderStore.recordSwipe(card, action)
            if (deck.isNotEmpty()) deck.removeAt(0)
            offsetX.snapTo(0f)
            offsetY.snapTo(0f)
            animatingSwipe = false
            prefetchIfNeeded()
        }
    }

    fun triggerUndo() {
        if (animatingSwipe) return
        val restored = MusicTinderStore.undoLastSwipe() ?: return
        haptics.play(Haptic.Select)
        scope.launch {
            deck.removeAll { it.song.videoId == restored.card.song.videoId }
            deck.add(0, restored.card)
            offsetX.snapTo(if (restored.action == TinderSwipeAction.LIKE) 600f else -600f)
            offsetY.snapTo(0f)
            offsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioLowBouncy))
        }
    }

    fun toggleCurrentPreview() {
        val card = topCard ?: return
        haptics.play(Haptic.Tap)
        if (currentSong?.videoId == card.song.videoId) {
            userPaused = isPlaying
            onTogglePlayPause()
        } else {
            userPaused = false
            scope.launch {
                val bp = ensureBestPart(card.song)
                onPlayPreviewAt(card.song, bp.startMs)
            }
        }
    }

    fun replayTopCardBestPart() {
        val card = topCard ?: return
        haptics.play(Haptic.Tap)
        userPaused = false
        scope.launch {
            val bp = ensureBestPart(card.song)
            onPlayPreviewAt(card.song, bp.startMs)
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val isTopCardPlaying = topCard != null && currentSong?.videoId == topCard.song.videoId && isPlaying
    val isTopCardBuffering = topCard != null && currentSong?.videoId == topCard.song.videoId && isBuffering && !isPlaying

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TINDER_DARK_BG)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionRight, Key.L -> { triggerSwipe(TinderSwipeAction.LIKE); true }
                    Key.DirectionLeft, Key.S -> { triggerSwipe(TinderSwipeAction.SKIP); true }
                    Key.DirectionUp, Key.I -> { if (topCard != null) showInfoSheet = true; true }
                    Key.Spacebar -> { toggleCurrentPreview(); true }
                    Key.Z, Key.Backspace -> { triggerUndo(); true }
                    else -> false
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = topBarContentPadding() + 4.dp,
                    bottom = contentPadding.calculateBottomPadding() + 10.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Single sleek utility strip: mode filter pills + mute, filter, and liked count
            Row(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(TinderDiscoveryMode.entries) { entry ->
                        val selected = entry == mode
                        Surface(
                            onClick = {
                                if (!selected) {
                                    haptics.play(Haptic.Select)
                                    MusicTinderStore.setMode(entry)
                                }
                            },
                            color = if (selected) TINDER_FLAME_START else Color.White.copy(alpha = 0.08f),
                            shape = CircleShape,
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("tinder_mode_${entry.name.lowercase()}"),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.84f),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = {
                        haptics.play(Haptic.Tap)
                        val nextMuted = !muted
                        muted = nextMuted
                        onSetMuted(nextMuted)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .testTag("tinder_mute_button"),
                ) {
                    Icon(
                        imageVector = if (muted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = stringResource(
                            if (muted) R.string.tinder_unmute_preview else R.string.tinder_mute_preview,
                        ),
                        tint = if (muted) TINDER_NOPE_COLOR else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }

                IconButton(
                    onClick = { showFiltersSheet = true },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (filters.hasActiveFilters) {
                                TINDER_FLAME_START.copy(alpha = 0.24f)
                            } else {
                                Color.White.copy(alpha = 0.08f)
                            },
                        )
                        .testTag("tinder_filter_button"),
                ) {
                    BadgedBox(
                        badge = {
                            if (filters.activeCount > 0) {
                                Badge(containerColor = TINDER_FLAME_START) {
                                    Text("${filters.activeCount}", color = Color.White)
                                }
                            }
                        },
                    ) {
                        Icon(
                            Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.tinder_filters_title),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Surface(
                    onClick = { showCollectionsSheet = true },
                    color = Color.White.copy(alpha = 0.08f),
                    shape = CircleShape,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("tinder_collections_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = TINDER_LIKE_COLOR,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = "${likedSongs.size}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Clean 2-card Deck Arena with zero-recomposition drag transforms
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 500.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                val swipeThresholdPx = with(density) { 105.dp.toPx() }
                val upThresholdPx = with(density) { 80.dp.toPx() }
                val touchSlopPx = with(density) { 8.dp.toPx() }
                val nextCardDropPx = with(density) { 10.dp.toPx() }

                when {
                    loading -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            CircularProgressIndicator(
                                color = TINDER_FLAME_START,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(38.dp),
                            )
                            Text(
                                text = stringResource(R.string.tinder_curating_deck),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                        }
                    }
                    topCard == null -> {
                        EmptyTinderDeckState(
                            message = errorMessage ?: stringResource(R.string.tinder_deck_finished),
                            hasSkipped = rejectedIds.isNotEmpty(),
                            onReload = { scope.launch { loadInitialDeck() } },
                            onResetSkipped = {
                                MusicTinderStore.clearRejectedTracks()
                                scope.launch { loadInitialDeck() }
                            },
                        )
                    }
                    else -> {
                        val nextCard = deck.getOrNull(1)
                        if (nextCard != null) {
                            TinderDiscoveryCard(
                                card = nextCard,
                                bestPart = resolvedStarts[nextCard.song.videoId],
                                isPlayingHere = false,
                                isBufferingHere = false,
                                showShadow = false,
                                onReplayBestPart = {},
                                onOpenInfo = {},
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val progress = (abs(offsetX.value) / swipeThresholdPx).coerceIn(0f, 1f)
                                        val s = 0.94f + 0.06f * progress
                                        scaleX = s
                                        scaleY = s
                                        translationY = nextCardDropPx * (1f - progress)
                                        alpha = 0.72f + 0.28f * progress
                                    },
                            )
                        }

                        val activeBestPart = resolvedStarts[topCard.song.videoId]

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("tinder_active_card")
                                .graphicsLayer {
                                    translationX = offsetX.value
                                    translationY = offsetY.value
                                    transformOrigin = TransformOrigin(0.5f, 0.88f)
                                    rotationZ = (offsetX.value / swipeThresholdPx) * 10f
                                }
                                .pointerInput(topCard.song.videoId) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val downId = down.id
                                        var dragging = false
                                        var totalDx = 0f
                                        var totalDy = 0f
                                        var curX = offsetX.value
                                        var curY = offsetY.value

                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == downId }
                                                ?: event.changes.firstOrNull()
                                                ?: break

                                            if (!change.pressed) {
                                                if (dragging) {
                                                    if (!animatingSwipe) {
                                                        when {
                                                            curX > swipeThresholdPx -> triggerSwipe(TinderSwipeAction.LIKE)
                                                            curX < -swipeThresholdPx -> triggerSwipe(TinderSwipeAction.SKIP)
                                                            curY < -upThresholdPx -> {
                                                                haptics.play(Haptic.Expand)
                                                                showInfoSheet = true
                                                                scope.launch {
                                                                    offsetX.animateTo(0f, spring())
                                                                    offsetY.animateTo(0f, spring())
                                                                }
                                                            }
                                                            else -> {
                                                                scope.launch {
                                                                    offsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                                                                    offsetY.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                                                                }
                                                            }
                                                        }
                                                    }
                                                } else {
                                                    toggleCurrentPreview()
                                                }
                                                break
                                            }

                                            val delta = change.positionChange()
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            if (!dragging && hypot(totalDx, totalDy) > touchSlopPx) {
                                                dragging = true
                                            }
                                            if (dragging && !animatingSwipe) {
                                                change.consume()
                                                curX += delta.x
                                                curY = (curY + delta.y).coerceAtMost(70f)
                                                scope.launch {
                                                    offsetX.snapTo(curX)
                                                    offsetY.snapTo(curY)
                                                }
                                            }
                                        }
                                    }
                                },
                        ) {
                            TinderDiscoveryCard(
                                card = topCard,
                                bestPart = activeBestPart,
                                isPlayingHere = isTopCardPlaying,
                                isBufferingHere = isTopCardBuffering,
                                showShadow = true,
                                onReplayBestPart = ::replayTopCardBestPart,
                                onOpenInfo = { showInfoSheet = true },
                                modifier = Modifier.fillMaxSize(),
                            )

                            SwipeStampsOverlay(
                                offsetXProvider = { offsetX.value },
                                offsetYProvider = { offsetY.value },
                                swipeThresholdPx = swipeThresholdPx,
                                upThresholdPx = upThresholdPx,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Clean 5-button Circular Action Dock
            Row(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TinderActionCircle(
                    size = 48.dp,
                    enabled = undoStack.isNotEmpty() && !animatingSwipe,
                    borderColor = if (undoStack.isNotEmpty()) TINDER_GOLD_COLOR.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f),
                    containerColor = TINDER_ACTION_BG,
                    onClick = ::triggerUndo,
                    testTag = "tinder_undo_action",
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = stringResource(R.string.tinder_undo),
                        tint = if (undoStack.isNotEmpty()) TINDER_GOLD_COLOR else Color.White.copy(alpha = 0.28f),
                        modifier = Modifier.size(21.dp),
                    )
                }

                TinderActionCircle(
                    size = 60.dp,
                    enabled = topCard != null && !animatingSwipe,
                    borderColor = TINDER_NOPE_COLOR.copy(alpha = 0.45f),
                    containerColor = TINDER_ACTION_BG,
                    onClick = { triggerSwipe(TinderSwipeAction.SKIP) },
                    testTag = "tinder_skip_button",
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.tinder_skip),
                        tint = TINDER_NOPE_COLOR,
                        modifier = Modifier.size(28.dp),
                    )
                }

                Box(
                    modifier = Modifier.size(56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    TinderPlayProgressRing(
                        active = topCard != null && currentSong?.videoId == topCard.song.videoId,
                        playbackPosition = playbackPosition,
                        durationMs = playbackDurationMs,
                        clipStartMs = topCard?.let { resolvedStarts[it.song.videoId]?.startMs } ?: 0L,
                        modifier = Modifier.fillMaxSize(),
                    )
                    IconButton(
                        onClick = ::toggleCurrentPreview,
                        enabled = topCard != null,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (isTopCardPlaying) TINDER_FLAME_START else Color.White)
                            .testTag("tinder_play_button"),
                    ) {
                        when {
                            isTopCardBuffering -> CircularProgressIndicator(
                                color = Color.Black,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                            isTopCardPlaying -> Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = stringResource(R.string.pause),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.play),
                                tint = Color.Black,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }

                TinderActionCircle(
                    size = 60.dp,
                    enabled = topCard != null && !animatingSwipe,
                    borderColor = TINDER_LIKE_COLOR.copy(alpha = 0.45f),
                    containerColor = TINDER_ACTION_BG,
                    onClick = { triggerSwipe(TinderSwipeAction.LIKE) },
                    testTag = "tinder_like_button",
                ) {
                    Icon(
                        Icons.Rounded.Favorite,
                        contentDescription = stringResource(R.string.tinder_like),
                        tint = TINDER_LIKE_COLOR,
                        modifier = Modifier.size(28.dp),
                    )
                }

                TinderActionCircle(
                    size = 48.dp,
                    enabled = topCard != null,
                    borderColor = TINDER_INFO_COLOR.copy(alpha = 0.42f),
                    containerColor = TINDER_ACTION_BG,
                    onClick = { if (topCard != null) showInfoSheet = true },
                    testTag = "tinder_info_button",
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.tinder_track_info),
                        tint = TINDER_INFO_COLOR,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }

    if (showInfoSheet && topCard != null) {
        TinderTrackInfoSheet(
            card = topCard,
            onDismiss = { showInfoSheet = false },
            onPlayPreview = { song ->
                showInfoSheet = false
                userPaused = false
                scope.launch {
                    val bp = ensureBestPart(song)
                    onPlayPreviewAt(song, bp.startMs)
                }
            },
            onOpenArtist = onOpenArtist,
            onOpenAlbum = onOpenAlbum,
        )
    }

    if (showFiltersSheet) {
        TinderFiltersSheet(
            current = filters,
            onApply = { updated -> MusicTinderStore.updateFilters(updated) },
            onDismiss = { showFiltersSheet = false },
        )
    }

    if (showCollectionsSheet) {
        TinderCollectionsSheet(
            likedSongs = likedSongs,
            history = history,
            rejectedCount = rejectedIds.size,
            onDismiss = { showCollectionsSheet = false },
            onPlaySong = { song ->
                onPlayPreview(song)
            },
            onCreatePlaylist = { songs ->
                showCollectionsSheet = false
                onCreatePlaylist(songs)
            },
            onRemoveLiked = { videoId -> MusicTinderStore.removeLikedSong(videoId) },
            onResetSkipped = {
                MusicTinderStore.clearRejectedTracks()
                scope.launch { loadInitialDeck() }
            },
        )
    }
}

@Composable
private fun TinderPlayProgressRing(
    active: Boolean,
    playbackPosition: PlaybackPosition,
    durationMs: Long,
    clipStartMs: Long,
    modifier: Modifier = Modifier,
) {
    val shown = if (!active) {
        0f
    } else {
        val pos = playbackPosition.positionMs
        if (durationMs > 0L) {
            (pos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            ((pos - clipStartMs).coerceAtLeast(0L).toFloat() / 30_000f).coerceIn(0f, 1f)
        }
    }
    Canvas(modifier = modifier) {
        val strokeWidth = 2.5.dp.toPx()
        drawArc(
            color = Color.White.copy(alpha = 0.14f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
        if (shown > 0f) {
            drawArc(
                color = TINDER_FLAME_START,
                startAngle = -90f,
                sweepAngle = 360f * shown,
                useCenter = false,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun TinderActionCircle(
    size: Dp,
    enabled: Boolean,
    borderColor: Color,
    containerColor: Color,
    onClick: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = containerColor,
        modifier = Modifier
            .size(size.coerceAtLeast(48.dp))
            .border(1.dp, if (enabled) borderColor else Color.White.copy(alpha = 0.08f), CircleShape)
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun TinderDiscoveryCard(
    card: TinderCardItem,
    bestPart: BestPartStart?,
    isPlayingHere: Boolean,
    isBufferingHere: Boolean,
    showShadow: Boolean,
    onReplayBestPart: () -> Unit,
    onOpenInfo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .then(if (showShadow) Modifier.shadow(12.dp, CARD_SHAPE) else Modifier)
            .clip(CARD_SHAPE)
            .background(TINDER_CARD_BG)
            .border(1.dp, Color.White.copy(alpha = 0.12f), CARD_SHAPE),
    ) {
        AsyncImage(
            model = card.song.thumbnailUrl.artworkAt(CARD_ART_PX),
            contentDescription = card.song.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CARD_SCRIM),
        )

        // Single clean Best-Part pill at top-left
        Surface(
            onClick = onReplayBestPart,
            color = Color.Black.copy(alpha = 0.56f),
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
                .border(
                    1.dp,
                    if (isPlayingHere) TINDER_FLAME_MID.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.16f),
                    CircleShape,
                )
                .testTag("tinder_best_part_pill"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    isBufferingHere -> CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 1.6.dp,
                        modifier = Modifier.size(13.dp),
                    )
                    isPlayingHere -> Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = stringResource(R.string.tinder_replay_best_part),
                        tint = TINDER_FLAME_MID,
                        modifier = Modifier.size(15.dp),
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = stringResource(R.string.tinder_replay_best_part),
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                }
                val sourceLabel = bestPartSourceLabel(bestPart?.source)
                val startTimeLabel = bestPart?.startMs?.let(::formatTimestampMs)
                val badgeText = when {
                    isBufferingHere -> stringResource(R.string.tinder_best_part_loading)
                    startTimeLabel != null && sourceLabel != null -> "$sourceLabel · $startTimeLabel"
                    else -> stringResource(R.string.tinder_best_part_label)
                }
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }

        // Clean bottom track summary + single subtle info button
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, bottom = 18.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = card.song.title,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 29.sp,
                    ),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                val metaSuffix = card.releaseYear ?: card.song.durationText
                val artistLine = if (!metaSuffix.isNullOrBlank()) {
                    "${card.song.artist} · $metaSuffix"
                } else {
                    card.song.artist
                }
                Text(
                    text = artistLine,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val subtitleLine = listOfNotNull(
                    card.genre?.takeIf { it.isNotBlank() },
                    card.reason.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (subtitleLine.isNotEmpty()) {
                    Text(
                        text = subtitleLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.66f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            IconButton(
                onClick = onOpenInfo,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("tinder_card_info_button"),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.tinder_track_info),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeStampsOverlay(
    offsetXProvider: () -> Float,
    offsetYProvider: () -> Float,
    swipeThresholdPx: Float,
    upThresholdPx: Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        SwipeStampBadge(
            text = stringResource(R.string.tinder_stamp_like),
            color = TINDER_LIKE_COLOR,
            rotationDeg = -12f,
            alphaProvider = { ((offsetXProvider() - 28f) / swipeThresholdPx).coerceIn(0f, 1f) },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 60.dp, start = 22.dp),
        )
        SwipeStampBadge(
            text = stringResource(R.string.tinder_stamp_skip),
            color = TINDER_NOPE_COLOR,
            rotationDeg = 12f,
            alphaProvider = { ((-offsetXProvider() - 28f) / swipeThresholdPx).coerceIn(0f, 1f) },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 60.dp, end = 22.dp),
        )
        SwipeStampBadge(
            text = stringResource(R.string.tinder_stamp_info),
            color = TINDER_INFO_COLOR,
            rotationDeg = 0f,
            alphaProvider = { ((-offsetYProvider() - 28f) / upThresholdPx).coerceIn(0f, 1f) },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 112.dp),
        )
    }
}

@Composable
private fun SwipeStampBadge(
    text: String,
    color: Color,
    rotationDeg: Float,
    alphaProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color.Black.copy(alpha = 0.52f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .graphicsLayer {
                rotationZ = rotationDeg
                alpha = alphaProvider()
            }
            .border(2.5.dp, color, RoundedCornerShape(10.dp)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Black,
            letterSpacing = 2.sp,
            color = color,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun TinderFlameIcon(
    modifier: Modifier = Modifier,
    brush: Brush = TINDER_FLAME_BRUSH,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.54f, h * 0.04f)
            cubicTo(
                w * 0.78f, h * 0.24f,
                w * 0.92f, h * 0.44f,
                w * 0.88f, h * 0.67f,
            )
            cubicTo(
                w * 0.85f, h * 0.86f,
                w * 0.69f, h * 0.97f,
                w * 0.50f, h * 0.97f,
            )
            cubicTo(
                w * 0.28f, h * 0.97f,
                w * 0.12f, h * 0.82f,
                w * 0.12f, h * 0.61f,
            )
            cubicTo(
                w * 0.12f, h * 0.48f,
                w * 0.18f, h * 0.36f,
                w * 0.28f, h * 0.27f,
            )
            cubicTo(
                w * 0.28f, h * 0.37f,
                w * 0.32f, h * 0.44f,
                w * 0.38f, h * 0.45f,
            )
            cubicTo(
                w * 0.46f, h * 0.34f,
                w * 0.50f, h * 0.19f,
                w * 0.54f, h * 0.04f,
            )
            close()
        }
        drawPath(path = path, brush = brush)
    }
}

@Composable
private fun bestPartSourceLabel(source: BestPartStart.Source?): String? = when (source) {
    BestPartStart.Source.HEATMAP -> stringResource(R.string.tinder_best_part_heatmap)
    BestPartStart.Source.LYRICS -> stringResource(R.string.tinder_best_part_chorus)
    BestPartStart.Source.FALLBACK -> stringResource(R.string.tinder_best_part_highlight)
    null -> null
}

private fun formatTimestampMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

@Composable
private fun EmptyTinderDeckState(
    message: String,
    hasSkipped: Boolean,
    onReload: () -> Unit,
    onResetSkipped: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(TINDER_FLAME_START.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            TinderFlameIcon(modifier = Modifier.size(30.dp))
        }
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onReload,
                colors = ButtonDefaults.buttonColors(containerColor = TINDER_FLAME_START),
                modifier = Modifier.testTag("tinder_reload_deck_button"),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.retry), color = Color.White)
            }
            if (hasSkipped) {
                Surface(
                    onClick = onResetSkipped,
                    color = Color.White.copy(alpha = 0.14f),
                    shape = CircleShape,
                ) {
                    Text(
                        text = stringResource(R.string.tinder_reset_skipped_short),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

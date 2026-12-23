package com.music.bitchord.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.music.bitchord.R
import com.music.bitchord.data.metadata.AlbumBookletData
import com.music.bitchord.data.metadata.AlbumBookletRepository
import com.music.bitchord.data.metadata.BookletImage
import com.music.bitchord.data.model.CARD_ART_PX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.ui.components.topBarContentPadding
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.theme.ArtworkPalette
import com.music.bitchord.ui.theme.rememberArtworkPalette
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

private const val BOOKLET_PAGE_COUNT = 6

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumBookletScreen(
    browseId: String,
    title: String,
    artist: String,
    thumbnailUrl: String?,
    year: String?,
    description: String?,
    initialSongs: List<Song>,
    currentSong: Song?,
    isPlaying: Boolean,
    onPlayTrack: (List<Song>, Int) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    var data by remember(browseId) { mutableStateOf<AlbumBookletData?>(null) }
    var loading by remember(browseId) { mutableStateOf(true) }
    var fullscreenImage by remember { mutableStateOf<BookletImage?>(null) }

    BackHandler(enabled = fullscreenImage != null) {
        fullscreenImage = null
    }

    LaunchedEffect(browseId, title, artist) {
        loading = true
        data = runCatching {
            AlbumBookletRepository.load(
                browseId = browseId,
                title = title,
                artist = artist,
                coverUrl = thumbnailUrl,
                year = year,
                initialDescription = description,
                initialSongs = initialSongs,
            )
        }.getOrNull()
        loading = false
    }

    val palette = rememberArtworkPalette(
        imageUrl = (data?.coverUrl ?: thumbnailUrl).artworkAt(CARD_ART_PX),
    )

    val pageTitles = listOf(
        stringResource(R.string.booklet_page_cover),
        stringResource(R.string.booklet_page_cd_holder),
        stringResource(R.string.booklet_page_story),
        stringResource(R.string.booklet_page_gallery),
        stringResource(R.string.booklet_page_credits),
        stringResource(R.string.booklet_page_tracks),
    )
    val pageIcons = remember {
        listOf(
            Icons.Rounded.MenuBook,
            Icons.Rounded.Album,
            Icons.Rounded.AutoStories,
            Icons.Rounded.PhotoLibrary,
            Icons.Rounded.Groups,
            Icons.Rounded.LibraryMusic,
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to palette.wash,
                    0.42f to palette.background,
                    1f to palette.background,
                ),
            ),
    ) {
        // Subtle ambient corner glow matching the album cover
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0f to palette.accent.copy(alpha = 0.14f),
                        0.6f to Color.Transparent,
                    ),
                ),
        )

        val isWideSpread = maxWidth >= 720.dp

        when {
            loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = palette.accent, strokeWidth = 3.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.booklet_assembling),
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Serif,
                        color = palette.onBackgroundVariant,
                    )
                }
            }
            data == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.booklet_load_failed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.onBackgroundVariant,
                    )
                }
            }
            isWideSpread -> {
                val loaded = data!!
                val spreadCount = 3
                val pagerState = rememberPagerState(pageCount = { spreadCount })
                val spreadLabels = listOf(
                    "${pageTitles[0]} · ${pageTitles[1]}",
                    "${pageTitles[2]} · ${pageTitles[3]}",
                    "${pageTitles[4]} · ${pageTitles[5]}",
                )
                val allSongs = remember(loaded.tracks) { loaded.tracks.map { it.song } }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = topBarContentPadding() + 4.dp,
                            bottom = contentPadding.calculateBottomPadding() + 8.dp,
                        ),
                ) {
                    BookletChapterStrip(
                        titles = spreadLabels,
                        icons = listOf(Icons.Rounded.MenuBook, Icons.Rounded.AutoStories, Icons.Rounded.Groups),
                        currentPage = pagerState.currentPage,
                        palette = palette,
                        onSelectPage = { idx ->
                            haptics.play(Haptic.Select)
                            scope.launch { pagerState.animateScrollToPage(idx) }
                        },
                    )

                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("album_booklet_spread_pager"),
                    ) { spread ->
                        val pageOffset = ((pagerState.currentPage - spread) + pagerState.currentPageOffsetFraction).absoluteValue
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val clamped = pageOffset.coerceIn(0f, 1f)
                                    alpha = lerp(1f, 0.55f, clamped)
                                    val s = lerp(1f, 0.96f, clamped)
                                    scaleX = s
                                    scaleY = s
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    when (spread) {
                                        0 -> BookletCoverAndConceptPage(
                                            data = loaded,
                                            palette = palette,
                                            onPlayAlbum = {
                                                if (allSongs.isNotEmpty()) onPlayTrack(allSongs, 0)
                                            },
                                            onJumpToPage = { p ->
                                                scope.launch { pagerState.animateScrollToPage((p / 2).coerceIn(0, 2)) }
                                            },
                                        )
                                        1 -> BookletStoryAndProductionPage(loaded, palette)
                                        else -> BookletCreditsPage(loaded, palette)
                                    }
                                }
                                // Soft center book-spine gutter shadow
                                Box(
                                    modifier = Modifier
                                        .width(14.dp)
                                        .fillMaxHeight()
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = 0.24f),
                                                    palette.divider.copy(alpha = 0.35f),
                                                    Color.Black.copy(alpha = 0.16f),
                                                    Color.Transparent,
                                                ),
                                            ),
                                        ),
                                )
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    when (spread) {
                                        0 -> BookletVintageCdHolderPage(
                                            data = loaded,
                                            palette = palette,
                                            currentSong = currentSong,
                                            isPlaying = isPlaying,
                                            onPlayTrack = { idx ->
                                                if (allSongs.isNotEmpty()) {
                                                    onPlayTrack(allSongs, idx.coerceIn(0, allSongs.lastIndex))
                                                }
                                            },
                                        )
                                        1 -> BookletGalleryPage(loaded.galleryImages, palette) { fullscreenImage = it }
                                        else -> BookletTrackCompanionPage(loaded, palette, currentSong, isPlaying, onPlayTrack)
                                    }
                                }
                            }
                        }
                    }

                    BookletPageBar(
                        currentPage = pagerState.currentPage,
                        totalPages = spreadCount,
                        pageLabel = spreadLabels[pagerState.currentPage],
                        palette = palette,
                        onPrev = {
                            if (pagerState.currentPage > 0) {
                                haptics.play(Haptic.Tick)
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                            }
                        },
                        onNext = {
                            if (pagerState.currentPage < spreadCount - 1) {
                                haptics.play(Haptic.Tick)
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            }
                        },
                        onSelectPage = { idx ->
                            haptics.play(Haptic.Select)
                            scope.launch { pagerState.animateScrollToPage(idx) }
                        },
                    )
                }
            }
            else -> {
                val loaded = data!!
                val pagerState = rememberPagerState(pageCount = { BOOKLET_PAGE_COUNT })
                val allSongs = remember(loaded.tracks) { loaded.tracks.map { it.song } }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = topBarContentPadding() + 4.dp,
                            bottom = contentPadding.calculateBottomPadding() + 8.dp,
                        ),
                ) {
                    BookletChapterStrip(
                        titles = pageTitles,
                        icons = pageIcons,
                        currentPage = pagerState.currentPage,
                        palette = palette,
                        onSelectPage = { idx ->
                            haptics.play(Haptic.Select)
                            scope.launch { pagerState.animateScrollToPage(idx) }
                        },
                    )

                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("album_booklet_pager"),
                    ) { pageIndex ->
                        val signedOffset = (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                        val absOffset = signedOffset.absoluteValue.coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    cameraDistance = 14f * density
                                    rotationY = signedOffset * -6f
                                    val s = lerp(1f, 0.94f, absOffset)
                                    scaleX = s
                                    scaleY = s
                                    alpha = lerp(1f, 0.58f, absOffset)
                                },
                        ) {
                            when (pageIndex) {
                                0 -> BookletCoverAndConceptPage(
                                    data = loaded,
                                    palette = palette,
                                    onPlayAlbum = {
                                        if (allSongs.isNotEmpty()) onPlayTrack(allSongs, 0)
                                    },
                                    onJumpToPage = { p ->
                                        haptics.play(Haptic.Select)
                                        scope.launch { pagerState.animateScrollToPage(p.coerceIn(0, BOOKLET_PAGE_COUNT - 1)) }
                                    },
                                )
                                1 -> BookletVintageCdHolderPage(
                                    data = loaded,
                                    palette = palette,
                                    currentSong = currentSong,
                                    isPlaying = isPlaying,
                                    onPlayTrack = { idx ->
                                        if (allSongs.isNotEmpty()) {
                                            onPlayTrack(allSongs, idx.coerceIn(0, allSongs.lastIndex))
                                        }
                                    },
                                )
                                2 -> BookletStoryAndProductionPage(loaded, palette)
                                3 -> BookletGalleryPage(loaded.galleryImages, palette) { fullscreenImage = it }
                                4 -> BookletCreditsPage(loaded, palette)
                                else -> BookletTrackCompanionPage(loaded, palette, currentSong, isPlaying, onPlayTrack)
                            }
                        }
                    }

                    BookletPageBar(
                        currentPage = pagerState.currentPage,
                        totalPages = BOOKLET_PAGE_COUNT,
                        pageLabel = pageTitles[pagerState.currentPage],
                        palette = palette,
                        onPrev = {
                            if (pagerState.currentPage > 0) {
                                haptics.play(Haptic.Tick)
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                            }
                        },
                        onNext = {
                            if (pagerState.currentPage < BOOKLET_PAGE_COUNT - 1) {
                                haptics.play(Haptic.Tick)
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            }
                        },
                        onSelectPage = { idx ->
                            haptics.play(Haptic.Select)
                            scope.launch { pagerState.animateScrollToPage(idx) }
                        },
                    )
                }
            }
        }

        fullscreenImage?.let { img ->
            BookletImageLightbox(
                image = img,
                onDismiss = { fullscreenImage = null },
            )
        }
    }
}

@Composable
private fun BookletChapterStrip(
    titles: List<String>,
    icons: List<ImageVector>,
    currentPage: Int,
    palette: ArtworkPalette,
    onSelectPage: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(currentPage) {
        listState.animateScrollToItem(currentPage.coerceAtLeast(0))
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("booklet_chapter_strip"),
    ) {
        itemsIndexed(titles) { index, title ->
            val selected = index == currentPage
            val bg by animateColorAsState(
                targetValue = if (selected) palette.accent else palette.elevated.copy(alpha = 0.85f),
                animationSpec = tween(200),
                label = "chapterPillBg",
            )
            val fg by animateColorAsState(
                targetValue = if (selected) palette.background else palette.onBackgroundVariant,
                animationSpec = tween(200),
                label = "chapterPillFg",
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("booklet_chapter_$index")
                    .clip(CircleShape)
                    .background(bg)
                    .border(
                        width = if (selected) 0.dp else 0.75.dp,
                        color = if (selected) Color.Transparent else palette.divider,
                        shape = CircleShape,
                    )
                    .clickable { onSelectPage(index) }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Icon(
                    imageVector = icons.getOrElse(index) { Icons.Rounded.AutoStories },
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BookletPageBar(
    currentPage: Int,
    totalPages: Int,
    pageLabel: String,
    palette: ArtworkPalette,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelectPage: (Int) -> Unit,
) {
    Surface(
        color = palette.elevated.copy(alpha = 0.94f),
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .border(0.75.dp, palette.divider, RoundedCornerShape(26.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onPrev,
                enabled = currentPage > 0,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("booklet_prev_page"),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.booklet_prev_page),
                    tint = if (currentPage > 0) palette.onBackground else palette.onBackgroundVariant.copy(alpha = 0.3f),
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(totalPages) { idx ->
                        val active = idx == currentPage
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectPage(idx) }
                                .padding(horizontal = 3.dp, vertical = 6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(if (active) 22.dp else 7.dp)
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (active) palette.accent else palette.onBackgroundVariant.copy(alpha = 0.35f),
                                    ),
                            )
                        }
                    }
                }
                Text(
                    text = "$pageLabel · ${currentPage + 1} / $totalPages",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onBackgroundVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            IconButton(
                onClick = onNext,
                enabled = currentPage < totalPages - 1,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("booklet_next_page"),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = stringResource(R.string.booklet_next_page),
                    tint = if (currentPage < totalPages - 1) palette.onBackground else palette.onBackgroundVariant.copy(alpha = 0.3f),
                )
            }
        }
    }
}

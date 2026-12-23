package com.music.bitchord.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import com.music.bitchord.data.AppleCatalogue
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.canvas.AppleArtistArtRepository
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.download.Downloads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The shared pages' settings and downloads, answered from the phone's own stores. */
object AndroidAppUiHost : AppUiHost {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val downloadedIdsState = mutableStateOf<Set<String>>(emptySet())
    private val swipeToPlayNextState = mutableStateOf(false)
    private val collectorsStarted by lazy(LazyThreadSafetyMode.NONE) {
        downloadedIdsState.value = Downloads.saved.value.keys
        swipeToPlayNextState.value = AppSettings.swipeToPlayNext.value
        scope.launch {
            Downloads.saved.collect { downloadedIdsState.value = it.keys }
        }
        scope.launch {
            AppSettings.swipeToPlayNext.collect { swipeToPlayNextState.value = it }
        }
        true
    }

    override val swipeToPlayNext = AppSettings.swipeToPlayNext
    override val pinnedPlaylists = AppSettings.pinnedPlaylists
    override val librarySort = AppSettings.librarySort

    @Composable
    override fun currentSwipeToPlayNext(): Boolean {
        collectorsStarted
        return swipeToPlayNextState.value
    }

    @Composable
    override fun downloadedIds(): Set<String> {
        collectorsStarted
        return downloadedIdsState.value
    }

    override suspend fun releaseMotion(album: String, artist: String): CanvasArtwork? {
        if (!AppSettings.animatedCanvas.value || album.isBlank() || artist.isBlank()) return null
        return CanvasRepository.canvasForAlbum(album, artist)
    }

    /**
     * The clip the artist page plays, off the same proven Apple lookup — so
     * opening the artist from the card costs nothing more, and a card never
     * moves with somebody else's face. The YouTube page it is proved against is
     * fetched only when that lookup hasn't settled already.
     */
    override suspend fun artistMotion(browseId: String, artistName: String): CanvasArtwork? {
        if (!AppSettings.animatedCanvas.value || AppSettings.disableArtistVideo.value) return null
        val art = AppleArtistArtRepository.artFor(browseId, artistName) {
            YtMusicRepository.artistLanding(browseId).getOrNull()?.let(AppleCatalogue::titlesOf).orEmpty()
        }
        return art?.videoUrl?.takeUnless { AppSettings.disableArtistVideo.value }?.let { CanvasArtwork(url = it) }
    }
}

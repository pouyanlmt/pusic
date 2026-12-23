package com.music.bitchord.data.telegram

import android.content.ComponentName
import android.content.Context
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.PlaybackService
import com.music.bitchord.playback.playSongs
import com.music.bitchord.playback.toSong
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class NowPlayingSnapshot(
    val song: Song? = null,
    val isPlaying: Boolean = false,
)

/**
 * Bridges remote Telegram Bot playback/account commands to the active UI callbacks
 * or directly to [PlaybackService] via persistent [MediaController] when the activity is backgrounded.
 */
object TelegramPlayerBridge {

    @Volatile
    private var currentSongProvider: (() -> Song?)? = null

    @Volatile
    private var isPlayingProvider: (() -> Boolean)? = null

    @Volatile
    private var playSongsHandler: ((songs: List<Song>, startIndex: Int, sourceTitle: String) -> Unit)? = null

    @Volatile
    private var togglePlayPauseHandler: (() -> Unit)? = null

    @Volatile
    private var skipNextHandler: (() -> Unit)? = null

    @Volatile
    private var skipPreviousHandler: (() -> Unit)? = null

    @Volatile
    private var isUiReadyProvider: (() -> Boolean)? = null

    private val controllerMutex = Mutex()
    private var persistentController: MediaController? = null

    fun attach(
        currentSong: () -> Song?,
        isPlaying: () -> Boolean,
        playSongs: (songs: List<Song>, startIndex: Int, sourceTitle: String) -> Unit,
        togglePlayPause: () -> Unit,
        skipNext: () -> Unit,
        skipPrevious: () -> Unit,
        isUiReady: () -> Boolean = { true },
    ) {
        currentSongProvider = currentSong
        isPlayingProvider = isPlaying
        playSongsHandler = playSongs
        togglePlayPauseHandler = togglePlayPause
        skipNextHandler = skipNext
        skipPreviousHandler = skipPrevious
        isUiReadyProvider = isUiReady
    }

    fun detach() {
        currentSongProvider = null
        isPlayingProvider = null
        playSongsHandler = null
        togglePlayPauseHandler = null
        skipNextHandler = null
        skipPreviousHandler = null
        isUiReadyProvider = null
    }

    private suspend fun getOrCreateController(context: Context): MediaController? = controllerMutex.withLock {
        withContext(Dispatchers.Main) {
            val existing = persistentController
            if (existing != null && existing.isConnected) {
                return@withContext existing
            }
            val appContext = context.applicationContext
            val procInfo = android.app.ActivityManager.RunningAppProcessInfo()
            android.app.ActivityManager.getMyMemoryState(procInfo)
            val isForeground = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S ||
                procInfo.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
            if (isForeground) {
                runCatching {
                    val serviceIntent = android.content.Intent(appContext, PlaybackService::class.java)
                    ContextCompat.startForegroundService(appContext, serviceIntent)
                }
            }
            val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
            val future = MediaController.Builder(appContext, token).buildAsync()
            val controller = runCatching { future.await() }.getOrNull()
            persistentController = controller
            controller
        }
    }

    private suspend fun <T> withMediaController(
        context: Context,
        block: suspend (MediaController) -> T,
    ): T? = withContext(Dispatchers.Main) {
        val controller = getOrCreateController(context) ?: return@withContext null
        try {
            block(controller)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getNowPlaying(context: Context): NowPlayingSnapshot {
        val activeSong = currentSongProvider?.invoke()
        val activePlaying = isPlayingProvider?.invoke()
        if (activeSong != null && activePlaying != null) {
            return NowPlayingSnapshot(song = activeSong, isPlaying = activePlaying)
        }
        return withMediaController(context) { controller ->
            NowPlayingSnapshot(
                song = controller.currentMediaItem?.toSong(),
                isPlaying = controller.isPlaying,
            )
        } ?: NowPlayingSnapshot(song = activeSong, isPlaying = activePlaying == true)
    }

    suspend fun playSongs(
        context: Context,
        songs: List<Song>,
        startIndex: Int = 0,
        sourceTitle: String = "Telegram Bot",
    ): Boolean {
        if (songs.isEmpty()) return false
        val safeIndex = startIndex.coerceIn(0, songs.lastIndex)
        val uiHandler = playSongsHandler
        val isUiReady = isUiReadyProvider?.invoke() != false
        if (uiHandler != null && isUiReady) {
            withContext(Dispatchers.Main) {
                uiHandler(songs, safeIndex, sourceTitle)
            }
            return true
        }
        val controller = getOrCreateController(context) ?: return false
        return withContext(Dispatchers.Main) {
            runCatching {
                controller.playSongs(songs, safeIndex)
                true
            }.getOrDefault(false)
        }
    }

    suspend fun togglePlayPause(context: Context): NowPlayingSnapshot {
        val uiToggle = togglePlayPauseHandler
        val isUiReady = isUiReadyProvider?.invoke() != false
        if (uiToggle != null && isUiReady) {
            withContext(Dispatchers.Main) {
                uiToggle()
            }
            return getNowPlaying(context)
        }
        return withMediaController(context) { controller ->
            if (controller.isPlaying) controller.pause() else controller.play()
            NowPlayingSnapshot(
                song = controller.currentMediaItem?.toSong(),
                isPlaying = controller.isPlaying,
            )
        } ?: NowPlayingSnapshot()
    }

    suspend fun setPlaying(context: Context, play: Boolean): NowPlayingSnapshot {
        val current = getNowPlaying(context)
        if (current.isPlaying == play) return current
        val uiToggle = togglePlayPauseHandler
        val isUiReady = isUiReadyProvider?.invoke() != false
        if (uiToggle != null && isUiReady) {
            withContext(Dispatchers.Main) {
                uiToggle()
            }
            return getNowPlaying(context)
        }
        return withMediaController(context) { controller ->
            if (play) controller.play() else controller.pause()
            NowPlayingSnapshot(
                song = controller.currentMediaItem?.toSong(),
                isPlaying = controller.isPlaying,
            )
        } ?: NowPlayingSnapshot()
    }

    suspend fun skipNext(context: Context): NowPlayingSnapshot {
        val uiNext = skipNextHandler
        val isUiReady = isUiReadyProvider?.invoke() != false
        if (uiNext != null && isUiReady) {
            withContext(Dispatchers.Main) {
                uiNext()
            }
            return getNowPlaying(context)
        }
        return withMediaController(context) { controller ->
            if (controller.hasNextMediaItem()) controller.seekToNextMediaItem()
            NowPlayingSnapshot(
                song = controller.currentMediaItem?.toSong(),
                isPlaying = controller.isPlaying,
            )
        } ?: NowPlayingSnapshot()
    }

    suspend fun skipPrevious(context: Context): NowPlayingSnapshot {
        val uiPrev = skipPreviousHandler
        val isUiReady = isUiReadyProvider?.invoke() != false
        if (uiPrev != null && isUiReady) {
            withContext(Dispatchers.Main) {
                uiPrev()
            }
            return getNowPlaying(context)
        }
        return withMediaController(context) { controller ->
            if (controller.hasPreviousMediaItem()) controller.seekToPreviousMediaItem()
            NowPlayingSnapshot(
                song = controller.currentMediaItem?.toSong(),
                isPlaying = controller.isPlaying,
            )
        } ?: NowPlayingSnapshot()
    }

    fun isLiked(videoId: String): Boolean =
        LikeState.overrides.value[videoId] == LikeStatus.LIKE

    suspend fun toggleLike(song: Song): Result<LikeStatus> {
        val currentlyLiked = isLiked(song.videoId)
        val target = if (currentlyLiked) LikeStatus.INDIFFERENT else LikeStatus.LIKE
        val res = YtMusicRepository.rate(song.videoId, target)
        return res.map {
            LikeState.set(song.videoId, target)
            target
        }
    }
}

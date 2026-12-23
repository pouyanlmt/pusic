package com.music.bitchord.data.telegram

import android.content.Context
import android.util.Log
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.ai.AiPlaylistRepository
import com.music.bitchord.data.ai.GeneratedAiPlaylist
import com.music.bitchord.data.ai.NeuralMusicConcierge
import com.music.bitchord.data.ai.SimilaritySearchResult
import com.music.bitchord.data.ai.SongSimilarityFinder
import com.music.bitchord.data.ai.SonicDnaReport
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.jukebox.JukeboxManager
import com.music.bitchord.data.jukebox.JukeboxRequestStatus
import com.music.bitchord.data.listentogether.ArcadeStage
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.listentogether.PartyArcadeController
import com.music.bitchord.data.lyrics.LyricsRepository
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.PlaylistPrivacy
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UserPlaylist
import com.music.bitchord.data.model.durationMillis
import com.music.bitchord.data.updates.ArtistUpdates
import com.music.bitchord.download.Downloads
import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Collections
import java.util.LinkedHashSet
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Full interactive Telegram bot giving linked Pusic users access to their account,
 * Liked Songs, Playlists, Albums, Home Picks, Search, AI Playlist Generator,
 * Offline Downloads, Lyrics, and Phone Playback Control directly inside Telegram.
 */
enum class TelegramSyncStatus {
    IDLE,
    CONNECTING,
    SYNCED,
    RECONNECTING,
    CONFLICT,
    RATE_LIMITED,
    ERROR,
}

data class TelegramBotSyncState(
    val status: TelegramSyncStatus = TelegramSyncStatus.IDLE,
    val lastSuccessAtMs: Long = 0L,
    val lastError: String? = null,
    val consecutiveFailures: Int = 0,
)

object TelegramInteractiveBot {

    private const val TAG = "TelegramInteractiveBot"
    private const val PAGE_SIZE = 6
    private const val TOKEN_CACHE_MAX = 450
    private const val TOKEN_PERSIST_MAX = 250
    private const val TOKEN_CACHE_FILE = "telegram_bot_tokens_v1.json"

    private data class BrowseRef(
        val browseId: String,
        val title: String,
        val subtitle: String,
        val thumbnailUrl: String?,
        val isPlaylist: Boolean,
        val tracks: List<Song>? = null,
    )

    private enum class InputMode {
        NONE,
        SEARCH_QUERY,
        AI_PROMPT,
        DJ_PROMPT,
        FIND_LYRIC,
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _syncState = MutableStateFlow(TelegramBotSyncState())
    val syncState: StateFlow<TelegramBotSyncState> = _syncState.asStateFlow()

    @Volatile
    private var commandsRegisteredForToken: String? = null

    @Volatile
    private var tokenCacheFile: File? = null

    @Volatile
    private var tokensLoaded = false

    @Volatile
    private var lastLoopHeartbeatAtMs: Long = 0L

    @Volatile
    private var lastPollSuccessAtMs: Long = 0L

    private val startLock = Any()
    private val processedUpdateIds = Collections.synchronizedSet(LinkedHashSet<Long>())
    private val processedMessageKeys = Collections.synchronizedSet(LinkedHashSet<String>())
    private val processedCallbackIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private val recentMenuByChatAtMs = ConcurrentHashMap<String, Long>()
    private val pendingInputModeByChat = ConcurrentHashMap<String, InputMode>()

    private val cacheLock = Any()
    private var tokenSeq = 1
    private val songCache = lruMap<String, Song>()
    private val browseCache = lruMap<String, BrowseRef>()
    private val shelfCache = lruMap<String, HomeShelf>()
    private val aiPlaylistCache = lruMap<String, GeneratedAiPlaylist>()
    private val songListCache = lruMap<String, List<Song>>()

    private var cachedLikedSongs: List<Song> = emptyList()
    private var cachedLikedFetchedAt: Long = 0L

    private fun <K, V> lruMap(): LinkedHashMap<K, V> = object : LinkedHashMap<K, V>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > TOKEN_CACHE_MAX
    }

    private fun ensureTokensLoaded(context: Context) {
        if (tokensLoaded) return
        val appCtx = context.applicationContext
        val durableFile = File(appCtx.filesDir, TOKEN_CACHE_FILE)
        val legacyCacheFile = File(appCtx.cacheDir, TOKEN_CACHE_FILE)
        val file = tokenCacheFile ?: durableFile.also {
            tokenCacheFile = it
        }
        synchronized(cacheLock) {
            if (tokensLoaded) return
            tokensLoaded = true
            if (!file.exists() && legacyCacheFile.exists()) {
                runCatching { legacyCacheFile.copyTo(file, overwrite = true) }
            }
            if (!file.exists()) return
            runCatching {
                val root = JSONObject(file.readText())
                val persistedSeq = root.optInt("seq", 1)
                if (persistedSeq > tokenSeq) tokenSeq = persistedSeq

                val songsArr = root.optJSONArray("songs")
                if (songsArr != null) {
                    for (i in 0 until songsArr.length()) {
                        val obj = songsArr.optJSONObject(i) ?: continue
                        val id = obj.optString("token")
                        val song = obj.optJSONObject("song")?.toSongOrNull() ?: continue
                        if (id.isNotBlank()) songCache[id] = song
                    }
                }

                val browseArr = root.optJSONArray("browses")
                if (browseArr != null) {
                    for (i in 0 until browseArr.length()) {
                        val obj = browseArr.optJSONObject(i) ?: continue
                        val id = obj.optString("token")
                        val browseId = obj.optString("browseId")
                        val title = obj.optString("title")
                        if (id.isNotBlank() && browseId.isNotBlank()) {
                            browseCache[id] = BrowseRef(
                                browseId = browseId,
                                title = title.ifBlank { "Collection" },
                                subtitle = obj.optString("subtitle", ""),
                                thumbnailUrl = obj.optString("thumbnailUrl", "").takeIf { it.isNotBlank() },
                                isPlaylist = obj.optBoolean("isPlaylist", true),
                                tracks = null,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun schedulePersistTokens() {
        val file = tokenCacheFile ?: return
        scope.launch {
            runCatching {
                val payload = synchronized(cacheLock) {
                    val root = JSONObject()
                    root.put("seq", tokenSeq)

                    val songsArr = JSONArray()
                    val songEntries = songCache.entries.toList().takeLast(TOKEN_PERSIST_MAX)
                    songEntries.forEach { (id, song) ->
                        songsArr.put(
                            JSONObject().apply {
                                put("token", id)
                                put("song", song.toJson())
                            },
                        )
                    }
                    root.put("songs", songsArr)

                    val browseArr = JSONArray()
                    val browseEntries = browseCache.entries.toList().takeLast(TOKEN_PERSIST_MAX)
                    browseEntries.forEach { (id, ref) ->
                        browseArr.put(
                            JSONObject().apply {
                                put("token", id)
                                put("browseId", ref.browseId)
                                put("title", ref.title)
                                put("subtitle", ref.subtitle)
                                put("thumbnailUrl", ref.thumbnailUrl.orEmpty())
                                put("isPlaylist", ref.isPlaylist)
                            },
                        )
                    }
                    root.put("browses", browseArr)
                    root.toString()
                }
                file.writeText(payload)
            }
        }
    }

    private fun Song.toJson(): JSONObject = JSONObject().apply {
        put("videoId", videoId)
        put("title", title)
        put("artist", artist)
        put("thumbnailUrl", thumbnailUrl.orEmpty())
        put("durationText", durationText.orEmpty())
        put("artistId", artistId.orEmpty())
        put("albumId", albumId.orEmpty())
        put("albumName", albumName.orEmpty())
        put("isVideo", isVideo)
        put("localUri", localUri.orEmpty())
    }

    private fun JSONObject.toSongOrNull(): Song? {
        val vid = optString("videoId").trim()
        if (vid.isBlank()) return null
        return Song(
            videoId = vid,
            title = optString("title").ifBlank { "Track" },
            artist = optString("artist"),
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() },
            durationText = optString("durationText").takeIf { it.isNotBlank() },
            artistId = optString("artistId").takeIf { it.isNotBlank() },
            albumId = optString("albumId").takeIf { it.isNotBlank() },
            albumName = optString("albumName").takeIf { it.isNotBlank() },
            isVideo = optBoolean("isVideo", false),
            localUri = optString("localUri").takeIf { it.isNotBlank() },
        )
    }

    private fun putSong(song: Song): String {
        val result = synchronized(cacheLock) {
            val id = "s" + (tokenSeq++).toString(36)
            songCache[id] = song
            id
        }
        schedulePersistTokens()
        return result
    }

    private fun getSong(id: String): Song? = synchronized(cacheLock) { songCache[id] }

    private fun putBrowse(ref: BrowseRef): String {
        var added = false
        val result = synchronized(cacheLock) {
            val existing = browseCache.entries.firstOrNull { it.value.browseId == ref.browseId }?.key
            if (existing != null) {
                if (ref.tracks != null) browseCache[existing] = ref
                existing
            } else {
                val id = "b" + (tokenSeq++).toString(36)
                browseCache[id] = ref
                added = true
                id
            }
        }
        if (added) schedulePersistTokens()
        return result
    }

    private fun getBrowse(id: String): BrowseRef? = synchronized(cacheLock) { browseCache[id] }

    private fun updateBrowseTracks(id: String, tracks: List<Song>) = synchronized(cacheLock) {
        val cur = browseCache[id] ?: return
        browseCache[id] = cur.copy(tracks = tracks)
    }

    private fun putShelf(shelf: HomeShelf): String = synchronized(cacheLock) {
        val id = (tokenSeq++).toString(36)
        shelfCache[id] = shelf
        id
    }

    private fun getShelf(id: String): HomeShelf? = synchronized(cacheLock) { shelfCache[id] }

    private fun putAiPlaylist(pl: GeneratedAiPlaylist): String = synchronized(cacheLock) {
        val id = (tokenSeq++).toString(36)
        aiPlaylistCache[id] = pl
        id
    }

    private fun getAiPlaylist(id: String): GeneratedAiPlaylist? = synchronized(cacheLock) { aiPlaylistCache[id] }

    private fun putSongList(songs: List<Song>): String = synchronized(cacheLock) {
        val id = (tokenSeq++).toString(36)
        songListCache[id] = songs
        id
    }

    private fun getSongList(id: String): List<Song>? = synchronized(cacheLock) { songListCache[id] }

    private fun rememberProcessedUpdateId(updId: Long): Boolean {
        if (updId <= 0L) return true
        synchronized(processedUpdateIds) {
            if (!processedUpdateIds.add(updId)) return false
            while (processedUpdateIds.size > 500) {
                val first = processedUpdateIds.firstOrNull() ?: break
                processedUpdateIds.remove(first)
            }
            return true
        }
    }

    fun isHealthy(): Boolean {
        val job = pollingJob ?: return false
        if (!job.isActive) return false
        val now = System.currentTimeMillis()
        val lastOk = lastPollSuccessAtMs
        val lastBeat = lastLoopHeartbeatAtMs
        return lastBeat > 0L && (now - lastBeat) < 75_000L &&
            lastOk > 0L && (now - lastOk) < 90_000L
    }

    fun isLoopActive(): Boolean {
        val job = pollingJob ?: return false
        val lastBeat = lastLoopHeartbeatAtMs
        return job.isActive && lastBeat > 0L && (System.currentTimeMillis() - lastBeat) < 75_000L
    }

    fun ensureAlive(context: Context) {
        if (!TelegramBotStore.hasMainBotToken() || !TelegramBotStore.botAssistantEnabled.value) return
        synchronized(startLock) {
            val active = pollingJob?.isActive == true
            val stale = active && lastLoopHeartbeatAtMs > 0L &&
                (System.currentTimeMillis() - lastLoopHeartbeatAtMs) > 75_000L
            if (stale) {
                Log.w(TAG, "Polling loop stalled (>75s). Resetting socket & restarting polling...")
                TelegramBotService.cancelActivePoll()
                pollingJob?.cancel()
                pollingJob = null
                TelegramBotService.evictPollingConnections()
            }
            if (pollingJob?.isActive != true) {
                start(context)
            }
        }
    }

    fun reconnect(context: Context, resetConnections: Boolean = true) {
        val appContext = context.applicationContext
        if (!TelegramBotStore.hasMainBotToken()) return
        synchronized(startLock) {
            TelegramBotService.cancelActivePoll()
            pollingJob?.cancel()
            pollingJob = null
            if (resetConnections) {
                TelegramBotService.evictPollingConnections()
            }
            _syncState.value = TelegramBotSyncState(status = TelegramSyncStatus.CONNECTING)
            start(appContext)
        }
    }

    fun start(context: Context) {
        val appContext = context.applicationContext
        ensureTokensLoaded(appContext)
        synchronized(startLock) {
            if (pollingJob?.isActive == true) return
            if (!TelegramBotStore.hasMainBotToken()) {
                _syncState.value = TelegramBotSyncState(
                    status = TelegramSyncStatus.ERROR,
                    lastError = "Bot token not configured",
                )
                return
            }

            lastLoopHeartbeatAtMs = System.currentTimeMillis()
            _syncState.value = _syncState.value.copy(
                status = if (lastPollSuccessAtMs > 0L) TelegramSyncStatus.RECONNECTING else TelegramSyncStatus.CONNECTING,
                lastError = null,
            )

            pollingJob = scope.launch {
                _isRunning.value = true
                val token = TelegramBotStore.effectiveBotToken()
                if (token.isBlank()) {
                    _isRunning.value = false
                    _syncState.value = TelegramBotSyncState(
                        status = TelegramSyncStatus.ERROR,
                        lastError = "Bot token not configured",
                    )
                    return@launch
                }

                // Check webhook info instead of calling deleteWebhook unconditionally on every start
                runCatching {
                    val webhookUrl = TelegramBotService.getWebhookInfo().getOrNull().orEmpty()
                    if (webhookUrl.isNotBlank()) {
                        Log.i(TAG, "Clearing active webhook on bot startup: $webhookUrl")
                        TelegramBotService.deleteWebhook(dropPendingUpdates = false)
                    }
                }

                if (commandsRegisteredForToken != token) {
                    registerCommands(token)
                    commandsRegisteredForToken = token
                }

                var offset = TelegramBotStore.getUpdateOffset()
                var networkFailures = 0
                var conflictFailures = 0
                var webhookClearedOnce = false

                try {
                    while (isActive && TelegramBotStore.hasMainBotToken() && TelegramBotStore.botAssistantEnabled.value) {
                        lastLoopHeartbeatAtMs = System.currentTimeMillis()
                        val activeToken = TelegramBotStore.effectiveBotToken()
                        if (activeToken.isBlank()) break

                        // Always stay monotonic with offset updates written by linking or worker runs
                        val storedOffset = TelegramBotStore.getUpdateOffset()
                        if (storedOffset > offset) {
                            offset = storedOffset
                        }

                        try {
                            val result = TelegramBotService.pollMutex.withLock {
                                TelegramBotService.pollUpdates(activeToken, offset, timeoutSeconds = 20)
                            }
                            lastLoopHeartbeatAtMs = System.currentTimeMillis()

                            when (result) {
                                is PollUpdatesResult.Success -> {
                                    networkFailures = 0
                                    conflictFailures = 0
                                    webhookClearedOnce = false
                                    val now = System.currentTimeMillis()
                                    lastPollSuccessAtMs = now
                                    _syncState.value = TelegramBotSyncState(
                                        status = TelegramSyncStatus.SYNCED,
                                        lastSuccessAtMs = now,
                                        lastError = null,
                                        consecutiveFailures = 0,
                                    )

                                    val updates = result.updates
                                    for (i in 0 until updates.length()) {
                                        val upd = updates.optJSONObject(i) ?: continue
                                        val updId = upd.optLong("update_id", -1L)
                                        if (updId >= offset) {
                                            offset = updId + 1L
                                            TelegramBotStore.setUpdateOffset(offset)
                                        }
                                        if (!rememberProcessedUpdateId(updId)) {
                                            continue
                                        }
                                        launch {
                                            runCatching {
                                                handleUpdate(appContext, activeToken, upd)
                                            }.onFailure { err ->
                                                if (err is CancellationException) throw err
                                                Log.w(TAG, "Update handler error: ${err.message}")
                                            }
                                        }
                                    }
                                }

                                PollUpdatesResult.ConflictWebhook -> {
                                    _syncState.value = TelegramBotSyncState(
                                        status = TelegramSyncStatus.RECONNECTING,
                                        lastSuccessAtMs = lastPollSuccessAtMs,
                                        lastError = "Clearing conflicting webhook…",
                                        consecutiveFailures = networkFailures + 1,
                                    )
                                    if (!webhookClearedOnce) {
                                        webhookClearedOnce = true
                                        runCatching {
                                            TelegramBotService.deleteWebhook(dropPendingUpdates = false)
                                        }
                                        delay(600L)
                                    } else {
                                        delay(5_000L)
                                    }
                                }

                                is PollUpdatesResult.ConflictOtherPoller -> {
                                    conflictFailures++
                                    val waitMs = minOf(20_000L, 3_000L * (1L shl minOf(conflictFailures - 1, 3))) +
                                        (0L..750L).random()
                                    _syncState.value = TelegramBotSyncState(
                                        status = TelegramSyncStatus.CONFLICT,
                                        lastSuccessAtMs = lastPollSuccessAtMs,
                                        lastError = "Another device/session is polling this bot — retrying in ${waitMs / 1000}s",
                                        consecutiveFailures = conflictFailures,
                                    )
                                    delay(waitMs)
                                }

                                is PollUpdatesResult.RateLimited -> {
                                    val waitMs = (result.retryAfterSeconds + 1L).coerceIn(2L, 60L) * 1_000L
                                    _syncState.value = TelegramBotSyncState(
                                        status = TelegramSyncStatus.RATE_LIMITED,
                                        lastSuccessAtMs = lastPollSuccessAtMs,
                                        lastError = "Telegram rate limit — pausing ${waitMs / 1000}s",
                                        consecutiveFailures = networkFailures + 1,
                                    )
                                    delay(waitMs)
                                }

                                is PollUpdatesResult.Unauthorized -> {
                                    _syncState.value = TelegramBotSyncState(
                                        status = TelegramSyncStatus.ERROR,
                                        lastSuccessAtMs = lastPollSuccessAtMs,
                                        lastError = result.description,
                                        consecutiveFailures = networkFailures + 1,
                                    )
                                    Log.e(TAG, "Stopping poll loop: ${result.description}")
                                    break
                                }

                                is PollUpdatesResult.NetworkError -> {
                                    if (result.description == "Poll restarted") {
                                        // Intentional interruption (e.g., manual link verify or reconnect)
                                        delay(250L)
                                    } else {
                                        networkFailures++
                                        val waitMs = minOf(20_000L, 1_500L * (1L shl minOf(networkFailures - 1, 4))) +
                                            (0L..450L).random()
                                        _syncState.value = TelegramBotSyncState(
                                            status = TelegramSyncStatus.RECONNECTING,
                                            lastSuccessAtMs = lastPollSuccessAtMs,
                                            lastError = if (result.isTimeout) "Connection timed out — reconnecting…" else result.description,
                                            consecutiveFailures = networkFailures,
                                        )
                                        delay(waitMs)
                                    }
                                }
                            }
                        } catch (c: CancellationException) {
                            throw c
                        } catch (e: Exception) {
                            networkFailures++
                            val waitMs = minOf(20_000L, 1_500L * (1L shl minOf(networkFailures - 1, 4)))
                            Log.w(TAG, "Polling error: ${e.message}")
                            _syncState.value = TelegramBotSyncState(
                                status = TelegramSyncStatus.RECONNECTING,
                                lastSuccessAtMs = lastPollSuccessAtMs,
                                lastError = e.message ?: "Connection lost — reconnecting…",
                                consecutiveFailures = networkFailures,
                            )
                            delay(waitMs)
                        }
                    }
                } finally {
                    _isRunning.value = false
                    if (_syncState.value.status != TelegramSyncStatus.ERROR) {
                        _syncState.value = _syncState.value.copy(status = TelegramSyncStatus.IDLE)
                    }
                }
            }
        }
    }

    /**
     * Drains pending Telegram updates for a bounded [durationMs] window during WorkManager
     * or AlarmManager background wakeups when the long-running polling loop is not active.
     */
    suspend fun pollSessionWindow(context: Context, durationMs: Long = 20_000L) {
        val appContext = context.applicationContext
        ensureTokensLoaded(appContext)
        if (!TelegramBotStore.hasMainBotToken() ||
            !TelegramBotStore.botAssistantEnabled.value
        ) return
        // Avoid fighting an already-active primary polling loop
        if (isLoopActive()) return
        if (!TelegramBotService.pollMutex.tryLock()) return

        try {
            val token = TelegramBotStore.effectiveBotToken()
            if (token.isBlank()) return

            if (commandsRegisteredForToken != token) {
                registerCommands(token)
                commandsRegisteredForToken = token
            }

            val deadline = System.currentTimeMillis() + durationMs
            var offset = TelegramBotStore.getUpdateOffset()

            coroutineScope {
                while (isActive && System.currentTimeMillis() < deadline && !isLoopActive()) {
                    val storedOffset = TelegramBotStore.getUpdateOffset()
                    if (storedOffset > offset) offset = storedOffset
                    val remainingSec = ((deadline - System.currentTimeMillis()) / 1_000L).toInt()
                    val timeoutSec = remainingSec.coerceIn(1, 8)
                    val result = runCatching {
                        TelegramBotService.pollUpdates(token, offset, timeoutSeconds = timeoutSec)
                    }.getOrNull() ?: break

                    when (result) {
                        is PollUpdatesResult.Success -> {
                            val now = System.currentTimeMillis()
                            lastPollSuccessAtMs = now
                            _syncState.value = TelegramBotSyncState(
                                status = TelegramSyncStatus.SYNCED,
                                lastSuccessAtMs = now,
                                lastError = null,
                                consecutiveFailures = 0,
                            )
                            val updates = result.updates
                            for (i in 0 until updates.length()) {
                                val upd = updates.optJSONObject(i) ?: continue
                                val updId = upd.optLong("update_id", -1L)
                                if (updId >= offset) {
                                    offset = updId + 1L
                                    TelegramBotStore.setUpdateOffset(offset)
                                }
                                if (!rememberProcessedUpdateId(updId)) {
                                    continue
                                }
                                launch {
                                    runCatching {
                                        handleUpdate(appContext, token, upd)
                                    }.onFailure { err ->
                                        if (err is CancellationException) throw err
                                        Log.w(TAG, "Worker update error: ${err.message}")
                                    }
                                }
                            }
                        }
                        PollUpdatesResult.ConflictWebhook -> {
                            runCatching { TelegramBotService.deleteWebhook(dropPendingUpdates = false) }
                            break
                        }
                        is PollUpdatesResult.ConflictOtherPoller,
                        is PollUpdatesResult.RateLimited,
                        is PollUpdatesResult.Unauthorized,
                        is PollUpdatesResult.NetworkError,
                        -> break
                    }
                }
            }
        } finally {
            TelegramBotService.pollMutex.unlock()
        }
    }

    fun stop() {
        synchronized(startLock) {
            TelegramBotService.cancelActivePoll()
            pollingJob?.cancel()
            pollingJob = null
            _isRunning.value = false
            _syncState.value = TelegramBotSyncState(
                status = TelegramSyncStatus.IDLE,
                lastSuccessAtMs = lastPollSuccessAtMs,
            )
            pendingInputModeByChat.clear()
        }
    }

    fun pushMainMenuToUser(context: Context) {
        val token = TelegramBotStore.effectiveBotToken()
        val chatId = TelegramBotStore.chatId.value
        if (token.isBlank() || chatId.isBlank()) return
        scope.launch {
            if (commandsRegisteredForToken != token) {
                registerCommands(token)
                commandsRegisteredForToken = token
            }
            val (text, markup) = buildHubMessage(context.applicationContext)
            TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
        }
    }

    fun pushNowPlayingCardToUser(context: Context, songOverride: Song? = null) {
        val token = TelegramBotStore.effectiveBotToken()
        val chatId = TelegramBotStore.chatId.value
        if (token.isBlank() || chatId.isBlank()) return
        val appContext = context.applicationContext
        scope.launch {
            val np = TelegramPlayerBridge.getNowPlaying(appContext)
            val song = songOverride ?: np.song ?: return@launch
            sendLiveTrackCard(appContext, token, chatId, song)
        }
    }

    suspend fun launchSmartDjFromApp(
        context: Context,
        seedSong: Song?,
        beamToTelegram: Boolean = true,
    ): Result<GeneratedAiPlaylist> {
        val res = NeuralMusicConcierge.buildAutoDjFlow(seedSong = seedSong, vibeHint = null, trackCount = 6)
        res.onSuccess { mix ->
            val songs = mix.tracks.map { it.song }
            if (songs.isNotEmpty()) {
                TelegramPlayerBridge.playSongs(context, songs, 0, mix.title)
            }
            if (beamToTelegram) {
                val token = TelegramBotStore.effectiveBotToken()
                val chatId = TelegramBotStore.chatId.value
                if (token.isNotBlank() && chatId.isNotBlank()) {
                    val aiToken = putAiPlaylist(mix)
                    val text = buildDjMixMessageText(mix)
                    val rows = listOf(
                        listOf(
                            btn("📦 Send All Audio (${mix.tracks.size})", "act:send_ai:$aiToken"),
                            btn("🎧 Now Playing", "nav:now"),
                        ),
                        listOf(btn("⬅️ Back to Menu", "nav:hub")),
                    )
                    TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = inlineKeyboard(rows))
                }
            }
        }
        return res
    }

    /**
     * Mirrors newly discovered artist songs, singles, and albums from [ArtistUpdates]
     * straight to the user's linked Telegram chat with cover art and instant action buttons.
     */
    fun mirrorArtistReleases(context: Context, releases: List<ArtistUpdates.NewRelease>) {
        if (releases.isEmpty()) return
        if (!TelegramBotStore.isConfigured()) return
        if (!TelegramBotStore.artistAlertsEnabled.value) return
        val token = TelegramBotStore.effectiveBotToken()
        val chatId = TelegramBotStore.chatId.value.trim()
        if (token.isBlank() || chatId.isBlank()) return

        val appCtx = context.applicationContext
        ensureTokensLoaded(appCtx)

        scope.launch {
            if (releases.size <= 3) {
                releases.forEach { release ->
                    sendSingleReleaseCard(token, chatId, release)
                    delay(200L)
                }
            } else {
                sendGroupedReleasesDigest(token, chatId, releases)
            }
        }
    }

    private fun registerCommands(token: String) {
        TelegramBotService.setMyCommands(
            token,
            listOf(
                "menu" to "Open Pusic Hub & Account Menu",
                "now" to "Now Playing & phone remote controls",
                "jukebox" to "Live QR Jukebox DJ Booth & queue moderation",
                "party" to "Listen Together party status & reactions",
                "releases" to "Check liked & followed artists for new drops",
                "dna" to "AI Sonic DNA & Story of current track",
                "dj" to "Smart Auto-DJ Mixtape from current track",
                "search" to "Search songs, albums & playlists",
                "find" to "Top 5 songs from lyric or voice",
                "ai" to "Generate an AI Mixtape playlist",
                "liked" to "Browse & download Liked Songs",
                "playlists" to "Browse & send your Playlists",
                "downloads" to "Browse offline downloaded tracks",
            ),
        )
    }

    private suspend fun handleUpdate(context: Context, token: String, update: JSONObject) {
        ensureTokensLoaded(context)
        val linkedChatId = TelegramBotStore.chatId.value.trim()
        val linkCode = TelegramBotStore.linkCode.value.trim()

        val message = update.optJSONObject("message")
        if (message != null) {
            val chatId = message.optJSONObject("chat")?.optLong("id", 0L)?.takeIf { it != 0L }?.toString()
                ?: return
            val msgId = message.optLong("message_id", 0L)
            if (msgId > 0L) {
                val key = "$chatId:$msgId"
                if (!processedMessageKeys.add(key)) return
                if (processedMessageKeys.size > 800) {
                    val first = processedMessageKeys.firstOrNull()
                    if (first != null) processedMessageKeys.remove(first)
                }
            }
            val text = message.optString("text", "").trim()
            val caption = message.optString("caption", "").trim()
            val effectiveText = if (text.isNotBlank()) text else caption

            val matchesLinkCode = linkCode.isNotBlank() && effectiveText.contains(linkCode, ignoreCase = true)
            val hasOtherLinkCode = effectiveText.contains("link_", ignoreCase = true) && !matchesLinkCode

            // Protect this device's linked chat ID from being hijacked by other users sharing the same bot
            if (linkedChatId.isNotBlank()) {
                if (chatId != linkedChatId) {
                    if (matchesLinkCode) {
                        TelegramBotStore.setChatId(chatId)
                    } else {
                        Log.d(TAG, "Ignoring message from unlinked chat $chatId")
                        return
                    }
                }
            } else {
                // Only auto-link when unlinked if message carries this user's code or is a clean /start
                if (hasOtherLinkCode) {
                    Log.d(TAG, "Ignoring link code intended for another device")
                    return
                }
                if (matchesLinkCode || effectiveText.startsWith("/start") || effectiveText.startsWith("/menu")) {
                    TelegramBotStore.setChatId(chatId)
                } else {
                    return
                }
            }

            if (message.has("voice") || message.has("audio") || message.has("video") || message.has("video_note") || message.has("document")) {
                handleIncomingMediaOrFile(context, token, chatId, message, effectiveText)
                return
            }

            if (effectiveText.isEmpty()) return
            handleTextMessage(context, token, chatId, effectiveText)
            return
        }

        val callback = update.optJSONObject("callback_query")
        if (callback != null) {
            val cbId = callback.optString("id")
            if (cbId.isNotBlank()) {
                if (!processedCallbackIds.add(cbId)) return
                if (processedCallbackIds.size > 500) {
                    val first = processedCallbackIds.firstOrNull()
                    if (first != null) processedCallbackIds.remove(first)
                }
            }
            val msgObj = callback.optJSONObject("message") ?: return
            val chatId = msgObj.optJSONObject("chat")?.optLong("id", 0L)?.takeIf { it != 0L }?.toString()
                ?: return
            if (linkedChatId.isNotBlank() && chatId != linkedChatId) {
                Log.d(TAG, "Ignoring callback from unlinked chat $chatId")
                return
            }
            if (linkedChatId.isBlank()) {
                TelegramBotStore.setChatId(chatId)
            }

            val messageId = msgObj.optLong("message_id", -1L)
            val data = callback.optString("data", "")
            handleCallback(context, token, chatId, messageId, cbId, data)
        }
    }

    private suspend fun handleTextMessage(context: Context, token: String, chatId: String, rawText: String) {
        val trimmed = rawText.trim()
        val cmdWord = trimmed.substringBefore(' ').substringBefore('@').lowercase()
        val arg = trimmed.substringAfter(' ', "").trim()

        if (cmdWord in listOf("/start", "/menu", "/help")) {
            pendingInputModeByChat.remove(chatId)
            val now = System.currentTimeMillis()
            val lastMenu = recentMenuByChatAtMs[chatId] ?: 0L
            if (now - lastMenu < 1500L) {
                Log.d(TAG, "Ignoring duplicate $cmdWord command within 1.5s")
                return
            }
            recentMenuByChatAtMs[chatId] = now
            val (text, markup) = buildHubMessage(context)
            TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            return
        }

        if (!trimmed.startsWith("/")) {
            val mode = pendingInputModeByChat.remove(chatId) ?: InputMode.NONE
            when (mode) {
                InputMode.SEARCH_QUERY -> {
                    sendSearchResults(token, chatId, null, trimmed)
                    return
                }
                InputMode.AI_PROMPT -> {
                    generateAndShowAiPlaylist(token, chatId, trimmed)
                    return
                }
                InputMode.DJ_PROMPT -> {
                    launchSmartAutoDj(context, token, chatId, vibeHint = trimmed)
                    return
                }
                InputMode.FIND_LYRIC -> {
                    sendLyricSimilarityMatches(token, chatId, trimmed)
                    return
                }
                InputMode.NONE -> {
                    // Treat plain text as quick search for convenience!
                    sendSearchResults(token, chatId, null, trimmed)
                    return
                }
            }
        }

        pendingInputModeByChat.remove(chatId)

        when (cmdWord) {
            "/account" -> {
                val (text, markup) = buildAccountMessage()
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/party" -> {
                val (text, markup) = buildPartyMessage()
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/jukebox", "/jb" -> {
                val (text, markup) = buildJukeboxMessage()
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/releases", "/drops" -> {
                val (text, markup) = buildReleasesOverviewMessage(context)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/liked" -> {
                val (text, markup) = buildLikedPageMessage(page = 0, forceRefresh = false)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/playlists" -> {
                val (text, markup) = buildPlaylistsMessage(page = 0)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/albums" -> {
                val (text, markup) = buildAlbumsMessage(page = 0)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/home" -> {
                val (text, markup) = buildHomeShelvesMessage()
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/search" -> {
                if (arg.isBlank()) {
                    pendingInputModeByChat[chatId] = InputMode.SEARCH_QUERY
                    TelegramBotService.sendTextMessage(
                        token,
                        chatId,
                        "🔍 <b>Search Pusic Catalog</b>\nReply with a song, artist, album, or playlist name.",
                        replyMarkup = backToMenuKeyboard(),
                    )
                } else {
                    sendSearchResults(token, chatId, null, arg)
                }
            }
            "/ai" -> {
                if (arg.isBlank()) {
                    pendingInputModeByChat[chatId] = InputMode.AI_PROMPT
                    TelegramBotService.sendTextMessage(
                        token,
                        chatId,
                        "✨ <b>Pusic AI Mixtape Studio</b>\nDescribe the vibe, mood, genre, or artists you want and I will curate it for you!",
                        replyMarkup = backToMenuKeyboard(),
                    )
                } else {
                    generateAndShowAiPlaylist(token, chatId, arg)
                }
            }
            "/now" -> {
                val (text, markup) = buildNowPlayingMessage(context)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/play" -> {
                TelegramPlayerBridge.setPlaying(context, true)
                val (text, markup) = buildNowPlayingMessage(context)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/pause" -> {
                TelegramPlayerBridge.setPlaying(context, false)
                val (text, markup) = buildNowPlayingMessage(context)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/next" -> {
                TelegramPlayerBridge.skipNext(context)
                delay(300)
                val (text, markup) = buildNowPlayingMessage(context)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/prev" -> {
                TelegramPlayerBridge.skipPrevious(context)
                delay(300)
                val (text, markup) = buildNowPlayingMessage(context)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/like" -> {
                val np = TelegramPlayerBridge.getNowPlaying(context).song
                if (np == null) {
                    TelegramBotService.sendTextMessage(token, chatId, "Nothing is currently playing on your phone.")
                } else {
                    val res = TelegramPlayerBridge.toggleLike(np)
                    val msg = res.fold(
                        onSuccess = { status ->
                            if (status == LikeStatus.LIKE) "❤️ Liked <b>${esc(np.title)}</b>" else "💔 Removed like from <b>${esc(np.title)}</b>"
                        },
                        onFailure = { "Could not update like: ${esc(it.message ?: "Sign in required")}" },
                    )
                    TelegramBotService.sendTextMessage(token, chatId, msg)
                }
            }
            "/lyrics" -> {
                val np = TelegramPlayerBridge.getNowPlaying(context).song
                if (np == null) {
                    TelegramBotService.sendTextMessage(token, chatId, "Nothing is playing right now.")
                } else {
                    sendLyricsForSong(token, chatId, np)
                }
            }
            "/downloads" -> {
                val (text, markup) = buildDownloadsMessage(context, page = 0)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
            "/dna" -> {
                val targetSong = if (arg.isNotBlank()) {
                    searchTopSong(arg)
                } else {
                    TelegramPlayerBridge.getNowPlaying(context).song
                }
                if (targetSong == null) {
                    TelegramBotService.sendTextMessage(
                        token,
                        chatId,
                        "🧬 <b>Sonic DNA Studio</b>\nPlay a track on your phone or send <code>/dna Song Name</code> to reveal its BPM, Key, Energy, Story &amp; Hidden Gems.",
                        replyMarkup = backToMenuKeyboard(),
                    )
                } else {
                    sendSonicDnaReport(token, chatId, targetSong)
                }
            }
            "/dj" -> {
                launchSmartAutoDj(context, token, chatId, vibeHint = arg.takeIf { it.isNotBlank() })
            }
            "/find", "/lyric" -> {
                if (arg.isBlank()) {
                    pendingInputModeByChat[chatId] = InputMode.FIND_LYRIC
                    TelegramBotService.sendTextMessage(
                        token,
                        chatId,
                        "🎯 <b>Top 5 Song Finder</b>\nReply with any <b>lyric line</b> you remember, OR send a <b>voice note</b> (hum, sing, or record the song) and I will rank the top 5 closest matches from highest to lowest similarity.",
                        replyMarkup = backToMenuKeyboard(),
                    )
                } else {
                    sendLyricSimilarityMatches(token, chatId, arg)
                }
            }
            else -> {
                val (text, markup) = buildHubMessage(context)
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
            }
        }
    }

    private suspend fun handleCallback(
        context: Context,
        token: String,
        chatId: String,
        messageId: Long,
        callbackId: String,
        data: String,
    ) {
        val parts = data.split(':')
        val prefix = parts.getOrNull(0).orEmpty()

        when (prefix) {
            "nav" -> {
                val target = parts.getOrNull(1).orEmpty()
                val page = parts.getOrNull(2)?.toIntOrNull() ?: 0
                when (target) {
                    "hub" -> {
                        pendingInputModeByChat.remove(chatId)
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildHubMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "party" -> {
                        pendingInputModeByChat.remove(chatId)
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildPartyMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "jukebox" -> {
                        pendingInputModeByChat.remove(chatId)
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildJukeboxMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "releases" -> {
                        pendingInputModeByChat.remove(chatId)
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildReleasesOverviewMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "account" -> {
                        pendingInputModeByChat.remove(chatId)
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildAccountMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "liked" -> {
                        val refresh = parts.getOrNull(3) == "r"
                        TelegramBotService.answerCallbackQuery(token, callbackId, if (refresh) "Refreshing Liked Songs…" else null)
                        val (text, markup) = buildLikedPageMessage(page = page, forceRefresh = refresh)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "playlists" -> {
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildPlaylistsMessage(page = page)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "albums" -> {
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildAlbumsMessage(page = page)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "home" -> {
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildHomeShelvesMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "downloads" -> {
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildDownloadsMessage(context, page = page)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "now" -> {
                        pendingInputModeByChat.remove(chatId)
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildNowPlayingMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "search_prompt" -> {
                        pendingInputModeByChat[chatId] = InputMode.SEARCH_QUERY
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        TelegramBotService.sendTextMessage(
                            token,
                            chatId,
                            "🔍 <b>Search Pusic Catalog</b>\nSend a song title, artist, album, or playlist name below.",
                            replyMarkup = backToMenuKeyboard(),
                        )
                    }
                    "ai_prompt" -> {
                        pendingInputModeByChat[chatId] = InputMode.AI_PROMPT
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        TelegramBotService.sendTextMessage(
                            token,
                            chatId,
                            "✨ <b>Pusic AI Mixtape Studio</b>\nReply with any mood, activity, genre, or artists (e.g. <i>late night neon synthwave drive</i>).",
                            replyMarkup = backToMenuKeyboard(),
                        )
                    }
                    "dj_prompt" -> {
                        pendingInputModeByChat[chatId] = InputMode.DJ_PROMPT
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val np = TelegramPlayerBridge.getNowPlaying(context).song
                        val seedHint = np?.let { "\nCurrently playing: <b>${esc(it.title)}</b>" }.orEmpty()
                        TelegramBotService.sendTextMessage(
                            token,
                            chatId,
                            "📻 <b>Smart Auto-DJ</b>$seedHint\nReply with a mood or transition direction, or tap Auto-Continue below!",
                            replyMarkup = inlineKeyboard(
                                listOf(
                                    listOf(btn("⚡ Auto-Continue from Current Track", "act:dj_from_now")),
                                    listOf(btn("⬅️ Back to Menu", "nav:hub")),
                                ),
                            ),
                        )
                    }
                    "find_prompt" -> {
                        pendingInputModeByChat[chatId] = InputMode.FIND_LYRIC
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        TelegramBotService.sendTextMessage(
                            token,
                            chatId,
                            "🎯 <b>Top 5 Song Finder</b>\nReply with a <b>lyric snippet</b> OR send a <b>voice note</b> (hum, sing, or play a song clip). I'll rank the top 5 closest songs from highest to lowest similarity!",
                            replyMarkup = backToMenuKeyboard(),
                        )
                    }
                    "dna_now" -> {
                        val np = TelegramPlayerBridge.getNowPlaying(context).song
                        if (np == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Nothing playing right now")
                        } else {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Analyzing ${np.title}…")
                            sendSonicDnaReport(token, chatId, np)
                        }
                    }
                }
            }

            "song" -> {
                val songToken = parts.getOrNull(1).orEmpty()
                val song = getSong(songToken)
                if (song == null) {
                    TelegramBotService.answerCallbackQuery(token, callbackId, "Track expired, reopen list")
                    return
                }
                TelegramBotService.answerCallbackQuery(token, callbackId)
                val (text, markup) = buildSongDetailMessage(context, song, songToken)
                editOrSend(token, chatId, messageId, text, markup)
            }

            "col" -> {
                val browseToken = parts.getOrNull(1).orEmpty()
                val page = parts.getOrNull(2)?.toIntOrNull() ?: 0
                val ref = getBrowse(browseToken)
                if (ref == null) {
                    TelegramBotService.answerCallbackQuery(token, callbackId, "Collection expired, reopen list")
                    return
                }
                TelegramBotService.answerCallbackQuery(token, callbackId)
                val (text, markup) = buildCollectionDetailMessage(browseToken, ref, page)
                editOrSend(token, chatId, messageId, text, markup)
            }

            "shelf" -> {
                val shelfToken = parts.getOrNull(1).orEmpty()
                val page = parts.getOrNull(2)?.toIntOrNull() ?: 0
                val shelf = getShelf(shelfToken)
                if (shelf == null) {
                    TelegramBotService.answerCallbackQuery(token, callbackId, "Shelf expired, reopen Home")
                    return
                }
                TelegramBotService.answerCallbackQuery(token, callbackId)
                val (text, markup) = buildShelfItemsMessage(shelfToken, shelf, page)
                editOrSend(token, chatId, messageId, text, markup)
            }

            "act" -> {
                val action = parts.getOrNull(1).orEmpty()
                when (action) {
                    "toggle_fast" -> {
                        val next = !TelegramBotStore.fastDelivery.value
                        TelegramBotStore.setFastDelivery(next)
                        TelegramBotService.answerCallbackQuery(token, callbackId, if (next) "Turbo Fast Mode ON" else "Turbo Fast Mode OFF")
                        val (text, markup) = buildHubMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "toggle_party_alerts" -> {
                        val next = !TelegramBotStore.partyAlertsEnabled.value
                        TelegramBotStore.setPartyAlertsEnabled(next)
                        TelegramBotService.answerCallbackQuery(token, callbackId, if (next) "Party Alerts ON" else "Party Alerts OFF")
                        val (text, markup) = buildHubMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "toggle_artist_alerts" -> {
                        val next = !TelegramBotStore.artistAlertsEnabled.value
                        TelegramBotStore.setArtistAlertsEnabled(next)
                        TelegramBotService.answerCallbackQuery(token, callbackId, if (next) "Artist Drops ON" else "Artist Drops OFF")
                        val (text, markup) = buildHubMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "check_releases" -> {
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Checking artists for new drops…")
                        val status = ArtistUpdates.checkNow(context, manual = true)
                        val statusSummary = buildString {
                            append("🔔 <b>Artist Release Check Complete</b>\n\n")
                            when {
                                status.error != null -> append("⚠️ ${esc(status.error)}")
                                status.lastNewCount > 0 -> append("🎉 Found <b>${status.lastNewCount}</b> new release(s) across ${status.monitoredCount} artists — sent above!")
                                status.seededArtists > 0 -> append("✨ Saved baseline for ${status.seededArtists} new artist(s) (${status.monitoredCount} monitored). Future drops will appear right here!")
                                else -> append("✅ Checked ${status.monitoredCount} artist(s). No new drops since your last check.")
                            }
                        }
                        TelegramBotService.sendTextMessage(
                            token,
                            chatId,
                            statusSummary,
                            replyMarkup = inlineKeyboard(
                                listOf(
                                    listOf(btn("🔔 Artist Drops", "nav:releases"), btn("⬅️ Menu", "nav:hub")),
                                ),
                            ),
                        )
                    }
                    "jb_auto" -> {
                        val next = !JukeboxManager.state.value.autoApprove
                        JukeboxManager.setAutoApprove(next)
                        TelegramBotService.answerCallbackQuery(token, callbackId, if (next) "Auto-Queue ON" else "Host Approval ON")
                        val (text, markup) = buildJukeboxMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "jb_votes" -> {
                        val next = !JukeboxManager.state.value.allowUpvotes
                        JukeboxManager.setAllowUpvotes(next)
                        TelegramBotService.answerCallbackQuery(token, callbackId, if (next) "Guest Upvotes ON" else "Guest Upvotes OFF")
                        val (text, markup) = buildJukeboxMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "jb_sort" -> {
                        val next = !JukeboxManager.state.value.sortByVotes
                        JukeboxManager.setSortByVotes(next)
                        TelegramBotService.answerCallbackQuery(token, callbackId, if (next) "Sorted by Votes" else "Sorted First-In")
                        val (text, markup) = buildJukeboxMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "jb_skip" -> {
                        if (!JukeboxManager.state.value.isRunning) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "QR Jukebox is offline")
                        } else {
                            JukeboxManager.skipCurrent()
                            delay(250L)
                            TelegramBotService.answerCallbackQuery(token, callbackId, "⏭️ Skipped track")
                            val (text, markup) = buildJukeboxMessage()
                            editOrSend(token, chatId, messageId, text, markup)
                        }
                    }
                    "jb_ok" -> {
                        val reqId = parts.getOrNull(2)?.toLongOrNull()
                        val req = reqId?.let { id -> JukeboxManager.state.value.pendingRequests.firstOrNull { it.id == id } }
                        if (req == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Request already handled")
                        } else {
                            JukeboxManager.approveRequest(req.id)
                            TelegramBotService.answerCallbackQuery(token, callbackId, "✅ Queued ${req.song.title}")
                        }
                        val (text, markup) = buildJukeboxMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "jb_next" -> {
                        val reqId = parts.getOrNull(2)?.toLongOrNull()
                        val req = reqId?.let { id -> JukeboxManager.state.value.pendingRequests.firstOrNull { it.id == id } }
                        if (req == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Request already handled")
                        } else {
                            JukeboxManager.approvePlayNext(req.id)
                            TelegramBotService.answerCallbackQuery(token, callbackId, "⏭️ Playing ${req.song.title} next!")
                        }
                        val (text, markup) = buildJukeboxMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "jb_no" -> {
                        val reqId = parts.getOrNull(2)?.toLongOrNull()
                        val req = reqId?.let { id -> JukeboxManager.state.value.pendingRequests.firstOrNull { it.id == id } }
                        if (req == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Request already handled")
                        } else {
                            JukeboxManager.rejectRequest(req.id)
                            TelegramBotService.answerCallbackQuery(token, callbackId, "❌ Declined ${req.song.title}")
                        }
                        val (text, markup) = buildJukeboxMessage()
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "jb_add" -> {
                        val song = getSong(parts.getOrNull(2).orEmpty())
                        if (song == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Track expired")
                            return
                        }
                        if (!JukeboxManager.state.value.isRunning) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Start QR Jukebox in Pusic first")
                        } else {
                            JukeboxManager.queueFromTelegram(song, playNext = false)
                            TelegramBotService.answerCallbackQuery(token, callbackId, "🎛️ Added '${song.title}' to Jukebox queue!")
                        }
                    }
                    "party_react" -> {
                        val emoji = parts.getOrNull(2).orEmpty().ifBlank { "🔥" }
                        val partyState = ListenTogether.state.value
                        if (!partyState.inParty) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Not in a Listen Together party right now")
                        } else {
                            ListenTogether.sendReaction(emoji)
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Sent $emoji to Party ${partyState.code}!")
                        }
                    }
                    "send_song" -> {
                        val song = getSong(parts.getOrNull(2).orEmpty())
                        if (song == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Track expired")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Sending ${song.title}…")
                        val started = TelegramBotService.startSongDelivery(context, song, allowCardFallback = false)
                        if (!started) {
                            TelegramBotService.sendTextMessage(token, chatId, "⏳ Another Telegram transfer is in progress — please wait a moment.")
                        }
                    }
                    "retry_song" -> {
                        val videoId = parts.getOrNull(2).orEmpty()
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Retrying audio download…")
                        val targetSong = TelegramBotService.getCachedSong(videoId) ?: searchTopSong(videoId)
                        if (targetSong != null) {
                            TelegramBotService.startSongDelivery(context, targetSong, allowCardFallback = false)
                        } else {
                            TelegramBotService.sendTextMessage(token, chatId, "❌ Could not find track details to retry.")
                        }
                    }
                    "retry_play" -> {
                        val videoId = parts.getOrNull(2).orEmpty()
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Starting playback on phone…")
                        val targetSong = TelegramBotService.getCachedSong(videoId) ?: searchTopSong(videoId)
                        if (targetSong != null) {
                            TelegramPlayerBridge.playSongs(context, listOf(targetSong), 0, "Telegram")
                        } else {
                            TelegramBotService.sendTextMessage(token, chatId, "❌ Could not find track details.")
                        }
                    }
                    "play_song" -> {
                        val song = getSong(parts.getOrNull(2).orEmpty())
                        if (song == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Track expired, reopen list")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "▶️ Starting ${song.title}…")
                        val ok = TelegramPlayerBridge.playSongs(context, listOf(song), 0, "Telegram")
                        if (!ok) {
                            TelegramBotService.sendTextMessage(
                                token,
                                chatId,
                                "❌ Could not start playback on your phone for <b>${esc(song.title)}</b>.",
                            )
                        }
                    }
                    "like_song" -> {
                        val songToken = parts.getOrNull(2).orEmpty()
                        val song = getSong(songToken)
                        if (song == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Track expired")
                            return
                        }
                        val res = TelegramPlayerBridge.toggleLike(song)
                        res.fold(
                            onSuccess = { status ->
                                TelegramBotService.answerCallbackQuery(
                                    token,
                                    callbackId,
                                    if (status == LikeStatus.LIKE) "❤️ Added to Liked Songs" else "💔 Removed from Liked Songs",
                                )
                                val (text, markup) = buildSongDetailMessage(context, song, songToken)
                                editOrSend(token, chatId, messageId, text, markup)
                            },
                            onFailure = {
                                TelegramBotService.answerCallbackQuery(token, callbackId, "Sign in to YouTube Music in Pusic first")
                            },
                        )
                    }
                    "lyrics_song" -> {
                        val song = getSong(parts.getOrNull(2).orEmpty())
                        if (song == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Track expired")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Fetching lyrics…")
                        sendLyricsForSong(token, chatId, song)
                    }
                    "send_col" -> {
                        val browseToken = parts.getOrNull(2).orEmpty()
                        val ref = getBrowse(browseToken)
                        if (ref == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Collection expired")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Preparing ${ref.title}…")
                        val tracks = ensureBrowseTracks(browseToken, ref)
                        if (tracks.isEmpty()) {
                            TelegramBotService.sendTextMessage(token, chatId, "❌ No tracks found in <b>${esc(ref.title)}</b>.")
                        } else {
                            val started = TelegramBotService.startAlbumDelivery(
                                context = context,
                                albumTitle = ref.title,
                                artist = ref.subtitle,
                                coverUrl = ref.thumbnailUrl,
                                year = null,
                                songs = tracks,
                                isPlaylist = ref.isPlaylist,
                            )
                            if (!started) {
                                TelegramBotService.sendTextMessage(token, chatId, "⏳ A Telegram transfer is already running.")
                            }
                        }
                    }
                    "play_col" -> {
                        val browseToken = parts.getOrNull(2).orEmpty()
                        val ref = getBrowse(browseToken)
                        if (ref == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Collection expired, reopen list")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "▶️ Loading ${ref.title} on phone…")
                        val tracks = ensureBrowseTracks(browseToken, ref)
                        val ok = tracks.isNotEmpty() && TelegramPlayerBridge.playSongs(context, tracks, 0, ref.title)
                        val feedback = if (ok) {
                            "▶️ Playing <b>${esc(ref.title)}</b> (${tracks.size} tracks) on your phone."
                        } else {
                            "❌ Could not start playback for <b>${esc(ref.title)}</b>."
                        }
                        TelegramBotService.sendTextMessage(
                            token,
                            chatId,
                            feedback,
                            replyMarkup = inlineKeyboard(listOf(listOf(btn("🎧 Now Playing Remote", "nav:now"), btn("⬅️ Menu", "nav:hub")))),
                        )
                    }
                    "send_liked_page" -> {
                        val page = parts.getOrNull(2)?.toIntOrNull() ?: 0
                        val songs = getLikedSongs(false)
                        val slice = slicePage(songs, page)
                        if (slice.isEmpty()) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "No liked songs")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Sending ${slice.size} Liked Songs…")
                        val started = TelegramBotService.startAlbumDelivery(
                            context = context,
                            albumTitle = "Liked Music (Page ${page + 1})",
                            artist = "Pusic Account",
                            coverUrl = slice.firstOrNull()?.thumbnailUrl,
                            year = null,
                            songs = slice,
                            isPlaylist = true,
                        )
                        if (!started) {
                            TelegramBotService.sendTextMessage(token, chatId, "⏳ A Telegram transfer is already running.")
                        }
                    }
                    "play_liked" -> {
                        val page = parts.getOrNull(2)?.toIntOrNull() ?: 0
                        TelegramBotService.answerCallbackQuery(token, callbackId, "▶️ Starting Liked Songs on phone…")
                        val songs = getLikedSongs(false)
                        val startIdx = (page * PAGE_SIZE).coerceIn(0, (songs.size - 1).coerceAtLeast(0))
                        val ok = songs.isNotEmpty() && TelegramPlayerBridge.playSongs(context, songs, startIdx, "Liked Songs")
                        val feedback = if (ok) {
                            "▶️ Playing <b>Liked Songs</b> on your phone."
                        } else {
                            "❌ Could not start Liked Songs on your phone."
                        }
                        TelegramBotService.sendTextMessage(
                            token,
                            chatId,
                            feedback,
                            replyMarkup = inlineKeyboard(listOf(listOf(btn("🎧 Now Playing Remote", "nav:now"), btn("⬅️ Menu", "nav:hub")))),
                        )
                    }
                    "send_list" -> {
                        val listToken = parts.getOrNull(2).orEmpty()
                        val songs = getSongList(listToken).orEmpty()
                        if (songs.isEmpty()) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "List expired")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Sending ${songs.size} tracks…")
                        val started = TelegramBotService.startAlbumDelivery(
                            context = context,
                            albumTitle = "Offline Downloads",
                            artist = "Pusic",
                            coverUrl = songs.firstOrNull()?.thumbnailUrl,
                            year = null,
                            songs = songs,
                            isPlaylist = true,
                        )
                        if (!started) {
                            TelegramBotService.sendTextMessage(token, chatId, "⏳ A Telegram transfer is already running.")
                        }
                    }
                    "play_list" -> {
                        val listToken = parts.getOrNull(2).orEmpty()
                        val songs = getSongList(listToken).orEmpty()
                        if (songs.isEmpty()) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Track list expired")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "▶️ Playing ${songs.size} tracks on phone…")
                        val ok = TelegramPlayerBridge.playSongs(context, songs, 0, "Telegram Concierge")
                        val feedback = if (ok) {
                            "▶️ Queued &amp; playing <b>${songs.size} tracks</b> on your phone."
                        } else {
                            "❌ Could not start playback on your phone."
                        }
                        TelegramBotService.sendTextMessage(
                            token,
                            chatId,
                            feedback,
                            replyMarkup = inlineKeyboard(listOf(listOf(btn("🎧 Now Playing Remote", "nav:now"), btn("⬅️ Menu", "nav:hub")))),
                        )
                    }
                    "dna_song" -> {
                        val song = getSong(parts.getOrNull(2).orEmpty())
                        if (song == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Track expired")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "🧬 Analyzing Sonic DNA…")
                        sendSonicDnaReport(token, chatId, song)
                    }
                    "dj_from_now" -> {
                        TelegramBotService.answerCallbackQuery(token, callbackId, "📻 Mixing Smart Auto-DJ set…")
                        launchSmartAutoDj(context, token, chatId, vibeHint = null)
                    }
                    "send_card_now" -> {
                        val np = TelegramPlayerBridge.getNowPlaying(context).song
                        if (np == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Nothing playing")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "🎬 Sending Track Story Card…")
                        sendLiveTrackCard(context, token, chatId, np)
                    }
                    "send_ai" -> {
                        val pl = getAiPlaylist(parts.getOrNull(2).orEmpty())
                        if (pl == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Mixtape expired")
                            return
                        }
                        val songs = pl.tracks.map { it.song }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Sending ${pl.title}…")
                        val started = TelegramBotService.startAlbumDelivery(
                            context = context,
                            albumTitle = pl.title,
                            artist = "Pusic AI Studio",
                            coverUrl = songs.firstOrNull()?.thumbnailUrl,
                            year = null,
                            songs = songs,
                            isPlaylist = true,
                        )
                        if (!started) {
                            TelegramBotService.sendTextMessage(token, chatId, "⏳ A Telegram transfer is already running.")
                        }
                    }
                    "play_ai" -> {
                        val pl = getAiPlaylist(parts.getOrNull(2).orEmpty())
                        if (pl == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Mixtape expired")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "▶️ Playing ${pl.title}…")
                        val ok = TelegramPlayerBridge.playSongs(context, pl.tracks.map { it.song }, 0, pl.title)
                        if (!ok) {
                            TelegramBotService.sendTextMessage(token, chatId, "❌ Could not start playback for <b>${esc(pl.title)}</b>.")
                        }
                    }
                    "save_ai" -> {
                        val pl = getAiPlaylist(parts.getOrNull(2).orEmpty())
                        if (pl == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Mixtape expired")
                            return
                        }
                        val ids = pl.tracks.map { it.song.videoId }
                        val res = YtMusicRepository.createPlaylist(pl.title, PlaylistPrivacy.PRIVATE, ids)
                        res.fold(
                            onSuccess = {
                                TelegramBotService.answerCallbackQuery(token, callbackId, "✅ Saved '${pl.title}' to YouTube Music!")
                                TelegramBotService.sendTextMessage(
                                    token,
                                    chatId,
                                    "💾 Saved <b>${esc(pl.title)}</b> (${ids.size} tracks) to your YouTube Music playlists!",
                                )
                            },
                            onFailure = {
                                TelegramBotService.answerCallbackQuery(token, callbackId, "Sign in to YouTube Music in Pusic to save")
                            },
                        )
                    }
                    "np_toggle" -> {
                        TelegramPlayerBridge.togglePlayPause(context)
                        delay(200)
                        TelegramBotService.answerCallbackQuery(token, callbackId)
                        val (text, markup) = buildNowPlayingMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "np_next" -> {
                        TelegramPlayerBridge.skipNext(context)
                        delay(350)
                        TelegramBotService.answerCallbackQuery(token, callbackId, "⏭️ Skipped next")
                        val (text, markup) = buildNowPlayingMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "np_prev" -> {
                        TelegramPlayerBridge.skipPrevious(context)
                        delay(350)
                        TelegramBotService.answerCallbackQuery(token, callbackId, "⏮️ Previous track")
                        val (text, markup) = buildNowPlayingMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "np_send" -> {
                        val np = TelegramPlayerBridge.getNowPlaying(context).song
                        if (np == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Nothing playing")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Sending ${np.title}…")
                        TelegramBotService.startSongDelivery(context, np)
                    }
                    "np_like" -> {
                        val np = TelegramPlayerBridge.getNowPlaying(context).song
                        if (np == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Nothing playing")
                            return
                        }
                        val res = TelegramPlayerBridge.toggleLike(np)
                        TelegramBotService.answerCallbackQuery(
                            token,
                            callbackId,
                            res.fold(
                                onSuccess = { if (it == LikeStatus.LIKE) "❤️ Liked ${np.title}" else "💔 Unliked ${np.title}" },
                                onFailure = { "Sign in to YouTube Music in Pusic first" },
                            ),
                        )
                        val (text, markup) = buildNowPlayingMessage(context)
                        editOrSend(token, chatId, messageId, text, markup)
                    }
                    "np_lyrics" -> {
                        val np = TelegramPlayerBridge.getNowPlaying(context).song
                        if (np == null) {
                            TelegramBotService.answerCallbackQuery(token, callbackId, "Nothing playing")
                            return
                        }
                        TelegramBotService.answerCallbackQuery(token, callbackId, "Fetching lyrics…")
                        sendLyricsForSong(token, chatId, np)
                    }
                }
            }
        }
    }

    private suspend fun buildHubMessage(context: Context): Pair<String, JSONObject> {
        val account = YtMusicRepository.account().getOrNull()
        val nowPlaying = TelegramPlayerBridge.getNowPlaying(context)
        val fastEnabled = TelegramBotStore.fastDelivery.value
        val partyAlerts = TelegramBotStore.partyAlertsEnabled.value
        val artistAlerts = TelegramBotStore.artistAlertsEnabled.value
        val partyState = ListenTogether.state.value
        val jbState = JukeboxManager.state.value
        val cachedCount = TelegramBotStore.cachedFileIdCount.value
        val signedIn = Innertube.cookie != null

        val text = buildString {
            append("⚡ <b>Pusic Account &amp; Remote Hub</b>\n\n")
            if (account != null) {
                append("👤 <b>Account:</b> ${esc(account.name)}")
                if (account.email.isNotBlank()) append(" (<code>${esc(account.email)}</code>)")
                append("\n")
            } else if (signedIn) {
                append("👤 <b>Account:</b> Connected to YouTube Music\n")
            } else {
                append("👤 <b>Account:</b> Guest mode (Sign in inside Pusic for Liked Songs &amp; Playlists)\n")
            }
            nowPlaying.song?.let { song ->
                val stateEmoji = if (nowPlaying.isPlaying) "▶️" else "⏸️"
                append("🎧 <b>On Phone:</b> $stateEmoji ${esc(song.title)} — ${esc(song.artist)}\n")
            }
            if (partyState.inParty) {
                append("🎉 <b>Party Live:</b> <code>${esc(partyState.code.orEmpty())}</code> (${partyState.members.size} listening)\n")
            }
            if (jbState.isRunning) {
                append("🎛️ <b>QR Jukebox Live:</b> <code>${esc(jbState.roomCode)}</code> • ${jbState.connectedGuestCount} guests • ${jbState.pendingRequests.size} pending\n")
            }
            append("🚀 <b>Turbo Fast Delivery:</b> ${if (fastEnabled) "ON" else "OFF"}")
            if (cachedCount > 0) append(" ($cachedCount instant-cached songs)")
            append("\n🔔 <b>Party Alerts:</b> ${if (partyAlerts) "ON" else "OFF"} • <b>Artist Drops:</b> ${if (artistAlerts) "ON" else "OFF"}")
            append("\n🎙️ <b>Song Finder:</b> Send lyrics (/find) or a voice note to get the top 5 closest songs!\n")
            append("\nChoose a feature below or type any song name to search:")
        }

        val partyButtonLabel = if (partyState.inParty) "🎉 Party (${partyState.code})" else "🎉 Listen Together"
        val jukeboxButtonLabel = when {
            jbState.isRunning && jbState.pendingRequests.isNotEmpty() -> "🎛️ Jukebox (${jbState.pendingRequests.size} req)"
            jbState.isRunning -> "🎛️ Jukebox (${jbState.roomCode})"
            else -> "🎛️ QR Jukebox"
        }
        val rows = listOf(
            listOf(
                btn("🎯 Find by Lyric / Voice", "nav:find_prompt"),
                btn("🔔 Artist Drops", "nav:releases"),
            ),
            listOf(
                btn("❤️ Liked Songs", "nav:liked:0"),
                btn("📂 My Playlists", "nav:playlists:0"),
            ),
            listOf(
                btn("💿 Saved Albums", "nav:albums:0"),
                btn("🏠 Home Picks", "nav:home"),
            ),
            listOf(
                btn("🔍 Search Music", "nav:search_prompt"),
                btn("✨ AI Mixtape", "nav:ai_prompt"),
            ),
            listOf(
                btn("🧬 Sonic DNA", "nav:dna_now"),
                btn("📻 Smart Auto-DJ", "nav:dj_prompt"),
            ),
            listOf(
                btn("🎧 Now Playing", "nav:now"),
                btn(partyButtonLabel, "nav:party"),
            ),
            listOf(
                btn(jukeboxButtonLabel, "nav:jukebox"),
                btn("📱 Offline Files", "nav:downloads:0"),
            ),
            listOf(
                btn(if (fastEnabled) "⚡ Fast: ON" else "⚡ Fast: OFF", "act:toggle_fast"),
                btn(if (partyAlerts) "🎉 Party: ON" else "🔕 Party: OFF", "act:toggle_party_alerts"),
                btn(if (artistAlerts) "🔔 Drops: ON" else "🔕 Drops: OFF", "act:toggle_artist_alerts"),
            ),
            listOf(
                btn("👤 Account Info", "nav:account"),
            ),
        )
        return text to inlineKeyboard(rows)
    }

    private fun buildPartyMessage(): Pair<String, JSONObject> {
        val party = ListenTogether.state.value
        val arcade = PartyArcadeController.state.value
        val jb = JukeboxManager.state.value
        if (!party.inParty) {
            val text = buildString {
                append("🎉 <b>Listen Together &amp; Party Arcade</b>\n\n")
                append("You are not in an active Listen Together party right now.\n")
                append("Open Pusic → <b>Listen Together</b> to host or join a party with friends, or launch a <b>World Pin</b> / <b>Atlas Blitz</b> match!")
                if (jb.isRunning) {
                    append("\n\n🎛️ <b>QR Jukebox is Live!</b> Room <code>${esc(jb.roomCode)}</code> (${jb.connectedGuestCount} guests, ${jb.pendingRequests.size} waiting)")
                }
            }
            val rows = listOf(
                listOf(
                    btn(if (jb.isRunning) "🎛️ Open Jukebox (${jb.pendingRequests.size})" else "🎛️ QR Jukebox", "nav:jukebox"),
                    btn("🔄 Refresh Status", "nav:party"),
                ),
                listOf(
                    btn("⬅️ Back to Menu", "nav:hub"),
                ),
            )
            return text to inlineKeyboard(rows)
        }

        val text = buildString {
            append("🎉 <b>Listen Together Party Live</b>\n\n")
            append("🔑 <b>Party Code:</b> <code>${esc(party.code.orEmpty())}</code>\n")
            append("👥 <b>Listeners (${party.members.size}/${party.maxMembers}):</b> ")
            append(party.members.joinToString(", ") {
                val hostTag = if (it.isHost) " 👑" else ""
                "${esc(it.displayName.ifBlank { "Listener" })}$hostTag"
            })
            append("\n")
            party.playback.track?.takeIf { it.title.isNotBlank() }?.let { t ->
                val stateEmoji = if (party.playback.isPlaying) "▶️" else "⏸️"
                append("🎵 <b>Playing:</b> $stateEmoji ${esc(t.title)} — <i>${esc(t.artist)}</i>\n")
            }
            if (jb.isRunning) {
                append("🎛️ <b>QR Jukebox:</b> Room <code>${esc(jb.roomCode)}</code> • ${jb.pendingRequests.size} pending\n")
            }
            if (arcade.stage != ArcadeStage.LOBBY) {
                append("\n🕹️ <b>Party Arcade Active:</b> ${esc(arcade.gameType.title)} (Round ${arcade.roundIndex + 1}/${arcade.totalRounds})\n")
            } else {
                append("\n🕹️ <b>Party Arcade:</b> Ready in app (World Pin, Atlas Blitz, Song Blitz, Vibe Sync)\n")
            }
            append("\nTap an emoji below to send a live reaction to your party:")
        }

        val rows = listOf(
            listOf(
                btn("🔥", "act:party_react:🔥"),
                btn("❤️", "act:party_react:❤️"),
                btn("🎧", "act:party_react:🎧"),
                btn("🎉", "act:party_react:🎉"),
                btn("👏", "act:party_react:👏"),
            ),
            listOf(
                btn("🎛️ Jukebox Booth", "nav:jukebox"),
                btn("🎧 Now Playing", "nav:now"),
            ),
            listOf(
                btn("🔄 Refresh", "nav:party"),
                btn("⬅️ Back to Menu", "nav:hub"),
            ),
        )
        return text to inlineKeyboard(rows)
    }

    private fun buildJukeboxMessage(): Pair<String, JSONObject> {
        val jb = JukeboxManager.state.value
        if (!jb.isRunning) {
            val text = buildString {
                append("🎛️ <b>QR Jukebox DJ Booth</b>\n\n")
                append("QR Jukebox is currently offline.\n")
                append("Open Pusic → <b>Social → QR Jukebox</b> and tap <b>Start QR Jukebox</b> so nearby friends can scan the QR code or join on Wi-Fi/Hotspot.\n\n")
                append("Once live, you can approve guest song requests, switch voting rules, skip songs, and send tracks straight to the party queue from here!")
            }
            val rows = listOf(
                listOf(btn("🔄 Check Status", "nav:jukebox"), btn("🎉 Party View", "nav:party")),
                listOf(btn("⬅️ Back to Menu", "nav:hub")),
            )
            return text to inlineKeyboard(rows)
        }

        val text = buildString {
            append("🎛️ <b>QR Jukebox DJ Booth</b>\n\n")
            append("🔑 <b>Room Code:</b> <code>${esc(jb.roomCode)}</code>  •  🎨 <b>${esc(jb.theme.label)}</b>\n")
            append("👥 <b>Guests Online:</b> ${jb.connectedGuestCount}  •  ")
            append(if (jb.autoApprove) "⚡ Auto-Queue ON\n" else "🛡️ Host Approval\n")
            if (jb.joinUrl.isNotBlank()) {
                append("🔗 <code>${esc(jb.joinUrl)}</code>\n")
            }
            jb.nowPlaying.takeIf { it.title.isNotBlank() }?.let { np ->
                val badge = if (np.isPlaying) "▶️" else "⏸️"
                append("\n🎧 <b>Now Playing:</b> $badge ${esc(np.title)}")
                if (np.artist.isNotBlank()) append(" — <i>${esc(np.artist)}</i>")
                append("\n")
            }
            append("\n🙋 <b>Pending Requests (${jb.pendingRequests.size}):</b>\n")
            if (jb.pendingRequests.isEmpty()) {
                append("<i>Queue is clear — guests can request songs or you can add any song from /search!</i>\n")
            } else {
                jb.pendingRequests.take(5).forEachIndexed { idx, req ->
                    append("<b>${idx + 1}.</b> ${esc(req.song.title)} — <i>${esc(req.song.artist)}</i> ")
                    append("(${esc(req.requesterName)} • 👍 ${req.votes})\n")
                }
                if (jb.pendingRequests.size > 5) {
                    append("<i>+ ${jb.pendingRequests.size - 5} more in queue…</i>\n")
                }
            }
            if (jb.recentRequests.isNotEmpty()) {
                append("\n🕓 <b>Recent Activity:</b>\n")
                jb.recentRequests.take(3).forEach { r ->
                    val statusTag = when (r.status) {
                        JukeboxRequestStatus.UP_NEXT -> "⏭️ Next"
                        JukeboxRequestStatus.QUEUED -> "✅ Queued"
                        JukeboxRequestStatus.DECLINED -> "❌ Declined"
                        JukeboxRequestStatus.PENDING -> "⏳ Pending"
                    }
                    append("• $statusTag — ${esc(r.song.title)} (${esc(r.requesterName)})\n")
                }
            }
        }

        val rows = mutableListOf<List<JSONObject>>()
        jb.pendingRequests.take(4).forEach { req ->
            rows.add(
                listOf(
                    btn("✅ ${req.song.title.take(15)}", "act:jb_ok:${req.id}"),
                    btn("⏭️ Next", "act:jb_next:${req.id}"),
                    btn("❌", "act:jb_no:${req.id}"),
                ),
            )
        }
        rows.add(
            listOf(
                btn(if (jb.autoApprove) "⚡ Auto: ON" else "🛡️ Auto: OFF", "act:jb_auto"),
                btn(if (jb.allowUpvotes) "👍 Votes: ON" else "🚫 Votes: OFF", "act:jb_votes"),
                btn(if (jb.sortByVotes) "🔥 Top Votes" else "⏱️ First-In", "act:jb_sort"),
            ),
        )
        rows.add(
            listOf(
                btn("⏭️ Skip Current", "act:jb_skip"),
                btn("🔍 Add Song", "nav:search_prompt"),
                btn("🔄 Refresh", "nav:jukebox"),
            ),
        )
        rows.add(listOf(btn("⬅️ Back to Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private fun buildReleasesOverviewMessage(context: Context): Pair<String, JSONObject> {
        val followed = ArtistUpdates.followedArtists.value
        val status = ArtistUpdates.status.value
        val alertsOn = TelegramBotStore.artistAlertsEnabled.value
        val signedIn = Innertube.cookie != null

        val text = buildString {
            append("🔔 <b>Artist Release Drops</b>\n\n")
            append("📲 <b>Telegram Mirroring:</b> ${if (alertsOn) "ON" else "OFF"}\n")
            append("👥 <b>Monitored Artists:</b> ${maxOf(status.monitoredCount, followed.size)}")
            if (signedIn) append(" (incl. liked YouTube Music artists)")
            append("\n")
            if (followed.isNotEmpty()) {
                append("⭐ <b>Followed with Bell:</b> ")
                append(followed.take(8).joinToString(", ") { esc(it.name) })
                if (followed.size > 8) append(" +${followed.size - 8} more")
                append("\n")
            }
            if (status.lastCheckMs > 0L) {
                val minsAgo = ((System.currentTimeMillis() - status.lastCheckMs) / 60_000L).coerceAtLeast(0L)
                val agoLabel = when {
                    minsAgo < 1L -> "just now"
                    minsAgo < 60L -> "${minsAgo}m ago"
                    else -> "${minsAgo / 60L}h ago"
                }
                append("🕒 <b>Last Check:</b> $agoLabel (${status.lastNewCount} new drop(s))\n")
            }
            append("\nTap <b>Check Now</b> to scan your liked &amp; bell-followed artists for brand-new songs, singles, and albums right now!")
        }

        val rows = listOf(
            listOf(btn("🔎 Check Artists Now", "act:check_releases")),
            listOf(
                btn(if (alertsOn) "🔔 Telegram Drops: ON" else "🔕 Telegram Drops: OFF", "act:toggle_artist_alerts"),
                btn("🔄 Refresh", "nav:releases"),
            ),
            listOf(btn("⬅️ Back to Menu", "nav:hub")),
        )
        return text to inlineKeyboard(rows)
    }

    private suspend fun sendSingleReleaseCard(
        token: String,
        chatId: String,
        release: ArtistUpdates.NewRelease,
    ) {
        val kindBadge = when (release.kind) {
            ArtistUpdates.ReleaseKind.ALBUM -> "💿 New Album"
            ArtistUpdates.ReleaseKind.SINGLE -> "📀 New Single"
            ArtistUpdates.ReleaseKind.SONG -> "🎵 New Song"
        }
        val caption = buildString {
            append("🔔 <b>$kindBadge Drop!</b>\n\n")
            append("👤 <b>Artist:</b> ${esc(release.artistName)}\n")
            append("✨ <b>Title:</b> ${esc(release.title)}\n")
            if (release.subtitle.isNotBlank()) {
                append("📝 <i>${esc(release.subtitle)}</i>\n")
            }
            val link = when {
                !release.videoId.isNullOrBlank() -> "https://music.youtube.com/watch?v=${release.videoId}"
                !release.browseId.isNullOrBlank() -> "https://music.youtube.com/browse/${release.browseId}"
                else -> "https://music.youtube.com/channel/${release.artistId}"
            }
            append("🔗 <a href=\"$link\">Open on YouTube Music</a>")
        }

        val rows = mutableListOf<List<JSONObject>>()
        val videoId = release.videoId
        val browseId = release.browseId

        if (!videoId.isNullOrBlank()) {
            val song = Song(
                videoId = videoId,
                title = release.title,
                artist = release.artistName,
                thumbnailUrl = release.thumbnailUrl,
                albumId = browseId,
                albumName = if (release.kind == ArtistUpdates.ReleaseKind.ALBUM) release.title else release.subtitle.takeIf { it.isNotBlank() },
            )
            val sToken = putSong(song)
            rows.add(
                listOf(
                    btn("▶️ Play on Phone", "act:play_song:$sToken"),
                    btn("⬇️ Send Audio", "act:send_song:$sToken"),
                ),
            )
            val secondRow = mutableListOf(
                btn("❤️ Like", "act:like_song:$sToken"),
            )
            if (JukeboxManager.state.value.isRunning) {
                secondRow.add(btn("🎛️ Add to Jukebox", "act:jb_add:$sToken"))
            }
            rows.add(secondRow)
        }

        if (!browseId.isNullOrBlank()) {
            val bToken = putBrowse(
                BrowseRef(
                    browseId = browseId,
                    title = release.title,
                    subtitle = release.artistName,
                    thumbnailUrl = release.thumbnailUrl,
                    isPlaylist = false,
                ),
            )
            rows.add(
                listOf(
                    btn("▶️ Play Release", "act:play_col:$bToken"),
                    btn("💿 Open Tracklist", "col:$bToken:0"),
                ),
            )
        }

        rows.add(listOf(btn("🔔 Release Alerts", "nav:releases"), btn("⬅️ Menu", "nav:hub")))
        val keyboard = inlineKeyboard(rows)

        val art = release.thumbnailUrl
        if (!art.isNullOrBlank()) {
            val sent = TelegramBotService.sendPhotoCardWithKeyboard(token, chatId, art, caption, keyboard)
            if (sent.isSuccess) return
        }
        TelegramBotService.sendTextMessage(token, chatId, caption, replyMarkup = keyboard)
    }

    private fun sendGroupedReleasesDigest(
        token: String,
        chatId: String,
        releases: List<ArtistUpdates.NewRelease>,
    ) {
        val text = buildString {
            append("🔔 <b>${releases.size} New Artist Releases Dropped!</b>\n\n")
            releases.take(10).forEachIndexed { idx, r ->
                val icon = when (r.kind) {
                    ArtistUpdates.ReleaseKind.ALBUM -> "💿"
                    ArtistUpdates.ReleaseKind.SINGLE -> "📀"
                    ArtistUpdates.ReleaseKind.SONG -> "🎵"
                }
                append("<b>${idx + 1}.</b> $icon <b>${esc(r.artistName)}</b> — ${esc(r.title)}\n")
            }
            if (releases.size > 10) {
                append("\n<i>+ ${releases.size - 10} more releases found.</i>")
            }
        }

        val rows = mutableListOf<List<JSONObject>>()
        releases.take(6).forEach { r ->
            val vid = r.videoId
            val bid = r.browseId
            if (!vid.isNullOrBlank()) {
                val sToken = putSong(
                    Song(
                        videoId = vid,
                        title = r.title,
                        artist = r.artistName,
                        thumbnailUrl = r.thumbnailUrl,
                        albumId = bid,
                    ),
                )
                rows.add(listOf(btn("🎵 ${r.artistName.take(14)} · ${r.title.take(20)}", "song:$sToken")))
            } else if (!bid.isNullOrBlank()) {
                val bToken = putBrowse(
                    BrowseRef(
                        browseId = bid,
                        title = r.title,
                        subtitle = r.artistName,
                        thumbnailUrl = r.thumbnailUrl,
                        isPlaylist = false,
                    ),
                )
                rows.add(listOf(btn("💿 ${r.artistName.take(14)} · ${r.title.take(20)}", "col:$bToken:0")))
            }
        }
        rows.add(listOf(btn("🔔 Release Settings", "nav:releases"), btn("⬅️ Menu", "nav:hub")))
        TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = inlineKeyboard(rows))
    }

    private suspend fun buildAccountMessage(): Pair<String, JSONObject> {
        val signedIn = Innertube.cookie != null
        val accountRes = if (signedIn) YtMusicRepository.account() else null
        val account = accountRes?.getOrNull()
        val cachedCount = TelegramBotStore.cachedFileIdCount.value

        val text = buildString {
            append("👤 <b>Pusic Account Sync</b>\n\n")
            when {
                account != null -> {
                    append("✅ <b>Connected to YouTube Music</b>\n")
                    append("• <b>Name:</b> ${esc(account.name)}\n")
                    if (account.email.isNotBlank()) {
                        append("• <b>Email:</b> <code>${esc(account.email)}</code>\n")
                    }
                    append("• <b>Instant Telegram Cache:</b> $cachedCount tracks\n\n")
                    append("You have full access to your Liked Songs, Playlists, Saved Albums, Library, and Likes right here.")
                }
                signedIn -> {
                    append("✅ <b>YouTube Music session active</b>\n")
                    append("• <b>Instant Telegram Cache:</b> $cachedCount tracks")
                }
                else -> {
                    append("⚠️ <b>Not signed in yet</b>\n")
                    append("Open Pusic → Settings → Account &amp; Scrobbling to sign in with Google/YouTube Music. ")
                    append("You can still use Search, AI Mixtapes, Offline Downloads, and Now Playing Controls in Guest mode!")
                }
            }
        }
        val rows = listOf(
            listOf(btn("❤️ Liked Songs", "nav:liked:0"), btn("📂 Playlists", "nav:playlists:0")),
            listOf(btn("🔄 Refresh", "nav:account"), btn("⬅️ Back to Menu", "nav:hub")),
        )
        return text to inlineKeyboard(rows)
    }

    private suspend fun getLikedSongs(forceRefresh: Boolean): List<Song> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedLikedSongs.isNotEmpty() && now - cachedLikedFetchedAt < 90_000L) {
            return cachedLikedSongs
        }
        val songs = YtMusicRepository.browseSongs(YtMusicRepository.LIKED_MUSIC)
            .getOrNull()
            ?.songs
            .orEmpty()
        if (songs.isNotEmpty()) {
            LikeState.seedLiked(songs.mapTo(HashSet()) { it.videoId })
            cachedLikedSongs = songs
            cachedLikedFetchedAt = now
        }
        return songs
    }

    private suspend fun buildLikedPageMessage(page: Int, forceRefresh: Boolean): Pair<String, JSONObject> {
        val songs = getLikedSongs(forceRefresh)
        if (songs.isEmpty()) {
            val hint = if (Innertube.cookie == null) {
                "Sign in to your YouTube Music account in Pusic to access Liked Songs here."
            } else {
                "No liked songs found yet."
            }
            return "❤️ <b>Liked Songs</b>\n\n$hint" to inlineKeyboard(
                listOf(listOf(btn("🔄 Retry", "nav:liked:0:r"), btn("⬅️ Back to Menu", "nav:hub"))),
            )
        }

        val totalPages = ((songs.size - 1) / PAGE_SIZE) + 1
        val safePage = page.coerceIn(0, totalPages - 1)
        val slice = slicePage(songs, safePage)

        val text = buildString {
            append("❤️ <b>Liked Songs</b> (${songs.size} loaded • Page ${safePage + 1}/$totalPages)\n\n")
            slice.forEachIndexed { idx, s ->
                val num = safePage * PAGE_SIZE + idx + 1
                append("<b>$num.</b> ${esc(s.title)} — <i>${esc(s.artist)}</i>\n")
            }
            append("\nTap any song to download audio, play on phone, or view lyrics:")
        }

        val rows = mutableListOf<List<JSONObject>>()
        slice.forEachIndexed { idx, s ->
            val num = safePage * PAGE_SIZE + idx + 1
            val sToken = putSong(s)
            rows.add(listOf(btn("$num. ${s.title.take(26)} • ${s.artist.take(18)}", "song:$sToken")))
        }
        val pager = mutableListOf<JSONObject>()
        if (safePage > 0) pager.add(btn("◀️ Prev", "nav:liked:${safePage - 1}"))
        pager.add(btn("🔄 Refresh", "nav:liked:$safePage:r"))
        if (safePage < totalPages - 1) pager.add(btn("Next ▶️", "nav:liked:${safePage + 1}"))
        rows.add(pager)
        rows.add(
            listOf(
                btn("📦 Send Page Audio", "act:send_liked_page:$safePage"),
                btn("▶️ Play on Phone", "act:play_liked:$safePage"),
            ),
        )
        rows.add(listOf(btn("⬅️ Back to Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private suspend fun buildPlaylistsMessage(page: Int): Pair<String, JSONObject> {
        val libPlaylists = YtMusicRepository.libraryPlaylists().getOrNull().orEmpty()
        val userPlaylists = YtMusicRepository.userPlaylists().getOrNull().orEmpty()

        val combined = LinkedHashMap<String, BrowseRef>()
        userPlaylists.forEach { pl: UserPlaylist ->
            combined[pl.browseId] = BrowseRef(
                browseId = pl.browseId,
                title = pl.title,
                subtitle = pl.subtitle.ifBlank { "Playlist" },
                thumbnailUrl = pl.thumbnailUrl,
                isPlaylist = true,
            )
        }
        libPlaylists.forEach { item: ShelfItem ->
            val bid = item.browseId ?: return@forEach
            if (!combined.containsKey(bid)) {
                combined[bid] = BrowseRef(
                    browseId = bid,
                    title = item.title,
                    subtitle = item.subtitle.ifBlank { "Playlist" },
                    thumbnailUrl = item.thumbnailUrl,
                    isPlaylist = true,
                )
            }
        }
        val list = combined.values.toList()
        if (list.isEmpty()) {
            val hint = if (Innertube.cookie == null) {
                "Sign in to YouTube Music inside Pusic to see your playlists."
            } else {
                "No playlists found in your library."
            }
            return "📂 <b>My Playlists</b>\n\n$hint" to backToMenuKeyboard()
        }

        val totalPages = ((list.size - 1) / PAGE_SIZE) + 1
        val safePage = page.coerceIn(0, totalPages - 1)
        val slice = slicePage(list, safePage)

        val text = buildString {
            append("📂 <b>My Playlists</b> (${list.size} • Page ${safePage + 1}/$totalPages)\n\n")
            slice.forEachIndexed { i, ref ->
                append("<b>${safePage * PAGE_SIZE + i + 1}.</b> ${esc(ref.title)}")
                if (ref.subtitle.isNotBlank()) append(" — <i>${esc(ref.subtitle)}</i>")
                append("\n")
            }
        }
        val rows = mutableListOf<List<JSONObject>>()
        slice.forEach { ref ->
            val bToken = putBrowse(ref)
            rows.add(listOf(btn("🎶 ${ref.title.take(36)}", "col:$bToken:0")))
        }
        val pager = mutableListOf<JSONObject>()
        if (safePage > 0) pager.add(btn("◀️ Prev", "nav:playlists:${safePage - 1}"))
        if (safePage < totalPages - 1) pager.add(btn("Next ▶️", "nav:playlists:${safePage + 1}"))
        if (pager.isNotEmpty()) rows.add(pager)
        rows.add(listOf(btn("⬅️ Back to Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private suspend fun buildAlbumsMessage(page: Int): Pair<String, JSONObject> {
        val library = YtMusicRepository.library().getOrNull()
        val albumShelf = library?.shelves?.firstOrNull {
            it.title.contains("Album", ignoreCase = true)
        }
        val items = albumShelf?.items.orEmpty()
        if (items.isEmpty()) {
            val hint = if (Innertube.cookie == null) {
                "Sign in to YouTube Music inside Pusic to see your saved albums."
            } else {
                "No saved albums found yet."
            }
            return "💿 <b>Saved Albums</b>\n\n$hint" to backToMenuKeyboard()
        }

        val refs = items.mapNotNull { item ->
            val bid = item.browseId ?: return@mapNotNull null
            BrowseRef(
                browseId = bid,
                title = item.title,
                subtitle = item.subtitle,
                thumbnailUrl = item.thumbnailUrl,
                isPlaylist = false,
            )
        }
        val totalPages = ((refs.size - 1) / PAGE_SIZE).coerceAtLeast(0) + 1
        val safePage = page.coerceIn(0, totalPages - 1)
        val slice = slicePage(refs, safePage)

        val text = buildString {
            append("💿 <b>Saved Albums</b> (${refs.size} • Page ${safePage + 1}/$totalPages)\n\n")
            slice.forEachIndexed { i, ref ->
                append("<b>${safePage * PAGE_SIZE + i + 1}.</b> ${esc(ref.title)}")
                if (ref.subtitle.isNotBlank()) append(" — <i>${esc(ref.subtitle)}</i>")
                append("\n")
            }
        }
        val rows = mutableListOf<List<JSONObject>>()
        slice.forEach { ref ->
            val bToken = putBrowse(ref)
            rows.add(listOf(btn("💿 ${ref.title.take(36)}", "col:$bToken:0")))
        }
        val pager = mutableListOf<JSONObject>()
        if (safePage > 0) pager.add(btn("◀️ Prev", "nav:albums:${safePage - 1}"))
        if (safePage < totalPages - 1) pager.add(btn("Next ▶️", "nav:albums:${safePage + 1}"))
        if (pager.isNotEmpty()) rows.add(pager)
        rows.add(listOf(btn("⬅️ Back to Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private suspend fun ensureBrowseTracks(browseToken: String, ref: BrowseRef): List<Song> {
        ref.tracks?.let { return it }
        val songs = YtMusicRepository.browseSongs(ref.browseId).getOrNull()?.songs.orEmpty()
        if (songs.isNotEmpty()) {
            updateBrowseTracks(browseToken, songs)
        }
        return songs
    }

    private suspend fun buildCollectionDetailMessage(
        browseToken: String,
        ref: BrowseRef,
        page: Int,
    ): Pair<String, JSONObject> {
        val tracks = ensureBrowseTracks(browseToken, ref)
        if (tracks.isEmpty()) {
            return "💿 <b>${esc(ref.title)}</b>\n\nNo playable tracks found." to backToMenuKeyboard()
        }
        val totalPages = ((tracks.size - 1) / PAGE_SIZE) + 1
        val safePage = page.coerceIn(0, totalPages - 1)
        val slice = slicePage(tracks, safePage)

        val icon = if (ref.isPlaylist) "🎶" else "💿"
        val text = buildString {
            append("$icon <b>${esc(ref.title)}</b>\n")
            if (ref.subtitle.isNotBlank()) append("👤 ${esc(ref.subtitle)}\n")
            append("🎵 ${tracks.size} tracks • Page ${safePage + 1}/$totalPages\n\n")
            slice.forEachIndexed { idx, s ->
                val num = safePage * PAGE_SIZE + idx + 1
                append("<b>$num.</b> ${esc(s.title)} — <i>${esc(s.artist)}</i>\n")
            }
        }

        val rows = mutableListOf<List<JSONObject>>()
        slice.forEachIndexed { idx, s ->
            val num = safePage * PAGE_SIZE + idx + 1
            val sToken = putSong(s)
            rows.add(listOf(btn("$num. ${s.title.take(26)} • ${s.artist.take(16)}", "song:$sToken")))
        }
        val pager = mutableListOf<JSONObject>()
        if (safePage > 0) pager.add(btn("◀️ Prev", "col:$browseToken:${safePage - 1}"))
        if (safePage < totalPages - 1) pager.add(btn("Next ▶️", "col:$browseToken:${safePage + 1}"))
        if (pager.isNotEmpty()) rows.add(pager)
        rows.add(
            listOf(
                btn("📦 Send All (${tracks.size})", "act:send_col:$browseToken"),
                btn("▶️ Play on Phone", "act:play_col:$browseToken"),
            ),
        )
        rows.add(listOf(btn("⬅️ Back to Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private suspend fun buildHomeShelvesMessage(): Pair<String, JSONObject> {
        val feed = YtMusicRepository.home().getOrNull()
        val shelves = feed?.shelves.orEmpty().filter { it.items.isNotEmpty() }.take(8)
        if (shelves.isEmpty()) {
            return "🏠 <b>Home Picks</b>\n\nCould not load Home feed right now." to backToMenuKeyboard()
        }
        val text = buildString {
            append("🏠 <b>Home Picks &amp; Mixes</b>\n\nChoose a shelf to explore:")
        }
        val rows = shelves.map { shelf ->
            val token = putShelf(shelf)
            listOf(btn("✨ ${shelf.title.take(36)} (${shelf.items.size})", "shelf:$token:0"))
        } + listOf(listOf(btn("⬅️ Back to Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private fun buildShelfItemsMessage(
        shelfToken: String,
        shelf: HomeShelf,
        page: Int,
    ): Pair<String, JSONObject> {
        val items = shelf.items
        val totalPages = ((items.size - 1) / PAGE_SIZE).coerceAtLeast(0) + 1
        val safePage = page.coerceIn(0, totalPages - 1)
        val slice = slicePage(items, safePage)

        val text = buildString {
            append("🏠 <b>${esc(shelf.title)}</b> (Page ${safePage + 1}/$totalPages)\n\n")
            slice.forEachIndexed { idx, item ->
                append("<b>${safePage * PAGE_SIZE + idx + 1}.</b> ${esc(item.title)}")
                if (item.subtitle.isNotBlank()) append(" — <i>${esc(item.subtitle)}</i>")
                append("\n")
            }
        }
        val rows = mutableListOf<List<JSONObject>>()
        slice.forEach { item ->
            val vid = item.videoId
            val bid = item.browseId
            if (!vid.isNullOrBlank()) {
                val s = Song(
                    videoId = vid,
                    title = item.title,
                    artist = item.subtitle,
                    thumbnailUrl = item.thumbnailUrl,
                )
                val sToken = putSong(s)
                rows.add(listOf(btn("🎵 ${item.title.take(34)}", "song:$sToken")))
            } else if (!bid.isNullOrBlank()) {
                val ref = BrowseRef(
                    browseId = bid,
                    title = item.title,
                    subtitle = item.subtitle,
                    thumbnailUrl = item.thumbnailUrl,
                    isPlaylist = !bid.startsWith("MPREb"),
                )
                val bToken = putBrowse(ref)
                rows.add(listOf(btn("💿 ${item.title.take(34)}", "col:$bToken:0")))
            }
        }
        val pager = mutableListOf<JSONObject>()
        if (safePage > 0) pager.add(btn("◀️ Prev", "shelf:$shelfToken:${safePage - 1}"))
        if (safePage < totalPages - 1) pager.add(btn("Next ▶️", "shelf:$shelfToken:${safePage + 1}"))
        if (pager.isNotEmpty()) rows.add(pager)
        rows.add(listOf(btn("🏠 All Shelves", "nav:home"), btn("⬅️ Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private suspend fun sendSearchResults(
        token: String,
        chatId: String,
        editMessageId: Long?,
        query: String,
    ) {
        val results = YtMusicRepository.search(query, SearchFilter.ALL).getOrNull().orEmpty()
        if (results.isEmpty()) {
            TelegramBotService.sendTextMessage(
                token,
                chatId,
                "🔍 No results found for <b>${esc(query)}</b>.",
                replyMarkup = backToMenuKeyboard(),
            )
            return
        }

        val songs = mutableListOf<Song>()
        val collections = mutableListOf<BrowseRef>()
        results.forEach { r ->
            when (r) {
                is SearchResult.TopTrack -> songs.add(r.song)
                is SearchResult.Track -> songs.add(r.song)
                is SearchResult.Browse -> {
                    if (r.item.browseId.startsWith("MPREb") || r.item.browseId.startsWith("VL") || r.item.browseId.startsWith("PL")) {
                        collections.add(
                            BrowseRef(
                                browseId = r.item.browseId,
                                title = r.item.title,
                                subtitle = r.item.subtitle,
                                thumbnailUrl = r.item.thumbnailUrl,
                                isPlaylist = !r.item.browseId.startsWith("MPREb"),
                            ),
                        )
                    }
                }
            }
        }

        val topSongs = songs.distinctBy { it.videoId }.take(5)
        val topCollections = collections.distinctBy { it.browseId }.take(3)

        val text = buildString {
            append("🔍 <b>Results for \"${esc(query)}\"</b>\n\n")
            if (topSongs.isNotEmpty()) {
                append("<b>Songs:</b>\n")
                topSongs.forEachIndexed { idx, s ->
                    append("<b>${idx + 1}.</b> ${esc(s.title)} — <i>${esc(s.artist)}</i>\n")
                }
                append("\n")
            }
            if (topCollections.isNotEmpty()) {
                append("<b>Albums &amp; Playlists:</b>\n")
                topCollections.forEach { c ->
                    append("• ${esc(c.title)} — <i>${esc(c.subtitle)}</i>\n")
                }
            }
        }

        val rows = mutableListOf<List<JSONObject>>()
        topSongs.forEachIndexed { idx, s ->
            val sToken = putSong(s)
            rows.add(listOf(btn("🎵 ${idx + 1}. ${s.title.take(24)} • ${s.artist.take(15)}", "song:$sToken")))
        }
        topCollections.forEach { c ->
            val bToken = putBrowse(c)
            val icon = if (c.isPlaylist) "🎶" else "💿"
            rows.add(listOf(btn("$icon ${c.title.take(36)}", "col:$bToken:0")))
        }
        rows.add(listOf(btn("🔍 New Search", "nav:search_prompt"), btn("⬅️ Menu", "nav:hub")))

        editOrSend(token, chatId, editMessageId, text, inlineKeyboard(rows))
    }

    private suspend fun generateAndShowAiPlaylist(token: String, chatId: String, need: String) {
        TelegramBotService.sendTextMessage(
            token,
            chatId,
            "✨ Curating an AI mixtape for <b>${esc(need)}</b>…",
        )
        runCatching {
            val draft = AiPlaylistRepository.generateSuggestions(userNeed = need, trackCount = 10)
            AiPlaylistRepository.resolveTracks(draft)
        }.fold(
            onSuccess = { generated ->
                val aiToken = putAiPlaylist(generated)
                val text = buildString {
                    append("✨ <b>${esc(generated.title)}</b>\n")
                    append("<i>${esc(generated.vibeSummary)}</i>\n\n")
                    append("${esc(generated.description)}\n\n")
                    generated.tracks.forEachIndexed { idx, t ->
                        append("<b>${idx + 1}.</b> ${esc(t.song.title)} — <i>${esc(t.song.artist)}</i>\n")
                    }
                }
                val rows = listOf(
                    listOf(
                        btn("📦 Send All Audio (${generated.tracks.size})", "act:send_ai:$aiToken"),
                        btn("▶️ Play on Phone", "act:play_ai:$aiToken"),
                    ),
                    listOf(
                        btn("💾 Save to YT Music", "act:save_ai:$aiToken"),
                        btn("✨ Generate Another", "nav:ai_prompt"),
                    ),
                    listOf(btn("⬅️ Back to Menu", "nav:hub")),
                )
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = inlineKeyboard(rows))
            },
            onFailure = { err ->
                TelegramBotService.sendTextMessage(
                    token,
                    chatId,
                    "❌ Could not generate AI playlist: ${esc(err.message ?: "Try again")}",
                    replyMarkup = backToMenuKeyboard(),
                )
            },
        )
    }

    private suspend fun buildNowPlayingMessage(context: Context): Pair<String, JSONObject> {
        val np = TelegramPlayerBridge.getNowPlaying(context)
        val song = np.song
        val text = if (song == null) {
            "🎧 <b>Now Playing Remote</b>\n\nNothing is queued on your phone right now. Pick a song from Liked Songs, Search, or Playlists to start playback!"
        } else {
            val statusIcon = if (np.isPlaying) "▶️ Playing" else "⏸️ Paused"
            val likedBadge = if (TelegramPlayerBridge.isLiked(song.videoId)) "❤️ Liked" else "🤍 Not liked"
            buildString {
                append("🎧 <b>Now Playing Remote</b>\n\n")
                append("🎵 <b>${esc(song.title)}</b>\n")
                append("👤 ${esc(song.artist)}\n")
                song.albumName?.takeIf { it.isNotBlank() }?.let {
                    append("💿 ${esc(it)}\n")
                }
                append("⚡ $statusIcon • $likedBadge")
            }
        }
        val rows = if (song == null) {
            listOf(
                listOf(btn("❤️ Liked Songs", "nav:liked:0"), btn("🔍 Search", "nav:search_prompt")),
                listOf(btn("🔄 Refresh", "nav:now"), btn("⬅️ Menu", "nav:hub")),
            )
        } else {
            listOf(
                listOf(
                    btn("⏮️ Prev", "act:np_prev"),
                    btn(if (np.isPlaying) "⏸️ Pause" else "▶️ Play", "act:np_toggle"),
                    btn("⏭️ Next", "act:np_next"),
                ),
                listOf(
                    btn("⬇️ Send Audio", "act:np_send"),
                    btn(if (TelegramPlayerBridge.isLiked(song.videoId)) "💔 Unlike" else "❤️ Like", "act:np_like"),
                    btn("📜 Lyrics", "act:np_lyrics"),
                ),
                listOf(
                    btn("🧬 Sonic DNA", "nav:dna_now"),
                    btn("📻 Auto-DJ", "act:dj_from_now"),
                    btn("🎬 Cover Card", "act:send_card_now"),
                ),
                *(if (JukeboxManager.state.value.isRunning) {
                    arrayOf(listOf(btn("🎛️ Jukebox Booth (${JukeboxManager.state.value.pendingRequests.size} req)", "nav:jukebox")))
                } else {
                    emptyArray()
                }),
                listOf(btn("🔄 Refresh", "nav:now"), btn("⬅️ Back to Menu", "nav:hub")),
            )
        }
        return text to inlineKeyboard(rows)
    }

    private suspend fun buildDownloadsMessage(context: Context, page: Int): Pair<String, JSONObject> {
        val songs = Downloads.getDownloadedSongs(context)
        if (songs.isEmpty()) {
            return "📱 <b>Offline Downloads</b>\n\nYou don't have any offline downloaded songs saved on your phone yet." to backToMenuKeyboard()
        }
        val totalPages = ((songs.size - 1) / PAGE_SIZE) + 1
        val safePage = page.coerceIn(0, totalPages - 1)
        val slice = slicePage(songs, safePage)
        val listToken = putSongList(slice)

        val text = buildString {
            append("📱 <b>Offline Downloads</b> (${songs.size} • Page ${safePage + 1}/$totalPages)\n")
            append("<i>Zero-wait instant Telegram uploads directly from device storage!</i>\n\n")
            slice.forEachIndexed { idx, s ->
                val num = safePage * PAGE_SIZE + idx + 1
                append("<b>$num.</b> ${esc(s.title)} — <i>${esc(s.artist)}</i>\n")
            }
        }
        val rows = mutableListOf<List<JSONObject>>()
        slice.forEachIndexed { idx, s ->
            val num = safePage * PAGE_SIZE + idx + 1
            val sToken = putSong(s)
            rows.add(listOf(btn("$num. ${s.title.take(26)} • ${s.artist.take(16)}", "song:$sToken")))
        }
        val pager = mutableListOf<JSONObject>()
        if (safePage > 0) pager.add(btn("◀️ Prev", "nav:downloads:${safePage - 1}"))
        if (safePage < totalPages - 1) pager.add(btn("Next ▶️", "nav:downloads:${safePage + 1}"))
        if (pager.isNotEmpty()) rows.add(pager)
        rows.add(listOf(btn("📦 Send Page Audio", "act:send_list:$listToken")))
        rows.add(listOf(btn("⬅️ Back to Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private fun buildSongDetailMessage(context: Context, song: Song, songToken: String): Pair<String, JSONObject> {
        val botToken = TelegramBotStore.effectiveBotToken()
        val hasInstantCache = TelegramBotStore.getCachedFileId(botToken, song.videoId) != null
        val isDownloaded = Downloads.verifiedSavedUri(song.videoId) != null || song.localUri != null
        val isLiked = TelegramPlayerBridge.isLiked(song.videoId)

        val speedBadge = when {
            hasInstantCache -> "⚡ Instant Telegram Cloud Cache"
            isDownloaded -> "📱 Saved Offline on Phone"
            else -> "🚀 Turbo Pipeline Download"
        }

        val text = buildString {
            append("🎵 <b>${esc(song.title)}</b>\n")
            append("👤 <b>Artist:</b> ${esc(song.artist)}\n")
            song.albumName?.takeIf { it.isNotBlank() }?.let {
                append("💿 <b>Album:</b> ${esc(it)}\n")
            }
            song.durationText?.takeIf { it.isNotBlank() }?.let {
                append("⏱ <b>Duration:</b> ${esc(it)}\n")
            }
            append("⚡ $speedBadge\n")
            append("🔗 <a href=\"https://music.youtube.com/watch?v=${song.videoId}\">Open on YouTube Music</a>")
        }

        val rows = mutableListOf(
            listOf(
                btn("⬇️ Send Audio Now", "act:send_song:$songToken"),
                btn("▶️ Play on Phone", "act:play_song:$songToken"),
            ),
            listOf(
                btn("🧬 Sonic DNA & Gems", "act:dna_song:$songToken"),
                btn("📜 Lyrics", "act:lyrics_song:$songToken"),
            ),
            buildList {
                add(btn(if (isLiked) "💔 Unlike" else "❤️ Like", "act:like_song:$songToken"))
                if (JukeboxManager.state.value.isRunning) {
                    add(btn("🎛️ Add to Jukebox", "act:jb_add:$songToken"))
                }
            },
        )
        val albumId = song.albumId
        if (!albumId.isNullOrBlank()) {
            val bToken = putBrowse(
                BrowseRef(
                    browseId = albumId,
                    title = song.albumName ?: "Album",
                    subtitle = song.artist,
                    thumbnailUrl = song.thumbnailUrl,
                    isPlaylist = false,
                ),
            )
            rows.add(listOf(btn("💿 Open Full Album", "col:$bToken:0")))
        }
        rows.add(listOf(btn("⬅️ Back to Menu", "nav:hub")))
        return text to inlineKeyboard(rows)
    }

    private suspend fun sendLyricsForSong(token: String, chatId: String, song: Song) {
        val res = runCatching {
            LyricsRepository.lyrics(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                durationMs = song.durationMillis(),
                album = song.albumName,
            )
        }.getOrNull()

        if (res == null || res.lines.isEmpty()) {
            TelegramBotService.sendTextMessage(
                token,
                chatId,
                "📜 No lyrics found for <b>${esc(song.title)}</b>.",
            )
            return
        }

        val rawBody = res.lines
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        val clipped = if (rawBody.length > 3500) rawBody.take(3500) + "\n…" else rawBody
        val header = "📜 <b>${esc(song.title)}</b> — <i>${esc(song.artist)}</i>\n\n"
        TelegramBotService.sendTextMessage(token, chatId, header + esc(clipped))
    }

    private suspend fun searchTopSong(query: String): Song? {
        val hits = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull().orEmpty()
        return hits.firstNotNullOfOrNull { hit ->
            when (hit) {
                is SearchResult.TopTrack -> hit.song
                is SearchResult.Track -> hit.song
                is SearchResult.Browse -> null
            }
        }
    }

    private suspend fun sendMatchedSongCoverCard(
        token: String,
        chatId: String,
        song: Song,
        mediaThumbUrl: String?,
        infoText: String,
        keyboard: JSONObject,
    ) {
        val coverUrl = song.thumbnailUrl?.ifBlank { null } ?: mediaThumbUrl
        if (!coverUrl.isNullOrBlank()) {
            TelegramBotService.sendPhotoCardWithKeyboard(
                token = token,
                chatId = chatId,
                photoUrl = coverUrl,
                caption = infoText,
                replyMarkup = keyboard,
            )
        } else {
            TelegramBotService.sendTextMessage(
                token = token,
                chatId = chatId,
                text = infoText,
                replyMarkup = keyboard,
            )
        }
    }

    private suspend fun handleIncomingMediaOrFile(
        context: Context,
        token: String,
        chatId: String,
        message: JSONObject,
        captionText: String,
    ) {
        val mediaObj = message.optJSONObject("voice")
            ?: message.optJSONObject("audio")
            ?: message.optJSONObject("video")
            ?: message.optJSONObject("video_note")
            ?: message.optJSONObject("document")
            ?: return
        val fileId = mediaObj.optString("file_id").trim()
        if (fileId.isBlank()) return

        val isVideo = message.has("video") || message.has("video_note")
        val isVoice = message.has("voice")
        val mediaLabel = if (isVideo) "video clip" else if (isVoice) "voice note" else "audio"

        TelegramBotService.sendTextMessage(
            token,
            chatId,
            "🎯 <b>Listening to your $mediaLabel…</b>\n<i>Ranking the top 5 closest songs from highest to lowest similarity.</i>",
        )

        val downloaded = TelegramBotService.downloadTelegramFileBytes(token, fileId)
        if (downloaded == null) {
            TelegramBotService.sendTextMessage(
                token,
                chatId,
                "❌ Could not download that media file (keep clips under 20 MB).",
                replyMarkup = backToMenuKeyboard(),
            )
            return
        }

        val (bytes, mimeType) = downloaded
        SongSimilarityFinder.findByAudio(bytes, mimeType, hint = captionText).fold(
            onSuccess = { res ->
                sendSimilarityResultCard(token, chatId, res, isVoice = true)
            },
            onFailure = { err ->
                TelegramBotService.sendTextMessage(
                    token,
                    chatId,
                    "❌ Song Finder could not match that clip: ${esc(err.message ?: "Try again")}",
                    replyMarkup = backToMenuKeyboard(),
                )
            },
        )
    }

    private suspend fun sendLyricSimilarityMatches(token: String, chatId: String, lyricText: String) {
        TelegramBotService.sendTextMessage(
            token,
            chatId,
            "🎯 <b>Matching lyrics…</b>\n<i>Ranking the top 5 closest songs from highest to lowest similarity.</i>",
        )
        SongSimilarityFinder.findByLyrics(lyricText).fold(
            onSuccess = { res ->
                sendSimilarityResultCard(token, chatId, res, isVoice = false)
            },
            onFailure = { err ->
                TelegramBotService.sendTextMessage(
                    token,
                    chatId,
                    "❌ Song Finder could not match those lyrics: ${esc(err.message ?: "Try again")}",
                    replyMarkup = backToMenuKeyboard(),
                )
            },
        )
    }

    private suspend fun sendSimilarityResultCard(
        token: String,
        chatId: String,
        res: SimilaritySearchResult,
        isVoice: Boolean,
    ) {
        val top = res.matches.firstOrNull()?.song
        if (top == null) {
            TelegramBotService.sendTextMessage(
                token,
                chatId,
                "🤔 Could not find playable matches. Try a clearer clip or slightly longer lyric line.",
                replyMarkup = backToMenuKeyboard(),
            )
            return
        }

        val headerEmoji = if (isVoice) "🎙️" else "🎯"
        val modeLabel = when (res.inputMode) {
            "sung_lyric" -> "Sung Lyric"
            "hummed_melody" -> "Hummed Melody"
            "audio_clip" -> "Audio Clip"
            else -> "Lyric Match"
        }

        val text = buildString {
            append("$headerEmoji <b>Top ${res.matches.size} Similar Songs</b> • <i>${esc(modeLabel)}</i>\n")
            if (res.heardInput.isNotBlank()) {
                append("💬 <b>Matched input:</b> “${esc(res.heardInput.take(140))}”\n")
            }
            append("✨ ${esc(res.summary)}\n\n")
            res.matches.forEachIndexed { idx, match ->
                append("<b>#${idx + 1} • ${match.similarityPercent}%</b>  <code>${meterBar(match.similarityPercent)}</code>\n")
                append("🎵 <b>${esc(match.song.title)}</b> — <i>${esc(match.song.artist)}</i>\n")
                if (match.reason.isNotBlank()) {
                    append("   <i>${esc(match.reason.take(90))}</i>\n")
                }
                if (idx < res.matches.lastIndex) append("\n")
            }
        }

        val rows = mutableListOf<List<JSONObject>>()
        val topToken = putSong(top)
        rows.add(
            listOf(
                btn("▶️ Play #1", "act:play_song:$topToken"),
                btn("⬇️ Send #1 Audio", "act:send_song:$topToken"),
            ),
        )
        res.matches.forEachIndexed { idx, match ->
            val sToken = putSong(match.song)
            val shortTitle = match.song.title.take(22)
            rows.add(
                listOf(
                    btn("#${idx + 1} (${match.similarityPercent}%) $shortTitle", "song:$sToken"),
                ),
            )
        }
        if (res.matches.size > 1) {
            val listToken = putSongList(res.matches.map { it.song })
            rows.add(
                listOf(
                    btn("▶️ Play Top ${res.matches.size}", "act:play_list:$listToken"),
                    btn("📦 Send All Audio", "act:send_list:$listToken"),
                ),
            )
        }
        rows.add(
            listOf(
                btn("🎯 Find Another", "nav:find_prompt"),
                btn("⬅️ Menu", "nav:hub"),
            ),
        )

        sendMatchedSongCoverCard(token, chatId, top, null, text, inlineKeyboard(rows))
    }

    private suspend fun sendSonicDnaReport(token: String, chatId: String, song: Song) {
        TelegramBotService.sendTextMessage(
            token,
            chatId,
            "🧬 <b>Decoding Sonic DNA for ${esc(song.title)}…</b>",
        )
        NeuralMusicConcierge.analyzeSonicDna(song).fold(
            onSuccess = { dna ->
                val text = buildSonicDnaTelegramText(dna)
                val rows = mutableListOf<List<JSONObject>>()
                dna.nextGems.forEachIndexed { idx, gem ->
                    val sToken = putSong(gem.song)
                    rows.add(listOf(btn("💎 ${idx + 1}. ${gem.song.title.take(26)} • ${gem.song.artist.take(14)}", "song:$sToken")))
                }
                val gemSongs = dna.nextGems.map { it.song }
                if (gemSongs.isNotEmpty()) {
                    val listToken = putSongList(gemSongs)
                    rows.add(
                        listOf(
                            btn("▶️ Play 3 Gems on Phone", "act:play_list:$listToken"),
                            btn("📦 Send 3 Gems Audio", "act:send_list:$listToken"),
                        ),
                    )
                }
                val mainToken = putSong(song)
                rows.add(listOf(btn("⬇️ Send This Track", "act:send_song:$mainToken"), btn("⬅️ Menu", "nav:hub")))
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = inlineKeyboard(rows))
            },
            onFailure = { err ->
                TelegramBotService.sendTextMessage(
                    token,
                    chatId,
                    "❌ Sonic DNA analysis failed: ${esc(err.message ?: "Try again")}",
                    replyMarkup = backToMenuKeyboard(),
                )
            },
        )
    }

    private fun buildSonicDnaTelegramText(dna: SonicDnaReport): String = buildString {
        append("🧬 <b>SONIC DNA DOSSIER</b>\n")
        append("🎵 <b>${esc(dna.song.title)}</b> — <i>${esc(dna.song.artist)}</i>\n\n")
        append("🎚️ <b>BPM:</b> <code>${dna.bpmEstimate}</code>  •  🎹 <b>Key:</b> <code>${esc(dna.musicalKey)}</code>\n")
        append("🌌 <b>Vibe:</b> ${esc(dna.atmosphereTag)}\n")
        append("⚡ <b>Energy:</b> <code>${meterBar(dna.energyScore)}</code> ${dna.energyScore}%\n")
        append("💫 <b>Mood:</b>   <code>${meterBar(dna.moodScore)}</code> ${dna.moodScore}%\n")
        append("🎛️ <b>Signature:</b> <i>${esc(dna.sonicSignature)}</i>\n\n")
        append("📖 ${esc(dna.storyAndCraft)}\n\n")
        if (dna.nextGems.isNotEmpty()) {
            append("💎 <b>Next Sonic Matches:</b>\n")
            dna.nextGems.forEachIndexed { i, g ->
                append("<b>${i + 1}.</b> ${esc(g.song.title)} — <i>${esc(g.song.artist)}</i>\n")
            }
        }
    }

    private suspend fun sendLiveTrackCard(
        context: Context,
        token: String,
        chatId: String,
        song: Song,
    ) {
        val np = TelegramPlayerBridge.getNowPlaying(context)
        val songToken = putSong(song)
        val dna = NeuralMusicConcierge.getCachedSonicDna(song.videoId)
        val stateBadge = if (np.isPlaying) "▶️ Playing Now on Pusic" else "🎧 Track Spotlight"
        val caption = buildString {
            append("$stateBadge\n\n")
            append("🎵 <b>${esc(song.title)}</b>\n")
            append("👤 ${esc(song.artist)}\n")
            song.albumName?.takeIf { it.isNotBlank() }?.let { append("💿 ${esc(it)}\n") }
            if (dna != null) {
                append("\n🧬 <code>${dna.bpmEstimate} BPM</code> • <code>${esc(dna.musicalKey)}</code> • ${esc(dna.atmosphereTag)}")
            }
        }
        val markup = inlineKeyboard(
            listOf(
                listOf(
                    btn("⬇️ Send Audio", "act:send_song:$songToken"),
                    btn("🧬 Sonic DNA", "act:dna_song:$songToken"),
                ),
                listOf(
                    btn("⏮️ Prev", "act:np_prev"),
                    btn(if (np.isPlaying) "⏸️ Pause" else "▶️ Play", "act:np_toggle"),
                    btn("⏭️ Next", "act:np_next"),
                ),
            ),
        )
        val art = song.thumbnailUrl
        if (!art.isNullOrBlank()) {
            val photoRes = TelegramBotService.sendPhotoCardWithKeyboard(token, chatId, art, caption, markup)
            if (photoRes.isSuccess) return
        }
        TelegramBotService.sendTextMessage(token, chatId, caption, replyMarkup = markup)
    }

    private suspend fun launchSmartAutoDj(
        context: Context,
        token: String,
        chatId: String,
        vibeHint: String?,
    ) {
        val np = TelegramPlayerBridge.getNowPlaying(context).song
        TelegramBotService.sendTextMessage(
            token,
            chatId,
            "📻 <b>Mixing Smart Auto-DJ Flow…</b>\n<i>${
                if (np != null) "Matching harmonic flow from ${esc(np.title)}…" else "Curating seamless continuous flow…"
            }</i>",
        )
        NeuralMusicConcierge.buildAutoDjFlow(seedSong = np, vibeHint = vibeHint, trackCount = 6).fold(
            onSuccess = { mix ->
                val aiToken = putAiPlaylist(mix)
                val text = buildDjMixMessageText(mix)
                val rows = listOf(
                    listOf(
                        btn("▶️ Play DJ Set on Phone", "act:play_ai:$aiToken"),
                        btn("📦 Send All Audio (${mix.tracks.size})", "act:send_ai:$aiToken"),
                    ),
                    listOf(
                        btn("💾 Save to YT Music", "act:save_ai:$aiToken"),
                        btn("⬅️ Back to Menu", "nav:hub"),
                    ),
                )
                TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = inlineKeyboard(rows))
            },
            onFailure = { err ->
                TelegramBotService.sendTextMessage(
                    token,
                    chatId,
                    "❌ Smart Auto-DJ failed: ${esc(err.message ?: "Try again")}",
                    replyMarkup = backToMenuKeyboard(),
                )
            },
        )
    }

    private fun buildDjMixMessageText(mix: GeneratedAiPlaylist): String = buildString {
        append("📻 <b>${esc(mix.title)}</b>\n")
        append("<i>${esc(mix.vibeSummary)}</i>\n\n")
        mix.tracks.forEachIndexed { idx, t ->
            append("<b>${idx + 1}.</b> ${esc(t.song.title)} — <i>${esc(t.song.artist)}</i>\n")
        }
    }

    private fun meterBar(score: Int): String {
        val filled = ((score.coerceIn(0, 100) + 5) / 10).coerceIn(0, 10)
        return "█".repeat(filled) + "░".repeat(10 - filled)
    }

    private fun editOrSend(
        token: String,
        chatId: String,
        messageId: Long?,
        text: String,
        markup: JSONObject,
    ) {
        if (messageId != null && messageId > 0L) {
            if (TelegramBotService.editMessageText(token, chatId, messageId, text, markup)) return
            if (TelegramBotService.editMessageCaption(token, chatId, messageId, text, markup)) return
        }
        TelegramBotService.sendTextMessage(token, chatId, text, replyMarkup = markup)
    }

    private fun <T> slicePage(items: List<T>, page: Int): List<T> {
        val from = (page * PAGE_SIZE).coerceIn(0, items.size)
        val to = (from + PAGE_SIZE).coerceAtMost(items.size)
        return items.subList(from, to)
    }

    private fun btn(label: String, callbackData: String): JSONObject =
        JSONObject().apply {
            put("text", label)
            put("callback_data", callbackData.take(64))
        }

    private fun inlineKeyboard(rows: List<List<JSONObject>>): JSONObject {
        val matrix = JSONArray()
        rows.forEach { row ->
            val arr = JSONArray()
            row.forEach { arr.put(it) }
            matrix.put(arr)
        }
        return JSONObject().put("inline_keyboard", matrix)
    }

    private fun backToMenuKeyboard(): JSONObject =
        inlineKeyboard(listOf(listOf(btn("⬅️ Back to Menu", "nav:hub"))))

    private fun esc(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}

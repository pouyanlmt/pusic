package com.music.bitchord.data.tinder

import android.content.Context
import android.util.Log
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

data class MusicTinderUndoRecord(
    val card: TinderCardItem,
    val entryId: String,
    val action: TinderSwipeAction,
)

/**
 * Local persistent store for Music Tinder:
 * - Dedicated Liked Discoveries collection (only explicit swipe-right likes)
 * - Rejected track IDs (prevents previously skipped tracks from repeating)
 * - Discovery history log (likes & skips)
 * - Learned artist & genre affinity weights for personalization
 * - Saved filter preferences & discovery mode
 */
object MusicTinderStore {
    private const val TAG = "MusicTinderStore"
    private const val FILE_NAME = "music_tinder_state.json"
    private const val MAX_HISTORY = 400
    private const val MAX_REJECTED = 2000

    private lateinit var file: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()

    private val _likedSongs = MutableStateFlow<List<TinderDiscoveryEntry>>(emptyList())
    val likedSongs: StateFlow<List<TinderDiscoveryEntry>> = _likedSongs.asStateFlow()

    private val _history = MutableStateFlow<List<TinderDiscoveryEntry>>(emptyList())
    val history: StateFlow<List<TinderDiscoveryEntry>> = _history.asStateFlow()

    private val _rejectedIds = MutableStateFlow<Set<String>>(emptySet())
    val rejectedIds: StateFlow<Set<String>> = _rejectedIds.asStateFlow()

    private val _mode = MutableStateFlow(TinderDiscoveryMode.DISCOVER_NEW)
    val mode: StateFlow<TinderDiscoveryMode> = _mode.asStateFlow()

    private val _filters = MutableStateFlow(TinderFilterPreferences())
    val filters: StateFlow<TinderFilterPreferences> = _filters.asStateFlow()

    private val _undoStack = MutableStateFlow<List<MusicTinderUndoRecord>>(emptyList())
    val undoStack: StateFlow<List<MusicTinderUndoRecord>> = _undoStack.asStateFlow()

    private var artistWeights = mutableMapOf<String, Double>()
    private var genreWeights = mutableMapOf<String, Double>()

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        file = File(context.filesDir, FILE_NAME)
        initialized = true
        scope.launch { loadFromDisk() }
    }

    fun setMode(newMode: TinderDiscoveryMode) {
        _mode.value = newMode
        persistAsync()
    }

    fun updateFilters(newFilters: TinderFilterPreferences) {
        _filters.value = newFilters
        persistAsync()
    }

    fun recordSwipe(card: TinderCardItem, action: TinderSwipeAction): MusicTinderUndoRecord {
        val now = System.currentTimeMillis()
        val entryId = "${card.song.videoId}_$now"
        val entry = TinderDiscoveryEntry(
            id = entryId,
            song = TinderStoredSong.fromSong(card.song),
            genre = card.genre,
            reason = card.reason,
            action = action,
            timestampMs = now,
        )

        synchronized(lock) {
            _history.value = (listOf(entry) + _history.value).take(MAX_HISTORY)

            val artistKey = card.song.artist.trim().lowercase(Locale.ROOT)
            val genreKey = card.genre?.trim()?.lowercase(Locale.ROOT)

            when (action) {
                TinderSwipeAction.LIKE -> {
                    val deduped = _likedSongs.value.filterNot { it.song.videoId == card.song.videoId }
                    _likedSongs.value = listOf(entry) + deduped
                    _rejectedIds.value = _rejectedIds.value - card.song.videoId
                    if (artistKey.isNotEmpty()) {
                        artistWeights[artistKey] = (artistWeights[artistKey] ?: 0.0) + 2.0
                    }
                    if (!genreKey.isNullOrEmpty()) {
                        genreWeights[genreKey] = (genreWeights[genreKey] ?: 0.0) + 1.5
                    }
                }
                TinderSwipeAction.SKIP -> {
                    _rejectedIds.value = (_rejectedIds.value + card.song.videoId)
                        .toList()
                        .takeLast(MAX_REJECTED)
                        .toSet()
                    if (artistKey.isNotEmpty()) {
                        artistWeights[artistKey] = (artistWeights[artistKey] ?: 0.0) - 1.25
                    }
                    if (!genreKey.isNullOrEmpty()) {
                        genreWeights[genreKey] = (genreWeights[genreKey] ?: 0.0) - 0.8
                    }
                }
            }

            val undoRecord = MusicTinderUndoRecord(card, entryId, action)
            _undoStack.value = (_undoStack.value + undoRecord).takeLast(15)
            persistAsync()
            return undoRecord
        }
    }

    fun undoLastSwipe(): MusicTinderUndoRecord? {
        synchronized(lock) {
            val stack = _undoStack.value
            val last = stack.lastOrNull() ?: return null
            _undoStack.value = stack.dropLast(1)
            _history.value = _history.value.filterNot { it.id == last.entryId }

            val artistKey = last.card.song.artist.trim().lowercase(Locale.ROOT)
            val genreKey = last.card.genre?.trim()?.lowercase(Locale.ROOT)

            when (last.action) {
                TinderSwipeAction.LIKE -> {
                    _likedSongs.value = _likedSongs.value.filterNot { it.id == last.entryId }
                    if (artistKey.isNotEmpty()) {
                        artistWeights[artistKey] = (artistWeights[artistKey] ?: 0.0) - 2.0
                    }
                    if (!genreKey.isNullOrEmpty()) {
                        genreWeights[genreKey] = (genreWeights[genreKey] ?: 0.0) - 1.5
                    }
                }
                TinderSwipeAction.SKIP -> {
                    _rejectedIds.value = _rejectedIds.value - last.card.song.videoId
                    if (artistKey.isNotEmpty()) {
                        artistWeights[artistKey] = (artistWeights[artistKey] ?: 0.0) + 1.25
                    }
                    if (!genreKey.isNullOrEmpty()) {
                        genreWeights[genreKey] = (genreWeights[genreKey] ?: 0.0) + 0.8
                    }
                }
            }
            persistAsync()
            return last
        }
    }

    fun removeLikedSong(videoId: String) {
        synchronized(lock) {
            _likedSongs.value = _likedSongs.value.filterNot { it.song.videoId == videoId }
            persistAsync()
        }
    }

    fun clearRejectedTracks() {
        synchronized(lock) {
            _rejectedIds.value = emptySet()
            persistAsync()
        }
    }

    fun clearHistory() {
        synchronized(lock) {
            _history.value = emptyList()
            _undoStack.value = emptyList()
            persistAsync()
        }
    }

    fun snapshotWeights(): Pair<Map<String, Double>, Map<String, Double>> = synchronized(lock) {
        artistWeights.toMap() to genreWeights.toMap()
    }

    fun knownSwipedIds(): Set<String> = synchronized(lock) {
        val out = HashSet<String>(_rejectedIds.value.size + _likedSongs.value.size + _history.value.size)
        out.addAll(_rejectedIds.value)
        _likedSongs.value.forEach { out.add(it.song.videoId) }
        _history.value.forEach { out.add(it.song.videoId) }
        out
    }

    private fun loadFromDisk() {
        if (!initialized || !file.exists()) return
        runCatching {
            json.decodeFromString(PersistedTinderState.serializer(), file.readText())
        }.onSuccess { state ->
            synchronized(lock) {
                _likedSongs.value = state.likedSongs
                _history.value = state.history
                _rejectedIds.value = state.rejectedIds.toSet()
                _mode.value = runCatching { TinderDiscoveryMode.valueOf(state.modeName) }
                    .getOrDefault(TinderDiscoveryMode.DISCOVER_NEW)
                _filters.value = state.filters
                artistWeights = state.artistWeights.toMutableMap()
                genreWeights = state.genreWeights.toMutableMap()
            }
        }.onFailure {
            Log.w(TAG, "Failed to read Music Tinder state", it)
        }
    }

    private fun persistAsync() {
        if (!initialized) return
        val snapshot = synchronized(lock) {
            PersistedTinderState(
                likedSongs = _likedSongs.value,
                history = _history.value,
                rejectedIds = _rejectedIds.value.toList(),
                modeName = _mode.value.name,
                filters = _filters.value,
                artistWeights = artistWeights.toMap(),
                genreWeights = genreWeights.toMap(),
            )
        }
        scope.launch {
            runCatching {
                val tmp = File(file.parentFile, "$FILE_NAME.tmp")
                tmp.writeText(json.encodeToString(PersistedTinderState.serializer(), snapshot))
                if (!tmp.renameTo(file)) {
                    file.writeText(json.encodeToString(PersistedTinderState.serializer(), snapshot))
                    tmp.delete()
                }
            }.onFailure { Log.w(TAG, "Failed to write Music Tinder state", it) }
        }
    }

    @Serializable
    private data class PersistedTinderState(
        val likedSongs: List<TinderDiscoveryEntry> = emptyList(),
        val history: List<TinderDiscoveryEntry> = emptyList(),
        val rejectedIds: List<String> = emptyList(),
        val modeName: String = TinderDiscoveryMode.DISCOVER_NEW.name,
        val filters: TinderFilterPreferences = TinderFilterPreferences(),
        val artistWeights: Map<String, Double> = emptyMap(),
        val genreWeights: Map<String, Double> = emptyMap(),
    )
}

package com.music.bitchord.data.updates

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.bitchord.MainActivity
import com.music.bitchord.R
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.Http
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.model.ArtistPage
import com.music.bitchord.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Monitors liked, subscribed, and bell-followed artists for new songs, singles, and albums
 * and posts Android notifications when fresh releases appear.
 *
 * Follows the same WorkManager-on-first-use pattern as [com.music.bitchord.download.PlaylistSync]:
 * - Off by default, never waking WorkManager on launch until enabled.
 * - First check for any artist silently seeds its current catalogue as already seen so turning
 *   alerts on never floods the user with old releases.
 * - Works for both signed-in YouTube Music accounts (automatically checks Subscriptions +
 *   Artists shelves) and guest users (checks any artist whose bell icon was tapped).
 */
object ArtistUpdates {

    private const val TAG = "ArtistUpdates"
    private const val PREFS = "bitchord_artist_updates"
    private const val KEY_FOLLOWED = "followed_artists_json"
    private const val KEY_SEEN = "seen_releases_json"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val KEY_MONITORED_COUNT = "monitored_count"

    private const val PERIODIC_WORK = "artist_updates_periodic"
    private const val ONE_OFF_WORK = "artist_updates_now"
    const val CHANNEL_ID = "artist_updates"
    private const val GROUP_KEY = "com.music.bitchord.ARTIST_RELEASES"
    private const val SUMMARY_ID = 74000
    private const val BASE_NOTIFY_ID = 74001

    private const val PERIOD_HOURS = 12L
    private const val FLEX_HOURS = 4L
    private const val CATCH_UP_MS = 6L * 60 * 60 * 1000
    private const val MAX_ARTISTS_PER_CHECK = 40
    private const val MAX_SEEN_PER_ARTIST = 80
    private const val MAX_INDIVIDUAL_NOTIFICATIONS = 4
    private const val PAUSE_BETWEEN_ARTISTS_MS = 250L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    data class FollowedArtist(
        val browseId: String,
        val name: String,
        val thumbnailUrl: String? = null,
    )

    enum class ReleaseKind { ALBUM, SINGLE, SONG }

    data class NewRelease(
        val artistId: String,
        val artistName: String,
        val id: String,
        val title: String,
        val subtitle: String,
        val kind: ReleaseKind,
        val thumbnailUrl: String?,
        val browseId: String?,
        val videoId: String?,
    )

    data class CheckStatus(
        val checking: Boolean = false,
        val monitoredCount: Int = 0,
        val lastCheckMs: Long = 0L,
        val lastNewCount: Int = 0,
        val seededArtists: Int = 0,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkMutex = Mutex()

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _followedArtists = MutableStateFlow<List<FollowedArtist>>(emptyList())
    val followedArtists: StateFlow<List<FollowedArtist>> = _followedArtists.asStateFlow()

    private val _followedIds = MutableStateFlow<Set<String>>(emptySet())
    val followedIds: StateFlow<Set<String>> = _followedIds.asStateFlow()

    private val _status = MutableStateFlow(CheckStatus())
    val status: StateFlow<CheckStatus> = _status.asStateFlow()

    fun init(app: Application) {
        val store = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        val loaded = loadFollowed(store)
        _followedArtists.value = loaded
        _followedIds.value = loaded.mapTo(HashSet()) { it.browseId }
        _status.value = CheckStatus(
            monitoredCount = maxOf(store.getInt(KEY_MONITORED_COUNT, 0), loaded.size),
            lastCheckMs = store.getLong(KEY_LAST_CHECK, 0L),
        )

        scope.launch {
            var before: Boolean? = null
            AppSettings.artistUpdatesEnabled
                .combine(AppSettings.artistUpdatesNotifySongs) { enabled, _ -> enabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    val prev = before
                    if (enabled) {
                        ensureChannel(app)
                        schedulePeriodic(app, replace = prev != null && !prev)
                        if (prev == false) checkNowAsync(app, manual = false)
                    } else if (prev == true) {
                        cancelWork(app)
                    }
                    before = enabled
                }
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                if (AppSettings.artistUpdatesEnabled.value && isCatchUpDue(app)) {
                    enqueueOneOff(app)
                }
            }
        })
    }

    fun isFollowing(browseId: String): Boolean = browseId in _followedIds.value

    /**
     * Toggles release alerts for one artist (works for both signed-in and guest users).
     * Automatically enables master alerts if the user taps the bell icon on an artist page.
     */
    fun toggleFollow(
        context: Context,
        browseId: String,
        name: String,
        thumbnailUrl: String?,
    ): Boolean {
        val app = context.applicationContext
        val store = prefs ?: app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        val current = _followedArtists.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.browseId == browseId }
        val nowFollowing = if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            false
        } else {
            current.add(0, FollowedArtist(browseId = browseId, name = name.ifBlank { "Artist" }, thumbnailUrl = thumbnailUrl))
            true
        }
        saveFollowed(store, current)
        _followedArtists.value = current
        _followedIds.value = current.mapTo(HashSet()) { it.browseId }
        _status.value = _status.value.copy(
            monitoredCount = maxOf(_status.value.monitoredCount, current.size),
        )

        if (nowFollowing) {
            ensureChannel(app)
            // Seed this artist's current catalogue silently in the background so future drops notify cleanly.
            scope.launch { seedArtistSilently(store, browseId) }
        }
        return nowFollowing
    }

    /** Queues a one-off WorkManager check to run whenever connected. */
    fun enqueueOneOff(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<ArtistUpdatesWorker>()
            .setConstraints(constraints)
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(ONE_OFF_WORK, ExistingWorkPolicy.KEEP, request)
        }.onFailure { Log.w(TAG, "enqueueOneOff failed: ${it.message}") }
    }

    /** Runs a check right away on IO (used by Settings "Check now" and first toggle). */
    fun checkNowAsync(context: Context, manual: Boolean = true) {
        val app = context.applicationContext
        scope.launch { checkNow(app, manual = manual) }
    }

    /**
     * Checks followed + signed-in library artists for new releases and posts notifications.
     * Safe to call from both [ArtistUpdatesWorker] and UI triggers.
     */
    suspend fun checkNow(context: Context, manual: Boolean = false): CheckStatus =
        withContext(Dispatchers.IO) {
            if (!checkMutex.tryLock()) return@withContext _status.value
            val app = context.applicationContext
            val store = prefs ?: app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
            val notifySongs = AppSettings.artistUpdatesNotifySongs.value
            val notifyAlbums = AppSettings.artistUpdatesNotifyAlbums.value
            _status.value = _status.value.copy(checking = true, error = null)

            try {
                val artists = collectMonitoredArtists()
                if (artists.isEmpty()) {
                    val done = CheckStatus(
                        checking = false,
                        monitoredCount = 0,
                        lastCheckMs = System.currentTimeMillis(),
                        lastNewCount = 0,
                        error = if (manual) app.getString(R.string.artist_updates_no_artists) else null,
                    )
                    store.edit()
                        .putInt(KEY_MONITORED_COUNT, 0)
                        .putLong(KEY_LAST_CHECK, done.lastCheckMs)
                        .apply()
                    _status.value = done
                    return@withContext done
                }

                val seenMap = loadSeen(store).toMutableMap()
                val newReleases = ArrayList<NewRelease>()
                var seededCount = 0
                val batch = artists.take(MAX_ARTISTS_PER_CHECK)

                for ((index, artist) in batch.withIndex()) {
                    val page = YtMusicRepository.artistLanding(artist.browseId).getOrNull() ?: continue
                    val discovered = extractReleases(artist, page)
                    if (discovered.isEmpty()) continue

                    val previousSeen = seenMap[artist.browseId]
                    if (previousSeen == null) {
                        // First time seeing this artist: silently record current releases.
                        seenMap[artist.browseId] = discovered.map { it.id }.take(MAX_SEEN_PER_ARTIST)
                        seededCount++
                    } else {
                        val knownSet = previousSeen.toHashSet()
                        val fresh = discovered.filter { it.id !in knownSet }
                        if (fresh.isNotEmpty()) {
                            fresh.forEach { release ->
                                val wants = when (release.kind) {
                                    ReleaseKind.ALBUM -> notifyAlbums
                                    ReleaseKind.SINGLE, ReleaseKind.SONG -> notifySongs
                                }
                                if (wants) newReleases.add(release)
                            }
                            val merged = (fresh.map { it.id } + previousSeen)
                                .distinct()
                                .take(MAX_SEEN_PER_ARTIST)
                            seenMap[artist.browseId] = merged
                        }
                    }

                    if (index < batch.lastIndex) delay(PAUSE_BETWEEN_ARTISTS_MS)
                }

                saveSeen(store, seenMap)
                if (newReleases.isNotEmpty()) {
                    postReleaseNotifications(app, newReleases)
                    com.music.bitchord.data.telegram.TelegramInteractiveBot.mirrorArtistReleases(app, newReleases)
                }

                val nowMs = System.currentTimeMillis()
                store.edit()
                    .putInt(KEY_MONITORED_COUNT, batch.size)
                    .putLong(KEY_LAST_CHECK, nowMs)
                    .apply()

                val done = CheckStatus(
                    checking = false,
                    monitoredCount = batch.size,
                    lastCheckMs = nowMs,
                    lastNewCount = newReleases.size,
                    seededArtists = seededCount,
                )
                _status.value = done
                done
            } catch (t: Throwable) {
                Log.w(TAG, "Artist update check failed: ${t.message}")
                val failed = _status.value.copy(
                    checking = false,
                    error = t.message?.take(120),
                )
                _status.value = failed
                failed
            } finally {
                checkMutex.unlock()
            }
        }

    private suspend fun seedArtistSilently(store: SharedPreferences, browseId: String) {
        if (!checkMutex.tryLock()) return
        try {
            val seenMap = loadSeen(store).toMutableMap()
            if (seenMap.containsKey(browseId)) return
            val page = YtMusicRepository.artistLanding(browseId).getOrNull() ?: return
            val artist = _followedArtists.value.firstOrNull { it.browseId == browseId }
                ?: FollowedArtist(browseId, page.name.orEmpty(), page.thumbnailUrl)
            val discovered = extractReleases(artist, page)
            if (discovered.isNotEmpty()) {
                seenMap[browseId] = discovered.map { it.id }.take(MAX_SEEN_PER_ARTIST)
                saveSeen(store, seenMap)
            }
        } finally {
            checkMutex.unlock()
        }
    }

    private suspend fun collectMonitoredArtists(): List<FollowedArtist> {
        val merged = LinkedHashMap<String, FollowedArtist>()
        // Explicitly bell-followed artists always come first.
        _followedArtists.value.forEach { merged.putIfAbsent(it.browseId, it) }

        // If signed in to YouTube Music, automatically include subscribed & liked artists.
        if (!Innertube.cookie.isNullOrBlank()) {
            val libraryArtists = YtMusicRepository.likedArtists().getOrDefault(emptyList())
            libraryArtists.forEach { item ->
                val id = item.browseId?.takeIf { it.startsWith("UC") } ?: return@forEach
                merged.putIfAbsent(
                    id,
                    FollowedArtist(
                        browseId = id,
                        name = item.title,
                        thumbnailUrl = item.thumbnailUrl,
                    ),
                )
            }
        }
        return merged.values.toList()
    }

    private fun extractReleases(artist: FollowedArtist, page: ArtistPage): List<NewRelease> {
        val displayArtist = page.name?.takeIf { it.isNotBlank() } ?: artist.name
        val out = LinkedHashMap<String, NewRelease>()

        for (shelf in page.sections) {
            val kind = classifyShelf(shelf.title) ?: continue
            // YouTube lists newest releases first in Albums / Singles & EPs shelves.
            shelf.items.take(8).forEach { item ->
                val browseId = item.browseId?.takeIf { it.isNotBlank() }
                val videoId = item.videoId?.takeIf { it.isNotBlank() }
                val key = browseId ?: videoId ?: return@forEach
                if (item.title.isBlank()) return@forEach
                val resolvedKind = if (kind == ReleaseKind.ALBUM && item.subtitle.contains("single", ignoreCase = true)) {
                    ReleaseKind.SINGLE
                } else {
                    kind
                }
                out.putIfAbsent(
                    key,
                    NewRelease(
                        artistId = artist.browseId,
                        artistName = displayArtist,
                        id = key,
                        title = item.title,
                        subtitle = item.subtitle,
                        kind = resolvedKind,
                        thumbnailUrl = item.thumbnailUrl ?: artist.thumbnailUrl ?: page.thumbnailUrl,
                        browseId = browseId,
                        videoId = videoId,
                    ),
                )
            }
        }

        // Also track the artist's newest/top songs so single uploads without a shelf card still alert.
        page.songs.take(5).forEach { song ->
            val vid = song.videoId.takeIf { it.isNotBlank() } ?: return@forEach
            if (song.title.isBlank()) return@forEach
            out.putIfAbsent(
                vid,
                NewRelease(
                    artistId = artist.browseId,
                    artistName = displayArtist,
                    id = vid,
                    title = song.title,
                    subtitle = song.albumName ?: "",
                    kind = ReleaseKind.SONG,
                    thumbnailUrl = song.thumbnailUrl ?: artist.thumbnailUrl ?: page.thumbnailUrl,
                    browseId = null,
                    videoId = vid,
                ),
            )
        }
        return out.values.toList()
    }

    private fun classifyShelf(title: String): ReleaseKind? {
        val lower = title.lowercase()
        return when {
            "album" in lower -> ReleaseKind.ALBUM
            "single" in lower || "ep" in lower -> ReleaseKind.SINGLE
            "release" in lower -> ReleaseKind.ALBUM
            "video" in lower -> ReleaseKind.SONG
            else -> null
        }
    }

    // ---- WorkManager scheduling ---------------------------------------------

    private fun schedulePeriodic(app: Context, replace: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<ArtistUpdatesWorker>(
            PERIOD_HOURS,
            TimeUnit.HOURS,
            FLEX_HOURS,
            TimeUnit.HOURS,
        )
            .setConstraints(constraints)
            .build()
        val policy = if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        runCatching {
            WorkManager.getInstance(app).enqueueUniquePeriodicWork(PERIODIC_WORK, policy, request)
        }.onFailure { Log.w(TAG, "schedulePeriodic failed: ${it.message}") }
    }

    private fun cancelWork(app: Context) {
        runCatching {
            val wm = WorkManager.getInstance(app)
            wm.cancelUniqueWork(PERIODIC_WORK)
            wm.cancelUniqueWork(ONE_OFF_WORK)
        }
    }

    private fun isCatchUpDue(context: Context): Boolean {
        val store = prefs ?: context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = store.getLong(KEY_LAST_CHECK, 0L)
        return System.currentTimeMillis() - last >= CATCH_UP_MS
    }

    // ---- Notifications ------------------------------------------------------

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.artist_updates_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.artist_updates_channel_description)
                    setShowBadge(true)
                },
            )
        }
    }

    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    private fun postReleaseNotifications(context: Context, releases: List<NewRelease>) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val shown = releases.take(MAX_INDIVIDUAL_NOTIFICATIONS)
        shown.forEachIndexed { idx, release ->
            val kindLabel = when (release.kind) {
                ReleaseKind.ALBUM -> context.getString(R.string.artist_update_kind_album)
                ReleaseKind.SINGLE -> context.getString(R.string.artist_update_kind_single)
                ReleaseKind.SONG -> context.getString(R.string.artist_update_kind_song)
            }
            val title = context.getString(
                R.string.artist_update_notification_title,
                kindLabel,
                release.artistName,
            )
            val body = release.title
            val art = fetchBitmap(release.thumbnailUrl)
            val openIntent = releaseIntent(context, release)
            val pending = PendingIntent.getActivity(
                context,
                BASE_NOTIFY_ID + idx,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_logo)
                .setContentTitle(title)
                .setContentText(body)
                .setSubText(release.artistName)
                .setLargeIcon(art)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setGroup(GROUP_KEY)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            runCatching { manager.notify(BASE_NOTIFY_ID + release.id.hashCode().and(0x3FFF), notification) }
                .onFailure { Log.w(TAG, "notify failed: ${it.message}") }
        }

        if (releases.size > 1) {
            val summaryPending = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(
                    context,
                    SUMMARY_ID,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val summaryText = context.resources.getQuantityString(
                R.plurals.artist_updates_summary,
                releases.size,
                releases.size,
            )
            val summary = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_logo)
                .setContentTitle(context.getString(R.string.artist_updates_title))
                .setContentText(summaryText)
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(summaryPending)
                .build()
            runCatching { manager.notify(SUMMARY_ID, summary) }
        }
    }

    private fun releaseIntent(context: Context, release: NewRelease): Intent {
        val url = when {
            !release.browseId.isNullOrBlank() -> "https://music.youtube.com/browse/${release.browseId}"
            !release.videoId.isNullOrBlank() -> "https://music.youtube.com/watch?v=${release.videoId}"
            else -> "https://music.youtube.com/channel/${release.artistId}"
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse(url), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    }

    private fun fetchBitmap(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            val request = Request.Builder().url(url).build()
            Http.transportClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.byteStream()?.use { BitmapFactory.decodeStream(it) }
            }
        }.getOrNull()
    }

    // ---- Persistence --------------------------------------------------------

    private fun loadFollowed(store: SharedPreferences): List<FollowedArtist> {
        val raw = store.getString(KEY_FOLLOWED, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<FollowedArtist>>(raw) }.getOrDefault(emptyList())
    }

    private fun saveFollowed(store: SharedPreferences, list: List<FollowedArtist>) {
        runCatching {
            store.edit().putString(KEY_FOLLOWED, json.encodeToString(list)).apply()
        }
    }

    private fun loadSeen(store: SharedPreferences): Map<String, List<String>> {
        val raw = store.getString(KEY_SEEN, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, List<String>>>(raw) }.getOrDefault(emptyMap())
    }

    private fun saveSeen(store: SharedPreferences, map: Map<String, List<String>>) {
        runCatching {
            store.edit().putString(KEY_SEEN, json.encodeToString(map)).apply()
        }
    }
}

/** Background WorkManager worker invoked periodically to check liked/followed artists. */
class ArtistUpdatesWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!AppSettings.artistUpdatesEnabled.value) return Result.success()
        val status = ArtistUpdates.checkNow(applicationContext, manual = false)
        return if (status.error != null) Result.retry() else Result.success()
    }
}

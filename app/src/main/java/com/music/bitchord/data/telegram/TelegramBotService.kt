package com.music.bitchord.data.telegram

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.music.bitchord.data.Http
import com.music.bitchord.data.innertube.StreamResolver
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.sources.SourceResolver
import com.music.bitchord.data.sources.TrackMatcher
import com.music.bitchord.download.Downloader
import com.music.bitchord.download.Downloads
import com.music.bitchord.download.MediaTagger
import com.music.bitchord.playback.AudioCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.max

data class BotInfo(
    val id: Long,
    val firstName: String,
    val username: String,
)

data class ChatDetectionResult(
    val chatId: String,
    val userDisplayName: String,
)

enum class TelegramTransferPhase {
    RESOLVING,
    DOWNLOADING,
    TAGGING,
    UPLOADING,
    COMPLETED,
    FAILED,
}

data class TelegramTransferState(
    val id: String,
    val isAlbum: Boolean,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val currentTrack: Int,
    val totalTracks: Int,
    val currentTrackTitle: String,
    val phase: TelegramTransferPhase,
    val phaseProgress: Float? = null,
    val bytesDone: Long = 0L,
    val totalBytes: Long = 0L,
    val deliveredCount: Int = 0,
    val statusText: String = "",
)

sealed class PollUpdatesResult {
    data class Success(val updates: JSONArray) : PollUpdatesResult()
    data object ConflictWebhook : PollUpdatesResult()
    data class ConflictOtherPoller(val description: String) : PollUpdatesResult()
    data class RateLimited(val retryAfterSeconds: Long) : PollUpdatesResult()
    data class Unauthorized(val description: String) : PollUpdatesResult()
    data class NetworkError(val description: String, val isTimeout: Boolean = false) : PollUpdatesResult()
}

object TelegramBotService {
    private const val TAG = "TelegramBotService"
    private const val API_BASE = "https://api.telegram.org/bot"
    private const val MAX_TELEGRAM_UPLOAD_BYTES = 49_000_000L
    private const val TELEGRAM_THUMB_MAX_PX = 320
    private const val TELEGRAM_THUMB_MAX_BYTES = 180_000
    private const val EMBED_COVER_MAX_PX = 800
    private const val EMBED_COVER_MAX_BYTES = 350_000
    private const val IO_CHUNK_BYTES = 262_144L
    private const val FLUSH_INTERVAL_BYTES = 1_048_576L
    private const val PIPELINE_LOOKAHEAD = 4
    private const val FAST_SINGLE_PARALLELISM = 6
    private const val FAST_ALBUM_PARALLELISM = 4
    private const val FAST_MAX_KBPS = 160
    private const val COVER_WAIT_TIMEOUT_MS = 1_800L
    private const val TRANSCODE_TIMEOUT_MS = 22_000L
    private val TELEGRAM_PLAYABLE_EXTENSIONS = setOf("m4a", "mp3", "ogg", "flac")

    private val transferScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeTransferJob: Job? = null

    private val _transferState = MutableStateFlow<TelegramTransferState?>(null)
    val transferState: StateFlow<TelegramTransferState?> = _transferState.asStateFlow()

    /**
     * Dedicated HTTP client for Telegram Bot API traffic: uses HTTP/1.1 to avoid
     * HTTP/2 64KB flow-control stalls during large multipart audio uploads, plus
     * higher per-host concurrency for pipelined collection transfers.
     */
    internal val telegramClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 12 })
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .build()
    }

    /**
     * Dedicated long-polling HTTP client with bounded callTimeout so idle/Doze NAT
     * socket drops never freeze the bot polling loop while leaving generous headroom
     * above Telegram's 20s server-side long-poll timeout.
     */
    internal val pollingClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(42, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .connectionPool(ConnectionPool(2, 60, TimeUnit.SECONDS))
            .build()
    }

    /**
     * Serializes every Telegram getUpdates call in this process (long-poll loop,
     * background worker poll window, and manual chat linking) to eliminate self-inflicted
     * HTTP 409 Conflict errors.
     */
    internal val pollMutex = Mutex()

    @Volatile
    private var activePollCall: Call? = null

    internal fun cancelActivePoll() {
        runCatching { activePollCall?.cancel() }
        activePollCall = null
    }

    internal fun evictPollingConnections() {
        runCatching { pollingClient.connectionPool.evictAll() }
    }

    private val artworkCacheLock = Any()
    private val artworkCache = object : LinkedHashMap<String, Pair<ByteArray?, ByteArray?>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<ByteArray?, ByteArray?>>?): Boolean =
            size > 32
    }

    private val recentSongsLock = Any()
    private val recentSongs = object : LinkedHashMap<String, Song>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Song>?): Boolean =
            size > 64
    }

    internal fun rememberSong(song: Song) {
        if (song.videoId.isBlank()) return
        synchronized(recentSongsLock) {
            recentSongs[song.videoId] = song
        }
    }

    internal fun getCachedSong(videoId: String): Song? {
        if (videoId.isBlank()) return null
        return synchronized(recentSongsLock) {
            recentSongs[videoId]
        }
    }

    internal fun redactToken(message: String?, token: String): String {
        val raw = message ?: "Request failed"
        return if (token.isNotBlank()) raw.replace(token, "[REDACTED]") else raw
    }

    fun isTransferActive(): Boolean {
        val state = _transferState.value ?: return false
        return activeTransferJob?.isActive == true &&
            state.phase != TelegramTransferPhase.COMPLETED &&
            state.phase != TelegramTransferPhase.FAILED
    }

    fun cancelTransfer() {
        activeTransferJob?.cancel()
        activeTransferJob = null
        val cur = _transferState.value
        if (cur != null && cur.phase != TelegramTransferPhase.COMPLETED) {
            _transferState.value = cur.copy(
                phase = TelegramTransferPhase.FAILED,
                phaseProgress = null,
                statusText = "Cancelled",
            )
        }
    }

    fun dismissTransfer() {
        if (!isTransferActive()) {
            _transferState.value = null
        }
    }

    fun startSongDelivery(context: Context, song: Song, allowCardFallback: Boolean = true): Boolean {
        if (isTransferActive()) return false
        val appContext = context.applicationContext
        activeTransferJob = transferScope.launch {
            sendSong(appContext, song, allowCardFallback = allowCardFallback)
        }
        return true
    }

    fun startAlbumDelivery(
        context: Context,
        albumTitle: String,
        artist: String,
        coverUrl: String?,
        year: String?,
        songs: List<Song>,
        isPlaylist: Boolean = false,
    ): Boolean {
        if (isTransferActive() || songs.isEmpty()) return false
        val appContext = context.applicationContext
        activeTransferJob = transferScope.launch {
            sendAlbum(
                context = appContext,
                albumTitle = albumTitle,
                artist = artist,
                coverUrl = coverUrl,
                year = year,
                songs = songs,
                isPlaylist = isPlaylist,
            )
        }
        return true
    }

    suspend fun getWebhookInfo(): Result<String> = withContext(Dispatchers.IO) {
        val cleanToken = TelegramBotStore.effectiveBotToken()
        if (cleanToken.isBlank()) return@withContext Result.failure(IllegalStateException("No bot token"))
        try {
            val request = Request.Builder().url("$API_BASE$cleanToken/getWebhookInfo").get().build()
            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                val url = json?.optJSONObject("result")?.optString("url", "").orEmpty()
                Result.success(url)
            }
        } catch (e: Exception) {
            Result.failure(Exception(redactToken(e.message, cleanToken)))
        }
    }

    suspend fun deleteWebhook(dropPendingUpdates: Boolean = false): Result<String> = withContext(Dispatchers.IO) {
        val cleanToken = TelegramBotStore.effectiveBotToken()
        if (cleanToken.isBlank()) return@withContext Result.failure(IllegalStateException("No bot token"))
        try {
            val payload = JSONObject().apply {
                put("drop_pending_updates", dropPendingUpdates)
            }
            val request = Request.Builder()
                .url("$API_BASE$cleanToken/deleteWebhook")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .build()
            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                val desc = json?.optString("description") ?: "Webhook deleted"
                if (response.isSuccessful && json?.optBoolean("ok") == true) {
                    Log.i(TAG, "deleteWebhook succeeded: $desc")
                    Result.success(desc)
                } else {
                    Result.failure(Exception(desc))
                }
            }
        } catch (e: Exception) {
            val safe = redactToken(e.message, cleanToken)
            Log.w(TAG, "deleteWebhook error: $safe")
            Result.failure(Exception(safe))
        }
    }

    suspend fun fetchMainBotInfo(): Result<BotInfo> = withContext(Dispatchers.IO) {
        val cleanToken = TelegramBotStore.effectiveBotToken()
        if (cleanToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Main Telegram Bot token is not configured in app secrets yet.")
            )
        }

        // Only clear webhook if one is actually active, avoiding disruptive API calls on healthy polling bots
        runCatching {
            val webhookUrl = getWebhookInfo().getOrNull().orEmpty()
            if (webhookUrl.isNotBlank()) {
                Log.i(TAG, "Clearing active webhook before polling: $webhookUrl")
                deleteWebhook(dropPendingUpdates = false)
            }
        }

        val url = "$API_BASE$cleanToken/getMe"
        try {
            val request = Request.Builder().url(url).get().build()
            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val desc = runCatching { JSONObject(body).optString("description") }.getOrNull()
                    return@withContext Result.failure(
                        Exception(desc?.takeIf { it.isNotBlank() } ?: "HTTP ${response.code}: Could not reach Telegram bot")
                    )
                }

                val json = JSONObject(body)
                if (!json.optBoolean("ok")) {
                    val desc = json.optString("description", "Failed to verify Telegram bot")
                    return@withContext Result.failure(Exception(desc))
                }

                val result = json.getJSONObject("result")
                val info = BotInfo(
                    id = result.optLong("id"),
                    firstName = result.optString("first_name", "Pusic Bot"),
                    username = result.optString("username", ""),
                )
                TelegramBotStore.setBotInfo(info.username, info.firstName)
                Result.success(info)
            }
        } catch (e: Exception) {
            val safeMsg = redactToken(e.message, cleanToken)
            Log.e(TAG, "fetchMainBotInfo failed: $safeMsg")
            Result.failure(Exception(safeMsg))
        }
    }

    suspend fun detectChatIdForCurrentUser(expectedLinkCode: String): Result<ChatDetectionResult> = withContext(Dispatchers.IO) {
        val cleanToken = TelegramBotStore.effectiveBotToken()
        if (cleanToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Main Telegram Bot token is not configured in app secrets yet.")
            )
        }

        val code = expectedLinkCode.trim()
        if (code.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Verification code missing. Please try again."))
        }

        val encodedAllowed = Uri.encode("[\"message\",\"callback_query\"]")
        val url = "$API_BASE$cleanToken/getUpdates?limit=100&offset=-100&timeout=0&allowed_updates=$encodedAllowed"
        try {
            // Cancel any waiting long-poll so we can acquire pollMutex quickly without causing HTTP 409
            cancelActivePoll()
            var body = ""
            var responseCode = 0
            pollMutex.withLock {
                val request = Request.Builder().url(url).get().build()
                pollingClient.newCall(request).execute().use { response ->
                    responseCode = response.code
                    body = response.body?.string().orEmpty()
                }

                // Self-healing: if a webhook is active on the bot token, clear it and retry once.
                if (responseCode == 409 && (body.contains("deleteWebhook", ignoreCase = true) || body.contains("webhook is active", ignoreCase = true))) {
                    Log.w(TAG, "Webhook conflict detected on bot token. Auto-deleting webhook...")
                    deleteWebhook(dropPendingUpdates = false)
                    delay(350L)
                    pollingClient.newCall(request).execute().use { retryResp ->
                        responseCode = retryResp.code
                        body = retryResp.body?.string().orEmpty()
                    }
                } else if (responseCode == 409) {
                    // Brief yield for another poller finishing its previous request
                    delay(500L)
                    pollingClient.newCall(request).execute().use { retryResp ->
                        responseCode = retryResp.code
                        body = retryResp.body?.string().orEmpty()
                    }
                }
            }

            if (responseCode !in 200..299) {
                val desc = runCatching { JSONObject(body).optString("description") }.getOrNull()
                val safeDesc = desc?.takeIf { it.isNotBlank() } ?: "HTTP $responseCode: Could not check Telegram messages"
                return@withContext Result.failure(Exception(safeDesc))
            }

            val json = JSONObject(body)
            if (!json.optBoolean("ok")) {
                return@withContext Result.failure(Exception(json.optString("description", "Telegram API error")))
            }

            val updates = json.optJSONArray("result")
            if (updates == null || updates.length() == 0) {
                return@withContext Result.failure(
                    Exception("No verification message received yet. Tap 'Open Bot in Telegram', tap START, then tap 'Verify & Link My Chat'.")
                )
            }

            var candidateChat: Pair<String, String>? = null
            var candidateUpdateId = 0L
            for (i in updates.length() - 1 downTo 0) {
                val update = updates.getJSONObject(i)
                val uid = update.optLong("update_id", 0L)
                val message = update.optJSONObject("message")
                    ?: update.optJSONObject("edited_message")
                if (message != null) {
                    val text = message.optString("text", "")
                    val chat = message.optJSONObject("chat") ?: continue
                    val chatType = chat.optString("type", "")
                    val chatId = chat.optLong("id").toString()
                    val firstName = chat.optString("first_name", "")
                    val username = chat.optString("username", "")
                    val title = chat.optString("title", "")
                    val displayName = when {
                        firstName.isNotBlank() -> firstName
                        username.isNotBlank() -> "@$username"
                        title.isNotBlank() -> title
                        else -> "User ($chatId)"
                    }

                    if (text.contains(code, ignoreCase = true)) {
                        if (uid > 0L) TelegramBotStore.setUpdateOffset(uid + 1L)
                        runCatching {
                            sendTextMessage(
                                token = cleanToken,
                                chatId = chatId,
                                text = "✅ <b>Linked to Pusic!</b>\nUse <b>Send to Telegram</b> on any song, album, or playlist — or type /menu to access your full Pusic account &amp; music hub here.",
                            )
                        }
                        return@withContext Result.success(ChatDetectionResult(chatId, displayName))
                    }

                    // Only consider fallback /start messages that do NOT carry another user's link_ code
                    val hasOtherLinkCode = text.contains("link_", ignoreCase = true) && !text.contains(code, ignoreCase = true)
                    if (candidateChat == null && !hasOtherLinkCode &&
                        (text.startsWith("/start") || text.startsWith("/menu")) &&
                        (chatType == "private" || chatType.isEmpty())
                    ) {
                        candidateChat = chatId to displayName
                        candidateUpdateId = uid
                    }
                }
            }

            if (candidateChat != null) {
                val (cId, dName) = candidateChat
                if (candidateUpdateId > 0L) TelegramBotStore.setUpdateOffset(candidateUpdateId + 1L)
                TelegramBotStore.setChatId(cId)
                runCatching {
                    sendTextMessage(
                        token = cleanToken,
                        chatId = cId,
                        text = "✅ <b>Linked to Pusic!</b>\nUse <b>Send to Telegram</b> on any song, album, or playlist — or type /menu to access your full Pusic account &amp; music hub here.",
                    )
                }
                return@withContext Result.success(ChatDetectionResult(cId, dName))
            }

            Result.failure(
                Exception("Verification message ($code) not found yet. Open the bot in Telegram using the button above and tap START, or paste your Chat ID manually below.")
            )
        } catch (e: Exception) {
            val safeMsg = redactToken(e.message, cleanToken)
            Log.e(TAG, "detectChatIdForCurrentUser error: $safeMsg")
            Result.failure(Exception(safeMsg))
        }
    }

    private fun parseDurationSeconds(durationText: String?): Int? {
        if (durationText.isNullOrBlank()) return null
        val parts = durationText.trim().split(":").mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    private fun resolveBestArtworkCandidates(rawUrl: String, thumbOnly: Boolean = false): List<String> {
        val list = mutableListOf<String>()
        if (rawUrl.contains("googleusercontent.com") || rawUrl.contains("ggpht.com")) {
            if (thumbOnly) {
                list.add(rawUrl.replace(Regex("=w\\d+-h\\d+.*"), "=w320-h320-l80-rj"))
                list.add(rawUrl.replace(Regex("=s\\d+.*"), "=w320-h320-l80-rj"))
            } else {
                // Sized artwork (~60-120KB) instead of uncompressed =s0 (5-15MB) keeps cover fetches sub-200ms
                list.add(rawUrl.replace(Regex("=w\\d+-h\\d+.*"), "=w800-h800-l90-rj"))
                list.add(rawUrl.replace(Regex("=s\\d+.*"), "=w800-h800-l90-rj"))
                list.add(rawUrl.replace(Regex("=w\\d+-h\\d+.*"), "=s800"))
            }
        } else if (rawUrl.contains("ytimg.com") || rawUrl.contains("youtube.com")) {
            val renditions = if (thumbOnly) {
                listOf("mqdefault", "hqdefault", "sddefault")
            } else {
                listOf("sddefault", "hqdefault", "hq720", "maxresdefault")
            }
            renditions.forEach { r ->
                list.add(rawUrl.replace(Regex("/(default|mqdefault|hqdefault|sddefault|hq720|maxresdefault)\\.([a-zA-Z0-9]+)"), "/$r.$2"))
            }
        }
        val std = rawUrl.artworkAt(if (thumbOnly) TELEGRAM_THUMB_MAX_PX else EMBED_COVER_MAX_PX) ?: rawUrl
        if (!list.contains(std)) list.add(std)
        if (!list.contains(rawUrl)) list.add(rawUrl)
        return list.distinct()
    }

    internal fun fetchCoverArtworkBytes(rawUrl: String?, thumbOnly: Boolean = false): Pair<ByteArray?, ByteArray?> {
        if (rawUrl.isNullOrBlank()) return null to null
        val cacheKey = if (thumbOnly) "$rawUrl#thumb" else rawUrl
        synchronized(artworkCacheLock) {
            artworkCache[cacheKey]?.let { return it }
            if (thumbOnly) {
                artworkCache[rawUrl]?.let { return it }
            }
        }

        val candidates = resolveBestArtworkCandidates(rawUrl, thumbOnly = thumbOnly)
        var rawBytes: ByteArray? = null
        for (candidateUrl in candidates) {
            rawBytes = runCatching {
                val req = Request.Builder().url(candidateUrl).build()
                Http.transportClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.bytes() else null
                }
            }.getOrNull()?.takeIf { it.isNotEmpty() }
            if (rawBytes != null) break
        }

        if (rawBytes == null) return null to null

        val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: return rawBytes to rawBytes

        val fullLongest = max(bitmap.width, bitmap.height)

        // Telegram sendAudio thumbnail (strictly <= 320px & <= 180KB JPEG; compact ~25-45KB in fast mode)
        val thumbBitmap = if (fullLongest > TELEGRAM_THUMB_MAX_PX) {
            val s = TELEGRAM_THUMB_MAX_PX.toFloat() / fullLongest
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * s).toInt().coerceAtLeast(1),
                (bitmap.height * s).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bitmap
        }
        var quality = if (thumbOnly) 76 else 88
        var thumbBytes: ByteArray
        do {
            thumbBytes = ByteArrayOutputStream().use { out ->
                thumbBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.toByteArray()
            }
            quality -= 10
        } while (thumbBytes.size > TELEGRAM_THUMB_MAX_BYTES && quality >= 40)

        val embeddedBytes = if (thumbOnly) {
            null
        } else if (fullLongest <= EMBED_COVER_MAX_PX && rawBytes.size <= EMBED_COVER_MAX_BYTES) {
            rawBytes
        } else {
            val embeddedBitmap = if (fullLongest > EMBED_COVER_MAX_PX) {
                val s = EMBED_COVER_MAX_PX.toFloat() / fullLongest
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * s).toInt().coerceAtLeast(1),
                    (bitmap.height * s).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                bitmap
            }
            ByteArrayOutputStream().use { out ->
                embeddedBitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                out.toByteArray()
            }
        }

        val result = embeddedBytes to thumbBytes
        synchronized(artworkCacheLock) {
            artworkCache[cacheKey] = result
        }
        return result
    }

    private fun htmlEscape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun buildSongCaption(song: Song): String {
        val cleanTitle = htmlEscape(song.title)
        val cleanArtist = htmlEscape(song.artist)
        val cleanAlbum = song.albumName?.takeIf { it.isNotBlank() }?.let(::htmlEscape)
        val durationStr = song.durationText?.takeIf { it.isNotBlank() }
        val streamUrl = "https://music.youtube.com/watch?v=${song.videoId}"

        return buildString {
            append("🎵 <b>$cleanTitle</b>\n")
            append("👤 <b>Artist:</b> $cleanArtist\n")
            if (!cleanAlbum.isNullOrBlank()) {
                append("💿 <b>Album:</b> $cleanAlbum\n")
            }
            if (!durationStr.isNullOrBlank()) {
                append("⏱ <b>Duration:</b> $durationStr\n")
            }
            append("🔗 <a href=\"$streamUrl\">Listen in YouTube Music</a>\n\n")
            append("⚡ <i>Pusic Music Downloader</i>")
        }
    }

    private fun sendChatAction(token: String, chatId: String, action: String) {
        runCatching {
            val payload = JSONObject().apply {
                put("chat_id", chatId)
                put("action", action)
            }
            val request = Request.Builder()
                .url("$API_BASE$token/sendChatAction")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .build()
            telegramClient.newCall(request).execute().close()
        }
    }

    private fun mimeTypeForExtension(ext: String): String = when (ext.lowercase()) {
        "m4a", "mp4" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "ogg", "opus" -> "audio/ogg"
        "webm" -> "audio/webm"
        "wav" -> "audio/x-wav"
        "aac" -> "audio/aac"
        else -> "audio/mp4"
    }

    private fun sniffAudioMagic(head: ByteArray): Pair<String, String>? {
        if (head.size < 4) return null
        fun at(offset: Int, ascii: String): Boolean =
            head.size >= offset + ascii.length &&
                ascii.indices.all { head[offset + it] == ascii[it].code.toByte() }
        return when {
            at(0, "fLaC") -> "flac" to "audio/flac"
            head.size >= 8 && at(4, "ftyp") -> "m4a" to "audio/mp4"
            at(0, "OggS") -> "ogg" to "audio/ogg"
            head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
                head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte() -> "webm" to "audio/webm"
            head.size >= 12 && at(0, "RIFF") && at(8, "WAVE") -> "wav" to "audio/x-wav"
            at(0, "ID3") -> "mp3" to "audio/mpeg"
            head[0] == 0xFF.toByte() -> {
                val second = head[1].toInt() and 0xFF
                when {
                    second and 0xF6 == 0xF0 -> "aac" to "audio/aac"
                    second and 0xE0 == 0xE0 && second and 0x06 != 0 -> "mp3" to "audio/mpeg"
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun detectAudioFormat(context: Context, uri: Uri?, file: File?): Pair<String, String>? {
        if (file != null && file.isFile && file.length() > 0L) {
            val head = ByteArray(16)
            val read = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(0)
            if (read > 0) {
                sniffAudioMagic(head.copyOf(read))?.let { return it }
            }
            val ext = file.extension.lowercase().takeIf { it.isNotBlank() }
            if (ext != null) return ext to mimeTypeForExtension(ext)
        }
        if (uri != null) {
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val f = File(uri.path!!)
                if (f.isFile && f.length() > 0L) {
                    return detectAudioFormat(context, null, f)
                }
            }
            val head = ByteArray(16)
            val read = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: 0
            }.getOrDefault(0)
            if (read > 0) {
                sniffAudioMagic(head.copyOf(read))?.let { return it }
            }
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            if (mime.isNotBlank()) {
                val ext = when {
                    "flac" in mime -> "flac"
                    "mp4" in mime || "m4a" in mime -> "m4a"
                    "webm" in mime -> "webm"
                    "ogg" in mime || "opus" in mime -> "ogg"
                    "mpeg" in mime || "mp3" in mime -> "mp3"
                    "wav" in mime -> "wav"
                    else -> null
                }
                if (ext != null) return ext to mimeTypeForExtension(ext)
            }
            val pathExt = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase()
                ?.takeIf { it.isNotBlank() && it.length <= 5 }
            if (pathExt != null) return pathExt to mimeTypeForExtension(pathExt)
        }
        return null
    }

    private suspend fun resolveStreamSmart(
        videoId: String,
        fastMode: Boolean,
        allowRecentCache: Boolean = true,
    ): StreamResolver.Stream {
        if (allowRecentCache) {
            StreamResolver.peekRecentM4aStream(videoId)?.let { return it }
        }
        val targetKbps = if (fastMode) FAST_MAX_KBPS else 256
        return try {
            StreamResolver.resolveForDownload(videoId, maxKbps = targetKbps, requireM4a = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            try {
                StreamResolver.resolveForDownload(videoId, maxKbps = targetKbps, requireM4a = false)
            } catch (e2: CancellationException) {
                throw e2
            } catch (_: Exception) {
                val directUrl = StreamResolver.resolve(videoId)
                val isWebm = directUrl.contains("mime=audio%2Fwebm", ignoreCase = true) ||
                    directUrl.contains("mime=audio/webm", ignoreCase = true)
                StreamResolver.Stream(directUrl, targetKbps, if (isWebm) "audio/webm" else "audio/mp4")
            }
        }
    }

    private suspend fun downloadTrackToTemp(
        context: Context,
        song: Song,
        cacheDir: File,
        filePrefix: String = "",
        fastMode: Boolean = true,
        parallelism: Int = FAST_SINGLE_PARALLELISM,
        onDownloadProgress: (written: Long, total: Long) -> Unit,
    ): Pair<File, String>? {
        val parsedSource = SourceRegistry.parseTrackKey(song.videoId)
        if (parsedSource != null) {
            val sourceStream = runCatching {
                SourceResolver.forDownloadOfRow(
                    configId = parsedSource.first,
                    trackId = parsedSource.second,
                    sourceQuality = song.sourceQuality,
                )
            }.getOrElse { if (it is CancellationException) throw it else null }
            if (sourceStream != null) {
                val probe = Downloader.probe(sourceStream.url, sourceStream.headers, sourceStream.format.codec)
                if (probe is Downloader.Probe.File) {
                    val srcExt = probe.container.extension
                    val outFile = File(cacheDir, "${song.videoId.replace(':', '_')}$filePrefix.$srcExt")
                    val res = TelegramFastDownloader.fetchDirectFast(
                        url = sourceStream.url,
                        headers = sourceStream.headers,
                        outFile = outFile,
                        onProgress = onDownloadProgress,
                    )
                    if (res is TelegramFastDownloader.Result.Success && outFile.exists() && outFile.length() > 0L) {
                        val detectedExt = detectAudioFormat(context, null, outFile)?.first ?: srcExt
                        if (detectedExt == srcExt) return outFile to srcExt
                        val renamed = File(cacheDir, "${song.videoId.replace(':', '_')}$filePrefix.$detectedExt")
                        if (outFile.renameTo(renamed)) return renamed to detectedExt
                        return outFile to detectedExt
                    }
                    runCatching { outFile.delete() }
                }
            }
            // Fallback: cross-match by title & artist on active sources / YouTube
            val target = TrackMatcher.targetOf(song)
            val fallbackStream = runCatching {
                SourceResolver.forDownload(
                    target = target,
                    keep = { cand ->
                        val p = Downloader.probe(cand.url, cand.headers, cand.format.codec)
                        if (p is Downloader.Probe.File && (p.totalBytes == null || p.totalBytes <= MAX_TELEGRAM_UPLOAD_BYTES)) cand else null
                    },
                )
            }.getOrElse { if (it is CancellationException) throw it else null }
            if (fallbackStream != null) {
                val p = Downloader.probe(fallbackStream.url, fallbackStream.headers, fallbackStream.format.codec)
                if (p is Downloader.Probe.File) {
                    val srcExt = p.container.extension
                    val outFile = File(cacheDir, "${song.videoId.replace(':', '_')}$filePrefix.$srcExt")
                    val res = TelegramFastDownloader.fetchDirectFast(
                        url = fallbackStream.url,
                        headers = fallbackStream.headers,
                        outFile = outFile,
                        onProgress = onDownloadProgress,
                    )
                    if (res is TelegramFastDownloader.Result.Success && outFile.exists() && outFile.length() > 0L) {
                        return outFile to (detectAudioFormat(context, null, outFile)?.first ?: srcExt)
                    }
                    runCatching { outFile.delete() }
                }
            }
            return null
        }

        // YouTube track: reuse recent M4A when available, cap Fast Mode to 160kbps (itag 140),
        // and fetch disjoint 512KB–1MB ranges concurrently via FileChannel positional writes.
        repeat(2) { attempt ->
            coroutineContext.ensureActive()
            val resolvedStream = runCatching {
                resolveStreamSmart(
                    videoId = song.videoId,
                    fastMode = fastMode,
                    allowRecentCache = attempt == 0,
                )
            }.getOrElse { if (it is CancellationException) throw it else null }
                ?: return null
            val ext = resolvedStream.downloadExtension.ifBlank { "m4a" }
            val tempFile = File(cacheDir, "${song.videoId}$filePrefix.$ext")
            val headers = StreamResolver.mediaHeadersFor(resolvedStream.url)

            val result = TelegramFastDownloader.fetchParallel(
                url = resolvedStream.url,
                outFile = tempFile,
                headers = headers,
                parallelism = if (fastMode) parallelism else 2,
                onProgress = onDownloadProgress,
            )

            if (result is TelegramFastDownloader.Result.Success && tempFile.exists() && tempFile.length() > 0L) {
                val detectedExt = detectAudioFormat(context, null, tempFile)?.first ?: ext
                if (detectedExt == ext) return tempFile to ext
                val corrected = File(cacheDir, "${song.videoId}$filePrefix.$detectedExt")
                return if (tempFile.renameTo(corrected)) corrected to detectedExt else tempFile to detectedExt
            }

            runCatching { tempFile.delete() }
            if (result is TelegramFastDownloader.Result.Refused) {
                StreamResolver.onPlaybackRefused(resolvedStream.url, result.httpCode)
            } else {
                val isGoogleVideo = resolvedStream.url.toHttpUrlOrNull()?.host?.endsWith("googlevideo.com") == true
                if (isGoogleVideo && attempt == 0) {
                    StreamResolver.onPlaybackRefused(resolvedStream.url, 403)
                }
            }
        }
        return null
    }

    private suspend fun copyPlayableFromAudioCache(
        context: Context,
        song: Song,
        cacheDir: File,
        filePrefix: String,
        allowWebm: Boolean,
        onProgress: (written: Long, total: Long) -> Unit,
    ): Pair<File, String>? {
        val cachedCopy = runCatching { AudioCache.completeCopyOf(song.videoId) }.getOrNull() ?: return null
        val ext = cachedCopy.extension.lowercase().ifBlank { "m4a" }
        if (!allowWebm && ext !in TELEGRAM_PLAYABLE_EXTENSIONS) return null
        if (cachedCopy.length > MAX_TELEGRAM_UPLOAD_BYTES) return null
        val safeId = song.videoId.replace(':', '_')
        val candidate = File(cacheDir, "$safeId${filePrefix}_cache.$ext")
        val ok = runCatching {
            candidate.outputStream().use { sink ->
                AudioCache.copyOut(cachedCopy, sink, onProgress)
            }
            candidate.exists() && candidate.length() > 0L
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            false
        }
        if (ok) {
            val detectedExt = detectAudioFormat(context, null, candidate)?.first ?: ext
            if (!allowWebm && detectedExt !in TELEGRAM_PLAYABLE_EXTENSIONS) {
                runCatching { candidate.delete() }
                return null
            }
            if (detectedExt == ext) return candidate to ext
            val corrected = File(cacheDir, "$safeId${filePrefix}_cache.$detectedExt")
            return if (candidate.renameTo(corrected)) corrected to detectedExt else candidate to detectedExt
        }
        runCatching { candidate.delete() }
        return null
    }

    /**
     * Delivers a single [song] quickly using:
     * 1) Instant Telegram `file_id` reuse (0 download, 0 upload)
     * 2) Local Downloads / ExoPlayer `AudioCache` reuse (0 network download)
     * 3) Parallel cover art fetching + fast range download + 64KB streaming upload.
     */
    suspend fun sendSong(
        context: Context,
        song: Song,
        allowCardFallback: Boolean = true,
        onStatus: (String) -> Unit = {},
    ): Result<String> = withContext(Dispatchers.IO) {
        val token = TelegramBotStore.effectiveBotToken()
        val chatId = TelegramBotStore.chatId.value.trim()
        val transferId = "song:${song.videoId}:${System.currentTimeMillis()}"

        if (token.isBlank()) {
            val msg = "Main Telegram Bot is not configured in app secrets yet."
            _transferState.value = TelegramTransferState(
                id = transferId, isAlbum = false, title = song.title, artist = song.artist,
                coverUrl = song.thumbnailUrl, currentTrack = 1, totalTracks = 1,
                currentTrackTitle = song.title, phase = TelegramTransferPhase.FAILED, statusText = msg,
            )
            return@withContext Result.failure(IllegalStateException(msg))
        }
        if (chatId.isBlank()) {
            val msg = "Your Telegram chat is not linked yet. Open Settings -> Telegram Bot to link your chat."
            _transferState.value = TelegramTransferState(
                id = transferId, isAlbum = false, title = song.title, artist = song.artist,
                coverUrl = song.thumbnailUrl, currentTrack = 1, totalTracks = 1,
                currentTrackTitle = song.title, phase = TelegramTransferPhase.FAILED, statusText = msg,
            )
            return@withContext Result.failure(IllegalStateException(msg))
        }

        fun updateState(
            phase: TelegramTransferPhase,
            status: String,
            progress: Float? = null,
            bytesDone: Long = 0L,
            totalBytes: Long = 0L,
            delivered: Int = 0,
        ) {
            onStatus(status)
            _transferState.value = TelegramTransferState(
                id = transferId,
                isAlbum = false,
                title = song.title,
                artist = song.artist,
                coverUrl = song.thumbnailUrl,
                currentTrack = 1,
                totalTracks = 1,
                currentTrackTitle = song.title,
                phase = phase,
                phaseProgress = progress,
                bytesDone = bytesDone,
                totalBytes = totalBytes,
                deliveredCount = delivered,
                statusText = status,
            )
        }

        rememberSong(song)
        val caption = buildSongCaption(song)
        val fastMode = TelegramBotStore.fastDelivery.value

        if (TelegramBotStore.sendAudio.value) {
            updateState(TelegramTransferPhase.RESOLVING, "Checking instant cache & sources…")

            // Tier 1: Instant Telegram file_id delivery (<300ms, zero bandwidth)
            if (fastMode) {
                TelegramBotStore.getCachedFileId(token, song.videoId)?.let { cachedFileId ->
                    updateState(TelegramTransferPhase.UPLOADING, "Instant delivery from Telegram cloud…", 0.7f)
                    val fastResult = sendAudioByFileId(
                        token = token,
                        chatId = chatId,
                        fileId = cachedFileId,
                        song = song,
                        caption = caption,
                    )
                    if (fastResult.isSuccess) {
                        TelegramBotStore.setLastStatus("Instant-delivered '${song.title}'")
                        updateState(TelegramTransferPhase.COMPLETED, "Delivered instantly to Telegram!", 1f, delivered = 1)
                        return@withContext fastResult
                    } else {
                        TelegramBotStore.removeCachedFileId(token, song.videoId)
                    }
                }
            }

            // Start cover artwork fetch and chat action in parallel so they overlap download/cache work
            coroutineScope {
                launch { sendChatAction(token, chatId, "upload_document") }
                val coverDeferred = async(Dispatchers.IO) {
                    fetchCoverArtworkBytes(song.thumbnailUrl, thumbOnly = fastMode)
                }

                // Tier 2: Already downloaded in Downloads / local storage (only if Telegram-playable & <= 49 MB)
                val savedUri = runCatching { Downloads.savedUri(context, song.videoId) }.getOrNull()
                    ?: song.localUri?.let(Uri::parse)

                if (savedUri != null) {
                    val savedFormat = detectAudioFormat(context, savedUri, null)
                    val savedSize = queryContentSize(context, savedUri)
                    val canUploadSaved = savedFormat != null &&
                        savedFormat.first in TELEGRAM_PLAYABLE_EXTENSIONS &&
                        (savedSize == null || savedSize <= MAX_TELEGRAM_UPLOAD_BYTES)
                    if (canUploadSaved) {
                        val (_, thumbBytes) = withTimeoutOrNull(COVER_WAIT_TIMEOUT_MS) { coverDeferred.await() }
                            ?: (null to null)
                        updateState(TelegramTransferPhase.UPLOADING, "Uploading from device…", 0f)
                        val audioSendResult = sendAudioWithThumb(
                            context = context,
                            token = token,
                            chatId = chatId,
                            uri = savedUri,
                            file = null,
                            song = song,
                            caption = caption,
                            thumbBytes = thumbBytes,
                            onUploadProgress = { written, total ->
                                if (total > 0) {
                                    val pct = ((written * 100) / total).toInt().coerceIn(0, 100)
                                    updateState(
                                        TelegramTransferPhase.UPLOADING,
                                        "Uploading audio ($pct%)…",
                                        (written.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                        written,
                                        total,
                                    )
                                }
                            },
                        )
                        if (audioSendResult.isSuccess) {
                            TelegramBotStore.setLastStatus("Delivered audio for '${song.title}'")
                            updateState(TelegramTransferPhase.COMPLETED, "Sent audio to Telegram!", 1f, delivered = 1)
                            return@coroutineScope audioSendResult
                        } else {
                            val err = audioSendResult.exceptionOrNull()
                            if (err is CancellationException) throw err
                            Log.w(TAG, "Audio upload from URI failed: ${redactToken(err?.message, token)}")
                        }
                    }
                }

                // Tier 3: Playable AudioCache hit -> fast M4A range download -> cached WebM transcode fallback
                var tempFile: File? = null
                var transcodedFile: File? = null
                try {
                    coroutineContext.ensureActive()
                    val cacheDir = File(context.cacheDir, "telegram_audio").apply { mkdirs() }
                    var ext = "m4a"

                    if (fastMode) {
                        val cachedPlayable = copyPlayableFromAudioCache(
                            context = context,
                            song = song,
                            cacheDir = cacheDir,
                            filePrefix = "",
                            allowWebm = false,
                        ) { written, total ->
                            if (total > 0) {
                                val pct = (written * 100 / total).toInt().coerceIn(0, 100)
                                updateState(
                                    TelegramTransferPhase.DOWNLOADING,
                                    "Reading cached audio ($pct%)…",
                                    (written.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                    written,
                                    total,
                                )
                            }
                        }
                        if (cachedPlayable != null) {
                            tempFile = cachedPlayable.first
                            ext = cachedPlayable.second
                        }
                    }

                    if (tempFile == null) {
                        updateState(TelegramTransferPhase.RESOLVING, "Resolving high-speed audio stream…")
                        val downloaded = downloadTrackToTemp(
                            context = context,
                            song = song,
                            cacheDir = cacheDir,
                            fastMode = fastMode,
                            parallelism = FAST_SINGLE_PARALLELISM,
                            onDownloadProgress = { written, total ->
                                val percent = (written * 100 / total).toInt().coerceIn(0, 100)
                                updateState(
                                    TelegramTransferPhase.DOWNLOADING,
                                    "Downloading audio ($percent%)…",
                                    (written.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                    written,
                                    total,
                                )
                            },
                        )
                        if (downloaded != null) {
                            tempFile = downloaded.first
                            ext = downloaded.second
                        }
                    }

                    if (tempFile == null && fastMode) {
                        val cachedWebm = copyPlayableFromAudioCache(
                            context = context,
                            song = song,
                            cacheDir = cacheDir,
                            filePrefix = "",
                            allowWebm = true,
                        ) { written, total ->
                            if (total > 0) {
                                val pct = (written * 100 / total).toInt().coerceIn(0, 100)
                                updateState(
                                    TelegramTransferPhase.DOWNLOADING,
                                    "Reading cached audio ($pct%)…",
                                    (written.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                    written,
                                    total,
                                )
                            }
                        }
                        if (cachedWebm != null) {
                            tempFile = cachedWebm.first
                            ext = cachedWebm.second
                        }
                    }

                    val readyFile = tempFile
                    val (fullCoverBytes, telegramThumbBytes) = withTimeoutOrNull(COVER_WAIT_TIMEOUT_MS) {
                        coverDeferred.await()
                    } ?: (null to null)

                    if (readyFile != null && readyFile.exists() && readyFile.length() > 0L) {
                        coroutineContext.ensureActive()
                        var fileToUpload = readyFile
                        var uploadExt = ext
                        if (uploadExt !in TELEGRAM_PLAYABLE_EXTENSIONS) {
                            val safeId = song.videoId.replace(':', '_')
                            val m4aCandidate = File(cacheDir, "${safeId}_transcoded.m4a")
                            transcodedFile = m4aCandidate
                            updateState(TelegramTransferPhase.TAGGING, "Converting audio to universal M4A…")
                            val ok = withTimeoutOrNull(TRANSCODE_TIMEOUT_MS) {
                                transcodeAudioToM4aWithMedia3(context, readyFile, m4aCandidate)
                            } == true
                            if (ok && m4aCandidate.exists() && m4aCandidate.length() > 0L) {
                                fileToUpload = m4aCandidate
                                uploadExt = "m4a"
                            }
                        }

                        if (uploadExt !in TELEGRAM_PLAYABLE_EXTENSIONS) {
                            Log.w(TAG, "Skipping Telegram audio upload for unsupported container: $uploadExt")
                        } else {
                            // In Fast Mode, skip whole-file in-memory tag rewrite + embedded cover bloat:
                            // Telegram sendAudio already receives title, performer, duration, and thumbnail natively.
                            if (!fastMode && MediaTagger.carriesTags(uploadExt)) {
                                updateState(TelegramTransferPhase.TAGGING, "Embedding track info & cover art…")
                                val art = fullCoverBytes?.let { MediaTagger.Artwork(it, "image/jpeg") }
                                runCatching {
                                    MediaTagger.embed(
                                        context = context,
                                        uri = Uri.fromFile(fileToUpload),
                                        track = song,
                                        extension = uploadExt,
                                        lyrics = null,
                                        artwork = art,
                                    )
                                }
                            }

                            if (fileToUpload.length() > MAX_TELEGRAM_UPLOAD_BYTES) {
                                updateState(TelegramTransferPhase.UPLOADING, "Audio exceeds 50 MB limit, sending track card…")
                            } else {
                                updateState(TelegramTransferPhase.UPLOADING, "Uploading audio to Telegram (0%)…", 0f)
                                launch { sendChatAction(token, chatId, "upload_document") }
                                val uploadResult = sendAudioWithThumb(
                                    context = context,
                                    token = token,
                                    chatId = chatId,
                                    uri = null,
                                    file = fileToUpload,
                                    song = song,
                                    caption = caption,
                                    thumbBytes = telegramThumbBytes,
                                    onUploadProgress = { written, total ->
                                        if (total > 0) {
                                            val pct = ((written * 100) / total).toInt().coerceIn(0, 100)
                                            updateState(
                                                TelegramTransferPhase.UPLOADING,
                                                "Uploading to Telegram ($pct%)…",
                                                (written.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                                written,
                                                total,
                                            )
                                        }
                                    },
                                )

                                if (uploadResult.isSuccess) {
                                    TelegramBotStore.setLastStatus("Delivered audio for '${song.title}'")
                                    updateState(TelegramTransferPhase.COMPLETED, "Delivered audio to Telegram!", 1f, delivered = 1)
                                    return@coroutineScope uploadResult
                                } else {
                                    val err = uploadResult.exceptionOrNull()
                                    if (err is CancellationException) throw err
                                    Log.w(TAG, "Audio upload failed: ${redactToken(err?.message, token)}")
                                    updateState(TelegramTransferPhase.UPLOADING, "Audio upload failed, sending track card…")
                                }
                            }
                        }
                    }
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to download audio for Telegram: ${redactToken(e.message, token)}")
                    null
                } finally {
                    runCatching { tempFile?.delete() }
                    runCatching { transcodedFile?.delete() }
                }
            }?.let { return@withContext it }
        }

        if (!allowCardFallback) {
            val failMsg = "❌ Could not deliver audio for <b>${htmlEscape(song.title)}</b>.\nTap below to retry or play directly on your phone."
            val failMarkup = JSONObject().put(
                "inline_keyboard",
                JSONArray().put(
                    JSONArray()
                        .put(JSONObject().put("text", "🔄 Retry Audio").put("callback_data", "act:retry_song:${song.videoId}"))
                        .put(JSONObject().put("text", "▶️ Play on Phone").put("callback_data", "act:retry_play:${song.videoId}"))
                )
            )
            sendTextMessage(token, chatId, failMsg, replyMarkup = failMarkup)
            updateState(TelegramTransferPhase.FAILED, "Audio transfer failed")
            return@withContext Result.failure(Exception("Audio delivery failed"))
        }

        // Fallback card / message delivery
        updateState(TelegramTransferPhase.UPLOADING, "Sending track card to Telegram…")
        val thumb = song.thumbnailUrl
        if (!thumb.isNullOrBlank()) {
            val photoResult = sendPhotoCard(token, chatId, thumb, caption)
            if (photoResult.isSuccess) {
                TelegramBotStore.setLastStatus("Delivered card for '${song.title}'")
                updateState(TelegramTransferPhase.COMPLETED, "Track card sent to Telegram!", 1f, delivered = 1)
                return@withContext photoResult
            }
        }

        val textResult = sendTextMessage(token, chatId, caption)
        if (textResult.isSuccess) {
            TelegramBotStore.setLastStatus("Delivered message for '${song.title}'")
            updateState(TelegramTransferPhase.COMPLETED, "Track message sent to Telegram!", 1f, delivered = 1)
        } else {
            updateState(
                TelegramTransferPhase.FAILED,
                textResult.exceptionOrNull()?.message ?: "Failed to send to Telegram",
            )
        }
        textResult
    }

    private data class PreparedCollectionTrack(
        val index: Int,
        val song: Song,
        val trackAlbumTitle: String,
        val trackCaption: String,
        val trackThumbBytes: ByteArray?,
        val cachedFileId: String?,
        val savedUri: Uri?,
        val tempFile: File?,
    )

    /**
     * Downloads and delivers all songs of an album or playlist using a 2-track
     * lookahead pipeline: Track N+1/N+2 download & tag while Track N uploads.
     */
    suspend fun sendAlbum(
        context: Context,
        albumTitle: String,
        artist: String,
        coverUrl: String?,
        year: String?,
        songs: List<Song>,
        isPlaylist: Boolean = false,
        onProgress: (current: Int, total: Int, trackTitle: String, status: String) -> Unit = { _, _, _, _ -> },
    ): Result<Int> = withContext(Dispatchers.IO) {
        val token = TelegramBotStore.effectiveBotToken()
        val chatId = TelegramBotStore.chatId.value.trim()
        val transferId = "${if (isPlaylist) "playlist" else "album"}:$albumTitle:${System.currentTimeMillis()}"

        if (token.isBlank()) {
            val msg = "Main Telegram Bot is not configured in app secrets yet."
            _transferState.value = TelegramTransferState(
                id = transferId, isAlbum = true, title = albumTitle, artist = artist,
                coverUrl = coverUrl, currentTrack = 0, totalTracks = songs.size,
                currentTrackTitle = albumTitle, phase = TelegramTransferPhase.FAILED, statusText = msg,
            )
            return@withContext Result.failure(IllegalStateException(msg))
        }
        if (chatId.isBlank()) {
            val msg = "Your Telegram chat is not linked yet. Open Settings -> Telegram Bot to link your chat."
            _transferState.value = TelegramTransferState(
                id = transferId, isAlbum = true, title = albumTitle, artist = artist,
                coverUrl = coverUrl, currentTrack = 0, totalTracks = songs.size,
                currentTrackTitle = albumTitle, phase = TelegramTransferPhase.FAILED, statusText = msg,
            )
            return@withContext Result.failure(IllegalStateException(msg))
        }
        if (songs.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No songs found in this collection."))
        }

        fun updateAlbumState(
            currentTrack: Int,
            trackTitle: String,
            phase: TelegramTransferPhase,
            status: String,
            progress: Float? = null,
            bytesDone: Long = 0L,
            totalBytes: Long = 0L,
            deliveredCount: Int = 0,
        ) {
            onProgress(currentTrack, songs.size, trackTitle, status)
            _transferState.value = TelegramTransferState(
                id = transferId,
                isAlbum = true,
                title = albumTitle,
                artist = artist,
                coverUrl = coverUrl,
                currentTrack = currentTrack,
                totalTracks = songs.size,
                currentTrackTitle = trackTitle,
                phase = phase,
                phaseProgress = progress,
                bytesDone = bytesDone,
                totalBytes = totalBytes,
                deliveredCount = deliveredCount,
                statusText = status,
            )
        }

        val cleanAlbum = htmlEscape(albumTitle)
        val cleanArtist = htmlEscape(artist)
        val yearStr = year?.takeIf { it.isNotBlank() }
        val fastMode = TelegramBotStore.fastDelivery.value

        updateAlbumState(
            currentTrack = 0,
            trackTitle = albumTitle,
            phase = TelegramTransferPhase.UPLOADING,
            status = if (isPlaylist) "Sending playlist cover & tracklist…" else "Sending album cover & tracklist…",
        )

        val headerCaption = buildString {
            if (isPlaylist) {
                append("🎶 <b>PLAYLIST: $cleanAlbum</b>\n")
                if (cleanArtist.isNotBlank()) {
                    append("✨ <b>Curated by:</b> $cleanArtist\n")
                }
            } else {
                append("💿 <b>ALBUM: $cleanAlbum</b>\n")
                append("👤 <b>Artist:</b> $cleanArtist\n")
            }
            if (!yearStr.isNullOrBlank()) {
                append("📅 <b>Year:</b> $yearStr\n")
            }
            append("🎵 <b>Tracks:</b> ${songs.size}\n\n")
            append("📦 <i>Delivering high-speed audio files with cover art and track metadata…</i>\n")
            append("⚡ <i>Pusic Music Downloader</i>")
        }

        val cacheDir = File(context.cacheDir, "telegram_album_audio").apply { mkdirs() }
        var deliveredCount = 0

        coroutineScope {
            val albumCoverDeferred = async(Dispatchers.IO) {
                withTimeoutOrNull(COVER_WAIT_TIMEOUT_MS) {
                    fetchCoverArtworkBytes(coverUrl, thumbOnly = fastMode)
                } ?: (null to null)
            }

            fun launchPrepare(index: Int): Deferred<PreparedCollectionTrack> = async(Dispatchers.IO) {
                val rawSong = songs[index]
                val trackAlbumTitle = if (isPlaylist) {
                    rawSong.albumName?.takeIf { it.isNotBlank() } ?: albumTitle
                } else {
                    albumTitle
                }
                val trackArtist = rawSong.artist.takeIf { it.isNotBlank() } ?: artist
                val song = rawSong.copy(
                    albumName = trackAlbumTitle,
                    thumbnailUrl = rawSong.thumbnailUrl ?: coverUrl,
                )
                rememberSong(song)
                val trackNum = index + 1
                val trackNumStr = "$trackNum".padStart(2, '0')
                val cleanSongTitle = htmlEscape(song.title)
                val cleanTrackArtist = htmlEscape(trackArtist)
                val cleanTrackAlbum = htmlEscape(trackAlbumTitle)
                val durationStr = song.durationText?.takeIf { it.isNotBlank() }
                val trackStreamUrl = "https://music.youtube.com/watch?v=${song.videoId}"

                val trackCaption = buildString {
                    append("🎵 <b>$trackNumStr. $cleanSongTitle</b>\n")
                    if (isPlaylist) {
                        append("🎶 <b>Playlist:</b> $cleanAlbum\n")
                    }
                    append("💿 <b>Album:</b> $cleanTrackAlbum")
                    if (!yearStr.isNullOrBlank() && !isPlaylist) append(" ($yearStr)")
                    append("\n")
                    append("👤 <b>Artist:</b> $cleanTrackArtist\n")
                    if (!durationStr.isNullOrBlank()) {
                        append("⏱ <b>Duration:</b> $durationStr\n")
                    }
                    append("🔗 <a href=\"$trackStreamUrl\">Track Link</a>\n")
                    append("⚡ <i>Track $trackNum of ${songs.size} • Pusic</i>")
                }

                // Instant Tier 1: Telegram cached file_id
                val cachedFileId = if (fastMode) TelegramBotStore.getCachedFileId(token, song.videoId) else null
                if (cachedFileId != null) {
                    return@async PreparedCollectionTrack(
                        index = index,
                        song = song,
                        trackAlbumTitle = trackAlbumTitle,
                        trackCaption = trackCaption,
                        trackThumbBytes = albumCoverDeferred.await().second,
                        cachedFileId = cachedFileId,
                        savedUri = null,
                        tempFile = null,
                    )
                }

                val coverJob = async(Dispatchers.IO) {
                    val albumArt = albumCoverDeferred.await()
                    if (isPlaylist && !rawSong.thumbnailUrl.isNullOrBlank() && rawSong.thumbnailUrl != coverUrl) {
                        val fetched = fetchCoverArtworkBytes(rawSong.thumbnailUrl, thumbOnly = fastMode)
                        (fetched.first ?: albumArt.first) to (fetched.second ?: albumArt.second)
                    } else {
                        albumArt
                    }
                }

                // Tier 2: Offline saved download (only if Telegram-playable & <= 49 MB)
                val savedUri = runCatching { Downloads.savedUri(context, song.videoId) }.getOrNull()
                    ?: song.localUri?.let(Uri::parse)
                if (savedUri != null) {
                    val savedFormat = detectAudioFormat(context, savedUri, null)
                    val savedSize = queryContentSize(context, savedUri)
                    if (savedFormat != null &&
                        savedFormat.first in TELEGRAM_PLAYABLE_EXTENSIONS &&
                        (savedSize == null || savedSize <= MAX_TELEGRAM_UPLOAD_BYTES)
                    ) {
                        val (_, trackThumbBytes) = withTimeoutOrNull(COVER_WAIT_TIMEOUT_MS) { coverJob.await() }
                            ?: (null to albumCoverDeferred.await().second)
                        return@async PreparedCollectionTrack(
                            index = index,
                            song = song,
                            trackAlbumTitle = trackAlbumTitle,
                            trackCaption = trackCaption,
                            trackThumbBytes = trackThumbBytes,
                            cachedFileId = null,
                            savedUri = savedUri,
                            tempFile = null,
                        )
                    }
                }

                // Tier 3: Playable AudioCache -> fast parallel M4A range download -> cached WebM transcode fallback
                var tempFile: File? = null
                var ext = "m4a"
                if (fastMode) {
                    val cachedPlayable = copyPlayableFromAudioCache(
                        context = context,
                        song = song,
                        cacheDir = cacheDir,
                        filePrefix = "_$trackNumStr",
                        allowWebm = false,
                    ) { _, _ -> }
                    if (cachedPlayable != null) {
                        tempFile = cachedPlayable.first
                        ext = cachedPlayable.second
                    }
                }

                if (tempFile == null) {
                    val downloaded = runCatching {
                        downloadTrackToTemp(
                            context = context,
                            song = song,
                            cacheDir = cacheDir,
                            filePrefix = "_$trackNumStr",
                            fastMode = fastMode,
                            parallelism = FAST_ALBUM_PARALLELISM,
                            onDownloadProgress = { written, total ->
                                // Report background download progress cleanly for the head track
                                if (index == deliveredCount) {
                                    val pct = (written * 100 / total).toInt().coerceIn(0, 100)
                                    updateAlbumState(
                                        currentTrack = trackNum,
                                        trackTitle = song.title,
                                        phase = TelegramTransferPhase.DOWNLOADING,
                                        status = "Downloading $trackNum/${songs.size} ($pct%)…",
                                        progress = (written.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                        bytesDone = written,
                                        totalBytes = total,
                                        deliveredCount = deliveredCount,
                                    )
                                }
                            },
                        )
                    }.getOrElse { err ->
                        if (err is CancellationException) throw err
                        null
                    }
                    if (downloaded != null) {
                        tempFile = downloaded.first
                        ext = downloaded.second
                    }
                }

                if (tempFile == null && fastMode) {
                    val cachedWebm = copyPlayableFromAudioCache(
                        context = context,
                        song = song,
                        cacheDir = cacheDir,
                        filePrefix = "_$trackNumStr",
                        allowWebm = true,
                    ) { _, _ -> }
                    if (cachedWebm != null) {
                        tempFile = cachedWebm.first
                        ext = cachedWebm.second
                    }
                }

                val srcFile = tempFile
                if (srcFile != null && ext !in TELEGRAM_PLAYABLE_EXTENSIONS) {
                    val safeId = song.videoId.replace(':', '_')
                    val m4aCandidate = File(cacheDir, "${safeId}_${trackNumStr}_transcoded.m4a")
                    val transcoded = withTimeoutOrNull(TRANSCODE_TIMEOUT_MS) {
                        transcodeAudioToM4aWithMedia3(context, srcFile, m4aCandidate)
                    } == true
                    runCatching { srcFile.delete() }
                    if (transcoded && m4aCandidate.exists() && m4aCandidate.length() > 0L) {
                        tempFile = m4aCandidate
                        ext = "m4a"
                    } else {
                        runCatching { m4aCandidate.delete() }
                        tempFile = null
                    }
                }

                val (trackFullCoverBytes, trackThumbBytes) = withTimeoutOrNull(COVER_WAIT_TIMEOUT_MS) {
                    coverJob.await()
                } ?: (null to albumCoverDeferred.await().second)
                if (!fastMode && tempFile != null && tempFile.exists() && tempFile.length() > 0L &&
                    ext in TELEGRAM_PLAYABLE_EXTENSIONS && MediaTagger.carriesTags(ext)
                ) {
                    val art = trackFullCoverBytes?.let { MediaTagger.Artwork(it, "image/jpeg") }
                    runCatching {
                        MediaTagger.embed(
                            context = context,
                            uri = Uri.fromFile(tempFile),
                            track = song,
                            extension = ext,
                            lyrics = null,
                            artwork = art,
                        )
                    }
                }

                PreparedCollectionTrack(
                    index = index,
                    song = song,
                    trackAlbumTitle = trackAlbumTitle,
                    trackCaption = trackCaption,
                    trackThumbBytes = trackThumbBytes,
                    cachedFileId = null,
                    savedUri = null,
                    tempFile = tempFile,
                )
            }

            // Kick off Track 1..N downloads immediately while fetching & sending the header cover card
            val windowSize = if (fastMode) PIPELINE_LOOKAHEAD else 1
            val pending = ArrayDeque<Deferred<PreparedCollectionTrack>>()
            var nextToSchedule = 0
            while (nextToSchedule < songs.size && pending.size < windowSize) {
                pending.addLast(launchPrepare(nextToSchedule++))
            }

            val (fullAlbumCoverBytes, telegramThumbBytes) = albumCoverDeferred.await()
            val headerCover = fullAlbumCoverBytes ?: telegramThumbBytes
            if (headerCover != null && headerCover.isNotEmpty()) {
                sendPhotoCardWithBytes(token, chatId, headerCover, headerCaption)
            } else if (!coverUrl.isNullOrBlank()) {
                sendPhotoCard(token, chatId, coverUrl, headerCaption)
            } else {
                sendTextMessage(token, chatId, headerCaption)
            }

            try {
                while (pending.isNotEmpty()) {
                    coroutineContext.ensureActive()
                    val headDeferred = pending.removeFirst()
                    if (nextToSchedule < songs.size) {
                        pending.addLast(launchPrepare(nextToSchedule++))
                    }

                    val prepared = headDeferred.await()
                    val trackNum = prepared.index + 1
                    val song = prepared.song

                    try {
                        var sendResult: Result<String>? = null

                        // Fast Telegram file_id path
                        if (prepared.cachedFileId != null) {
                            updateAlbumState(
                                currentTrack = trackNum,
                                trackTitle = song.title,
                                phase = TelegramTransferPhase.UPLOADING,
                                status = "Instant delivery $trackNum/${songs.size}…",
                                progress = 0.85f,
                                deliveredCount = deliveredCount,
                            )
                            val res = sendAudioByFileId(
                                token = token,
                                chatId = chatId,
                                fileId = prepared.cachedFileId,
                                song = song,
                                caption = prepared.trackCaption,
                            )
                            if (res.isSuccess) {
                                sendResult = res
                            } else {
                                // Cached file_id rejected — invalidate & upload normally
                                TelegramBotStore.removeCachedFileId(token, song.videoId)
                                val fallbackPrepared = launchPrepare(prepared.index).await()
                                sendResult = uploadPreparedFile(
                                    context = context,
                                    token = token,
                                    chatId = chatId,
                                    prepared = fallbackPrepared,
                                    trackNum = trackNum,
                                    totalTracks = songs.size,
                                    deliveredCount = deliveredCount,
                                    updateAlbumState = ::updateAlbumState,
                                )
                                runCatching { fallbackPrepared.tempFile?.delete() }
                            }
                        } else {
                            sendResult = uploadPreparedFile(
                                context = context,
                                token = token,
                                chatId = chatId,
                                prepared = prepared,
                                trackNum = trackNum,
                                totalTracks = songs.size,
                                deliveredCount = deliveredCount,
                                updateAlbumState = ::updateAlbumState,
                            )
                        }

                        if (sendResult.isSuccess) {
                            deliveredCount++
                        } else {
                            val err = sendResult.exceptionOrNull()
                            if (err is CancellationException) throw err
                            Log.w(TAG, "Failed sending track $trackNum: ${redactToken(err?.message, token)}")
                            val fallbackCover = fullAlbumCoverBytes ?: telegramThumbBytes
                            val cardResult = if (fallbackCover != null && fallbackCover.isNotEmpty()) {
                                sendPhotoCardWithBytes(token, chatId, fallbackCover, prepared.trackCaption)
                            } else {
                                sendPhotoCard(token, chatId, song.thumbnailUrl ?: coverUrl.orEmpty(), prepared.trackCaption)
                            }
                            if (cardResult.isSuccess) deliveredCount++
                        }
                    } finally {
                        runCatching { prepared.tempFile?.delete() }
                    }
                }
            } finally {
                // Clean up any cancelled lookahead temp files
                pending.forEach { deferred ->
                    deferred.cancel()
                    if (deferred.isCompleted && !deferred.isCancelled) {
                        runCatching { deferred.getCompleted().tempFile?.delete() }
                    }
                }
            }
        }

        val doneLabel = if (isPlaylist) "Playlist" else "Album"
        sendTextMessage(
            token = token,
            chatId = chatId,
            text = "✅ <b>$doneLabel Download Complete!</b>\nDelivered <b>$deliveredCount of ${songs.size}</b> songs from <b>$cleanAlbum</b>" +
                (if (cleanArtist.isNotBlank()) " by <b>$cleanArtist</b>" else "") +
                " directly to your Telegram chat.",
        )

        val summary = "Delivered $deliveredCount/${songs.size} songs from '$albumTitle'"
        TelegramBotStore.setLastStatus(summary)
        updateAlbumState(
            currentTrack = songs.size,
            trackTitle = albumTitle,
            phase = if (deliveredCount > 0) TelegramTransferPhase.COMPLETED else TelegramTransferPhase.FAILED,
            status = summary,
            progress = 1f,
            deliveredCount = deliveredCount,
        )
        Result.success(deliveredCount)
    }

    private suspend fun uploadPreparedFile(
        context: Context,
        token: String,
        chatId: String,
        prepared: PreparedCollectionTrack,
        trackNum: Int,
        totalTracks: Int,
        deliveredCount: Int,
        updateAlbumState: (
            currentTrack: Int,
            trackTitle: String,
            phase: TelegramTransferPhase,
            status: String,
            progress: Float?,
            bytesDone: Long,
            totalBytes: Long,
            deliveredCount: Int,
        ) -> Unit,
    ): Result<String> {
        val song = prepared.song
        return when {
            prepared.savedUri != null -> {
                updateAlbumState(
                    trackNum,
                    song.title,
                    TelegramTransferPhase.UPLOADING,
                    "Uploading $trackNum/$totalTracks from device…",
                    0f,
                    0L,
                    0L,
                    deliveredCount,
                )
                sendAudioWithThumb(
                    context = context,
                    token = token,
                    chatId = chatId,
                    uri = prepared.savedUri,
                    file = null,
                    song = song,
                    caption = prepared.trackCaption,
                    thumbBytes = prepared.trackThumbBytes,
                    customTrackNumber = trackNum,
                    albumName = prepared.trackAlbumTitle,
                    onUploadProgress = { written, total ->
                        if (total > 0) {
                            val pct = ((written * 100) / total).toInt().coerceIn(0, 100)
                            updateAlbumState(
                                trackNum,
                                song.title,
                                TelegramTransferPhase.UPLOADING,
                                "Uploading $trackNum/$totalTracks ($pct%)…",
                                (written.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                written,
                                total,
                                deliveredCount,
                            )
                        }
                    },
                )
            }
            prepared.tempFile != null && prepared.tempFile.exists() && prepared.tempFile.length() > 0L -> {
                updateAlbumState(
                    trackNum,
                    song.title,
                    TelegramTransferPhase.UPLOADING,
                    "Uploading $trackNum/$totalTracks to Telegram (0%)…",
                    0f,
                    0L,
                    prepared.tempFile.length(),
                    deliveredCount,
                )
                sendAudioWithThumb(
                    context = context,
                    token = token,
                    chatId = chatId,
                    uri = null,
                    file = prepared.tempFile,
                    song = song,
                    caption = prepared.trackCaption,
                    thumbBytes = prepared.trackThumbBytes,
                    customTrackNumber = trackNum,
                    albumName = prepared.trackAlbumTitle,
                    onUploadProgress = { written, total ->
                        if (total > 0) {
                            val pct = ((written * 100) / total).toInt().coerceIn(0, 100)
                            updateAlbumState(
                                trackNum,
                                song.title,
                                TelegramTransferPhase.UPLOADING,
                                "Uploading $trackNum/$totalTracks ($pct%)…",
                                (written.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                written,
                                total,
                                deliveredCount,
                            )
                        }
                    },
                )
            }
            else -> Result.failure(Exception("Could not download audio stream for ${song.title}"))
        }
    }

    private fun sendAudioByFileId(
        token: String,
        chatId: String,
        fileId: String,
        song: Song,
        caption: String,
    ): Result<String> {
        return try {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId)
                .addFormDataPart("audio", fileId)
                .addFormDataPart("title", song.title)
                .addFormDataPart("performer", song.artist)
                .addFormDataPart("caption", caption)
                .addFormDataPart("parse_mode", "HTML")
                .build()

            val request = Request.Builder()
                .url("$API_BASE$token/sendAudio")
                .post(multipart)
                .build()

            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(body)
                    if (json.optBoolean("ok")) {
                        Result.success("Track delivered via Telegram cache!")
                    } else {
                        Result.failure(Exception(json.optString("description", "Failed cached send")))
                    }
                } else {
                    val desc = runCatching { JSONObject(body).optString("description") }.getOrNull()
                    Result.failure(Exception(desc?.takeIf { it.isNotBlank() } ?: "HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(redactToken(e.message, token)))
        }
    }

    private fun progressFileRequestBody(
        file: File,
        contentType: MediaType?,
        onProgress: (written: Long, total: Long) -> Unit,
    ): RequestBody {
        val total = file.length()
        return object : RequestBody() {
            override fun contentType(): MediaType? = contentType
            override fun contentLength(): Long = total
            override fun writeTo(sink: BufferedSink) {
                var lastEmit = 0L
                var lastFlush = 0L
                var written = 0L
                file.source().use { source ->
                    var read: Long
                    while (source.read(sink.buffer, IO_CHUNK_BYTES).also { read = it } != -1L) {
                        written += read
                        if (written - lastFlush >= FLUSH_INTERVAL_BYTES) {
                            sink.flush()
                            lastFlush = written
                        }
                        val now = System.currentTimeMillis()
                        if (written >= total || now - lastEmit >= 120L) {
                            lastEmit = now
                            onProgress(written, total)
                        }
                    }
                    sink.flush()
                }
            }
        }
    }

    private fun queryContentSize(context: Context, uri: Uri): Long? {
        runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length > 0L) return afd.length
            }
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        val size = cursor.getLong(idx)
                        if (size > 0L) return size
                    }
                }
            }
        }
        return null
    }

    private fun progressUriRequestBody(
        context: Context,
        uri: Uri,
        totalLength: Long,
        contentType: MediaType?,
        onProgress: (written: Long, total: Long) -> Unit,
    ): RequestBody {
        return object : RequestBody() {
            override fun contentType(): MediaType? = contentType
            override fun contentLength(): Long = totalLength
            override fun writeTo(sink: BufferedSink) {
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Cannot open audio URI")
                input.source().use { source ->
                    var written = 0L
                    var lastFlush = 0L
                    var lastEmit = 0L
                    var read: Long
                    while (source.read(sink.buffer, IO_CHUNK_BYTES).also { read = it } != -1L) {
                        written += read
                        if (written - lastFlush >= FLUSH_INTERVAL_BYTES) {
                            sink.flush()
                            lastFlush = written
                        }
                        val now = System.currentTimeMillis()
                        if (written >= totalLength || now - lastEmit >= 120L) {
                            lastEmit = now
                            onProgress(written, totalLength)
                        }
                    }
                    sink.flush()
                }
            }
        }
    }

    private fun progressBytesRequestBody(
        bytes: ByteArray,
        contentType: MediaType?,
        onProgress: (written: Long, total: Long) -> Unit,
    ): RequestBody {
        val total = bytes.size.toLong()
        return object : RequestBody() {
            override fun contentType(): MediaType? = contentType
            override fun contentLength(): Long = total
            override fun writeTo(sink: BufferedSink) {
                var offset = 0
                var lastEmit = 0L
                val chunk = IO_CHUNK_BYTES.toInt()
                while (offset < bytes.size) {
                    val count = minOf(chunk, bytes.size - offset)
                    sink.write(bytes, offset, count)
                    offset += count
                    val now = System.currentTimeMillis()
                    if (offset >= bytes.size || now - lastEmit >= 120L) {
                        lastEmit = now
                        onProgress(offset.toLong(), total)
                    }
                }
                sink.flush()
            }
        }
    }

    private fun sendPhotoCardWithBytes(
        token: String,
        chatId: String,
        photoBytes: ByteArray,
        caption: String,
    ): Result<String> {
        return try {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId)
                .addFormDataPart("photo", "cover.jpg", photoBytes.toRequestBody("image/jpeg".toMediaTypeOrNull()))
                .addFormDataPart("caption", caption)
                .addFormDataPart("parse_mode", "HTML")
                .build()

            val request = Request.Builder()
                .url("$API_BASE$token/sendPhoto")
                .post(multipart)
                .build()

            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(body)
                    if (json.optBoolean("ok")) {
                        Result.success("Album card sent to Telegram!")
                    } else {
                        Result.failure(Exception(json.optString("description", "Failed to send photo")))
                    }
                } else {
                    val desc = runCatching { JSONObject(body).optString("description") }.getOrNull()
                    Result.failure(Exception(desc?.takeIf { it.isNotBlank() } ?: "HTTP ${response.code} sending photo"))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(redactToken(e.message, token)))
        }
    }

    private suspend fun sendAudioWithThumb(
        context: Context,
        token: String,
        chatId: String,
        uri: Uri?,
        file: File?,
        song: Song,
        caption: String,
        thumbBytes: ByteArray?,
        customTrackNumber: Int? = null,
        albumName: String? = null,
        onUploadProgress: (written: Long, total: Long) -> Unit = { _, _ -> },
    ): Result<String> {
        val localFile = file
            ?: uri?.takeIf { it.scheme == "file" && !it.path.isNullOrBlank() }
                ?.path?.let(::File)?.takeIf { it.isFile && it.exists() }
        val (extension, audioBody) = when {
            localFile != null && localFile.exists() -> {
                if (localFile.length() > MAX_TELEGRAM_UPLOAD_BYTES) {
                    return Result.failure(Exception("Audio exceeds Telegram 50 MB upload limit"))
                }
                val detected = detectAudioFormat(context, null, localFile)
                val ext = detected?.first ?: localFile.extension.lowercase().ifBlank { "m4a" }
                val mime = detected?.second ?: mimeTypeForExtension(ext)
                Pair(ext, progressFileRequestBody(localFile, mime.toMediaTypeOrNull(), onUploadProgress))
            }
            uri != null -> {
                val detected = detectAudioFormat(context, uri, null)
                val ext = detected?.first ?: "m4a"
                val mime = detected?.second ?: mimeTypeForExtension(ext)
                val resolvedSize = queryContentSize(context, uri)
                if (resolvedSize != null) {
                    if (resolvedSize > MAX_TELEGRAM_UPLOAD_BYTES) {
                        return Result.failure(Exception("Audio exceeds Telegram 50 MB upload limit"))
                    }
                    Pair(ext, progressUriRequestBody(context, uri, resolvedSize, mime.toMediaTypeOrNull(), onUploadProgress))
                } else {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: return Result.failure(Exception("Cannot open local audio file"))
                    val bytes = stream.use { it.readBytes() }
                    if (bytes.size.toLong() > MAX_TELEGRAM_UPLOAD_BYTES) {
                        return Result.failure(Exception("Audio exceeds Telegram 50 MB upload limit"))
                    }
                    Pair(ext, progressBytesRequestBody(bytes, mime.toMediaTypeOrNull(), onUploadProgress))
                }
            }
            else -> return Result.failure(Exception("No audio file available"))
        }

        val prefix = customTrackNumber?.let { "${it.toString().padStart(2, '0')}. " }.orEmpty()
        val fileName = "$prefix${song.artist} - ${song.title}.$extension".replace("[/\\\\:*?\"<>|]".toRegex(), "_")
        val resolvedThumb = thumbBytes ?: song.thumbnailUrl?.let { fetchCoverArtworkBytes(it).second }
        val durationSec = parseDurationSeconds(song.durationText)?.takeIf { it > 0 }

        repeat(2) { attempt ->
            try {
                val multipartBuilder = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("chat_id", chatId)
                    .addFormDataPart("title", song.title)
                    .addFormDataPart("performer", song.artist)
                    .addFormDataPart("caption", caption)
                    .addFormDataPart("parse_mode", "HTML")
                    .addFormDataPart("audio", fileName, audioBody)

                if (durationSec != null) {
                    multipartBuilder.addFormDataPart("duration", durationSec.toString())
                }
                if (resolvedThumb != null && resolvedThumb.isNotEmpty()) {
                    multipartBuilder.addFormDataPart(
                        "thumbnail",
                        "thumb.jpg",
                        resolvedThumb.toRequestBody("image/jpeg".toMediaTypeOrNull()),
                    )
                }

                val request = Request.Builder()
                    .url("$API_BASE$token/sendAudio")
                    .post(multipartBuilder.build())
                    .build()

                telegramClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        val json = JSONObject(body)
                        if (json.optBoolean("ok")) {
                            val fileId = json.optJSONObject("result")
                                ?.optJSONObject("audio")
                                ?.optString("file_id")
                                ?.takeIf { it.isNotBlank() }
                            if (fileId != null) {
                                TelegramBotStore.putCachedFileId(token, song.videoId, fileId)
                            }
                            return Result.success("Track audio file sent to Telegram!")
                        } else {
                            return Result.failure(Exception(json.optString("description", "Failed to send audio to Telegram")))
                        }
                    } else if (response.code == 429 && attempt == 0) {
                        val retryAfterSec = runCatching {
                            JSONObject(body).optJSONObject("parameters")?.optLong("retry_after", 2L) ?: 2L
                        }.getOrDefault(2L).coerceIn(1L, 15L)
                        delay((retryAfterSec + 1L) * 1000L)
                    } else {
                        val desc = runCatching { JSONObject(body).optString("description") }.getOrNull()
                        return Result.failure(Exception(desc?.takeIf { it.isNotBlank() } ?: "HTTP ${response.code} sending audio"))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == 1) {
                    return Result.failure(Exception(redactToken(e.message, token)))
                }
            }
        }
        return Result.failure(Exception("Failed sending audio to Telegram"))
    }

    internal fun sendPhotoCard(token: String, chatId: String, photoUrl: String, caption: String): Result<String> {
        return sendPhotoCardWithKeyboard(token, chatId, photoUrl, caption, replyMarkup = null)
    }

    internal fun sendPhotoCardWithKeyboard(
        token: String,
        chatId: String,
        photoUrl: String,
        caption: String,
        replyMarkup: JSONObject? = null,
    ): Result<String> {
        return try {
            val (coverBytes, _) = fetchCoverArtworkBytes(photoUrl)
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId)
                .addFormDataPart("caption", caption.take(1024))
                .addFormDataPart("parse_mode", "HTML")
                .apply {
                    if (replyMarkup != null) {
                        addFormDataPart("reply_markup", replyMarkup.toString())
                    }
                    if (coverBytes != null && coverBytes.isNotEmpty()) {
                        addFormDataPart("photo", "cover.jpg", coverBytes.toRequestBody("image/jpeg".toMediaTypeOrNull()))
                    } else {
                        addFormDataPart("photo", photoUrl)
                    }
                }
                .build()

            val request = Request.Builder()
                .url("$API_BASE$token/sendPhoto")
                .post(multipart)
                .build()

            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(body)
                    if (json.optBoolean("ok")) {
                        Result.success("Track card sent to Telegram!")
                    } else {
                        Result.failure(Exception(json.optString("description", "Failed to send photo")))
                    }
                } else {
                    val desc = runCatching { JSONObject(body).optString("description") }.getOrNull()
                    Result.failure(Exception(desc?.takeIf { it.isNotBlank() } ?: "HTTP ${response.code} sending photo"))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(redactToken(e.message, token)))
        }
    }

    internal suspend fun sendCustomAudioFile(
        token: String,
        chatId: String,
        file: File,
        title: String,
        performer: String?,
        caption: String? = null,
        thumbBytes: ByteArray? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId)
                .addFormDataPart("title", title)
                .apply {
                    performer?.takeIf { it.isNotBlank() }?.let { addFormDataPart("performer", it) }
                    caption?.takeIf { it.isNotBlank() }?.let {
                        addFormDataPart("caption", it.take(1024))
                        addFormDataPart("parse_mode", "HTML")
                    }
                    if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                        addFormDataPart("thumbnail", "thumb.jpg", thumbBytes.toRequestBody("image/jpeg".toMediaTypeOrNull()))
                    }
                    addFormDataPart("audio", file.name, file.asRequestBody("audio/*".toMediaTypeOrNull()))
                }
                .build()

            val request = Request.Builder()
                .url("$API_BASE$token/sendAudio")
                .post(multipart)
                .build()

            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(body)
                    if (json.optBoolean("ok")) {
                        Result.success("Audio delivered!")
                    } else {
                        Result.failure(Exception(json.optString("description", "Failed to send audio")))
                    }
                } else {
                    Result.failure(Exception("HTTP ${response.code} sending audio"))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(redactToken(e.message, token)))
        }
    }

    internal suspend fun sendCustomVideoFile(
        token: String,
        chatId: String,
        file: File,
        caption: String? = null,
        thumbBytes: ByteArray? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId)
                .apply {
                    caption?.takeIf { it.isNotBlank() }?.let {
                        addFormDataPart("caption", it.take(1024))
                        addFormDataPart("parse_mode", "HTML")
                    }
                    if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                        addFormDataPart("thumbnail", "thumb.jpg", thumbBytes.toRequestBody("image/jpeg".toMediaTypeOrNull()))
                    }
                    addFormDataPart("video", file.name, file.asRequestBody("video/mp4".toMediaTypeOrNull()))
                }
                .build()

            val request = Request.Builder()
                .url("$API_BASE$token/sendVideo")
                .post(multipart)
                .build()

            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(body)
                    if (json.optBoolean("ok")) {
                        Result.success("Video delivered!")
                    } else {
                        Result.failure(Exception(json.optString("description", "Failed to send video")))
                    }
                } else {
                    Result.failure(Exception("HTTP ${response.code} sending video"))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(redactToken(e.message, token)))
        }
    }

    internal fun downloadTelegramFileBytes(
        token: String,
        fileId: String,
        maxBytes: Long = 20L * 1024L * 1024L,
    ): Pair<ByteArray, String>? {
        return runCatching {
            val getFileReq = Request.Builder()
                .url("$API_BASE$token/getFile?file_id=$fileId")
                .get()
                .build()
            val filePath = telegramClient.newCall(getFileReq).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val json = JSONObject(resp.body?.string().orEmpty())
                if (!json.optBoolean("ok")) return@runCatching null
                json.optJSONObject("result")?.optString("file_path")?.takeIf { it.isNotBlank() }
            } ?: return@runCatching null

            val fileReq = Request.Builder()
                .url("https://api.telegram.org/file/bot$token/$filePath")
                .get()
                .build()
            val bytes = telegramClient.newCall(fileReq).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body ?: return@runCatching null
                val len = body.contentLength()
                if (len > maxBytes) return@runCatching null
                val raw = body.bytes()
                if (raw.size > maxBytes) return@runCatching null
                raw
            }
            val lower = filePath.lowercase()
            val mimeType = when {
                lower.endsWith(".mp4") || lower.endsWith(".m4v") -> "video/mp4"
                lower.endsWith(".mov") -> "video/quicktime"
                lower.endsWith(".webm") -> "video/webm"
                lower.endsWith(".mp3") -> "audio/mpeg"
                lower.endsWith(".m4a") -> "audio/mp4"
                lower.endsWith(".wav") -> "audio/wav"
                lower.endsWith(".flac") -> "audio/flac"
                else -> "audio/ogg"
            }
            bytes to mimeType
        }.getOrNull()
    }

    internal fun sendTextMessage(
        token: String,
        chatId: String,
        text: String,
        replyMarkup: JSONObject? = null,
        disablePreview: Boolean = true,
    ): Result<String> {
        return try {
            val payload = JSONObject().apply {
                put("chat_id", chatId)
                put("text", text)
                put("parse_mode", "HTML")
                put("disable_web_page_preview", disablePreview)
                if (replyMarkup != null) put("reply_markup", replyMarkup)
            }
            val request = Request.Builder()
                .url("$API_BASE$token/sendMessage")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .build()

            telegramClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(body)
                    if (json.optBoolean("ok")) {
                        Result.success("Message sent to Telegram!")
                    } else {
                        Result.failure(Exception(json.optString("description", "Failed to send message")))
                    }
                } else {
                    val desc = runCatching { JSONObject(body).optString("description") }.getOrNull()
                    Result.failure(Exception(desc?.takeIf { it.isNotBlank() } ?: "HTTP ${response.code} sending message"))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(redactToken(e.message, token)))
        }
    }

    internal fun editMessageText(
        token: String,
        chatId: String,
        messageId: Long,
        text: String,
        replyMarkup: JSONObject? = null,
    ): Boolean {
        return runCatching {
            val payload = JSONObject().apply {
                put("chat_id", chatId)
                put("message_id", messageId)
                put("text", text)
                put("parse_mode", "HTML")
                put("disable_web_page_preview", true)
                if (replyMarkup != null) put("reply_markup", replyMarkup)
            }
            val request = Request.Builder()
                .url("$API_BASE$token/editMessageText")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .build()
            telegramClient.newCall(request).execute().use { resp ->
                resp.isSuccessful
            }
        }.getOrDefault(false)
    }

    internal fun editMessageCaption(
        token: String,
        chatId: String,
        messageId: Long,
        caption: String,
        replyMarkup: JSONObject? = null,
    ): Boolean {
        return runCatching {
            val payload = JSONObject().apply {
                put("chat_id", chatId)
                put("message_id", messageId)
                put("caption", caption.take(1020))
                put("parse_mode", "HTML")
                if (replyMarkup != null) put("reply_markup", replyMarkup)
            }
            val request = Request.Builder()
                .url("$API_BASE$token/editMessageCaption")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .build()
            telegramClient.newCall(request).execute().use { resp ->
                resp.isSuccessful
            }
        }.getOrDefault(false)
    }

    @OptIn(UnstableApi::class)
    internal suspend fun transcodeAudioToM4aWithMedia3(
        context: Context,
        inputFile: File,
        outFile: File,
    ): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            val appContext = context.applicationContext
            runCatching {
                if (outFile.exists()) outFile.delete()

                val mediaItem = MediaItem.fromUri(Uri.fromFile(inputFile))
                val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                    .setRemoveVideo(true)
                    .build()

                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(outFile.exists() && outFile.length() > 0L)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }

                val transformer = Transformer.Builder(appContext)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(listener)
                    .build()

                transformer.start(editedMediaItem, outFile.absolutePath)

                continuation.invokeOnCancellation {
                    runCatching { transformer.cancel() }
                }
            }.onFailure {
                if (continuation.isActive) continuation.resume(false)
            }
        }
    }

    internal fun answerCallbackQuery(token: String, callbackQueryId: String, text: String? = null) {
        runCatching {
            val payload = JSONObject().apply {
                put("callback_query_id", callbackQueryId)
                if (!text.isNullOrBlank()) put("text", text.take(180))
            }
            val request = Request.Builder()
                .url("$API_BASE$token/answerCallbackQuery")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .build()
            telegramClient.newCall(request).execute().close()
        }
    }

    internal fun setMyCommands(token: String, commands: List<Pair<String, String>>) {
        runCatching {
            val arr = JSONArray()
            commands.forEach { (cmd, desc) ->
                arr.put(
                    JSONObject().apply {
                        put("command", cmd)
                        put("description", desc)
                    },
                )
            }
            val payload = JSONObject().put("commands", arr)
            val request = Request.Builder()
                .url("$API_BASE$token/setMyCommands")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .build()
            telegramClient.newCall(request).execute().close()
        }
    }

    internal fun pollUpdates(token: String, offset: Long, timeoutSeconds: Int = 20): PollUpdatesResult {
        val encodedAllowed = Uri.encode("[\"message\",\"callback_query\"]")
        val url = "$API_BASE$token/getUpdates?offset=$offset&timeout=$timeoutSeconds&allowed_updates=$encodedAllowed"
        val request = Request.Builder().url(url).get().build()
        val call = pollingClient.newCall(request)
        activePollCall = call
        return try {
            call.execute().use { resp ->
                val code = resp.code
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                val desc = json?.optString("description").orEmpty()

                when {
                    code == 401 || code == 404 -> {
                        PollUpdatesResult.Unauthorized(
                            redactToken(desc.ifBlank { "Invalid Telegram bot token (HTTP $code)" }, token),
                        )
                    }
                    code == 409 && (desc.contains("deleteWebhook", ignoreCase = true) ||
                        desc.contains("webhook is active", ignoreCase = true) ||
                        body.contains("webhook is active", ignoreCase = true)) -> {
                        Log.w(TAG, "pollUpdates: Webhook conflict (HTTP 409).")
                        PollUpdatesResult.ConflictWebhook
                    }
                    code == 409 -> {
                        PollUpdatesResult.ConflictOtherPoller(
                            desc.ifBlank { "Another session is polling this bot" },
                        )
                    }
                    code == 429 -> {
                        val retryAfter = json?.optJSONObject("parameters")
                            ?.optLong("retry_after", 3L)
                            ?: 3L
                        PollUpdatesResult.RateLimited(retryAfter.coerceIn(1L, 60L))
                    }
                    !resp.isSuccessful -> {
                        if (code >= 500) evictPollingConnections()
                        PollUpdatesResult.NetworkError(
                            redactToken(desc.ifBlank { "Telegram HTTP $code" }, token),
                        )
                    }
                    json == null || !json.optBoolean("ok") -> {
                        PollUpdatesResult.NetworkError(
                            redactToken(desc.ifBlank { "Invalid Telegram response" }, token),
                        )
                    }
                    else -> {
                        PollUpdatesResult.Success(json.optJSONArray("result") ?: JSONArray())
                    }
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            evictPollingConnections()
            PollUpdatesResult.NetworkError("Connection timed out", isTimeout = true)
        } catch (e: java.io.IOException) {
            if (call.isCanceled()) {
                PollUpdatesResult.NetworkError("Poll restarted", isTimeout = true)
            } else {
                evictPollingConnections()
                PollUpdatesResult.NetworkError(redactToken(e.message, token))
            }
        } catch (e: Exception) {
            evictPollingConnections()
            PollUpdatesResult.NetworkError(redactToken(e.message, token))
        } finally {
            if (activePollCall === call) {
                activePollCall = null
            }
        }
    }

    fun openTelegram(context: Context, username: String, startParam: String? = null) {
        val cleanUser = username.trim().removePrefix("@")
        val appUri = if (!startParam.isNullOrBlank()) {
            Uri.parse("tg://resolve?domain=$cleanUser&start=${Uri.encode(startParam)}")
        } else {
            Uri.parse("tg://resolve?domain=$cleanUser")
        }
        val webUri = if (!startParam.isNullOrBlank()) {
            Uri.parse("https://t.me/$cleanUser?start=${Uri.encode(startParam)}")
        } else {
            Uri.parse("https://t.me/$cleanUser")
        }

        try {
            val intent = Intent(Intent.ACTION_VIEW, appUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_VIEW, webUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }

    fun openUserInfoBot(context: Context) {
        openTelegram(context, "userinfobot")
    }
}

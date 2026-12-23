package com.music.bitchord.data.jukebox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.PlaybackService
import com.music.bitchord.playback.playSongs
import com.music.bitchord.playback.toMediaItem
import com.music.bitchord.playback.toSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates the local QR Jukebox session, guest request queue, host moderation controls,
 * smart Wi-Fi/Hotspot address detection, WifiLock, loopback self-test, and player bridge.
 */
object JukeboxManager {
    private const val TAG = "JukeboxManager"
    private const val MAX_PENDING = 25
    private const val MAX_RECENT = 30
    private const val GUEST_ACTIVE_MS = 120_000L
    private const val REQUEST_COOLDOWN_MS = 3_000L
    private const val VOTE_COOLDOWN_MS = 350L
    private const val REACT_COOLDOWN_MS = 350L
    private const val MAX_REACTIONS = 12
    private const val PIN_WINDOW_MS = 60_000L
    private const val MAX_PIN_FAILURES = 5
    private const val DEFAULT_PORT = 8765

    private const val TOKEN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val ALLOWED_REACTIONS = setOf("🔥", "⚡", "🎤", "❤️", "🙌")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nextRequestId = AtomicLong(1L)
    private val nextReactionId = AtomicLong(1L)
    private val secureRandom = SecureRandom()

    private val _state = MutableStateFlow(JukeboxState())
    val state: StateFlow<JukeboxState> = _state.asStateFlow()

    @Volatile private var server: JukeboxServer? = null
    @Volatile private var sessionToken: String = ""
    @Volatile private var roomCode: String = ""
    @Volatile private var appContext: Context? = null
    @Volatile private var wifiLock: WifiManager.WifiLock? = null

    private val guestLastSeen = ConcurrentHashMap<String, Long>()
    private val guestLastRequestAt = ConcurrentHashMap<String, Long>()
    private val guestLastVoteAt = ConcurrentHashMap<String, Long>()
    private val guestLastReactAt = ConcurrentHashMap<String, Long>()
    private val pinFailures = ConcurrentHashMap<String, MutableList<Long>>()

    @Volatile private var currentSongProvider: (() -> Song?)? = null
    @Volatile private var isPlayingProvider: (() -> Boolean)? = null
    @Volatile private var addToQueueHandler: ((Song) -> Unit)? = null
    @Volatile private var playNextHandler: ((Song) -> Unit)? = null
    @Volatile private var playNowHandler: ((Song) -> Unit)? = null
    @Volatile private var skipNextHandler: (() -> Unit)? = null
    @Volatile private var isUiReadyProvider: (() -> Boolean)? = null

    fun attachBridge(
        currentSong: () -> Song?,
        isPlaying: () -> Boolean,
        addToQueue: (Song) -> Unit,
        playNext: (Song) -> Unit,
        playNow: (Song) -> Unit,
        skipNext: () -> Unit,
        isUiReady: () -> Boolean,
    ) {
        currentSongProvider = currentSong
        isPlayingProvider = isPlaying
        addToQueueHandler = addToQueue
        playNextHandler = playNext
        playNowHandler = playNow
        skipNextHandler = skipNext
        isUiReadyProvider = isUiReady
        syncNowPlaying()
    }

    fun detachBridge() {
        currentSongProvider = null
        isPlayingProvider = null
        addToQueueHandler = null
        playNextHandler = null
        playNowHandler = null
        skipNextHandler = null
        isUiReadyProvider = null
    }

    fun updateNowPlaying(song: Song?, isPlaying: Boolean) {
        val snapshot = if (song != null) {
            JukeboxNowPlaying(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                thumbnailUrl = song.thumbnailUrl,
                isPlaying = isPlaying,
            )
        } else {
            JukeboxNowPlaying(isPlaying = isPlaying)
        }
        if (_state.value.nowPlaying == snapshot) return
        _state.update { it.copy(nowPlaying = snapshot) }
    }

    private fun syncNowPlaying() {
        updateNowPlaying(
            song = currentSongProvider?.invoke(),
            isPlaying = isPlayingProvider?.invoke() == true,
        )
    }

    /**
     * Starts the local Jukebox HTTP server on [Dispatchers.IO] so network enumeration and
     * socket binding never run on the main thread.
     */
    fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (server != null && _state.value.isRunning) {
            refreshNetworkAddresses(app)
            syncNowPlaying()
            return
        }
        if (_state.value.isStarting) return

        _state.update { it.copy(isStarting = true, errorMessage = null, serverVerified = false) }
        scope.launch {
            val addresses = detectLanAddresses(app)
            if (addresses.isEmpty()) {
                _state.update {
                    it.copy(
                        isStarting = false,
                        isRunning = false,
                        joinUrl = "",
                        baseUrl = "",
                        localIp = "",
                        port = 0,
                        availableIps = emptyList(),
                        isEmulatorNetwork = false,
                        serverVerified = false,
                        errorMessage = "no_wifi",
                    )
                }
                return@launch
            }

            val token = generateRandomString(TOKEN_ALPHABET, 12)
            val code = generateRandomString(CODE_ALPHABET, 6)
            sessionToken = token
            roomCode = code
            guestLastSeen.clear()
            guestLastRequestAt.clear()
            guestLastVoteAt.clear()
            guestLastReactAt.clear()
            pinFailures.clear()

            val startedServer = runCatching {
                JukeboxServer(
                    preferredPort = DEFAULT_PORT,
                    tokenProvider = { sessionToken },
                    roomCodeProvider = { roomCode },
                    onCheckPinRateLimit = { ip -> isPinRateLimited(ip) },
                    onRecordPinFailure = { ip -> recordPinFailure(ip) },
                    onGuestPing = { guestIp -> recordGuestSeen(guestIp) },
                    stateProvider = { _state.value },
                    onSongRequest = { song, requesterName, requesterIp ->
                        submitGuestRequest(song, requesterName, requesterIp)
                    },
                    onVote = { requestId, voterIp ->
                        toggleGuestVote(requestId, voterIp)
                    },
                    onReact = { emoji, senderName, senderIp ->
                        submitGuestReaction(emoji, senderName, senderIp)
                    },
                ).also { it.start() }
            }.getOrElse { err ->
                Log.e(TAG, "Failed to start Jukebox server", err)
                _state.update {
                    it.copy(
                        isStarting = false,
                        isRunning = false,
                        joinUrl = "",
                        baseUrl = "",
                        serverVerified = false,
                        errorMessage = err.message ?: err.javaClass.simpleName,
                    )
                }
                return@launch
            }

            server = startedServer
            acquireWifiLock(app)

            val port = startedServer.boundPort
            val chosen = addresses.first()
            val base = "http://${chosen.ip}:$port"
            val url = "$base/?t=$token"
            val verified = verifyLoopback(port)

            syncNowPlaying()
            _state.update {
                it.copy(
                    isStarting = false,
                    isRunning = true,
                    serverVerified = verified,
                    joinUrl = url,
                    baseUrl = base,
                    roomCode = code,
                    localIp = chosen.ip,
                    port = port,
                    availableIps = addresses,
                    isEmulatorNetwork = chosen.isEmulator,
                    connectedGuestCount = 0,
                    hypeCount = 0,
                    recentReactions = emptyList(),
                    errorMessage = null,
                )
            }
            Log.i(TAG, "QR Jukebox listening on $url (code=$code, verified=$verified, interfaces=${addresses.size})")
        }
    }

    fun stop() {
        val current = server
        server = null
        sessionToken = ""
        roomCode = ""
        guestLastSeen.clear()
        guestLastRequestAt.clear()
        guestLastVoteAt.clear()
        guestLastReactAt.clear()
        pinFailures.clear()
        releaseWifiLock()
        if (current != null) {
            scope.launch { runCatching { current.stop() } }
        }
        _state.update {
            it.copy(
                isStarting = false,
                isRunning = false,
                serverVerified = false,
                joinUrl = "",
                baseUrl = "",
                roomCode = "",
                port = 0,
                availableIps = emptyList(),
                isEmulatorNetwork = false,
                connectedGuestCount = 0,
                hypeCount = 0,
                recentReactions = emptyList(),
                errorMessage = null,
            )
        }
    }

    fun selectIp(ip: String) {
        val activeServer = server ?: return
        val port = activeServer.boundPort
        if (port <= 0) return
        val matched = _state.value.availableIps.firstOrNull { it.ip == ip } ?: return
        val base = "http://${matched.ip}:$port"
        val url = "$base/?t=$sessionToken"
        _state.update {
            it.copy(
                localIp = matched.ip,
                baseUrl = base,
                joinUrl = url,
                isEmulatorNetwork = matched.isEmulator,
            )
        }
    }

    fun regenerateToken() {
        val activeServer = server ?: return
        val ctx = appContext
        scope.launch {
            val addresses = ctx?.let { detectLanAddresses(it) }.orEmpty()
            val port = activeServer.boundPort
            val chosen = addresses.firstOrNull { it.ip == _state.value.localIp }
                ?: addresses.firstOrNull()
                ?: return@launch
            val newToken = generateRandomString(TOKEN_ALPHABET, 12)
            val newCode = generateRandomString(CODE_ALPHABET, 6)
            sessionToken = newToken
            roomCode = newCode
            guestLastSeen.clear()
            guestLastRequestAt.clear()
            guestLastVoteAt.clear()
            pinFailures.clear()
            val base = "http://${chosen.ip}:$port"
            val url = "$base/?t=$newToken"
            val verified = verifyLoopback(port)
            _state.update {
                it.copy(
                    localIp = chosen.ip,
                    baseUrl = base,
                    joinUrl = url,
                    roomCode = newCode,
                    availableIps = addresses,
                    isEmulatorNetwork = chosen.isEmulator,
                    serverVerified = verified,
                    connectedGuestCount = 0,
                    errorMessage = null,
                )
            }
        }
    }

    private fun refreshNetworkAddresses(context: Context) {
        val activeServer = server ?: return
        scope.launch {
            val addresses = detectLanAddresses(context)
            if (addresses.isEmpty()) return@launch
            val port = activeServer.boundPort
            val chosen = addresses.firstOrNull { it.ip == _state.value.localIp } ?: addresses.first()
            val base = "http://${chosen.ip}:$port"
            val url = "$base/?t=$sessionToken"
            val verified = verifyLoopback(port)
            _state.update {
                it.copy(
                    availableIps = addresses,
                    localIp = chosen.ip,
                    baseUrl = base,
                    joinUrl = url,
                    isEmulatorNetwork = chosen.isEmulator,
                    serverVerified = verified,
                )
            }
        }
    }

    fun setAutoApprove(enabled: Boolean) {
        _state.update { it.copy(autoApprove = enabled) }
        if (enabled) {
            val toApprove = _state.value.pendingRequests
            if (toApprove.isNotEmpty()) {
                toApprove.forEach { approveRequest(it.id) }
            }
        }
    }

    fun setAllowUpvotes(enabled: Boolean) {
        _state.update { it.copy(allowUpvotes = enabled) }
    }

    fun setSortByVotes(enabled: Boolean) {
        _state.update { current ->
            current.copy(
                sortByVotes = enabled,
                pendingRequests = sortPending(current.pendingRequests, enabled),
            )
        }
    }

    fun setTheme(theme: JukeboxTheme) {
        _state.update { it.copy(theme = theme) }
    }

    private fun sortPending(list: List<JukeboxRequest>, byVotes: Boolean): List<JukeboxRequest> =
        if (byVotes) {
            list.sortedWith(compareByDescending<JukeboxRequest> { it.votes }.thenBy { it.requestedAtMs })
        } else {
            list.sortedBy { it.requestedAtMs }
        }

    fun approveRequest(requestId: Long) {
        val target = _state.value.pendingRequests.firstOrNull { it.id == requestId } ?: return
        moveRequestToRecent(target, JukeboxRequestStatus.QUEUED)
        enqueueSong(target.song, playNext = false)
    }

    fun approvePlayNext(requestId: Long) {
        val target = _state.value.pendingRequests.firstOrNull { it.id == requestId } ?: return
        moveRequestToRecent(target, JukeboxRequestStatus.UP_NEXT)
        enqueueSong(target.song, playNext = true)
    }

    fun rejectRequest(requestId: Long) {
        val target = _state.value.pendingRequests.firstOrNull { it.id == requestId } ?: return
        moveRequestToRecent(target, JukeboxRequestStatus.DECLINED)
    }

    fun clearPending() {
        _state.update { it.copy(pendingRequests = emptyList()) }
    }

    fun skipCurrent() {
        val uiSkip = skipNextHandler
        if (uiSkip != null && isUiReadyProvider?.invoke() != false) {
            scope.launch(Dispatchers.Main) { uiSkip() }
            return
        }
        val ctx = appContext ?: return
        scope.launch(Dispatchers.Main) {
            withFallbackController(ctx) { controller ->
                if (controller.hasNextMediaItem()) controller.seekToNextMediaItem()
            }
        }
    }

    /** Queues a song straight into the active Jukebox party queue from Telegram remote control. */
    fun queueFromTelegram(song: Song, playNext: Boolean = false): Boolean {
        if (!_state.value.isRunning) return false
        val status = if (playNext) JukeboxRequestStatus.UP_NEXT else JukeboxRequestStatus.QUEUED
        val req = JukeboxRequest(
            id = nextRequestId.getAndIncrement(),
            song = song,
            requesterName = "Telegram DJ",
            requesterIp = "telegram",
            requestedAtMs = System.currentTimeMillis(),
            status = status,
            voters = setOf("telegram"),
        )
        _state.update { current ->
            current.copy(recentRequests = (listOf(req) + current.recentRequests).take(MAX_RECENT))
        }
        enqueueSong(song, playNext = playNext)
        return true
    }

    internal sealed class RequestOutcome {
        data class Accepted(val request: JukeboxRequest) : RequestOutcome()
        data class Rejected(val code: Int, val message: String) : RequestOutcome()
    }

    internal sealed class VoteOutcome {
        data class Updated(val votes: Int, val voted: Boolean) : VoteOutcome()
        data class Rejected(val code: Int, val message: String) : VoteOutcome()
    }

    internal sealed class ReactionOutcome {
        data class Accepted(val reaction: JukeboxReaction, val hypeCount: Int) : ReactionOutcome()
        data class Rejected(val code: Int, val message: String) : ReactionOutcome()
    }

    private fun submitGuestReaction(
        emoji: String,
        senderName: String,
        senderIp: String,
    ): ReactionOutcome {
        recordGuestSeen(senderIp)
        if (emoji !in ALLOWED_REACTIONS) {
            return ReactionOutcome.Rejected(400, "Unsupported reaction.")
        }
        val now = System.currentTimeMillis()
        val lastAt = guestLastReactAt[senderIp] ?: 0L
        if (now - lastAt < REACT_COOLDOWN_MS) {
            return ReactionOutcome.Rejected(429, "Easy on the hype button — wait a moment!")
        }
        guestLastReactAt[senderIp] = now
        val reaction = JukeboxReaction(
            id = nextReactionId.getAndIncrement(),
            emoji = emoji,
            senderName = senderName.ifBlank { "Guest" },
            atMs = now,
        )
        var newHype = 0
        _state.update { current ->
            newHype = current.hypeCount + 1
            current.copy(
                hypeCount = newHype,
                recentReactions = (listOf(reaction) + current.recentReactions).take(MAX_REACTIONS),
            )
        }
        return ReactionOutcome.Accepted(reaction, newHype)
    }

    private fun isPinRateLimited(ip: String): Boolean {
        val now = System.currentTimeMillis()
        val list = pinFailures[ip] ?: return false
        synchronized(list) {
            list.removeAll { now - it > PIN_WINDOW_MS }
            return list.size >= MAX_PIN_FAILURES
        }
    }

    private fun recordPinFailure(ip: String) {
        val now = System.currentTimeMillis()
        val list = pinFailures.computeIfAbsent(ip) { mutableListOf() }
        synchronized(list) {
            list.removeAll { now - it > PIN_WINDOW_MS }
            list.add(now)
        }
    }

    private fun toggleGuestVote(requestId: Long, voterIp: String): VoteOutcome {
        recordGuestSeen(voterIp)
        if (!_state.value.allowUpvotes) {
            return VoteOutcome.Rejected(403, "Voting is turned off by the host.")
        }
        val now = System.currentTimeMillis()
        val lastAt = guestLastVoteAt[voterIp] ?: 0L
        if (now - lastAt < VOTE_COOLDOWN_MS) {
            return VoteOutcome.Rejected(429, "Slow down a moment before voting again.")
        }
        guestLastVoteAt[voterIp] = now
        var updatedVotes = 0
        var updatedVoted = false
        var found = false
        _state.update { current ->
            val updatedList = current.pendingRequests.map { req ->
                if (req.id != requestId) {
                    req
                } else {
                    found = true
                    val alreadyVoted = voterIp in req.voters
                    val nextVoters = if (alreadyVoted) req.voters - voterIp else req.voters + voterIp
                    updatedVotes = nextVoters.size
                    updatedVoted = !alreadyVoted
                    req.copy(voters = nextVoters)
                }
            }
            if (!found) current
            else current.copy(pendingRequests = sortPending(updatedList, current.sortByVotes))
        }
        return if (found) {
            VoteOutcome.Updated(updatedVotes, updatedVoted)
        } else {
            VoteOutcome.Rejected(404, "That song is no longer waiting.")
        }
    }

    private fun submitGuestRequest(
        song: Song,
        requesterName: String,
        requesterIp: String,
    ): RequestOutcome {
        recordGuestSeen(requesterIp)
        val now = System.currentTimeMillis()
        val lastAt = guestLastRequestAt[requesterIp] ?: 0L
        if (now - lastAt < REQUEST_COOLDOWN_MS) {
            return RequestOutcome.Rejected(429, "Please wait a couple seconds before requesting again.")
        }
        val snapshot = _state.value
        val duplicatePending = snapshot.pendingRequests.any { it.song.videoId == song.videoId }
        if (duplicatePending) {
            return RequestOutcome.Rejected(409, "That song is already waiting in the request list.")
        }
        if (!snapshot.autoApprove && snapshot.pendingRequests.size >= MAX_PENDING) {
            return RequestOutcome.Rejected(429, "The request list is full right now.")
        }

        guestLastRequestAt[requesterIp] = now
        val auto = snapshot.autoApprove
        val request = JukeboxRequest(
            id = nextRequestId.getAndIncrement(),
            song = song,
            requesterName = requesterName,
            requesterIp = requesterIp,
            requestedAtMs = now,
            status = if (auto) JukeboxRequestStatus.QUEUED else JukeboxRequestStatus.PENDING,
            voters = setOf(requesterIp),
        )

        if (auto) {
            _state.update { current ->
                current.copy(
                    recentRequests = (listOf(request) + current.recentRequests).take(MAX_RECENT),
                )
            }
            enqueueSong(song, playNext = false)
        } else {
            _state.update { current ->
                current.copy(
                    pendingRequests = sortPending(current.pendingRequests + request, current.sortByVotes),
                )
            }
        }
        return RequestOutcome.Accepted(request)
    }

    private fun moveRequestToRecent(request: JukeboxRequest, newStatus: JukeboxRequestStatus) {
        val updated = request.copy(status = newStatus)
        _state.update { current ->
            current.copy(
                pendingRequests = current.pendingRequests.filterNot { it.id == request.id },
                recentRequests = (listOf(updated) + current.recentRequests).take(MAX_RECENT),
            )
        }
    }

    private fun enqueueSong(song: Song, playNext: Boolean) {
        val hasCurrentSong = currentSongProvider?.invoke() != null
        val uiReady = isUiReadyProvider?.invoke() != false
        if (uiReady) {
            if (!hasCurrentSong && playNowHandler != null) {
                scope.launch(Dispatchers.Main) { playNowHandler?.invoke(song) }
                return
            }
            val handler = if (playNext) playNextHandler else addToQueueHandler
            if (handler != null) {
                scope.launch(Dispatchers.Main) { handler(song) }
                return
            }
        }
        val ctx = appContext ?: return
        scope.launch(Dispatchers.Main) {
            withFallbackController(ctx) { controller ->
                if (controller.mediaItemCount == 0) {
                    controller.playSongs(listOf(song), 0)
                } else {
                    val insertAt = if (playNext) {
                        (controller.currentMediaItemIndex + 1).coerceAtMost(controller.mediaItemCount)
                    } else {
                        controller.mediaItemCount
                    }
                    controller.addMediaItem(insertAt, song.toMediaItem())
                }
                val currentSong = controller.currentMediaItem?.toSong()
                updateNowPlaying(currentSong, controller.isPlaying)
            }
        }
    }

    private suspend fun withFallbackController(
        context: Context,
        block: suspend (MediaController) -> Unit,
    ) {
        runCatching {
            val app = context.applicationContext
            val procInfo = android.app.ActivityManager.RunningAppProcessInfo()
            android.app.ActivityManager.getMyMemoryState(procInfo)
            val canStartFgs = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                procInfo.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
            if (canStartFgs) {
                runCatching {
                    ContextCompat.startForegroundService(app, Intent(app, PlaybackService::class.java))
                }
            }
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val controller = MediaController.Builder(app, token).buildAsync().await()
            try {
                block(controller)
            } finally {
                controller.release()
            }
        }.onFailure { err ->
            Log.w(TAG, "Fallback MediaController action failed", err)
        }
    }

    private fun recordGuestSeen(ip: String) {
        val now = System.currentTimeMillis()
        guestLastSeen[ip] = now
        val cutoff = now - GUEST_ACTIVE_MS
        guestLastSeen.entries.removeIf { it.value < cutoff }
        val activeCount = guestLastSeen.size
        if (_state.value.connectedGuestCount != activeCount) {
            _state.update { it.copy(connectedGuestCount = activeCount) }
        }
    }

    private fun verifyLoopback(port: Int): Boolean = runCatching {
        val conn = URL("http://127.0.0.1:$port/api/health").openConnection() as HttpURLConnection
        conn.connectTimeout = 1_500
        conn.readTimeout = 1_500
        conn.requestMethod = "GET"
        try {
            conn.responseCode == 200
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)

    private fun acquireWifiLock(context: Context) {
        runCatching {
            if (wifiLock?.isHeld == true) return
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "Pusic:QrJukebox").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseWifiLock() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun generateRandomString(alphabet: String, length: Int): String =
        buildString(length) {
            repeat(length) {
                append(alphabet[secureRandom.nextInt(alphabet.length)])
            }
        }

    /**
     * Collects all usable local IPv4 addresses, prioritizing Wi-Fi / Hotspot / Ethernet
     * and filtering out cellular carrier NAT (`rmnet`/`ccmni`), VPN (`tun`/`wg`), and virtual interfaces.
     */
    private fun detectLanAddresses(context: Context): List<JukeboxNetworkAddress> {
        val found = LinkedHashMap<String, Pair<Int, JukeboxNetworkAddress>>()

        // 1. Check active Wi-Fi/Ethernet network from ConnectivityManager first.
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val caps = network?.let { cm.getNetworkCapabilities(it) }
            val isWifiOrEth = caps != null && (
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                )
            if (isWifiOrEth) {
                val props = cm.getLinkProperties(network)
                val label = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) "Ethernet" else "Wi-Fi"
                props?.linkAddresses?.forEach { linkAddr ->
                    val addr = linkAddr.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: return@forEach
                        val isEmu = ip.startsWith("10.0.2.")
                        found[ip] = (if (isEmu) 4 else 0) to JukeboxNetworkAddress(
                            ip = ip,
                            label = if (isEmu) "Emulator" else label,
                            isEmulator = isEmu,
                        )
                    }
                }
            }
        }

        // 2. Enumerate NetworkInterfaces to also catch Hotspot/AP/tethering and secondary LANs.
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.lowercase()
                if (isBlockedInterface(name)) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr !is Inet4Address || addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
                    val ip = addr.hostAddress ?: continue
                    val isEmu = ip.startsWith("10.0.2.")
                    val isHotspot = name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") ||
                        ip.startsWith("192.168.43.") || ip.startsWith("192.168.137.") || ip.startsWith("172.20.10.")
                    val isWifi = name.startsWith("wlan")
                    val isEth = name.startsWith("eth")
                    val priority = when {
                        isEmu -> 4
                        isWifi -> 1
                        isHotspot -> 0
                        isEth -> 2
                        addr.isSiteLocalAddress -> 3
                        else -> continue
                    }
                    val label = when {
                        isEmu -> "Emulator"
                        isHotspot -> "Hotspot"
                        isWifi -> "Wi-Fi"
                        isEth -> "Ethernet"
                        else -> "LAN"
                    }
                    val existing = found[ip]
                    if (existing == null || priority < existing.first) {
                        found[ip] = priority to JukeboxNetworkAddress(ip = ip, label = label, isEmulator = isEmu)
                    }
                }
            }
        }

        return found.values.sortedBy { it.first }.map { it.second }
    }

    private fun isBlockedInterface(name: String): Boolean =
        name.startsWith("rmnet") ||
            name.startsWith("ccmni") ||
            name.startsWith("pdp") ||
            name.startsWith("tun") ||
            name.startsWith("ppp") ||
            name.startsWith("wg") ||
            name.startsWith("p2p") ||
            name.startsWith("dummy") ||
            name.startsWith("veth") ||
            name.startsWith("clat") ||
            name.startsWith("v4-") ||
            name.startsWith("lo")
}

package com.music.bitchord.data.jukebox

import android.util.Log
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight local Wi-Fi HTTP/1.1 server for Live Link / QR Jukebox mode.
 *
 * Security design:
 * - Every API route (except `/api/health` and rate-limited `/api/unlock`) requires the session token
 *   via `?t=`, `X-Jukebox-Token` header, or `HttpOnly; SameSite=Lax` session cookie.
 * - All token and room-code comparisons use constant-time equality.
 * - Request headers, body sizes (Content-Length & chunked), query/name lengths, and concurrent
 *   connections are strictly bounded.
 * - Guest web UI uses safe DOM APIs (`createElement`/`textContent`) and validates image URL schemes.
 * - No wildcard CORS headers are returned.
 */
internal class JukeboxServer(
    private val preferredPort: Int,
    private val tokenProvider: () -> String,
    private val roomCodeProvider: () -> String,
    private val onCheckPinRateLimit: (String) -> Boolean,
    private val onRecordPinFailure: (String) -> Unit,
    private val onGuestPing: (String) -> Unit,
    private val stateProvider: () -> JukeboxState,
    private val onSongRequest: (song: Song, requesterName: String, requesterIp: String) -> JukeboxManager.RequestOutcome,
    private val onVote: (requestId: Long, voterIp: String) -> JukeboxManager.VoteOutcome,
    private val onReact: (emoji: String, senderName: String, senderIp: String) -> JukeboxManager.ReactionOutcome,
) {
    private val running = AtomicBoolean(false)
    private val connectionPermits = Semaphore(MAX_CONCURRENT_CONNECTIONS)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workers: ExecutorService? = null

    val boundPort: Int
        get() = serverSocket?.localPort ?: 0

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val socket = openServerSocket(preferredPort)
        serverSocket = socket
        workers = Executors.newFixedThreadPool(MAX_CONCURRENT_CONNECTIONS)
        acceptThread = Thread({
            while (running.get()) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                if (!connectionPermits.tryAcquire()) {
                    runCatching { client.close() }
                    continue
                }
                workers?.execute {
                    try {
                        handleClient(client)
                    } catch (e: Exception) {
                        Log.d(TAG, "Client handler ended: ${e.message}")
                    } finally {
                        runCatching { client.close() }
                        connectionPermits.release()
                    }
                }
            }
        }, "JukeboxAccept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        workers?.shutdownNow()
        runCatching { workers?.awaitTermination(500, TimeUnit.MILLISECONDS) }
        workers = null
        acceptThread = null
    }

    private fun openServerSocket(preferred: Int): ServerSocket =
        runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress("0.0.0.0", preferred), 32)
            }
        }.getOrElse {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress("0.0.0.0", 0), 32)
            }
        }

    private fun handleClient(socket: Socket) {
        socket.soTimeout = SOCKET_TIMEOUT_MS
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()

        val requestLine = readLineLimited(input, MAX_REQUEST_LINE_BYTES) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) {
            writeJson(output, 400, "Bad Request", JSONObject().put("error", "Malformed request"))
            return
        }
        val method = parts[0].uppercase()
        val rawTarget = parts[1]

        val headers = HashMap<String, String>()
        var headerCount = 0
        while (headerCount < MAX_HEADERS) {
            val line = readLineLimited(input, MAX_HEADER_LINE_BYTES) ?: return
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase()] =
                    line.substring(colon + 1).trim()
            }
            headerCount++
        }

        val qIdx = rawTarget.indexOf('?')
        val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
        val query = if (qIdx >= 0) parseQuery(rawTarget.substring(qIdx + 1)) else emptyMap()
        val clientIp = socket.inetAddress?.hostAddress ?: "guest"

        if (method == "GET" && path == "/favicon.ico") {
            writeEmpty(output, 204, "No Content")
            return
        }
        if (method == "GET" && path == "/api/health") {
            writeJson(output, 200, "OK", JSONObject().put("ok", true))
            return
        }
        if (method == "POST" && path == "/api/unlock") {
            val bodyBytes = readRequestBody(input, headers, MAX_VOTE_BODY_BYTES)
            if (bodyBytes == null) {
                writeJson(output, 400, "Bad Request", JSONObject().put("error", "Invalid request body."))
                return
            }
            handleUnlock(output, bodyBytes, clientIp)
            return
        }

        val cookies = parseCookies(headers["cookie"])
        val suppliedToken = headers["x-jukebox-token"]
            ?.takeIf { it.isNotEmpty() }
            ?: query["t"]?.takeIf { it.isNotEmpty() }
            ?: cookies[SESSION_COOKIE].orEmpty()
        val expectedToken = tokenProvider()
        val tokenValid = expectedToken.isNotEmpty() && constantTimeEquals(suppliedToken, expectedToken)

        if (!tokenValid) {
            if (method == "GET" && (path == "/" || path == "/index.html")) {
                writeHtml(output, 200, "OK", JOIN_CODE_HTML, setSessionCookie = null)
            } else {
                writeJson(output, 403, "Forbidden", JSONObject().put("error", "Session locked. Scan the QR code or enter the room code."))
            }
            return
        }

        onGuestPing(clientIp)

        when {
            method == "GET" && (path == "/" || path == "/index.html") -> {
                writeHtml(output, 200, "OK", GUEST_PAGE_HTML, setSessionCookie = expectedToken)
            }
            method == "GET" && path == "/api/state" -> {
                writeJson(output, 200, "OK", buildStateJson(stateProvider(), clientIp))
            }
            method == "GET" && path == "/api/search" -> {
                val searchQuery = query["q"].orEmpty().trim().take(MAX_QUERY_CHARS)
                if (searchQuery.isEmpty()) {
                    writeJson(output, 200, "OK", JSONObject().put("results", JSONArray()))
                    return
                }
                when (val outcome = searchSongsBounded(searchQuery)) {
                    is SearchOutcome.Success -> {
                        writeJson(output, 200, "OK", JSONObject().put("results", outcome.results))
                    }
                    is SearchOutcome.Failure -> {
                        writeJson(output, 502, "Bad Gateway", JSONObject().put("error", outcome.message))
                    }
                }
            }
            method == "POST" && path == "/api/request" -> {
                val bodyBytes = readRequestBody(input, headers, MAX_BODY_BYTES)
                if (bodyBytes == null) {
                    writeJson(output, 413, "Payload Too Large", JSONObject().put("error", "Invalid request size."))
                    return
                }
                handleSongRequest(output, bodyBytes, clientIp)
            }
            method == "POST" && path == "/api/vote" -> {
                val bodyBytes = readRequestBody(input, headers, MAX_VOTE_BODY_BYTES)
                if (bodyBytes == null) {
                    writeJson(output, 413, "Payload Too Large", JSONObject().put("error", "Invalid vote payload."))
                    return
                }
                handleVote(output, bodyBytes, clientIp)
            }
            method == "POST" && path == "/api/react" -> {
                val bodyBytes = readRequestBody(input, headers, MAX_VOTE_BODY_BYTES)
                if (bodyBytes == null) {
                    writeJson(output, 413, "Payload Too Large", JSONObject().put("error", "Invalid reaction payload."))
                    return
                }
                handleReact(output, bodyBytes, clientIp)
            }
            else -> {
                writeJson(output, 404, "Not Found", JSONObject().put("error", "Not found"))
            }
        }
    }

    private fun handleUnlock(output: OutputStream, bodyBytes: ByteArray, clientIp: String) {
        if (onCheckPinRateLimit(clientIp)) {
            writeJson(output, 429, "Too Many Requests", JSONObject().put("error", "Too many attempts. Wait a minute and try again."))
            return
        }
        val json = runCatching { JSONObject(String(bodyBytes, StandardCharsets.UTF_8)) }.getOrNull()
        val entered = json?.optString("code", "").orEmpty().trim().uppercase().take(12)
        val expectedCode = roomCodeProvider().uppercase()
        val expectedToken = tokenProvider()
        if (entered.isEmpty() || expectedCode.isEmpty() || !constantTimeEquals(entered, expectedCode)) {
            onRecordPinFailure(clientIp)
            writeJson(output, 403, "Forbidden", JSONObject().put("error", "Wrong room code. Check the host phone."))
            return
        }
        onGuestPing(clientIp)
        writeJson(
            output,
            200,
            "OK",
            JSONObject().put("ok", true).put("token", expectedToken),
            setSessionCookie = expectedToken,
        )
    }

    private fun handleVote(output: OutputStream, bodyBytes: ByteArray, clientIp: String) {
        val json = runCatching { JSONObject(String(bodyBytes, StandardCharsets.UTF_8)) }.getOrNull()
        val requestId = json?.optLong("id", -1L) ?: -1L
        if (requestId <= 0L) {
            writeJson(output, 400, "Bad Request", JSONObject().put("error", "Invalid request ID."))
            return
        }
        when (val outcome = onVote(requestId, clientIp)) {
            is JukeboxManager.VoteOutcome.Updated -> {
                writeJson(
                    output,
                    200,
                    "OK",
                    JSONObject()
                        .put("ok", true)
                        .put("id", requestId)
                        .put("votes", outcome.votes)
                        .put("voted", outcome.voted),
                )
            }
            is JukeboxManager.VoteOutcome.Rejected -> {
                val reason = when (outcome.code) {
                    403 -> "Forbidden"
                    404 -> "Not Found"
                    429 -> "Too Many Requests"
                    else -> "Bad Request"
                }
                writeJson(output, outcome.code, reason, JSONObject().put("error", outcome.message))
            }
        }
    }

    private fun handleReact(output: OutputStream, bodyBytes: ByteArray, clientIp: String) {
        val json = runCatching { JSONObject(String(bodyBytes, StandardCharsets.UTF_8)) }.getOrNull()
        val emoji = json?.optString("emoji", "").orEmpty().trim().take(8)
        val rawGuest = sanitizeText(json?.optString("guest", "").orEmpty(), MAX_GUEST_NAME_CHARS)
        val guestName = if (rawGuest.isEmpty()) "Guest" else rawGuest
        when (val outcome = onReact(emoji, guestName, clientIp)) {
            is JukeboxManager.ReactionOutcome.Accepted -> {
                writeJson(
                    output,
                    200,
                    "OK",
                    JSONObject()
                        .put("ok", true)
                        .put("id", outcome.reaction.id)
                        .put("emoji", outcome.reaction.emoji)
                        .put("sender", outcome.reaction.senderName)
                        .put("hypeCount", outcome.hypeCount),
                )
            }
            is JukeboxManager.ReactionOutcome.Rejected -> {
                val reason = if (outcome.code == 429) "Too Many Requests" else "Bad Request"
                writeJson(output, outcome.code, reason, JSONObject().put("error", outcome.message))
            }
        }
    }

    private fun handleSongRequest(output: OutputStream, bodyBytes: ByteArray, clientIp: String) {
        val json = runCatching { JSONObject(String(bodyBytes, StandardCharsets.UTF_8)) }.getOrNull()
        if (json == null) {
            writeJson(output, 400, "Bad Request", JSONObject().put("error", "Invalid JSON body."))
            return
        }
        val videoId = json.optString("videoId", "").trim()
        if (!VIDEO_ID_REGEX.matches(videoId)) {
            writeJson(output, 400, "Bad Request", JSONObject().put("error", "Invalid song ID."))
            return
        }
        val title = sanitizeText(json.optString("title", ""), MAX_TITLE_CHARS)
        val artist = sanitizeText(json.optString("artist", ""), MAX_ARTIST_CHARS)
        if (title.isEmpty()) {
            writeJson(output, 400, "Bad Request", JSONObject().put("error", "Song title is required."))
            return
        }
        val rawGuest = sanitizeText(json.optString("guest", ""), MAX_GUEST_NAME_CHARS)
        val guestName = if (rawGuest.isEmpty()) "Guest" else rawGuest
        val durationText = sanitizeText(json.optString("duration", ""), 16).ifEmpty { null }
        val thumb = safeHttpUrl(json.optString("thumbnailUrl", ""))

        val song = Song(
            videoId = videoId,
            title = title,
            artist = artist.ifEmpty { "Unknown artist" },
            thumbnailUrl = thumb,
            durationText = durationText,
        )

        when (val outcome = onSongRequest(song, guestName, clientIp)) {
            is JukeboxManager.RequestOutcome.Accepted -> {
                val r = outcome.request
                writeJson(
                    output,
                    201,
                    "Created",
                    JSONObject()
                        .put("ok", true)
                        .put("id", r.id)
                        .put("status", r.status.name.lowercase()),
                )
            }
            is JukeboxManager.RequestOutcome.Rejected -> {
                writeJson(
                    output,
                    outcome.code,
                    if (outcome.code == 429) "Too Many Requests" else "Conflict",
                    JSONObject().put("error", outcome.message),
                )
            }
        }
    }

    private sealed interface SearchOutcome {
        data class Success(val results: JSONArray) : SearchOutcome
        data class Failure(val message: String) : SearchOutcome
    }

    /**
     * Searches YouTube Music using the same signed-in path as the app's own Search screen first,
     * then falls back through unfiltered, anonymous, typeahead, and video searches so guest
     * requests work reliably even on unsigned sessions, strict filters, or slow connections.
     */
    private fun searchSongsBounded(query: String): SearchOutcome {
        val startedAt = System.currentTimeMillis()
        var anySucceeded = false
        var lastError: Throwable? = null
        val collected = LinkedHashMap<String, Song>()

        fun remainingMs(): Long = (TOTAL_SEARCH_TIMEOUT_MS - (System.currentTimeMillis() - startedAt)).coerceAtLeast(0L)

        fun addRows(rows: List<SearchResult>) {
            for (hit in rows) {
                if (collected.size >= MAX_SEARCH_RESULTS) break
                val song = when (hit) {
                    is SearchResult.TopTrack -> hit.song
                    is SearchResult.Track -> hit.song
                    is SearchResult.Browse -> null
                } ?: continue
                if (!VIDEO_ID_REGEX.matches(song.videoId)) continue
                collected.putIfAbsent(song.videoId, song)
            }
        }

        fun runAttempt(label: String, block: suspend () -> Result<List<SearchResult>>) {
            val budget = minOf(PER_ATTEMPT_TIMEOUT_MS, remainingMs())
            if (budget < 1_000L) return
            val result = runCatching {
                runBlocking {
                    withTimeoutOrNull(budget) { block() }
                }
            }
            val inner = result.getOrNull()
            if (inner == null) {
                val err = result.exceptionOrNull() ?: IllegalStateException("$label timed out")
                lastError = err
                Log.w(TAG, "Jukebox search attempt '$label' failed/timed out: ${err.message}")
                return
            }
            inner.onSuccess { rows ->
                anySucceeded = true
                addRows(rows)
                Log.d(TAG, "Jukebox search '$label' returned ${rows.size} rows (${collected.size} usable)")
            }.onFailure { err ->
                lastError = err
                Log.w(TAG, "Jukebox search '$label' error: ${err.message}")
            }
        }

        fun isOfflineError(t: Throwable?): Boolean {
            var cur = t
            while (cur != null) {
                if (cur is java.net.UnknownHostException ||
                    cur is java.net.NoRouteToHostException
                ) {
                    return true
                }
                cur = cur.cause
            }
            return false
        }

        // 1. Primary: match MainViewModel's working search call (uses session cookie when signed in).
        runAttempt("songs_auth") {
            YtMusicRepository.searchPage(query, SearchFilter.SONGS, anonymous = false).map { it.rows }
        }
        // 2. Fallback: unfiltered All search (catches TopTrack / remixes / artist top songs).
        if (collected.isEmpty() && !isOfflineError(lastError)) {
            runAttempt("all_auth") {
                YtMusicRepository.searchPage(query, SearchFilter.ALL, anonymous = false).map { it.rows }
            }
        }
        // 3. Fallback: anonymous Songs search (works if host session cookie is stale or rejected).
        if (collected.isEmpty() && !isOfflineError(lastError)) {
            runAttempt("songs_anon") {
                YtMusicRepository.searchPage(query, SearchFilter.SONGS, anonymous = true).map { it.rows }
            }
        }
        // 4. Fallback: anonymous All search.
        if (collected.isEmpty() && !isOfflineError(lastError)) {
            runAttempt("all_anon") {
                YtMusicRepository.searchPage(query, SearchFilter.ALL, anonymous = true).map { it.rows }
            }
        }
        // 5. Fallback: typeahead cards (fast lightweight endpoint).
        if (collected.isEmpty() && !isOfflineError(lastError)) {
            runAttempt("typeahead") {
                YtMusicRepository.searchTypeahead(query).map { it.rows }
            }
        }
        // 6. Final fallback: Videos filter for YouTube-only uploads, covers, and live tracks.
        if (collected.isEmpty() && !isOfflineError(lastError)) {
            runAttempt("videos_auth") {
                YtMusicRepository.searchPage(query, SearchFilter.VIDEOS, anonymous = false).map { it.rows }
            }
        }

        if (collected.isNotEmpty()) {
            val arr = JSONArray()
            for (song in collected.values) {
                arr.put(
                    JSONObject()
                        .put("videoId", song.videoId)
                        .put("title", song.title)
                        .put("artist", song.artist)
                        .put("duration", song.durationText.orEmpty())
                        .put("thumbnailUrl", safeHttpUrl(song.thumbnailUrl).orEmpty()),
                )
            }
            return SearchOutcome.Success(arr)
        }

        if (anySucceeded) {
            return SearchOutcome.Success(JSONArray())
        }

        val errMsg = when {
            isOfflineError(lastError) ->
                "Host phone appears offline. Connect it to the internet and try again."
            lastError?.message?.contains("timed out", ignoreCase = true) == true ->
                "Search timed out on the host phone. Check its internet and try again."
            else ->
                "Host phone couldn't reach YouTube Music right now. Check its internet connection and try again."
        }
        return SearchOutcome.Failure(errMsg)
    }

    private fun buildStateJson(state: JukeboxState, clientIp: String): JSONObject {
        val now = JSONObject()
            .put("title", state.nowPlaying.title)
            .put("artist", state.nowPlaying.artist)
            .put("thumbnailUrl", safeHttpUrl(state.nowPlaying.thumbnailUrl).orEmpty())
            .put("isPlaying", state.nowPlaying.isPlaying)

        val pending = JSONArray()
        state.pendingRequests.take(20).forEach { req ->
            pending.put(
                JSONObject()
                    .put("id", req.id)
                    .put("title", req.song.title)
                    .put("artist", req.song.artist)
                    .put("guest", req.requesterName)
                    .put("mine", req.requesterIp == clientIp)
                    .put("votes", req.votes)
                    .put("voted", clientIp in req.voters)
                    .put("status", req.status.name.lowercase()),
            )
        }

        val recent = JSONArray()
        state.recentRequests.take(10).forEach { req ->
            recent.put(
                JSONObject()
                    .put("id", req.id)
                    .put("title", req.song.title)
                    .put("artist", req.song.artist)
                    .put("guest", req.requesterName)
                    .put("mine", req.requesterIp == clientIp)
                    .put("status", req.status.name.lowercase()),
            )
        }

        val reactions = JSONArray()
        state.recentReactions.take(10).forEach { rx ->
            reactions.put(
                JSONObject()
                    .put("id", rx.id)
                    .put("emoji", rx.emoji)
                    .put("sender", rx.senderName)
                    .put("atMs", rx.atMs),
            )
        }

        return JSONObject()
            .put("nowPlaying", now)
            .put("autoApprove", state.autoApprove)
            .put("allowUpvotes", state.allowUpvotes)
            .put("sortByVotes", state.sortByVotes)
            .put("theme", state.theme.id)
            .put("guestCount", state.connectedGuestCount)
            .put("hypeCount", state.hypeCount)
            .put("reactions", reactions)
            .put("pending", pending)
            .put("recent", recent)
    }

    private fun writeEmpty(output: OutputStream, status: Int, reason: String) {
        val headers = "HTTP/1.1 $status $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }

    private fun writeHtml(
        output: OutputStream,
        status: Int,
        reason: String,
        html: String,
        setSessionCookie: String?,
    ) {
        val bytes = html.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Content-Security-Policy: default-src 'self'; img-src https: http: data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'\r\n")
            if (!setSessionCookie.isNullOrEmpty()) {
                append("Set-Cookie: ").append(SESSION_COOKIE).append('=').append(setSessionCookie)
                    .append("; Path=/; HttpOnly; SameSite=Lax\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun writeJson(
        output: OutputStream,
        status: Int,
        reason: String,
        json: JSONObject,
        setSessionCookie: String? = null,
    ) {
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            if (!setSessionCookie.isNullOrEmpty()) {
                append("Set-Cookie: ").append(SESSION_COOKIE).append('=').append(setSessionCookie)
                    .append("; Path=/; HttpOnly; SameSite=Lax\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun readRequestBody(
        input: BufferedInputStream,
        headers: Map<String, String>,
        maxBytes: Int,
    ): ByteArray? {
        val transferEncoding = headers["transfer-encoding"].orEmpty().lowercase()
        if (transferEncoding.contains("chunked")) {
            val out = ByteArrayOutputStream()
            while (true) {
                val sizeLine = readLineLimited(input, 64)?.trim() ?: return null
                val semi = sizeLine.indexOf(';')
                val hex = if (semi >= 0) sizeLine.substring(0, semi).trim() else sizeLine
                val chunkSize = hex.toIntOrNull(16) ?: return null
                if (chunkSize == 0) break
                if (chunkSize < 0 || out.size() + chunkSize > maxBytes) return null
                val chunk = readExactBytes(input, chunkSize) ?: return null
                out.write(chunk)
                readLineLimited(input, 8) // trailing CRLF
            }
            return out.toByteArray()
        }
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength <= 0 || contentLength > maxBytes) return null
        return readExactBytes(input, contentLength)
    }

    private fun parseCookies(header: String?): Map<String, String> {
        if (header.isNullOrBlank()) return emptyMap()
        val result = HashMap<String, String>()
        for (part in header.split(';')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val k = part.substring(0, eq).trim()
            val v = part.substring(eq + 1).trim()
            if (k.length <= 32 && v.length <= 128) result[k] = v
        }
        return result
    }

    private fun parseQuery(raw: String): Map<String, String> {
        val result = HashMap<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) pair.substring(0, eq) else pair
            val value = if (eq >= 0) pair.substring(eq + 1) else ""
            val decodedKey = runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key)
            val decodedValue = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            if (decodedKey.length <= 32 && decodedValue.length <= 200) {
                result[decodedKey] = decodedValue
            }
        }
        return result
    }

    private fun readLineLimited(input: BufferedInputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream()
        var total = 0
        while (total < MAX_DRAIN_LINE_BYTES) {
            val b = input.read()
            if (b == -1) return if (out.size() == 0) null else out.toString(StandardCharsets.UTF_8.name())
            if (b == '\n'.code) break
            if (b != '\r'.code && out.size() < maxBytes) out.write(b)
            total++
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray? {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read <= 0) return null
            offset += read
        }
        return buffer
    }

    private fun sanitizeText(raw: String, maxLen: Int): String =
        raw.replace(CONTROL_CHARS_REGEX, " ").trim().take(maxLen)

    private fun safeHttpUrl(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.length > 512) return null
        return if (value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("http://", ignoreCase = true)
        ) {
            value
        } else {
            null
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(
            a.toByteArray(StandardCharsets.UTF_8),
            b.toByteArray(StandardCharsets.UTF_8),
        )

    private companion object {
        const val TAG = "JukeboxServer"
        const val SESSION_COOKIE = "pusic_jb"
        const val MAX_CONCURRENT_CONNECTIONS = 16
        const val SOCKET_TIMEOUT_MS = 15_000
        const val PER_ATTEMPT_TIMEOUT_MS = 8_000L
        const val TOTAL_SEARCH_TIMEOUT_MS = 18_000L
        const val MAX_REQUEST_LINE_BYTES = 2048
        const val MAX_HEADER_LINE_BYTES = 4096
        const val MAX_DRAIN_LINE_BYTES = 16 * 1024
        const val MAX_HEADERS = 80
        const val MAX_BODY_BYTES = 8 * 1024
        const val MAX_VOTE_BODY_BYTES = 1024
        const val MAX_QUERY_CHARS = 80
        const val MAX_TITLE_CHARS = 120
        const val MAX_ARTIST_CHARS = 100
        const val MAX_GUEST_NAME_CHARS = 24
        const val MAX_SEARCH_RESULTS = 15

        val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,20}$")
        val CONTROL_CHARS_REGEX = Regex("[\\p{Cntrl}]")

        const val JOIN_CODE_HTML = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>Join Pusic Jukebox</title>
<style>
:root{color-scheme:dark;--bg:#070a10;--card:rgba(19,23,34,.92);--card2:#1b2232;--line:rgba(255,255,255,.12);--text:#f5f7fa;--muted:#9aa3b2;--accent:#7c9cff;--bad:#f87171}
*{box-sizing:border-box}
body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:radial-gradient(circle at 50% 0%,#1f2d52 0%,var(--bg) 60%);color:var(--text);min-height:100vh;display:flex;align-items:center;justify-content:center;padding:20px}
.card{width:100%;max-width:370px;background:var(--card);border:1px solid var(--line);border-radius:26px;padding:26px 22px;text-align:center;box-shadow:0 24px 60px rgba(0,0,0,.55),inset 0 1px 0 rgba(255,255,255,.08)}
.crest{width:58px;height:58px;margin:0 auto 14px;border-radius:18px;background:linear-gradient(135deg,rgba(124,156,255,.28),rgba(192,132,252,.22));border:1px solid rgba(124,156,255,.45);display:flex;align-items:center;justify-content:center;font-size:26px;box-shadow:0 0 28px rgba(124,156,255,.22)}
h1{font-size:22px;margin:0 0 6px;letter-spacing:-.02em}
p{font-size:14px;color:var(--muted);margin:0 0 20px;line-height:1.45}
input{width:100%;background:var(--card2);border:1px solid var(--line);color:var(--text);border-radius:16px;padding:15px;font-size:22px;font-weight:800;letter-spacing:.28em;text-align:center;text-transform:uppercase;outline:none;transition:border-color .18s,box-shadow .18s}
input:focus{border-color:var(--accent);box-shadow:0 0 0 3px rgba(124,156,255,.18)}
button{margin-top:14px;width:100%;background:linear-gradient(135deg,var(--accent),#9bb5ff);color:#090b0f;font-weight:800;font-size:15px;border:0;border-radius:15px;min-height:50px;cursor:pointer;box-shadow:0 10px 24px rgba(124,156,255,.25);transition:transform .12s ease}
button:active{transform:scale(.98)}
.err{margin-top:12px;font-size:13px;color:var(--bad);min-height:18px}
</style>
</head>
<body>
<div class="card">
  <div class="crest" aria-hidden="true">🎵</div>
  <h1>Pusic Live Jukebox</h1>
  <p>Enter the 6-character room code on the host screen to drop tracks and vote.</p>
  <input id="codeInput" type="text" maxlength="6" autocomplete="off" placeholder="ABC123">
  <button id="joinBtn" type="button">Enter Party Room</button>
  <div class="err" id="err"></div>
</div>
<script>
(function(){
  const input = document.getElementById('codeInput');
  const btn = document.getElementById('joinBtn');
  const err = document.getElementById('err');
  async function join(){
    const code = input.value.trim().toUpperCase();
    if (code.length < 4){ err.textContent = 'Enter the 6-character room code.'; return; }
    btn.disabled = true;
    err.textContent = '';
    try {
      const res = await fetch('/api/unlock', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({code})
      });
      const data = await res.json();
      if (!res.ok){
        err.textContent = data.error || 'Could not join room.';
        btn.disabled = false;
        return;
      }
      window.location.href = '/?t=' + encodeURIComponent(data.token);
    } catch (e) {
      err.textContent = 'Could not reach host phone.';
      btn.disabled = false;
    }
  }
  btn.addEventListener('click', join);
  input.addEventListener('keydown', e => { if (e.key === 'Enter') join(); });
})();
</script>
</body>
</html>"""

        const val GUEST_PAGE_HTML = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>Pusic Live Jukebox</title>
<style>
:root{color-scheme:dark;--bg:#080a10;--glow:#1d2b4f;--glow2:#2a194d;--card:rgba(19,24,36,.88);--card2:rgba(28,36,54,.92);--line:rgba(255,255,255,.1);--text:#f5f7fa;--muted:#9aa5b8;--accent:#7c9cff;--accentSoft:rgba(124,156,255,.18);--gold:#fbbf24;--ok:#34d399;--bad:#f87171}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;position:relative;overflow-x:hidden;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background-color:var(--bg);background-image:radial-gradient(circle at 18% -4%,var(--glow) 0%,transparent 52%),radial-gradient(circle at 88% 18%,var(--glow2) 0%,transparent 48%),linear-gradient(180deg,var(--bg) 0%,#05070b 100%);background-attachment:fixed;color:var(--text);min-height:100vh;padding:14px 14px 56px;transition:background .35s ease}
body::after{content:"";position:fixed;inset:0;pointer-events:none;z-index:0;background:radial-gradient(circle at 50% 0%,var(--accentSoft) 0%,transparent 55%);opacity:.65;animation:stagePulse 5.5s ease-in-out infinite alternate}
@keyframes stagePulse{0%{opacity:.45;transform:scale(.98)}100%{opacity:.85;transform:scale(1.04)}}
body.theme-doomsday{background-color:#090d0c;background-image:radial-gradient(circle at 50% -6%,rgba(46,232,138,.26) 0%,rgba(14,61,39,.36) 34%,transparent 64%),radial-gradient(circle at 86% 78%,rgba(246,196,83,.11) 0%,transparent 42%),repeating-linear-gradient(135deg,rgba(46,232,138,.034) 0 1px,transparent 1px 28px),linear-gradient(180deg,#0c1411 0%,#090d0c 55%,#060908 100%);background-attachment:fixed}
body.theme-doomsday::after{background:radial-gradient(circle at 50% 40%,rgba(46,232,138,.14) 0%,transparent 58%);animation:doomPulse 4.5s ease-in-out infinite alternate}
@keyframes doomPulse{0%{opacity:.55;transform:scale(.97)}100%{opacity:1;transform:scale(1.04)}}

.fxLayer{position:fixed;inset:0;pointer-events:none;z-index:30;overflow:hidden}
.fxEmoji{position:absolute;bottom:18%;font-size:26px;will-change:transform,opacity;animation:floatUp 1.65s cubic-bezier(.16,.84,.44,1) forwards;filter:drop-shadow(0 6px 14px rgba(0,0,0,.55))}
@keyframes floatUp{0%{transform:translate3d(0,0,0) scale(.6);opacity:0}18%{opacity:1;transform:translate3d(var(--dx1), -28px,0) scale(1.22)}100%{opacity:0;transform:translate3d(var(--dx2), -240px,0) scale(.92)}}

.wrap{position:relative;z-index:1;max-width:500px;margin:0 auto;display:flex;flex-direction:column;gap:14px}
.top{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:4px 2px}
.brandWrap{display:flex;align-items:center;gap:10px;min-width:0}
.brandBadge{width:38px;height:38px;border-radius:12px;background:var(--accentSoft);border:1px solid rgba(255,255,255,.16);display:flex;align-items:center;justify-content:center;font-size:18px;box-shadow:0 6px 18px rgba(0,0,0,.35)}
.brand{font-weight:800;font-size:18px;letter-spacing:-.02em;line-height:1.1}
.brandSub{font-size:11px;color:var(--muted);font-weight:600;margin-top:2px}
body.theme-doomsday .brand{letter-spacing:.01em;text-shadow:0 0 18px rgba(46,232,138,.35)}

.pill{display:inline-flex;align-items:center;gap:6px;font-size:11px;font-weight:700;padding:6px 11px;border-radius:999px;background:var(--accentSoft);color:var(--accent);border:1px solid rgba(255,255,255,.14);white-space:nowrap}
.liveDot{width:7px;height:7px;border-radius:50%;background:var(--accent);box-shadow:0 0 10px var(--accent);animation:blink 1.6s ease-in-out infinite}
@keyframes blink{0%,100%{opacity:1;transform:scale(1)}50%{opacity:.45;transform:scale(.82)}}
body.theme-doomsday .pill{border-color:rgba(46,232,138,.45);box-shadow:0 0 16px rgba(46,232,138,.18)}

.statsBar{display:grid;grid-template-columns:repeat(3,1fr);gap:8px}
.statChip{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:9px 10px;display:flex;flex-direction:column;gap:2px;backdrop-filter:blur(10px)}
.statVal{font-size:15px;font-weight:800;color:var(--text);display:flex;align-items:center;gap:5px}
.statLbl{font-size:10px;text-transform:uppercase;letter-spacing:.07em;color:var(--muted);font-weight:700}

.card{position:relative;overflow:hidden;background:var(--card);border:1px solid var(--line);border-radius:20px;padding:15px;box-shadow:0 14px 34px rgba(0,0,0,.32);backdrop-filter:blur(12px)}
body.theme-doomsday .card{background:linear-gradient(160deg,rgba(20,30,27,.94) 0%,rgba(14,21,18,.96) 100%);border-color:rgba(46,232,138,.26);box-shadow:0 14px 32px rgba(0,0,0,.48),inset 0 1px 0 rgba(46,232,138,.14)}

.stageCard{padding:16px}
.stageBg{position:absolute;inset:-24px;width:calc(100% + 48px);height:calc(100% + 48px);object-fit:cover;filter:blur(28px) saturate(1.5);opacity:0;transition:opacity .45s ease;pointer-events:none;z-index:0}
.stageBg.visible{opacity:.28}
.stageShade{position:absolute;inset:0;background:linear-gradient(180deg,rgba(8,10,16,.45) 0%,rgba(8,10,16,.84) 100%);pointer-events:none;z-index:0}
.stageInner{position:relative;z-index:1}

.labelRow{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:10px}
.label{font-size:11px;text-transform:uppercase;letter-spacing:.09em;color:var(--muted);font-weight:700;display:flex;align-items:center;gap:6px}
.hint{font-size:11px;color:var(--accent);font-weight:700}

.eq{display:inline-flex;align-items:flex-end;gap:2.5px;height:13px}
.eq span{width:2.5px;border-radius:99px;background:var(--accent);height:4px}
.eq.active span{animation:eqBounce .85s ease-in-out infinite}
.eq.active span:nth-child(2){animation-delay:.18s}
.eq.active span:nth-child(3){animation-delay:.36s}
.eq.active span:nth-child(4){animation-delay:.52s}
@keyframes eqBounce{0%,100%{height:4px;opacity:.65}50%{height:13px;opacity:1}}

.np{display:flex;align-items:center;gap:14px}
.artRing{position:relative;width:68px;height:68px;flex:0 0 68px;border-radius:16px;padding:2px;background:linear-gradient(135deg,var(--accent),rgba(255,255,255,.15));box-shadow:0 10px 24px rgba(0,0,0,.45)}
.artRing.playing{animation:ringGlow 2.4s ease-in-out infinite alternate}
@keyframes ringGlow{0%{box-shadow:0 8px 20px rgba(0,0,0,.45)}100%{box-shadow:0 0 26px var(--accentSoft)}}
.art{width:100%;height:100%;border-radius:14px;background:var(--card2);object-fit:cover;display:block}
.artPlaceholder{position:absolute;inset:2px;border-radius:14px;background:var(--card2);display:flex;align-items:center;justify-content:center;font-size:26px}
.meta{min-width:0;flex:1}
.title{font-size:16px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;letter-spacing:-.01em}
.sub{font-size:13px;color:var(--muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:3px}
.stageStatus{display:inline-flex;align-items:center;gap:6px;margin-top:7px;font-size:11px;font-weight:700;color:var(--accent)}

.hypeBar{margin-top:14px;padding-top:12px;border-top:1px solid rgba(255,255,255,.08);display:flex;flex-direction:column;gap:8px}
.reactRow{display:flex;gap:7px}
button.reactBtn{flex:1;min-height:42px;padding:0;border-radius:13px;background:rgba(255,255,255,.06);border:1px solid var(--line);color:var(--text);font-size:18px;display:flex;align-items:center;justify-content:center;cursor:pointer;transition:transform .12s ease,background .15s ease,border-color .15s ease}
button.reactBtn:hover{background:var(--accentSoft);border-color:var(--accent)}
button.reactBtn:active{transform:scale(.9)}
.hypeTicker{font-size:12px;color:var(--muted);display:flex;align-items:center;justify-content:space-between;gap:8px;min-height:18px}
.hypeTicker strong{color:var(--accent);font-weight:700}

.djRow{display:flex;align-items:center;gap:8px;margin-bottom:10px}
.djBadge{flex:0 0 auto;padding:8px 11px;border-radius:12px;background:var(--accentSoft);color:var(--accent);font-size:12px;font-weight:700;border:1px solid rgba(255,255,255,.09)}
input{width:100%;background:var(--card2);border:1px solid var(--line);color:var(--text);border-radius:13px;padding:12px 13px;font-size:15px;outline:none;-webkit-appearance:none;appearance:none;transition:border-color .18s,box-shadow .18s}
input:focus{border-color:var(--accent);box-shadow:0 0 0 3px var(--accentSoft)}
.row{display:flex;gap:8px;margin-top:8px}
.searchWrap{position:relative;flex:1;min-width:0}
.searchWrap input{padding-right:38px}
.clearBtn{position:absolute;right:4px;top:50%;transform:translateY(-50%);width:36px;height:36px;min-height:36px;padding:0;border-radius:10px;background:transparent;color:var(--muted);font-size:15px;display:none;align-items:center;justify-content:center}
.clearBtn.show{display:flex}

button{background:var(--accent);color:#080b10;font-weight:800;font-size:14px;border:0;border-radius:13px;padding:0 16px;min-height:46px;cursor:pointer;white-space:nowrap;transition:transform .12s ease,opacity .15s ease}
button:active{transform:scale(.96)}
button:disabled{opacity:.55;cursor:default}
button.ghost{background:var(--card2);color:var(--text);border:1px solid var(--line);padding:0 13px;min-height:40px;font-size:13px;font-weight:700}
button.ghost.accentGhost{background:var(--accentSoft);color:var(--accent);border-color:rgba(255,255,255,.12)}
button.vote{background:var(--card2);color:var(--text);border:1px solid var(--line);padding:0 12px;min-height:40px;border-radius:999px;font-size:12px;font-weight:700;display:inline-flex;align-items:center;gap:5px}
button.vote.voted{background:var(--accentSoft);color:var(--accent);border-color:var(--accent);box-shadow:0 0 14px var(--accentSoft)}

.vibeScroll{display:flex;gap:7px;overflow-x:auto;padding:10px 0 2px;scrollbar-width:none}
.vibeScroll::-webkit-scrollbar{display:none}
button.vibeChip{flex:0 0 auto;min-height:38px;padding:0 13px;border-radius:999px;background:rgba(255,255,255,.05);color:var(--text);border:1px solid var(--line);font-size:12px;font-weight:700;display:inline-flex;align-items:center;gap:5px}
button.vibeChip.active{background:var(--accentSoft);color:var(--accent);border-color:var(--accent)}
button.vibeChip.surprise{background:linear-gradient(135deg,var(--accentSoft),rgba(251,191,36,.16));border-color:rgba(251,191,36,.38);color:#fde68a}

.list{display:flex;flex-direction:column;gap:8px;margin-top:10px}
.item{display:flex;align-items:center;gap:10px;padding:9px 10px;border-radius:14px;background:rgba(255,255,255,.04);border:1px solid rgba(255,255,255,.06);transition:border-color .2s,background .2s}
.item.leader{background:linear-gradient(135deg,var(--accentSoft),rgba(255,255,255,.04));border-color:var(--accent)}
.item .art{width:46px;height:46px;border-radius:11px;flex:0 0 46px}
.crownTag{display:inline-flex;align-items:center;gap:4px;font-size:10px;font-weight:800;text-transform:uppercase;letter-spacing:.06em;color:var(--gold);margin-bottom:2px}
.badge{font-size:11px;font-weight:700;padding:5px 9px;border-radius:999px;background:var(--card2);color:var(--muted);white-space:nowrap}
.badge.queued,.badge.up_next{background:rgba(52,211,153,.15);color:var(--ok);border:1px solid rgba(52,211,153,.28)}
.badge.declined{background:rgba(248,113,113,.15);color:var(--bad)}

.squadRow{display:flex;gap:6px;flex-wrap:wrap;margin-bottom:8px}
.djPill{font-size:11px;font-weight:700;padding:5px 10px;border-radius:999px;background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.09);color:var(--text)}
.djPill span{color:var(--accent)}

.toast{position:fixed;z-index:40;left:50%;bottom:18px;transform:translateX(-50%);background:#171e2c;color:#fff;padding:11px 18px;border-radius:999px;font-size:13px;font-weight:600;border:1px solid rgba(255,255,255,.15);box-shadow:0 12px 30px rgba(0,0,0,.5);opacity:0;pointer-events:none;transition:opacity .18s;max-width:90vw;text-align:center}
.toast.show{opacity:1}
.emptyCard{font-size:13px;color:var(--muted);padding:12px;border-radius:14px;background:rgba(255,255,255,.03);border:1px dashed rgba(255,255,255,.1);text-align:center;line-height:1.45}
.errBox{font-size:13px;color:var(--bad);padding:10px 12px;border-radius:12px;background:rgba(248,113,113,.1);border:1px solid rgba(248,113,113,.28);display:flex;align-items:center;justify-content:space-between;gap:10px}
</style>
</head>
<body>
<div class="fxLayer" id="fxLayer" aria-hidden="true"></div>
<div class="wrap">
  <div class="top">
    <div class="brandWrap">
      <div class="brandBadge" id="brandBadge" aria-hidden="true">🎶</div>
      <div>
        <div class="brand">Pusic Live Jukebox</div>
        <div class="brandSub" id="brandSub">Tap a vibe or drop a track to the party queue</div>
      </div>
    </div>
    <div class="pill" id="guestPill"><span class="liveDot"></span><span id="guestPillText">LIVE</span></div>
  </div>

  <div class="statsBar">
    <div class="statChip">
      <div class="statVal" id="statGuests">👥 1</div>
      <div class="statLbl">In Room</div>
    </div>
    <div class="statChip">
      <div class="statVal" id="statHype">🔥 0</div>
      <div class="statLbl">Crowd Hype</div>
    </div>
    <div class="statChip">
      <div class="statVal" id="statQueued">🎵 0</div>
      <div class="statLbl">Queued Tonight</div>
    </div>
  </div>

  <div class="card stageCard">
    <img class="stageBg" id="npBg" alt="">
    <div class="stageShade"></div>
    <div class="stageInner">
      <div class="labelRow">
        <div class="label">
          <div class="eq" id="stageEq" aria-hidden="true"><span></span><span></span><span></span><span></span></div>
          <span>Now On Stage</span>
        </div>
        <div class="hint" id="npBadge">STANDBY</div>
      </div>
      <div class="np">
        <div class="artRing" id="artRing">
          <div class="artPlaceholder" id="artPlaceholder" aria-hidden="true">💿</div>
          <img class="art" id="npArt" alt="">
        </div>
        <div class="meta">
          <div class="title" id="npTitle">Waiting for the first track…</div>
          <div class="sub" id="npArtist">Search below or tap a vibe chip to kick off the party!</div>
          <div class="stageStatus" id="stageStatus">Tap an emoji below to hype the room</div>
        </div>
      </div>
      <div class="hypeBar">
        <div class="reactRow" id="reactRow">
          <button class="reactBtn" type="button" data-emoji="🔥" aria-label="Send fire hype">🔥</button>
          <button class="reactBtn" type="button" data-emoji="⚡" aria-label="Send energy hype">⚡</button>
          <button class="reactBtn" type="button" data-emoji="🎤" aria-label="Send sing-along hype">🎤</button>
          <button class="reactBtn" type="button" data-emoji="❤️" aria-label="Send love hype">❤️</button>
          <button class="reactBtn" type="button" data-emoji="🙌" aria-label="Send hands up hype">🙌</button>
        </div>
        <div class="hypeTicker">
          <span id="hypeTickerText">Tap a reaction to burst hype across everyone's screen</span>
          <strong id="hypeTotalBadge">0 hype</strong>
        </div>
      </div>
    </div>
  </div>

  <div class="card">
    <div class="labelRow">
      <div class="label">Drop A Song</div>
      <div class="hint" id="searchModeHint">Instant search</div>
    </div>
    <div class="djRow">
      <div class="djBadge" id="djBadge">🎧 DJ You</div>
      <input id="guestInput" type="text" maxlength="24" placeholder="Your DJ name (optional)">
    </div>
    <form id="searchForm" class="row" autocomplete="off">
      <div class="searchWrap">
        <input id="searchInput" type="search" enterkeyhint="search" maxlength="80" placeholder="Search songs, artists, or lyrics…">
        <button class="clearBtn" id="clearSearchBtn" type="button" aria-label="Clear search">✕</button>
      </div>
      <button id="searchBtn" type="submit">Find</button>
    </form>
    <div class="vibeScroll" id="vibeChips">
      <button class="vibeChip surprise" type="button" data-surprise="1">🎲 Surprise Me</button>
      <button class="vibeChip" type="button" data-q="top party hits dance">🔥 Party Hits</button>
      <button class="vibeChip" type="button" data-q="best sing along anthems">🎤 Sing-Along</button>
      <button class="vibeChip" type="button" data-q="electronic dance club remix">⚡ Dance</button>
      <button class="vibeChip" type="button" data-q="late night rnb chill">🌙 Late Night</button>
      <button class="vibeChip" type="button" data-q="2000s throwback hits">🎸 Throwbacks</button>
      <button class="vibeChip" type="button" data-q="viral hip hop bangers">💎 Hip-Hop</button>
    </div>
    <div class="list" id="results"></div>
  </div>

  <div class="card">
    <div class="labelRow">
      <div class="label" id="pendingLabel">Queue Battle</div>
      <div class="hint" id="sortHint"></div>
    </div>
    <div class="list" id="pendingList"></div>
  </div>

  <div class="card">
    <div class="labelRow">
      <div class="label">Party Squad &amp; History</div>
      <div class="hint" id="recentCountHint"></div>
    </div>
    <div class="squadRow" id="squadRow"></div>
    <div class="list" id="recentList"></div>
  </div>
</div>
<div class="toast" id="toast"></div>
<script>
(function(){
  const params = new URLSearchParams(window.location.search);
  const token = params.get('t') || '';
  const headers = token ? {'X-Jukebox-Token': token} : {};
  const themes = {
    midnight: {bg:'#080a10', glow:'#1d2b4f', glow2:'#2a194d', card:'rgba(19,24,36,.88)', card2:'rgba(28,36,54,.92)', accent:'#7c9cff', soft:'rgba(124,156,255,.18)'},
    neon:     {bg:'#090814', glow:'#3a1268', glow2:'#0f3a5c', card:'rgba(20,16,38,.9)',  card2:'rgba(31,25,56,.92)', accent:'#c084fc', soft:'rgba(192,132,252,.22)'},
    sunset:   {bg:'#120908', glow:'#591d12', glow2:'#4c1a38', card:'rgba(29,18,16,.9)',  card2:'rgba(43,26,22,.92)', accent:'#fb923c', soft:'rgba(251,146,60,.22)'},
    emerald:  {bg:'#07100d', glow:'#104637', glow2:'#0d2c42', card:'rgba(15,28,23,.9)',  card2:'rgba(23,41,34,.92)', accent:'#34d399', soft:'rgba(52,211,153,.22)'},
    doomsday: {bg:'#090d0c', glow:'#0e3d27', glow2:'#192b24', card:'rgba(16,23,21,.92)', card2:'rgba(25,36,33,.94)', accent:'#2ee88a', soft:'rgba(46,232,138,.2)'}
  };
  const surpriseQueries = [
    'dua lipa dance the night',
    'the weeknd blinding lights',
    'pitbull party hits',
    'daft punk one more time',
    'calvin harris summer',
    'bruno mars uptown funk',
    'rihanna we found love',
    'outkast hey ya'
  ];
  let allowUpvotes = true;
  let lastReactionId = 0;
  let lastBgArt = '';
  let toastTimer = null;
  let searchSeq = 0;

  const fxLayer = document.getElementById('fxLayer');
  const brandBadge = document.getElementById('brandBadge');
  const guestInput = document.getElementById('guestInput');
  const djBadge = document.getElementById('djBadge');
  const searchForm = document.getElementById('searchForm');
  const searchInput = document.getElementById('searchInput');
  const clearSearchBtn = document.getElementById('clearSearchBtn');
  const searchBtn = document.getElementById('searchBtn');
  const searchModeHint = document.getElementById('searchModeHint');
  const vibeChips = document.getElementById('vibeChips');
  const resultsEl = document.getElementById('results');
  const pendingEl = document.getElementById('pendingList');
  const pendingLabel = document.getElementById('pendingLabel');
  const sortHint = document.getElementById('sortHint');
  const squadRow = document.getElementById('squadRow');
  const recentEl = document.getElementById('recentList');
  const recentCountHint = document.getElementById('recentCountHint');
  const guestPillText = document.getElementById('guestPillText');
  const statGuests = document.getElementById('statGuests');
  const statHype = document.getElementById('statHype');
  const statQueued = document.getElementById('statQueued');
  const npBg = document.getElementById('npBg');
  const npBadge = document.getElementById('npBadge');
  const stageEq = document.getElementById('stageEq');
  const artRing = document.getElementById('artRing');
  const artPlaceholder = document.getElementById('artPlaceholder');
  const npArt = document.getElementById('npArt');
  const npTitle = document.getElementById('npTitle');
  const npArtist = document.getElementById('npArtist');
  const stageStatus = document.getElementById('stageStatus');
  const reactRow = document.getElementById('reactRow');
  const hypeTickerText = document.getElementById('hypeTickerText');
  const hypeTotalBadge = document.getElementById('hypeTotalBadge');
  const toastEl = document.getElementById('toast');

  function updateDjBadge(){
    const name = guestInput.value.trim();
    djBadge.textContent = name ? ('🎧 DJ ' + name) : '🎧 DJ You';
  }
  try {
    const saved = localStorage.getItem('pusic_jukebox_name');
    if (saved) guestInput.value = saved;
  } catch (e) {}
  updateDjBadge();
  guestInput.addEventListener('input', updateDjBadge);
  guestInput.addEventListener('change', () => {
    updateDjBadge();
    try { localStorage.setItem('pusic_jukebox_name', guestInput.value.trim().slice(0,24)); } catch (e) {}
  });

  function syncClearBtn(){
    clearSearchBtn.classList.toggle('show', searchInput.value.length > 0);
  }
  searchInput.addEventListener('input', syncClearBtn);
  clearSearchBtn.addEventListener('click', () => {
    searchInput.value = '';
    syncClearBtn();
    clearActiveVibeChip();
    renderSearchPrompt();
    searchInput.focus();
  });

  function applyTheme(id){
    const t = themes[id] || themes.midnight;
    const root = document.documentElement.style;
    root.setProperty('--bg', t.bg);
    root.setProperty('--glow', t.glow);
    root.setProperty('--glow2', t.glow2);
    root.setProperty('--card', t.card);
    root.setProperty('--card2', t.card2);
    root.setProperty('--accent', t.accent);
    root.setProperty('--accentSoft', t.soft);
    document.body.classList.toggle('theme-doomsday', id === 'doomsday');
    brandBadge.textContent = id === 'doomsday' ? '⚡' : '🎶';
  }

  function showToast(msg){
    toastEl.textContent = msg;
    toastEl.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toastEl.classList.remove('show'), 2500);
  }

  function spawnFloatingEmoji(emoji){
    const el = document.createElement('div');
    el.className = 'fxEmoji';
    el.textContent = emoji;
    const left = 16 + Math.random() * 68;
    const dx1 = Math.round((Math.random() - 0.5) * 44) + 'px';
    const dx2 = Math.round((Math.random() - 0.5) * 90) + 'px';
    el.style.left = left + '%';
    el.style.setProperty('--dx1', dx1);
    el.style.setProperty('--dx2', dx2);
    fxLayer.appendChild(el);
    setTimeout(() => { if (el.parentNode) el.parentNode.removeChild(el); }, 1750);
  }

  function safeUrl(u){
    if (!u || typeof u !== 'string') return '';
    return /^https?:\/\//i.test(u) ? u : '';
  }

  function makeText(tag, cls, txt){
    const el = document.createElement(tag);
    if (cls) el.className = cls;
    el.textContent = txt || '';
    return el;
  }

  function makeThumb(url){
    const img = document.createElement('img');
    img.className = 'art';
    img.alt = '';
    const ok = safeUrl(url);
    if (ok) {
      img.addEventListener('error', () => { img.removeAttribute('src'); });
      img.src = ok;
    }
    return img;
  }

  function clearActiveVibeChip(){
    vibeChips.querySelectorAll('.vibeChip').forEach(c => c.classList.remove('active'));
  }

  function renderSearchPrompt(){
    resultsEl.textContent = '';
    const prompt = makeText('div', 'emptyCard', 'Tap any vibe chip above or search for a track to load instant results.');
    resultsEl.appendChild(prompt);
  }
  renderSearchPrompt();

  function showSearchError(msg){
    resultsEl.textContent = '';
    const box = document.createElement('div');
    box.className = 'errBox';
    box.appendChild(makeText('span', '', msg));
    const retry = document.createElement('button');
    retry.className = 'ghost';
    retry.type = 'button';
    retry.textContent = 'Retry';
    retry.addEventListener('click', () => doSearch());
    box.appendChild(retry);
    resultsEl.appendChild(box);
  }

  async function readJsonSafe(res){
    const text = await res.text();
    try { return text ? JSON.parse(text) : {}; } catch (e) { return {}; }
  }

  async function doSearch(){
    const q = searchInput.value.trim();
    if (!q.length){
      renderSearchPrompt();
      return;
    }
    const seq = ++searchSeq;
    searchBtn.disabled = true;
    searchModeHint.textContent = 'Searching…';
    resultsEl.textContent = '';
    resultsEl.appendChild(makeText('div', 'emptyCard', 'Digging through YouTube Music for "' + q + '"…'));
    try {
      const reqHeaders = Object.assign({'Accept': 'application/json'}, headers);
      const res = await fetch('/api/search?q=' + encodeURIComponent(q), {
        headers: reqHeaders,
        credentials: 'same-origin',
        cache: 'no-store'
      });
      if (seq !== searchSeq) return;
      if (res.status === 403){ window.location.href = '/'; return; }
      const data = await readJsonSafe(res);
      if (seq !== searchSeq) return;
      if (!res.ok){
        const errText = data.error || ('Search failed (error ' + res.status + ').');
        searchModeHint.textContent = 'Try again';
        showSearchError(errText);
        showToast(errText);
        return;
      }
      resultsEl.textContent = '';
      const list = Array.isArray(data.results) ? data.results : [];
      searchModeHint.textContent = list.length ? (list.length + ' matches') : 'No results';
      if (!list.length){
        resultsEl.appendChild(makeText('div', 'emptyCard', 'No songs found for "' + q + '". Try another artist or vibe chip!'));
        return;
      }
      list.forEach(song => {
        const row = document.createElement('div');
        row.className = 'item';
        row.appendChild(makeThumb(song.thumbnailUrl));
        const meta = document.createElement('div');
        meta.className = 'meta';
        meta.appendChild(makeText('div', 'title', song.title));
        const subText = song.duration ? (song.artist + ' · ' + song.duration) : song.artist;
        meta.appendChild(makeText('div', 'sub', subText));
        row.appendChild(meta);
        const btn = document.createElement('button');
        btn.className = 'ghost accentGhost';
        btn.type = 'button';
        btn.textContent = '+ Queue';
        btn.addEventListener('click', () => requestSong(song, btn));
        row.appendChild(btn);
        resultsEl.appendChild(row);
      });
    } catch (e) {
      if (seq !== searchSeq) return;
      searchModeHint.textContent = 'Offline';
      showSearchError('Could not reach host phone. Make sure you are on the same Wi-Fi.');
    } finally {
      if (seq === searchSeq) searchBtn.disabled = false;
    }
  }

  vibeChips.addEventListener('click', e => {
    const chip = e.target.closest('.vibeChip');
    if (!chip) return;
    clearActiveVibeChip();
    chip.classList.add('active');
    if (chip.dataset.surprise){
      const pick = surpriseQueries[Math.floor(Math.random() * surpriseQueries.length)];
      searchInput.value = pick;
      searchModeHint.textContent = 'Surprise pick!';
    } else if (chip.dataset.q){
      searchInput.value = chip.dataset.q;
      searchModeHint.textContent = chip.textContent.trim();
    }
    syncClearBtn();
    doSearch();
  });

  async function requestSong(song, btn){
    btn.disabled = true;
    btn.textContent = 'Sending…';
    const guest = guestInput.value.trim().slice(0,24) || 'Guest';
    try {
      const reqHeaders = Object.assign({'Content-Type': 'application/json', 'Accept': 'application/json'}, headers);
      const res = await fetch('/api/request', {
        method: 'POST',
        headers: reqHeaders,
        credentials: 'same-origin',
        cache: 'no-store',
        body: JSON.stringify({
          videoId: song.videoId,
          title: song.title,
          artist: song.artist,
          duration: song.duration || '',
          thumbnailUrl: song.thumbnailUrl || '',
          guest
        })
      });
      if (res.status === 403){ window.location.href = '/'; return; }
      const data = await readJsonSafe(res);
      if (!res.ok){
        btn.disabled = false;
        btn.textContent = '+ Queue';
        showToast(data.error || 'Could not send request.');
        return;
      }
      btn.textContent = data.status === 'queued' ? 'Added!' : 'Sent!';
      spawnFloatingEmoji('🎵');
      showToast(data.status === 'queued' ? 'Added straight to the queue!' : 'Sent to host for approval!');
      refreshState();
    } catch (e) {
      btn.disabled = false;
      btn.textContent = '+ Queue';
      showToast('Connection lost.');
    }
  }

  async function toggleVote(id, btn){
    btn.disabled = true;
    try {
      const reqHeaders = Object.assign({'Content-Type': 'application/json'}, headers);
      const res = await fetch('/api/vote', {
        method: 'POST',
        headers: reqHeaders,
        credentials: 'same-origin',
        body: JSON.stringify({id})
      });
      const data = await res.json();
      if (!res.ok){
        showToast(data.error || 'Could not vote.');
        return;
      }
      if (data.voted) spawnFloatingEmoji('⚡');
      refreshState();
    } catch (e) {
      showToast('Connection lost.');
    } finally {
      btn.disabled = false;
    }
  }

  async function sendReaction(emoji, btn){
    spawnFloatingEmoji(emoji);
    spawnFloatingEmoji(emoji);
    btn.disabled = true;
    const guest = guestInput.value.trim().slice(0,24) || 'Guest';
    try {
      const reqHeaders = Object.assign({'Content-Type': 'application/json', 'Accept': 'application/json'}, headers);
      const res = await fetch('/api/react', {
        method: 'POST',
        headers: reqHeaders,
        credentials: 'same-origin',
        body: JSON.stringify({emoji, guest})
      });
      if (res.status === 403){ window.location.href = '/'; return; }
      const data = await readJsonSafe(res);
      if (!res.ok){
        if (data.error) showToast(data.error);
        return;
      }
      if (data.id && data.id > lastReactionId) lastReactionId = data.id;
      if (typeof data.hypeCount === 'number'){
        statHype.textContent = '🔥 ' + data.hypeCount;
        hypeTotalBadge.textContent = data.hypeCount + ' hype';
      }
      hypeTickerText.textContent = emoji + ' ' + guest + ' hyped the room!';
    } catch (e) {
      showToast('Connection lost.');
    } finally {
      setTimeout(() => { btn.disabled = false; }, 320);
    }
  }

  reactRow.addEventListener('click', e => {
    const btn = e.target.closest('.reactBtn');
    if (!btn || btn.disabled) return;
    const emoji = btn.dataset.emoji;
    if (emoji) sendReaction(emoji, btn);
  });

  function renderPending(items, sortByVotes, emptyText){
    pendingEl.textContent = '';
    if (!items.length){
      pendingEl.appendChild(makeText('div', 'emptyCard', emptyText));
      return;
    }
    items.forEach((item, idx) => {
      const row = document.createElement('div');
      const isLeader = idx === 0 && sortByVotes && allowUpvotes && items.length > 1;
      row.className = isLeader ? 'item leader' : 'item';
      const meta = document.createElement('div');
      meta.className = 'meta';
      if (isLeader){
        meta.appendChild(makeText('div', 'crownTag', '👑 Crowd Leader'));
      }
      meta.appendChild(makeText('div', 'title', item.title));
      const who = item.mine ? (item.guest + ' (You)') : item.guest;
      meta.appendChild(makeText('div', 'sub', item.artist + ' · ' + who));
      row.appendChild(meta);
      if (allowUpvotes){
        const vBtn = document.createElement('button');
        vBtn.type = 'button';
        vBtn.className = item.voted ? 'vote voted' : 'vote';
        vBtn.textContent = '▲ ' + (item.votes || 0);
        vBtn.setAttribute('aria-label', 'Upvote ' + item.title);
        vBtn.addEventListener('click', () => toggleVote(item.id, vBtn));
        row.appendChild(vBtn);
      } else {
        row.appendChild(makeText('div', 'badge', 'Pending'));
      }
      pendingEl.appendChild(row);
    });
  }

  function renderSquadAndRecent(pending, recent, emptyText){
    squadRow.textContent = '';
    const counts = new Map();
    pending.concat(recent).forEach(item => {
      const name = (item.guest || 'Guest').trim() || 'Guest';
      counts.set(name, (counts.get(name) || 0) + 1);
    });
    const leaders = Array.from(counts.entries()).sort((a,b) => b[1] - a[1]).slice(0, 5);
    leaders.forEach(entry => {
      const pill = document.createElement('div');
      pill.className = 'djPill';
      pill.appendChild(document.createTextNode('🎧 ' + entry[0] + ' '));
      pill.appendChild(makeText('span', '', '· ' + entry[1]));
      squadRow.appendChild(pill);
    });

    recentEl.textContent = '';
    recentCountHint.textContent = recent.length ? (recent.length + ' handled') : '';
    if (!recent.length){
      recentEl.appendChild(makeText('div', 'emptyCard', emptyText));
      return;
    }
    const labels = {pending:'Pending', queued:'Queued', up_next:'Up Next', declined:'Declined'};
    recent.forEach(item => {
      const row = document.createElement('div');
      row.className = 'item';
      const meta = document.createElement('div');
      meta.className = 'meta';
      meta.appendChild(makeText('div', 'title', item.title));
      const who = item.mine ? (item.guest + ' (You)') : item.guest;
      meta.appendChild(makeText('div', 'sub', item.artist + ' · ' + who));
      row.appendChild(meta);
      row.appendChild(makeText('div', 'badge ' + item.status, labels[item.status] || item.status));
      recentEl.appendChild(row);
    });
  }

  async function refreshState(){
    try {
      const res = await fetch('/api/state', {headers, credentials:'same-origin'});
      if (res.status === 403){ window.location.href = '/'; return; }
      if (!res.ok) return;
      const data = await res.json();
      applyTheme(data.theme);
      allowUpvotes = data.allowUpvotes !== false;
      const np = data.nowPlaying || {};
      const hasSong = Boolean(np.title);
      const isPlaying = Boolean(np.isPlaying);
      npTitle.textContent = np.title || 'Waiting for the first track…';
      npArtist.textContent = np.artist || 'Search below or tap a vibe chip to kick off the party!';
      npBadge.textContent = !hasSong ? 'STANDBY' : (isPlaying ? 'PLAYING' : 'PAUSED');
      stageStatus.textContent = !hasSong
        ? 'Queue is open — be the first DJ tonight'
        : (isPlaying ? 'Live on the main speakers' : 'Paused on host phone');
      stageEq.classList.toggle('active', hasSong && isPlaying);
      artRing.classList.toggle('playing', hasSong && isPlaying);

      const art = safeUrl(np.thumbnailUrl);
      if (art){
        npArt.style.display = 'block';
        artPlaceholder.style.display = 'none';
        if (npArt.src !== art) npArt.src = art;
        if (lastBgArt !== art){
          lastBgArt = art;
          npBg.src = art;
        }
        npBg.classList.add('visible');
      } else {
        npArt.style.display = 'none';
        npArt.removeAttribute('src');
        artPlaceholder.style.display = 'flex';
        npBg.classList.remove('visible');
      }

      const count = data.guestCount || 0;
      const hype = data.hypeCount || 0;
      const pending = Array.isArray(data.pending) ? data.pending : [];
      const recent = Array.isArray(data.recent) ? data.recent : [];
      const queuedTotal = recent.filter(r => r.status === 'queued' || r.status === 'up_next').length;

      guestPillText.textContent = count === 1 ? '1 GUEST LIVE' : (count + ' GUESTS LIVE');
      statGuests.textContent = '👥 ' + count;
      statHype.textContent = '🔥 ' + hype;
      statQueued.textContent = '🎵 ' + queuedTotal;
      hypeTotalBadge.textContent = hype + ' hype';

      const reactions = Array.isArray(data.reactions) ? data.reactions : [];
      if (reactions.length){
        const newest = reactions[0];
        hypeTickerText.textContent = newest.emoji + ' ' + newest.sender + ' hyped the track';
        if (lastReactionId > 0){
          reactions.slice().reverse().forEach(rx => {
            if (rx.id > lastReactionId){
              spawnFloatingEmoji(rx.emoji);
            }
          });
        }
        if (newest.id > lastReactionId) lastReactionId = newest.id;
      }

      pendingLabel.textContent = data.autoApprove ? 'Auto-Approve Live' : 'Queue Battle';
      sortHint.textContent = (allowUpvotes && data.sortByVotes) ? 'Top voted rises to #1' : (pending.length + ' waiting');
      renderPending(pending, data.sortByVotes !== false, data.autoApprove ? 'Auto-approve is on — your requests jump straight into the queue!' : 'No songs waiting yet. Drop the first track above!');
      renderSquadAndRecent(pending, recent, 'Approved and queued songs will show up here.');
    } catch (e) {}
  }

  searchForm.addEventListener('submit', e => { e.preventDefault(); clearActiveVibeChip(); doSearch(); });
  refreshState();
  setInterval(refreshState, 3500);
})();
</script>
</body>
</html>"""
    }
}

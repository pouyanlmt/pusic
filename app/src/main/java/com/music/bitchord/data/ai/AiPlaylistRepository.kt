package com.music.bitchord.data.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class AiSuggestedTrack(
    val title: String,
    val artist: String,
    val reason: String,
)

data class ResolvedAiTrack(
    val song: Song,
    val reason: String,
)

data class GeneratedAiPlaylist(
    val title: String,
    val description: String,
    val vibeSummary: String,
    val tracks: List<ResolvedAiTrack>,
    val requestedCount: Int,
)

private const val TAG = "AiPlaylistRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

object AiPlaylistRepository {

    private val playlistSchema = Schema.obj(
        properties = mapOf(
            "playlistTitle" to Schema.string(
                description = "A concise, evocative 2-5 word playlist title matching the listener's request.",
            ),
            "playlistDescription" to Schema.string(
                description = "A 1-2 sentence description explaining the mood and flow of the playlist.",
            ),
            "vibeSummary" to Schema.string(
                description = "Short 3-6 word tagline capturing tempo and atmosphere.",
            ),
            "tracks" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Exact official track title."),
                        "artist" to Schema.string(description = "Primary artist name."),
                        "reason" to Schema.string(description = "Brief note on why this track fits the request."),
                    ),
                ),
                description = "Ordered list of real songs forming a cohesive listening journey.",
            ),
        ),
    )

    private val sharedSystemInstruction = content {
        text(
            "You are an expert music curator. Given a user's mood, activity, needs, or preferences, " +
                "curate a cohesive playlist of REAL, verifiable released songs (never invent titles or artists). " +
                "Sequence the tracks thoughtfully for smooth energy transitions and match any requested language, era, genre, or tempo.",
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = playlistSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW minimizes latency safely.
    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction,
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction,
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun generateSuggestions(
        userNeed: String,
        trackCount: Int,
        onStreamChunk: (String) -> Unit = {},
    ): AiPlaylistDraft {
        val cleanNeed = userNeed.trim()
        require(cleanNeed.isNotEmpty()) { "Please describe what kind of playlist you want." }
        val count = trackCount.coerceIn(5, 25)

        val prompt = buildString {
            appendLine("Create a personalized playlist with $count songs based on this request:")
            appendLine(cleanNeed)
            appendLine("Use exact official song titles and primary artist names so each song can be found in YouTube Music.")
        }

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamChunk(buffer.toString())
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty playlist response.")
        }

        val json = JSONObject(jsonString)
        val title = json.optString("playlistTitle").ifBlank { "Custom Mix" }
        val description = json.optString("playlistDescription").ifBlank { cleanNeed }
        val vibeSummary = json.optString("vibeSummary").ifBlank { "$count curated tracks" }
        val tracksArray = json.optJSONArray("tracks")
            ?: throw IllegalStateException("AI response did not include any tracks.")

        val suggestions = buildList {
            for (i in 0 until tracksArray.length()) {
                val obj = tracksArray.optJSONObject(i) ?: continue
                val t = obj.optString("title").trim()
                val a = obj.optString("artist").trim()
                val r = obj.optString("reason").trim()
                if (t.isNotEmpty() && a.isNotEmpty()) {
                    add(AiSuggestedTrack(title = t, artist = a, reason = r))
                }
            }
        }
        if (suggestions.isEmpty()) {
            throw IllegalStateException("No playable tracks were suggested for that request.")
        }

        return AiPlaylistDraft(
            title = title,
            description = description,
            vibeSummary = vibeSummary,
            suggestions = suggestions,
        )
    }

    suspend fun resolveTracks(draft: AiPlaylistDraft): GeneratedAiPlaylist = coroutineScope {
        val resolvedPairs = draft.suggestions.map { suggested ->
            async {
                val query = "${suggested.title} ${suggested.artist}"
                val hits = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull().orEmpty()
                val song = hits.firstNotNullOfOrNull { hit ->
                    when (hit) {
                        is SearchResult.TopTrack -> hit.song
                        is SearchResult.Track -> hit.song
                        is SearchResult.Browse -> null
                    }
                }
                song?.let { ResolvedAiTrack(song = it, reason = suggested.reason) }
            }
        }.awaitAll().filterNotNull()

        val seenVideoIds = HashSet<String>()
        val deduped = resolvedPairs.filter { seenVideoIds.add(it.song.videoId) }

        if (deduped.isEmpty()) {
            throw IllegalStateException("Could not match any suggested tracks in the music catalog.")
        }

        GeneratedAiPlaylist(
            title = draft.title,
            description = draft.description,
            vibeSummary = draft.vibeSummary,
            tracks = deduped,
            requestedCount = draft.suggestions.size,
        )
    }
}

data class AiPlaylistDraft(
    val title: String,
    val description: String,
    val vibeSummary: String,
    val suggestions: List<AiSuggestedTrack>,
)

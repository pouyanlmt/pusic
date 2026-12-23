package com.music.bitchord.data.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.lyrics.Genius
import com.music.bitchord.data.lyrics.LrcLib
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

data class RankedSongMatch(
    val song: Song,
    val similarityPercent: Int,
    val reason: String,
)

data class SimilaritySearchResult(
    val heardInput: String,
    val inputMode: String,
    val summary: String,
    val matches: List<RankedSongMatch>,
)

private const val FINDER_TAG = "SongSimilarityFinder"
private const val FINDER_PRIMARY_TIMEOUT_MS = 18_000L
private const val FINDER_FALLBACK_TIMEOUT_MS = 22_000L
private const val LIVE_SEARCH_TIMEOUT_MS = 10_000L
private const val MAX_RESULTS = 5
private const val MIN_AUDIO_BYTES = 1_024

private val FINDER_TRANSIENT_HTTP = Regex("\\b(?:429|503|504)\\b")
private val FINDER_NON_TRANSIENT_HTTP = Regex("\\b(?:400|401|403)\\b")
private val FINDER_TRANSIENT_PHRASES = listOf(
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
private val VERSION_NOISE_REGEX = Regex(
    """\s*[\(\[]\s*(?:official\s+(?:music\s+)?(?:video|audio|lyric(?:s|\s+video)?)|lyric(?:s|\s+video)?|visualizer|audio|video|hd|4k|remaster(?:ed)?|explicit|clean|album version|radio edit)[^\)\]]*[\)\]]""",
    RegexOption.IGNORE_CASE,
)
private val PENALTY_VERSION_REGEX = Regex(
    """\b(?:karaoke|instrumental|slowed|reverb|sped up|nightcore|8d audio|cover by|tribute to|ringtone|parody)\b""",
    RegexOption.IGNORE_CASE,
)
private val NON_WORD_REGEX = Regex("[^\\p{L}\\p{N}\\s]+")
private val MULTI_SPACE_REGEX = Regex("\\s+")

object SongSimilarityFinder {

    private val similaritySchema = Schema.obj(
        properties = mapOf(
            "heardInput" to Schema.string(
                description = "Verbatim heard lyrics/words from the audio, or the cleaned lyric snippet from text input.",
            ),
            "inputMode" to Schema.string(
                description = "One of: 'lyric_text', 'sung_lyric', 'hummed_melody', 'audio_clip'.",
            ),
            "summary" to Schema.string(
                description = "Concise 1-sentence summary describing what was matched and why the top song ranks highest.",
            ),
            "matches" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Exact official published song title."),
                        "artist" to Schema.string(description = "Primary recording artist name."),
                        "similarityPercent" to Schema.integer(
                            description = "Honest similarity score from 1 to 100 estimating how closely this song matches the lyric or audio.",
                        ),
                        "reason" to Schema.string(
                            description = "Short 1-line note explaining why it matches (e.g. exact lyric line, chorus melody, rhythm, or vibe).",
                        ),
                    ),
                ),
                description = "Up to 8 real, verifiable published songs ordered strictly from highest similarityPercent to lowest.",
            ),
        ),
    )

    private val lyricSystemInstruction = content {
        text(
            "You are Pusic's expert lyric matcher and music catalog specialist. " +
                "Given a typed lyric snippet or title phrase (which may be partial, misremembered, recent, transliterated, or in any language), " +
                "identify up to 8 REAL, published songs ordered STRICTLY from highest similarityPercent (100 = exact title or exact lyric match) to lowest. " +
                "Include BOTH well-known classic AND newer releases (2024-2026) whose title or lyrics match, followed by similar songs. " +
                "Be honest with similarityPercent scores and never invent fake song titles or artists.",
        )
    }

    private val audioSystemInstruction = content {
        text(
            "You are Pusic's Neural Audio Recognizer & Similarity Engine. Listen closely to the entire audio clip — " +
                "whether it is recorded music playing from a speaker, singing, humming, whistling, or someone speaking/reading lyrics. " +
                "First faithfully transcribe any heard lyrics or spoken words into heardInput (keep empty if purely instrumental/hummed). " +
                "Then identify up to 8 REAL, published songs ordered STRICTLY from highest similarityPercent (1-100) to lowest. " +
                "Recognize songs even if pitched, sped up, slowed+reverb, acoustic cover, or recorded via microphone. " +
                "Be honest with similarityPercent scores and never invent fake songs.",
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = similaritySchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryLyricModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = lyricSystemInstruction,
        )
    }

    private val fallbackLyricModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = lyricSystemInstruction,
        )
    }

    private val primaryAudioModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = audioSystemInstruction,
        )
    }

    private val fallbackAudioModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = audioSystemInstruction,
        )
    }

    private data class AiCandidate(
        val title: String,
        val artist: String,
        val similarityPercent: Int,
        val reason: String,
    )

    private data class AiParsedPayload(
        val heardInput: String,
        val inputMode: String,
        val summary: String,
        val candidates: List<AiCandidate>,
    )

    private data class EvidencePoolItem(
        var displayTitle: String,
        var displayArtist: String,
        var resolvedSong: Song? = null,
        var aiScore: Int? = null,
        var aiReason: String? = null,
        var geniusScore: Int? = null,
        var geniusSnippet: String? = null,
        var lrclibScore: Int? = null,
        var lrclibSnippet: String? = null,
        var ytScore: Int? = null,
        var ytRank: Int = Int.MAX_VALUE,
    ) {
        fun sourceCount(): Int {
            var count = 0
            if (aiScore != null) count++
            if (geniusScore != null) count++
            if (lrclibScore != null) count++
            if (ytScore != null) count++
            return count
        }
    }

    suspend fun findByLyrics(lyricText: String): Result<SimilaritySearchResult> {
        val cleaned = lyricText.trim()
        if (cleaned.length < 3) {
            return Result.failure(IllegalArgumentException("Please enter at least a few words of a lyric."))
        }
        return try {
            val (geniusHits, lrclibHits, ytSongs, ytLyricSongs, aiResult) = coroutineScope {
                val geniusDeferred = async {
                    withTimeoutOrNull(LIVE_SEARCH_TIMEOUT_MS) {
                        Genius.searchLyricMatches(cleaned, limit = 10)
                    }.orEmpty()
                }
                val lrclibDeferred = async {
                    withTimeoutOrNull(LIVE_SEARCH_TIMEOUT_MS) {
                        LrcLib.searchByQuery(cleaned, limit = 10)
                    }.orEmpty()
                }
                val ytSongsDeferred = async {
                    withTimeoutOrNull(LIVE_SEARCH_TIMEOUT_MS) {
                        searchCatalogSongs(cleaned)
                    }.orEmpty()
                }
                val ytLyricDeferred = async {
                    withTimeoutOrNull(LIVE_SEARCH_TIMEOUT_MS) {
                        searchCatalogSongs("$cleaned lyrics")
                    }.orEmpty()
                }
                val aiDeferred = async {
                    runAiLyricLookup(cleaned)
                }
                Quint(
                    geniusDeferred.await(),
                    lrclibDeferred.await(),
                    ytSongsDeferred.await(),
                    ytLyricDeferred.await(),
                    aiDeferred.await(),
                )
            }

            val aiPayload = aiResult.getOrNull()
            if (aiResult.isFailure) {
                Log.w(FINDER_TAG, "AI lyric lookup unavailable; using live lyric sources", aiResult.exceptionOrNull())
            }

            val merged = mergeAndRank(
                query = cleaned,
                geniusHits = geniusHits,
                lrclibHits = lrclibHits,
                ytDirectSongs = ytSongs,
                ytLyricSongs = ytLyricSongs,
                aiCandidates = aiPayload?.candidates.orEmpty(),
            )

            if (merged.isEmpty()) {
                val cause = aiResult.exceptionOrNull()
                return Result.failure(
                    IllegalStateException(
                        if (cause != null && isConnectivityError(cause)) {
                            "No internet connection. Check your network and try again."
                        } else {
                            "No playable matches found for \"$cleaned\". Try typing a slightly longer lyric line."
                        },
                    ),
                )
            }

            val summary = when {
                aiPayload?.summary?.isNotBlank() == true && geniusHits.isEmpty() && lrclibHits.isEmpty() ->
                    aiPayload.summary
                geniusHits.isNotEmpty() || lrclibHits.isNotEmpty() ->
                    "Matched live lyrics and YouTube Music catalog for \"$cleaned\"."
                ytSongs.isNotEmpty() ->
                    "Ranked top YouTube Music matches closest to \"$cleaned\"."
                else ->
                    aiPayload?.summary.orEmpty().ifBlank { "Ranked closest songs matching your lyric snippet." }
            }

            Result.success(
                SimilaritySearchResult(
                    heardInput = cleaned,
                    inputMode = "lyric_text",
                    summary = summary,
                    matches = merged,
                ),
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Log.e(FINDER_TAG, "Lyric similarity lookup failed", e)
            Result.failure(IllegalStateException(friendlyErrorMessage(e, isAudio = false)))
        }
    }

    suspend fun findByAudio(
        audioBytes: ByteArray,
        mimeType: String,
        hint: String = "",
    ): Result<SimilaritySearchResult> {
        if (audioBytes.size < MIN_AUDIO_BYTES) {
            return Result.failure(IllegalArgumentException("Recording is too short. Please record at least 2 seconds."))
        }
        return try {
            val safeMime = mimeType.trim().ifBlank { "audio/mp4" }
            val prompt = content {
                inlineData(audioBytes, safeMime)
                text(
                    buildString {
                        appendLine("Listen carefully to this audio clip (singing, humming, spoken lyrics, or recorded song).")
                        if (hint.isNotBlank()) {
                            appendLine("User hint / caption: \"${hint.trim()}\"")
                        }
                        appendLine("Transcribe heard lyrics verbatim into heardInput and rank up to 8 real published songs from highest similarityPercent (1-100) to lowest.")
                    },
                )
            }
            val rawJson = streamJson(primaryAudioModel, fallbackAudioModel, prompt)
            val aiPayload = parseAiPayload(
                rawJson = rawJson,
                fallbackHeardInput = hint.trim(),
                defaultMode = "audio_clip",
            )
            val queryForLive = aiPayload.heardInput.ifBlank { hint.trim() }.trim()
            val hasUsefulLyric = queryForLive.split(' ').count { it.length >= 2 } >= 2

            val (geniusHits, lrclibHits, ytSongs) = if (hasUsefulLyric) {
                coroutineScope {
                    val g = async {
                        withTimeoutOrNull(LIVE_SEARCH_TIMEOUT_MS) {
                            Genius.searchLyricMatches(queryForLive.take(120), limit = 8)
                        }.orEmpty()
                    }
                    val l = async {
                        withTimeoutOrNull(LIVE_SEARCH_TIMEOUT_MS) {
                            LrcLib.searchByQuery(queryForLive.take(120), limit = 8)
                        }.orEmpty()
                    }
                    val y = async {
                        withTimeoutOrNull(LIVE_SEARCH_TIMEOUT_MS) {
                            searchCatalogSongs(queryForLive.take(120))
                        }.orEmpty()
                    }
                    Triple(g.await(), l.await(), y.await())
                }
            } else {
                Triple(emptyList(), emptyList(), emptyList())
            }

            val merged = mergeAndRank(
                query = queryForLive,
                geniusHits = geniusHits,
                lrclibHits = lrclibHits,
                ytDirectSongs = ytSongs,
                ytLyricSongs = emptyList(),
                aiCandidates = aiPayload.candidates,
            )

            if (merged.isEmpty()) {
                return Result.failure(
                    IllegalStateException(
                        "Could not match recognizable songs from that clip. Try singing or recording closer to the audio.",
                    ),
                )
            }

            Result.success(
                SimilaritySearchResult(
                    heardInput = aiPayload.heardInput,
                    inputMode = aiPayload.inputMode,
                    summary = aiPayload.summary.ifBlank {
                        "Ranked playable songs closest to your audio clip."
                    },
                    matches = merged,
                ),
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: TimeoutCancellationException) {
            Log.e(FINDER_TAG, "Audio similarity lookup timed out", e)
            Result.failure(IllegalStateException("Audio matching timed out. Please try again."))
        } catch (e: Exception) {
            Log.e(FINDER_TAG, "Audio similarity lookup failed", e)
            Result.failure(IllegalStateException(friendlyErrorMessage(e, isAudio = true)))
        }
    }

    private suspend fun runAiLyricLookup(cleaned: String): Result<AiParsedPayload> {
        return try {
            val prompt = content {
                text(
                    buildString {
                        appendLine("Find the top 5 real published songs that best match this lyric or song phrase, ranked highest similarity to lowest:")
                        appendLine("\"$cleaned\"")
                        appendLine("Include exact title matches, exact lyric matches (including 2024-2026 releases), and closest similar songs.")
                        appendLine("Return up to 8 candidates with honest similarityPercent (1-100).")
                    },
                )
            }
            val rawJson = streamJson(primaryLyricModel, fallbackLyricModel, prompt)
            Result.success(
                parseAiPayload(
                    rawJson = rawJson,
                    fallbackHeardInput = cleaned,
                    defaultMode = "lyric_text",
                ),
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseAiPayload(
        rawJson: String,
        fallbackHeardInput: String,
        defaultMode: String,
    ): AiParsedPayload {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            throw IllegalStateException("AI returned an empty response.")
        }
        val jsonText = extractJsonObject(trimmed)
        val json = JSONObject(jsonText)
        val heardInput = json.optString("heardInput").trim().ifBlank { fallbackHeardInput }
        val inputMode = json.optString("inputMode").trim().ifBlank { defaultMode }
        val summary = json.optString("summary").trim()

        val candidates = mutableListOf<AiCandidate>()
        val arr = json.optJSONArray("matches")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                if (title.isBlank()) continue
                val artist = item.optString("artist").trim()
                val score = item.optInt("similarityPercent", (88 - i * 7).coerceAtLeast(30)).coerceIn(1, 99)
                val reason = item.optString("reason").trim().ifBlank { "Similar lyric & sound profile" }
                candidates.add(AiCandidate(title, artist, score, reason))
            }
        }
        return AiParsedPayload(heardInput, inputMode, summary, candidates)
    }

    private fun extractJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
    }

    private suspend fun mergeAndRank(
        query: String,
        geniusHits: List<Genius.LyricSearchHit>,
        lrclibHits: List<LrcLib.SearchHit>,
        ytDirectSongs: List<Song>,
        ytLyricSongs: List<Song>,
        aiCandidates: List<AiCandidate>,
    ): List<RankedSongMatch> {
        val normQuery = normalizeForMatch(query)
        val queryTokens = tokenize(query)
        val pool = LinkedHashMap<String, EvidencePoolItem>()

        fun getOrPutItem(title: String, artist: String): EvidencePoolItem {
            val key = canonicalKey(title, artist)
            val existing = pool[key]
            if (existing != null) return existing
            // Also merge if same title and overlapping primary artist (e.g. "Tom Odell" vs "Tom Odell & ...")
            val normT = normalizeBaseTitle(title)
            val normA = primaryArtist(artist)
            val fuzzyKey = pool.entries.firstOrNull { (_, item) ->
                normalizeBaseTitle(item.displayTitle) == normT &&
                    (normA.isBlank() || primaryArtist(item.displayArtist).let { it == normA || it in normA || normA in it })
            }?.key
            if (fuzzyKey != null) return pool.getValue(fuzzyKey)

            return EvidencePoolItem(displayTitle = title, displayArtist = artist).also { pool[key] = it }
        }

        // 1. Genius live multi-search (lyric section + song section + top hit)
        geniusHits.forEachIndexed { idx, hit ->
            if (isUndesiredVariant(hit.title, normQuery)) return@forEachIndexed
            val item = getOrPutItem(hit.title, hit.artist)
            val normTitle = normalizeBaseTitle(hit.title)
            val snippetEval = hit.snippet?.let { scoreLyricSnippet(query, it) }
            val score = when {
                normQuery.isNotBlank() && normTitle == normQuery -> 98
                snippetEval != null && snippetEval.isExactPhrase -> 97
                normQuery.isNotBlank() && normQuery in normTitle -> 92
                snippetEval != null -> maxOf(snippetEval.percent, if (hit.isLyricSection) 82 else 68)
                hit.isLyricSection -> (86 - idx.coerceAtMost(5)).coerceAtLeast(78)
                hit.isTopHit -> (89 - idx.coerceAtMost(4)).coerceAtLeast(82)
                else -> (78 - idx * 2).coerceAtLeast(56)
            }
            item.geniusScore = maxOf(item.geniusScore ?: 0, score)
            if (!hit.snippet.isNullOrBlank()) {
                val bestSnippet = snippetEval?.matchedLine?.takeIf { it.isNotBlank() } ?: hit.snippet
                if (item.geniusSnippet.isNullOrBlank() || (snippetEval?.isExactPhrase == true)) {
                    item.geniusSnippet = bestSnippet
                }
            }
        }

        // 2. LrcLib free live search (titles, artists, FULL lyrics text)
        lrclibHits.forEachIndexed { idx, hit ->
            if (isUndesiredVariant(hit.title, normQuery)) return@forEachIndexed
            val item = getOrPutItem(hit.title, hit.artist)
            val normTitle = normalizeBaseTitle(hit.title)
            val lyricsEval = hit.lyricsText?.let { scoreFullLyrics(query, it) }
                ?: hit.snippet?.let { scoreLyricSnippet(query, it) }
            val score = when {
                lyricsEval != null && lyricsEval.isExactPhrase -> 98
                normQuery.isNotBlank() && normTitle == normQuery -> 97
                lyricsEval != null -> lyricsEval.percent
                normQuery.isNotBlank() && normQuery in normTitle -> 91
                else -> {
                    val overlap = tokenOverlapRatio(queryTokens, tokenize("${hit.title} ${hit.snippet.orEmpty()}"))
                    (50 + (overlap * 34).toInt() - idx).coerceIn(38, 84)
                }
            }
            item.lrclibScore = maxOf(item.lrclibScore ?: 0, score)
            val bestLine = lyricsEval?.matchedLine?.takeIf { it.isNotBlank() } ?: hit.snippet
            if (!bestLine.isNullOrBlank() && (item.lrclibSnippet.isNullOrBlank() || lyricsEval?.isExactPhrase == true)) {
                item.lrclibSnippet = bestLine
            }
        }

        // 3. YouTube Music direct song results (already playable!)
        val combinedYt = (ytDirectSongs.mapIndexed { i, s -> i to s } +
            ytLyricSongs.mapIndexed { i, s -> (i + 2) to s })
        combinedYt.forEach { (rank, song) ->
            if (isUndesiredVariant(song.title, normQuery)) return@forEach
            val item = getOrPutItem(song.title, song.artist)
            if (item.resolvedSong == null || rank < item.ytRank) {
                item.resolvedSong = song
                item.ytRank = rank
            }
            val normTitle = normalizeBaseTitle(song.title)
            val baseScore = when {
                normQuery.isNotBlank() && normTitle == normQuery -> 97
                normQuery.isNotBlank() && normQuery in normTitle -> 90
                else -> {
                    val overlap = tokenOverlapRatio(queryTokens, tokenize("${song.title} ${song.artist}"))
                    (58 + (overlap * 26).toInt() - rank.coerceAtMost(6) * 2).coerceIn(42, 82)
                }
            }
            item.ytScore = maxOf(item.ytScore ?: 0, baseScore)
        }

        // 4. Gemini AI suggestions (fuzzy recall, voice transcripts, similarity rationale)
        aiCandidates.forEach { cand ->
            val item = getOrPutItem(cand.title, cand.artist)
            if (item.aiScore == null || cand.similarityPercent > (item.aiScore ?: 0)) {
                item.aiScore = cand.similarityPercent
                item.aiReason = cand.reason
            }
        }

        if (pool.isEmpty()) return emptyList()

        // Pick top candidates to verify against REAL lyrics & resolve playable YT Music tracks in parallel.
        val topPool = pool.values
            .map { it to computeFinalScore(it, normQuery) }
            .sortedByDescending { it.second }
            .take(10)
            .map { it.first }

        val verifiedCandidates = coroutineScope {
            topPool.mapIndexed { idx, item ->
                async {
                    val resolvedSong = item.resolvedSong
                        ?: resolveBestCatalogTrack(item.displayTitle, item.displayArtist)
                        ?: return@async null

                    // If we haven't already verified a >=95% exact lyric or title match, fetch the
                    // real lyrics (LRCLIB first, then Genius fallback for top 4) and score against them!
                    val currentBest = computeFinalScore(item, normQuery)
                    if (normQuery.split(' ').size >= 2 && currentBest < 95) {
                        val realLyrics = withTimeoutOrNull(4_200L) {
                            LrcLib.fetchLyricsText(resolvedSong.title, resolvedSong.artist)
                                ?: if (idx < 4) {
                                    Genius.lyrics(resolvedSong.title, resolvedSong.artist)
                                        ?.joinToString("\n") { it.text }
                                        ?.takeIf { it.isNotBlank() }
                                } else {
                                    null
                                }
                        }
                        if (!realLyrics.isNullOrBlank()) {
                            val eval = scoreFullLyrics(query, realLyrics)
                            if (eval != null) {
                                item.lrclibScore = maxOf(item.lrclibScore ?: 0, eval.percent)
                                if (eval.matchedLine.isNotBlank()) {
                                    item.lrclibSnippet = eval.matchedLine
                                }
                                if (eval.isExactPhrase) {
                                    item.aiReason = "Exact lyric: “${eval.matchedLine.take(92)}”"
                                }
                            }
                        }
                    }

                    val finalScore = computeFinalScore(item, normQuery).coerceIn(1, 99)
                    val reason = buildMatchReason(item, normQuery, finalScore)
                    RankedSongMatch(
                        song = resolvedSong,
                        similarityPercent = finalScore,
                        reason = reason,
                    )
                }
            }.awaitAll().filterNotNull()
        }

        // Final deduplication by both videoId and canonical title+artist so all 5 are distinct songs.
        val seenVideoIds = HashSet<String>()
        val seenCanonical = HashSet<String>()
        val finalList = mutableListOf<RankedSongMatch>()
        for (match in verifiedCandidates.sortedByDescending { it.similarityPercent }) {
            val cKey = canonicalKey(match.song.title, match.song.artist)
            if (!seenVideoIds.add(match.song.videoId)) continue
            if (!seenCanonical.add(cKey)) continue
            finalList.add(match)
            if (finalList.size >= MAX_RESULTS) break
        }
        return finalList
    }

    private data class LyricEval(
        val percent: Int,
        val matchedLine: String,
        val isExactPhrase: Boolean,
    )

    private fun scoreLyricSnippet(query: String, snippet: String): LyricEval? =
        scoreFullLyrics(query, snippet)

    /**
     * Scores [query] against real [lyricsText] across single lines AND adjacent 2-3 line windows.
     * Contraction-insensitive ("you're" == "youre") and typo-tolerant via bigram Dice similarity.
     */
    private fun scoreFullLyrics(query: String, lyricsText: String): LyricEval? {
        val normQuery = normalizeLoose(query)
        if (normQuery.length < 3) return null
        val queryTokens = normQuery.split(' ').filter { it.isNotBlank() }
        if (queryTokens.isEmpty()) return null

        val lines = lyricsText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("[") }
            .toList()
        if (lines.isEmpty()) return null

        // 1. Exact phrase match across the full joined lyrics (catches multi-line pasted lyrics!)
        val joinedNorm = normalizeLoose(lines.joinToString(" "))
        if (normQuery in joinedNorm) {
            val bestLine = lines.firstOrNull { normQuery in normalizeLoose(it) }
                ?: lines.windowed(size = 2, step = 1, partialWindows = true)
                    .firstOrNull { normQuery in normalizeLoose(it.joinToString(" ")) }
                    ?.joinToString(" / ")
                ?: lines.first()
            val wordCountBonus = when {
                queryTokens.size >= 5 -> 99
                queryTokens.size >= 3 -> 98
                else -> 95
            }
            return LyricEval(
                percent = wordCountBonus,
                matchedLine = bestLine.take(100),
                isExactPhrase = true,
            )
        }

        // 2. Check sliding windows of 1..3 consecutive lines for exact token order or high fuzzy overlap.
        var bestScore = 0
        var bestSnippet = ""
        val windowMax = if (queryTokens.size <= 6) 2 else 3
        for (windowSize in 1..windowMax) {
            for (window in lines.windowed(size = windowSize, step = 1, partialWindows = true)) {
                val rawWindow = window.joinToString(" / ")
                val normWindow = normalizeLoose(window.joinToString(" "))
                val winTokens = normWindow.split(' ').filter { it.isNotBlank() }.toSet()
                if (winTokens.isEmpty()) continue

                val matchedTokens = queryTokens.count { it in winTokens }
                val tokenRecall = matchedTokens.toFloat() / queryTokens.size.toFloat()
                if (tokenRecall < 0.35f) continue

                val dice = bigramDice(normQuery, normWindow)
                val allWordsPresent = matchedTokens == queryTokens.size

                val score = when {
                    allWordsPresent && dice >= 0.72f -> 95
                    allWordsPresent -> 91
                    else -> (tokenRecall * 62f + dice * 32f).toInt().coerceIn(38, 90)
                }
                if (score > bestScore) {
                    bestScore = score
                    bestSnippet = rawWindow
                }
            }
        }
        return if (bestScore > 0) {
            LyricEval(percent = bestScore, matchedLine = bestSnippet.take(100), isExactPhrase = bestScore >= 95)
        } else {
            null
        }
    }

    private fun bigramDice(a: String, b: String): Float {
        if (a.length < 2 || b.length < 2) return if (a == b) 1f else 0f
        if (a in b) return 1f
        val bgA = HashSet<String>(a.length)
        for (i in 0 until a.length - 1) bgA.add(a.substring(i, i + 2))
        val bgB = HashSet<String>(b.length)
        for (i in 0 until b.length - 1) bgB.add(b.substring(i, i + 2))
        var overlap = 0
        for (g in bgA) if (g in bgB) overlap++
        return (2f * overlap) / (bgA.size + bgB.size).coerceAtLeast(1)
    }

    private fun normalizeLoose(text: String): String =
        text.lowercase(Locale.ROOT)
            // Collapse apostrophes inside contractions so "you're" == "youre" and "don't" == "dont"
            .replace(Regex("(?<=\\p{L})['’](?=\\p{L})"), "")
            .replace(NON_WORD_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    private fun computeFinalScore(item: EvidencePoolItem, normQuery: String): Int {
        val normTitle = normalizeBaseTitle(item.displayTitle)
        val exactTitleBoost = when {
            normQuery.isNotBlank() && normTitle == normQuery -> 96
            normQuery.isNotBlank() && normQuery in normTitle -> 89
            else -> 0
        }
        val bestSource = maxOf(
            item.geniusScore ?: 0,
            item.lrclibScore ?: 0,
            item.ytScore ?: 0,
            item.aiScore ?: 0,
            exactTitleBoost,
        )
        // Only add corroboration bonus when multiple sources agree (never push above 99).
        val multiSourceBonus = when {
            item.sourceCount() >= 3 && bestSource >= 75 -> 3
            item.sourceCount() == 2 && bestSource >= 80 -> 2
            else -> 0
        }
        return (bestSource + multiSourceBonus).coerceIn(20, 99)
    }

    private fun buildMatchReason(item: EvidencePoolItem, normQuery: String, finalScore: Int): String {
        val snippet = item.lrclibSnippet ?: item.geniusSnippet
        if (!snippet.isNullOrBlank()) {
            val cleanSnippet = snippet.replace("\n", " ").trim().take(92)
            return if (finalScore >= 95) {
                "Exact lyric: “$cleanSnippet”"
            } else {
                "Lyric match: “$cleanSnippet”"
            }
        }
        if (!item.aiReason.isNullOrBlank()) {
            return item.aiReason.orEmpty()
        }
        val normTitle = normalizeBaseTitle(item.displayTitle)
        return when {
            normQuery.isNotBlank() && normTitle == normQuery -> "Exact song title & phrase match"
            normQuery.isNotBlank() && normQuery in normTitle -> "Title contains your searched phrase"
            item.geniusScore != null -> "Matched on Genius lyric index"
            item.lrclibScore != null -> "Matched on LRCLIB lyrics database"
            else -> "Matched on YouTube Music catalog"
        }
    }

    private suspend fun resolveBestCatalogTrack(expectedTitle: String, expectedArtist: String): Song? {
        val fullQuery = "$expectedTitle $expectedArtist".trim()
        if (fullQuery.isBlank()) return null

        val primaryHits = searchCatalogSongs(fullQuery)
        val candidates = if (primaryHits.isEmpty() && expectedArtist.isNotBlank()) {
            searchCatalogSongs(expectedTitle)
        } else {
            primaryHits
        }
        if (candidates.isEmpty()) return null

        val expTitleNorm = normalizeBaseTitle(expectedTitle)
        val expArtistNorm = primaryArtist(expectedArtist)
        val expTitleTokens = tokenize(expectedTitle)
        val expArtistTokens = tokenize(expectedArtist)

        return candidates.maxByOrNull { song ->
            var score = 0
            val candTitleNorm = normalizeBaseTitle(song.title)
            val candArtistNorm = primaryArtist(song.artist)
            val candTitleTokens = tokenize(song.title)
            val candArtistTokens = tokenize(song.artist)

            if (expTitleNorm.isNotBlank()) {
                score += when {
                    candTitleNorm == expTitleNorm -> 100
                    expTitleNorm in candTitleNorm || candTitleNorm in expTitleNorm -> 55
                    else -> (tokenOverlapRatio(expTitleTokens, candTitleTokens) * 40).toInt()
                }
            }
            if (expArtistNorm.isNotBlank()) {
                score += when {
                    candArtistNorm == expArtistNorm -> 90
                    expArtistNorm in candArtistNorm || candArtistNorm in expArtistNorm -> 50
                    else -> (tokenOverlapRatio(expArtistTokens, candArtistTokens) * 35).toInt()
                }
            }
            if (isUndesiredVariant(song.title, expTitleNorm)) {
                score -= 65
            }
            score
        }?.takeIf { chosen ->
            if (expArtistNorm.isBlank()) return@takeIf true
            val titleMatch = tokenOverlapRatio(expTitleTokens, tokenize(chosen.title)) > 0f ||
                normalizeBaseTitle(chosen.title).contains(expTitleNorm)
            val artistMatch = tokenOverlapRatio(expArtistTokens, tokenize(chosen.artist)) > 0f ||
                primaryArtist(chosen.artist).contains(expArtistNorm) ||
                expArtistNorm.contains(primaryArtist(chosen.artist))
            titleMatch || artistMatch
        }
    }

    private suspend fun searchCatalogSongs(query: String): List<Song> {
        val songHits = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull().orEmpty()
        val hits = if (songHits.isEmpty()) {
            YtMusicRepository.search(query, SearchFilter.ALL).getOrNull().orEmpty()
        } else {
            songHits
        }
        return hits.mapNotNull { hit ->
            when (hit) {
                is SearchResult.TopTrack -> hit.song
                is SearchResult.Track -> hit.song
                is SearchResult.Browse -> null
            }
        }
    }

    private fun canonicalKey(title: String, artist: String): String =
        "${normalizeBaseTitle(title)}|${primaryArtist(artist)}"

    private fun normalizeBaseTitle(title: String): String {
        val stripped = title.replace(VERSION_NOISE_REGEX, " ")
        return normalizeForMatch(stripped)
    }

    private fun primaryArtist(artist: String): String {
        val first = artist
            .substringBefore(" & ")
            .substringBefore(", ")
            .substringBefore(" feat.")
            .substringBefore(" ft.")
            .substringBefore(" x ")
            .substringBefore(" X ")
            .substringBefore(" • ")
        return normalizeForMatch(first)
    }

    private fun normalizeForMatch(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(NON_WORD_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    private fun tokenize(text: String): Set<String> =
        normalizeForMatch(text).split(' ').filter { it.length >= 2 }.toSet()

    private fun tokenOverlapRatio(expected: Set<String>, actual: Set<String>): Float {
        if (expected.isEmpty() || actual.isEmpty()) return 0f
        val matched = expected.count { it in actual }
        return matched.toFloat() / expected.size.toFloat()
    }

    private fun isUndesiredVariant(title: String, normQuery: String): Boolean {
        val lower = title.lowercase(Locale.ROOT)
        return PENALTY_VERSION_REGEX.containsMatchIn(lower) &&
            !PENALTY_VERSION_REGEX.containsMatchIn(normQuery)
    }

    private fun isConnectivityError(e: Throwable): Boolean =
        e is UnknownHostException || e is SocketTimeoutException || e is IOException

    private fun friendlyErrorMessage(e: Exception, isAudio: Boolean): String {
        val raw = e.message.orEmpty().lowercase(Locale.ROOT)
        return when {
            isConnectivityError(e) -> "No internet connection. Please check your network and try again."
            "app check" in raw || "403" in raw ->
                if (isAudio) "Audio recognition is temporarily unavailable. Try typing a lyric line instead."
                else "AI matching is unavailable right now. Please try again in a moment."
            e is QuotaExceededException || "429" in raw ->
                "Too many searches right now. Please wait a few seconds and retry."
            e is RequestTimeoutException || "timeout" in raw ->
                "Matching timed out. Please try again."
            else ->
                if (isAudio) "Could not match that audio clip right now. Try recording a clearer clip."
                else "Could not search right now. Please try again."
        }
    }

    private fun isTransient(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase(Locale.ROOT)
            if ("app check" in msg || FINDER_NON_TRANSIENT_HTTP.containsMatchIn(msg)) return false
            return FINDER_TRANSIENT_HTTP.containsMatchIn(msg) ||
                FINDER_TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun streamJson(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: Content,
    ): String = runWithFallback(primary, fallback) { model ->
        val sb = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                sb.append(delta)
            }
        }
        sb.toString()
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(FINDER_PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(FINDER_TAG, "Primary model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransient(e)) throw e
            Log.w(FINDER_TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FINDER_FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private data class Quint<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E,
    )
}

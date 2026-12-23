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

data class SonicDnaReport(
    val song: Song,
    val bpmEstimate: Int,
    val musicalKey: String,
    val energyScore: Int,
    val moodScore: Int,
    val atmosphereTag: String,
    val sonicSignature: String,
    val storyAndCraft: String,
    val nextGems: List<ResolvedAiTrack>,
)

data class VoiceConciergeResult(
    val transcript: String,
    val intentLabel: String,
    val conciergeReply: String,
    val tracks: List<ResolvedAiTrack>,
    val isDirectMusicClip: Boolean = false,
)

data class MediaSongMatch(
    val song: Song,
    val confidenceLabel: String,
    val explanation: String,
    val heardLyrics: String? = null,
    val alternatives: List<Song> = emptyList(),
)

private const val TAG = "NeuralMusicConcierge"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val DNA_CACHE_MAX = 40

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

object NeuralMusicConcierge {

    private val dnaCacheLock = Any()
    private val dnaCache = object : LinkedHashMap<String, SonicDnaReport>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SonicDnaReport>?): Boolean =
            size > DNA_CACHE_MAX
    }

    private val dnaSchema = Schema.obj(
        properties = mapOf(
            "bpmEstimate" to Schema.integer(description = "Estimated tempo in beats per minute (50-200)."),
            "musicalKey" to Schema.string(description = "Likely musical key, e.g. 'F# Minor' or 'C Major'."),
            "energyScore" to Schema.integer(description = "Energy intensity from 1 (ambient) to 100 (explosive)."),
            "moodScore" to Schema.integer(description = "Emotional brightness from 1 (melancholic/dark) to 100 (euphoric)."),
            "atmosphereTag" to Schema.string(description = "Evocative 2-4 word sonic mood label, e.g. 'Midnight Analog Synthwave'."),
            "sonicSignature" to Schema.string(description = "Concise 4-8 word summary of instrumentation and mix texture."),
            "storyAndCraft" to Schema.string(description = "2-3 classy editorial sentences about the song's production craft, atmosphere, and cultural appeal."),
            "nextGems" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Exact official track title."),
                        "artist" to Schema.string(description = "Primary artist name."),
                        "reason" to Schema.string(description = "Short note on why its sonic DNA flows from this track."),
                    ),
                ),
                description = "Exactly 3 real songs that pair seamlessly next.",
            ),
        ),
    )

    private val voiceSchema = Schema.obj(
        properties = mapOf(
            "isDirectMusicClip" to Schema.boolean(
                description = "True if this audio is a recording of a real song playing (speaker, radio, video audio, humming, or singing one specific song) rather than a spoken prompt asking for mood/playlist suggestions.",
            ),
            "transcript" to Schema.string(description = "Faithful transcription of spoken words OR verbatim lyrics heard in the recording."),
            "intentLabel" to Schema.string(description = "Short 2-3 word label such as 'Recorded Song Match', 'Hummed Melody', 'Song Request', or 'Vibe Curation'."),
            "conciergeReply" to Schema.string(description = "Warm, concise 1-2 sentence concierge note explaining the match or curated picks."),
            "tracks" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Exact official track title."),
                        "artist" to Schema.string(description = "Primary artist name."),
                        "reason" to Schema.string(description = "Why this song matches the audio."),
                    ),
                ),
                description = "Up to 5 real, verifiable songs ranked most likely first (or matching playlist tracks for a spoken mood prompt).",
            ),
        ),
    )

    private val dnaSystemInstruction = content {
        text(
            "You are Pusic's high-taste musicologist and mastering engineer. " +
                "Analyze the requested track's sonic profile accurately and recommend 3 REAL, verifiable songs " +
                "with seamless harmonic/vibe transition.",
        )
    }

    private val voiceSystemInstruction = content {
        text(
            "You are Pusic's Neural Music Concierge & Shazam-class Audio Recognizer. Listen closely to the entire audio clip. " +
                "First decide if it is (A) recorded music playing from a speaker/room, singing, or humming of ONE specific real song (set isDirectMusicClip=true and rank top likely matches), " +
                "OR (B) a spoken voice command asking for a song, lyric lookup, artist, or mood playlist (set isDirectMusicClip=false). " +
                "Transcribe spoken words or heard lyrics faithfully and ONLY return REAL, published songs.",
        )
    }

    private fun buildJsonConfig(schema: Schema, level: ThinkingLevel, maxTokens: Int) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = maxTokens
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryDnaModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildJsonConfig(dnaSchema, ThinkingLevel.LOW, 4096),
            systemInstruction = dnaSystemInstruction,
        )
    }

    private val fallbackDnaModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildJsonConfig(dnaSchema, ThinkingLevel.MINIMAL, 4096),
            systemInstruction = dnaSystemInstruction,
        )
    }

    private val primaryVoiceModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildJsonConfig(voiceSchema, ThinkingLevel.MEDIUM, 4096),
            systemInstruction = voiceSystemInstruction,
        )
    }

    private val fallbackVoiceModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildJsonConfig(voiceSchema, ThinkingLevel.MINIMAL, 4096),
            systemInstruction = voiceSystemInstruction,
        )
    }

    private val songIdSchema = Schema.obj(
        properties = mapOf(
            "found" to Schema.boolean(description = "True if any recognizable real song is audible or strongly identified from metadata."),
            "heardLyrics" to Schema.string(description = "Exact verbatim lyrics heard in the audio clip (empty if purely instrumental or unclear)."),
            "audioDescription" to Schema.string(description = "Brief note describing instrumentation, vocal style, language, tempo, and whether sped-up/slowed/remix."),
            "candidates" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Exact official song title (without extra YouTube tags)."),
                        "artist" to Schema.string(description = "Primary recording artist name."),
                        "confidence" to Schema.string(description = "One of: 'Exact Match', 'High Confidence', 'Remix Match', or 'Possible Match'."),
                        "reason" to Schema.string(description = "Short explanation citing matched lyrics, riff, beat, or metadata."),
                    ),
                ),
                description = "Up to 3 ranked candidate songs ordered from most likely (#1) to alternate possibilities (#2, #3).",
            ),
        ),
    )

    private val songIdSystemInstruction = content {
        text(
            "You are Pusic's Neural Audio Forensic Engine. Listen carefully to every detail of the audio clip " +
                "(melody, vocal timbre, chords, bassline, beat, language, and spoken/sung lyrics), alongside any creator or caption clues. " +
                "First transcribe exact heard lyrics verbatim, then rank up to 3 REAL, verifiable published songs that match — " +
                "even if pitched, sped up, slowed+reverb, acoustic cover, or recorded via microphone. Never invent fake song titles.",
        )
    }

    private val primarySongIdModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildJsonConfig(songIdSchema, ThinkingLevel.MEDIUM, 4096),
            systemInstruction = songIdSystemInstruction,
        )
    }

    private val fallbackSongIdModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildJsonConfig(songIdSchema, ThinkingLevel.MINIMAL, 4096),
            systemInstruction = songIdSystemInstruction,
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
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

    fun getCachedSonicDna(videoId: String): SonicDnaReport? = synchronized(dnaCacheLock) {
        dnaCache[videoId]
    }

    suspend fun analyzeSonicDna(song: Song, forceRefresh: Boolean = false): Result<SonicDnaReport> {
        if (!forceRefresh) {
            getCachedSonicDna(song.videoId)?.let { return Result.success(it) }
        }
        return try {
            val promptText = buildString {
                appendLine("Analyze the Sonic DNA of this track:")
                appendLine("Title: ${song.title}")
                if (song.artist.isNotBlank()) appendLine("Artist: ${song.artist}")
                song.albumName?.takeIf { it.isNotBlank() }?.let { appendLine("Album: $it") }
                song.durationText?.takeIf { it.isNotBlank() }?.let { appendLine("Duration: $it") }
                appendLine("Provide its BPM, key, energy, mood, signature instruments, editorial story, and 3 complementary Play Next tracks.")
            }

            val jsonStr = streamJson(
                primary = primaryDnaModel,
                fallback = fallbackDnaModel,
                prompt = content { text(promptText) },
            )
            if (jsonStr.isBlank()) {
                return Result.failure(IllegalStateException("AI returned an empty Sonic DNA response."))
            }

            val json = JSONObject(jsonStr)
            val bpm = json.optInt("bpmEstimate", 110).coerceIn(50, 200)
            val key = json.optString("musicalKey").ifBlank { "C Minor" }
            val energy = json.optInt("energyScore", 68).coerceIn(1, 100)
            val mood = json.optInt("moodScore", 56).coerceIn(1, 100)
            val atmosphere = json.optString("atmosphereTag").ifBlank { "Signature Studio Sound" }
            val signature = json.optString("sonicSignature").ifBlank { "Layered rhythm and crisp vocals" }
            val story = json.optString("storyAndCraft").ifBlank {
                "A sculpted arrangement balancing atmospheric texture with forward momentum."
            }

            val suggestions = mutableListOf<AiSuggestedTrack>()
            val gemsArr = json.optJSONArray("nextGems")
            if (gemsArr != null) {
                for (i in 0 until gemsArr.length()) {
                    val obj = gemsArr.optJSONObject(i) ?: continue
                    val t = obj.optString("title").trim()
                    val a = obj.optString("artist").trim()
                    val r = obj.optString("reason").trim()
                    if (t.isNotEmpty() && a.isNotEmpty()) {
                        suggestions.add(AiSuggestedTrack(t, a, r))
                    }
                }
            }

            val resolved = resolveSuggestedTracks(suggestions, excludeVideoId = song.videoId)
            val report = SonicDnaReport(
                song = song,
                bpmEstimate = bpm,
                musicalKey = key,
                energyScore = energy,
                moodScore = mood,
                atmosphereTag = atmosphere,
                sonicSignature = signature,
                storyAndCraft = story,
                nextGems = resolved,
            )
            synchronized(dnaCacheLock) {
                dnaCache[song.videoId] = report
            }
            Result.success(report)
        } catch (c: CancellationException) {
            throw c
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Sonic DNA timed out", e)
            Result.failure(IllegalStateException("Sonic DNA analysis timed out. Please try again."))
        } catch (e: Exception) {
            Log.e(TAG, "Sonic DNA analysis failed", e)
            Result.failure(e)
        }
    }

    suspend fun understandVoiceNote(
        audioBytes: ByteArray,
        mimeType: String = "audio/wav",
    ): Result<VoiceConciergeResult> {
        if (audioBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Audio note was empty."))
        }
        return try {
            val prompt = content {
                inlineData(audioBytes, mimeType)
                text(
                    "Listen carefully to this audio message. " +
                        "If it contains music playing from a speaker/room, singing, or humming, set isDirectMusicClip=true, " +
                        "transcribe any audible lyrics, and list the top likely real song matches ranked #1 first. " +
                        "If the user is speaking a request (e.g. 'play upbeat gym music' or 'find that song with lyrics...'), " +
                        "set isDirectMusicClip=false, transcribe their request, and list 1 to 5 real matching songs.",
                )
            }

            val jsonStr = streamJson(
                primary = primaryVoiceModel,
                fallback = fallbackVoiceModel,
                prompt = prompt,
            )
            if (jsonStr.isBlank()) {
                return Result.failure(IllegalStateException("Could not understand the audio message."))
            }

            val json = JSONObject(jsonStr)
            val isDirectClip = json.optBoolean("isDirectMusicClip", false)
            val transcript = json.optString("transcript").ifBlank { "Audio message" }
            val intentLabel = json.optString("intentLabel").ifBlank {
                if (isDirectClip) "Song Identification" else "Voice Request"
            }
            val reply = json.optString("conciergeReply").ifBlank {
                "Here are the tracks matched to your audio."
            }

            val suggestions = mutableListOf<AiSuggestedTrack>()
            val arr = json.optJSONArray("tracks")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val t = obj.optString("title").trim()
                    val a = obj.optString("artist").trim()
                    val r = obj.optString("reason").trim()
                    if (t.isNotEmpty()) {
                        suggestions.add(AiSuggestedTrack(t, a, r))
                    }
                }
            }

            var resolved = resolveSuggestedTracks(suggestions)
            // Lyric / transcript cross-search rescue if direct track resolution failed
            if (resolved.isEmpty() && transcript.split(' ').count { it.length >= 2 } >= 3) {
                val lyricHit = resolveSingleSongQuery(transcript.take(120))
                if (lyricHit != null) {
                    resolved = listOf(ResolvedAiTrack(lyricHit, "Matched from heard lyrics/words"))
                }
            }

            if (resolved.isEmpty()) {
                return Result.failure(IllegalStateException("Heard \"$transcript\", but could not match playable songs."))
            }

            Result.success(
                VoiceConciergeResult(
                    transcript = transcript,
                    intentLabel = intentLabel,
                    conciergeReply = reply,
                    tracks = resolved,
                    isDirectMusicClip = isDirectClip,
                ),
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Voice concierge timed out", e)
            Result.failure(IllegalStateException("Audio analysis timed out. Please try a shorter clip."))
        } catch (e: Exception) {
            Log.e(TAG, "Voice concierge failed", e)
            Result.failure(e)
        }
    }

    suspend fun buildAutoDjFlow(
        seedSong: Song?,
        vibeHint: String? = null,
        trackCount: Int = 6,
    ): Result<GeneratedAiPlaylist> {
        return try {
            val prompt = buildString {
                if (seedSong != null) {
                    append("Seamless Auto-DJ continuation starting from \"${seedSong.title}\" by ${seedSong.artist}")
                    if (!vibeHint.isNullOrBlank()) {
                        append(" — leaning into: $vibeHint")
                    }
                    append(". Smooth harmonic & tempo flow, avoiding repeating the seed song.")
                } else {
                    append(vibeHint?.takeIf { it.isNotBlank() } ?: "Sleek late-night electronic and melodic lounge DJ flow")
                }
            }
            val draft = AiPlaylistRepository.generateSuggestions(prompt, trackCount.coerceIn(5, 10))
            val resolved = AiPlaylistRepository.resolveTracks(draft)
            val filtered = if (seedSong != null) {
                val rest = resolved.tracks.filterNot { it.song.videoId == seedSong.videoId }
                if (rest.isNotEmpty()) resolved.copy(tracks = rest) else resolved
            } else {
                resolved
            }
            Result.success(filtered)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Log.e(TAG, "Auto-DJ flow failed", e)
            Result.failure(e)
        }
    }

    private suspend fun resolveSuggestedTracks(
        suggestions: List<AiSuggestedTrack>,
        excludeVideoId: String? = null,
    ): List<ResolvedAiTrack> = coroutineScope {
        val resolved = suggestions.map { suggested ->
            async {
                val query = "${suggested.title} ${suggested.artist}".trim()
                val songHits = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull().orEmpty()
                val fallbackHits = if (songHits.isEmpty()) {
                    YtMusicRepository.search(query, SearchFilter.ALL).getOrNull().orEmpty()
                } else {
                    songHits
                }
                val match = fallbackHits.firstNotNullOfOrNull { hit ->
                    when (hit) {
                        is SearchResult.TopTrack -> hit.song
                        is SearchResult.Track -> hit.song
                        is SearchResult.Browse -> null
                    }
                }
                match?.let { ResolvedAiTrack(song = it, reason = suggested.reason) }
            }
        }.awaitAll().filterNotNull()

        val seen = HashSet<String>()
        if (excludeVideoId != null) seen.add(excludeVideoId)
        resolved.filter { seen.add(it.song.videoId) }
    }

    suspend fun identifySongFromMedia(
        audioBytes: ByteArray?,
        mimeType: String = "audio/wav",
        videoTitle: String,
        author: String,
        caption: String?,
        musicTitleHint: String?,
        musicArtistHint: String?,
    ): Result<MediaSongMatch> {
        // Tier 1: Verified official track attribution (YouTube Topic/Content-ID, IG Clips Audio, TikTok verified music)
        if (!musicTitleHint.isNullOrBlank()) {
            val q = listOfNotNull(musicTitleHint, musicArtistHint).joinToString(" ").trim()
            val directHit = resolveSingleSongQuery(q)
            if (directHit != null && hasLooseTokenMatch(musicTitleHint, directHit.title)) {
                return Result.success(
                    MediaSongMatch(
                        song = directHit,
                        confidenceLabel = "Verified Audio Credit",
                        explanation = "Matched directly from official media audio credit ($q).",
                    ),
                )
            }
        }

        // Tier 2: Multimodal Acoustic + Lyric Forensics via Firebase AI Logic
        return try {
            val clueText = buildString {
                appendLine("Listen closely to the audio clip and identify the exact published song:")
                if (videoTitle.isNotBlank()) appendLine("Post/Video Title: ${videoTitle.take(200)}")
                if (author.isNotBlank()) appendLine("Creator/Channel: $author")
                if (!caption.isNullOrBlank()) appendLine("Caption: ${caption.take(400)}")
                if (!musicTitleHint.isNullOrBlank()) {
                    appendLine("Sound Attribution Tag: $musicTitleHint ${musicArtistHint.orEmpty()}")
                }
                appendLine("1) Transcribe any exact lyrics heard verbatim in heardLyrics.")
                appendLine("2) Note beat/vocal/remix characteristics in audioDescription.")
                appendLine("3) Return up to 3 real published candidate songs ranked most likely first.")
            }

            val prompt = content {
                if (audioBytes != null && audioBytes.isNotEmpty() && audioBytes.size <= 16 * 1024 * 1024) {
                    inlineData(audioBytes, mimeType)
                }
                text(clueText)
            }

            val jsonStr = streamJson(
                primary = primarySongIdModel,
                fallback = fallbackSongIdModel,
                prompt = prompt,
            )
            if (jsonStr.isBlank()) {
                return Result.failure(IllegalStateException("Audio recognition returned an empty response."))
            }

            val json = JSONObject(jsonStr)
            val found = json.optBoolean("found", false)
            val heardLyrics = json.optString("heardLyrics").trim()
            val audioDescription = json.optString("audioDescription").trim()

            data class RawCandidate(
                val title: String,
                val artist: String,
                val confidence: String,
                val reason: String,
            )

            val parsedCandidates = mutableListOf<RawCandidate>()
            val candArr = json.optJSONArray("candidates")
            if (candArr != null) {
                for (i in 0 until candArr.length()) {
                    val obj = candArr.optJSONObject(i) ?: continue
                    val t = obj.optString("title").trim()
                    val a = obj.optString("artist").trim()
                    val conf = obj.optString("confidence").ifBlank { "AI Audio Match" }
                    val rsn = obj.optString("reason").trim()
                    if (t.isNotBlank()) {
                        parsedCandidates.add(RawCandidate(t, a, conf, rsn))
                    }
                }
            }

            // Backwards safety if single fields ever populate
            if (parsedCandidates.isEmpty()) {
                val legacyTitle = json.optString("title").trim()
                val legacyArtist = json.optString("artist").trim()
                if (legacyTitle.isNotBlank()) {
                    parsedCandidates.add(
                        RawCandidate(
                            title = legacyTitle,
                            artist = legacyArtist,
                            confidence = json.optString("confidence").ifBlank { "AI Audio Match" },
                            reason = json.optString("explanation").ifBlank { audioDescription },
                        ),
                    )
                }
            }

            if ((!found && parsedCandidates.isEmpty() && heardLyrics.isBlank())) {
                return Result.failure(
                    IllegalStateException(
                        audioDescription.ifBlank { "No recognizable commercial song was detected in this audio." },
                    ),
                )
            }

            // Resolve all AI candidates in parallel against the YouTube Music catalog
            val resolvedPairs: List<Pair<RawCandidate, Song>> = coroutineScope {
                parsedCandidates.map { cand ->
                    async {
                        val query = "${cand.title} ${cand.artist}".trim()
                        val resolved = resolveSingleSongQuery(query)
                            ?: if (cand.artist.isNotBlank()) resolveSingleSongQuery(cand.title) else null
                        resolved?.let { cand to it }
                    }
                }.awaitAll().filterNotNull()
            }.distinctBy { it.second.videoId }

            // Lyrics rescue search if AI candidates didn't match catalog or returned empty despite clear lyrics
            var primaryPair = resolvedPairs.firstOrNull()
            if (primaryPair == null && heardLyrics.split(' ').count { it.length >= 2 } >= 4) {
                val lyricHit = resolveSingleSongQuery(heardLyrics.take(120))
                if (lyricHit != null) {
                    primaryPair = RawCandidate(
                        title = lyricHit.title,
                        artist = lyricHit.artist,
                        confidence = "Lyric Search Match",
                        reason = "Matched catalog via heard lyrics: \"${heardLyrics.take(80)}\"",
                    ) to lyricHit
                }
            }

            val winner = primaryPair
                ?: return Result.failure(
                    IllegalStateException(
                        parsedCandidates.firstOrNull()?.let {
                            "Heard \"${it.title}\" (${it.artist}), but could not find a playable track in catalog."
                        } ?: "No recognizable commercial song was detected in this audio.",
                    ),
                )

            val alternatives = resolvedPairs.map { it.second }.filter { it.videoId != winner.second.videoId }
            val explanationText = winner.first.reason.ifBlank { audioDescription }.ifBlank {
                "Recognized from the video audio track."
            }

            Result.success(
                MediaSongMatch(
                    song = winner.second,
                    confidenceLabel = winner.first.confidence,
                    explanation = explanationText,
                    heardLyrics = heardLyrics.takeIf { it.isNotBlank() },
                    alternatives = alternatives,
                ),
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Song identification timed out", e)
            Result.failure(IllegalStateException("Song recognition timed out. Please try again."))
        } catch (e: Exception) {
            Log.e(TAG, "Song identification failed", e)
            Result.failure(e)
        }
    }

    private fun hasLooseTokenMatch(expected: String, actual: String): Boolean {
        val tokensA = expected.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
        val tokensB = actual.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return true
        return tokensA.any { it in tokensB }
    }

    private suspend fun resolveSingleSongQuery(query: String): Song? {
        if (query.isBlank()) return null
        val songHits = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull().orEmpty()
        val hits = if (songHits.isEmpty()) {
            YtMusicRepository.search(query, SearchFilter.ALL).getOrNull().orEmpty()
        } else {
            songHits
        }
        return hits.firstNotNullOfOrNull { hit ->
            when (hit) {
                is SearchResult.TopTrack -> hit.song
                is SearchResult.Track -> hit.song
                is SearchResult.Browse -> null
            }
        }
    }
}

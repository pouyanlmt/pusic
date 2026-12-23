package com.music.bitchord.data.listentogether

import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class ArcadeStage {
    LOBBY,
    HANDOFF,
    PLAYING,
    ROUND_REVEAL,
    PODIUM,
}

data class ArcadeMatchState(
    val matchId: String = "",
    val gameType: ArcadeGameType = ArcadeGameType.WORLD_PIN,
    val playMode: ArcadePlayMode = ArcadePlayMode.SOLO_VS_BOTS,
    val landmarkPack: WorldLandmarkPack = WorldLandmarkPack.ALL,
    val soundEnabled: Boolean = true,
    val stage: ArcadeStage = ArcadeStage.LOBBY,
    val seed: Long = 0L,
    val totalRounds: Int = 5,
    val roundIndex: Int = 0,
    val activeTurnIndex: Int = 0,
    val secondsRemaining: Int = 30,
    val roundStartedAtMs: Long = 0L,
    val players: List<ArcadePlayerScore> = emptyList(),
    // Game-specific round decks
    val geoRounds: List<WorldLandmark> = emptyList(),
    val flagRounds: List<FlagChallengeQuestion> = emptyList(),
    val songRounds: List<MusicTriviaQuestion> = emptyList(),
    val vibeRounds: List<VibePrompt> = emptyList(),
    // Current round interaction state
    val pendingPinLat: Double? = null,
    val pendingPinLon: Double? = null,
    val usedGeoHint: Boolean = false,
    val geoGuesses: List<WorldPinGuess> = emptyList(),
    val quizSubmissions: List<QuizSubmission> = emptyList(),
    val vibeSubmissions: List<VibeSubmission> = emptyList(),
    val statusBanner: String? = null,
) {
    val currentLandmark: WorldLandmark? get() = geoRounds.getOrNull(roundIndex)
    val currentFlagQuestion: FlagChallengeQuestion? get() = flagRounds.getOrNull(roundIndex)
    val currentSongQuestion: MusicTriviaQuestion? get() = songRounds.getOrNull(roundIndex)
    val currentVibePrompt: VibePrompt? get() = vibeRounds.getOrNull(roundIndex)
    val activeTurnPlayer: ArcadePlayerScore? get() = players.getOrNull(activeTurnIndex)
    val hasNextRound: Boolean get() = roundIndex + 1 < totalRounds
}

/**
 * Coordinates Listen Together Party Arcade mini-games:
 * - Real-time WebSocket sync across connected party members in PARTY_LIVE
 * - Privacy-protected local multi-player turns in PASS_AND_PLAY
 * - Calibrated rival bots in SOLO_VS_BOTS so every game is playable instantly
 */
object PartyArcadeController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(ArcadeMatchState())
    val state: StateFlow<ArcadeMatchState> = _state.asStateFlow()

    private var timerJob: Job? = null
    private var incomingJob: Job? = null

    init {
        observePartyFrames()
    }

    private fun observePartyFrames() {
        incomingJob?.cancel()
        incomingJob = scope.launch {
            ListenTogether.arcadeIncoming.collect { env ->
                handleIncomingEnvelope(env)
            }
        }
    }

    fun toggleSound() {
        _state.update { it.copy(soundEnabled = !it.soundEnabled) }
    }

    private fun playCue(toneType: Int, durationMs: Int) {
        if (!_state.value.soundEnabled) return
        scope.launch(Dispatchers.Default) {
            var tg: ToneGenerator? = null
            try {
                tg = ToneGenerator(AudioManager.STREAM_MUSIC, 38)
                tg.startTone(toneType, durationMs)
                delay(durationMs.toLong() + 40L)
            } catch (_: Throwable) {
                // Audio session unavailable or cancelled
            } finally {
                runCatching { tg?.release() }
            }
        }
    }

    fun returnToLobby() {
        timerJob?.cancel()
        val keepSound = _state.value.soundEnabled
        val keepPack = _state.value.landmarkPack
        _state.value = ArcadeMatchState(
            playMode = if (ListenTogether.state.value.members.size > 1) {
                ArcadePlayMode.PARTY_LIVE
            } else {
                ArcadePlayMode.SOLO_VS_BOTS
            },
            landmarkPack = keepPack,
            soundEnabled = keepSound,
        )
    }

    fun startMatch(
        gameType: ArcadeGameType,
        playMode: ArcadePlayMode,
        totalRounds: Int = 5,
        landmarkPack: WorldLandmarkPack = _state.value.landmarkPack,
        passAndPlayNames: List<String> = emptyList(),
        broadcastToParty: Boolean = true,
    ) {
        val party = ListenTogether.state.value
        val effectiveMode = if (playMode == ArcadePlayMode.PARTY_LIVE && !party.inParty) {
            ArcadePlayMode.SOLO_VS_BOTS
        } else {
            playMode
        }

        val seed = System.currentTimeMillis() xor (gameType.ordinal.toLong() shl 16)
        val matchId = "m_${seed.toString(36)}"
        val myName = party.you?.displayName?.takeIf { it.isNotBlank() }
            ?: ListenTogether.nickname().takeIf { it.isNotBlank() }
            ?: "You"
        val myId = party.you?.memberId?.takeIf { it.isNotBlank() } ?: "local_you"

        val players = when (effectiveMode) {
            ArcadePlayMode.PARTY_LIVE -> {
                val base = party.members.mapIndexed { index, m ->
                    ArcadePlayerScore(
                        playerId = m.memberId,
                        name = m.displayName.ifBlank { "Player ${index + 1}" },
                        avatarUrl = m.avatarUrl,
                        colorArgb = PartyArcadeData.PLAYER_COLORS[index % PartyArcadeData.PLAYER_COLORS.size],
                        isBot = false,
                        isYou = m.memberId == myId,
                    )
                }.ifEmpty {
                    listOf(
                        ArcadePlayerScore(
                            playerId = myId,
                            name = myName,
                            avatarUrl = ListenTogether.myAvatarUrl(),
                            colorArgb = PartyArcadeData.PLAYER_COLORS[0],
                            isYou = true,
                        ),
                    )
                }
                // If alone in a party room, add one smart bot so you can still compete live right away
                if (base.size == 1) {
                    base + ArcadePlayerScore(
                        playerId = "bot_atlas",
                        name = "Atlas (Bot)",
                        colorArgb = PartyArcadeData.PLAYER_COLORS[1],
                        isBot = true,
                    )
                } else {
                    base
                }
            }

            ArcadePlayMode.PASS_AND_PLAY -> {
                val clean = passAndPlayNames.map { it.trim() }.filter { it.isNotEmpty() }
                    .ifEmpty { listOf(myName, "Player 2") }
                clean.take(4).mapIndexed { index, playerName ->
                    ArcadePlayerScore(
                        playerId = "local_p_$index",
                        name = playerName,
                        colorArgb = PartyArcadeData.PLAYER_COLORS[index % PartyArcadeData.PLAYER_COLORS.size],
                        isBot = false,
                        isYou = index == 0,
                    )
                }
            }

            ArcadePlayMode.SOLO_VS_BOTS -> {
                listOf(
                    ArcadePlayerScore(
                        playerId = myId,
                        name = myName,
                        avatarUrl = ListenTogether.myAvatarUrl(),
                        colorArgb = PartyArcadeData.PLAYER_COLORS[0],
                        isBot = false,
                        isYou = true,
                    ),
                    ArcadePlayerScore(
                        playerId = "bot_atlas",
                        name = "Atlas (Pro)",
                        colorArgb = PartyArcadeData.PLAYER_COLORS[1],
                        isBot = true,
                    ),
                    ArcadePlayerScore(
                        playerId = "bot_nova",
                        name = "Nova",
                        colorArgb = PartyArcadeData.PLAYER_COLORS[2],
                        isBot = true,
                    ),
                )
            }
        }

        startMatchWithSpec(
            matchId = matchId,
            gameType = gameType,
            playMode = effectiveMode,
            landmarkPack = landmarkPack,
            seed = seed,
            totalRounds = totalRounds,
            players = players,
        )

        if (broadcastToParty && effectiveMode == ArcadePlayMode.PARTY_LIVE && party.inParty) {
            ListenTogether.sendArcadeEvent(
                ArcadeWireEnvelope(
                    matchId = matchId,
                    gameType = gameType.id,
                    action = ArcadeWireEnvelope.ACTION_START_MATCH,
                    senderId = myId,
                    senderName = myName,
                    roundIndex = 0,
                    roundCount = totalRounds,
                    seed = seed,
                    sentAtMs = System.currentTimeMillis(),
                    landmarkPack = landmarkPack.id,
                ),
            )
        }
    }

    private fun startMatchWithSpec(
        matchId: String,
        gameType: ArcadeGameType,
        playMode: ArcadePlayMode,
        landmarkPack: WorldLandmarkPack,
        seed: Long,
        totalRounds: Int,
        players: List<ArcadePlayerScore>,
    ) {
        val party = ListenTogether.state.value
        val geoRounds = if (gameType == ArcadeGameType.WORLD_PIN) {
            PartyArcadeData.buildGeoRounds(seed, totalRounds, landmarkPack)
        } else {
            emptyList()
        }
        val flagRounds = if (gameType == ArcadeGameType.ATLAS_BLITZ) {
            PartyArcadeData.buildFlagRounds(seed, totalRounds)
        } else {
            emptyList()
        }
        val songRounds = if (gameType == ArcadeGameType.SONG_BLITZ) {
            PartyArcadeData.buildSongBlitzRounds(
                seed = seed,
                count = totalRounds,
                partyQueue = party.queue.items,
                currentTrack = party.playback.track,
            )
        } else {
            emptyList()
        }
        val vibeRounds = if (gameType == ArcadeGameType.VIBE_SYNC) {
            PartyArcadeData.buildVibeRounds(seed, totalRounds, party.playback.track)
        } else {
            emptyList()
        }

        val effectiveCount = when (gameType) {
            ArcadeGameType.WORLD_PIN -> geoRounds.size
            ArcadeGameType.ATLAS_BLITZ -> flagRounds.size
            ArcadeGameType.SONG_BLITZ -> songRounds.size
            ArcadeGameType.VIBE_SYNC -> vibeRounds.size
        }.coerceAtLeast(1)

        val roundSecs = roundDurationSeconds(gameType)
        val keepSound = _state.value.soundEnabled
        _state.value = ArcadeMatchState(
            matchId = matchId,
            gameType = gameType,
            playMode = playMode,
            landmarkPack = landmarkPack,
            soundEnabled = keepSound,
            stage = if (playMode == ArcadePlayMode.PASS_AND_PLAY) ArcadeStage.HANDOFF else ArcadeStage.PLAYING,
            seed = seed,
            totalRounds = effectiveCount,
            roundIndex = 0,
            activeTurnIndex = 0,
            secondsRemaining = roundSecs,
            roundStartedAtMs = System.currentTimeMillis(),
            players = players,
            geoRounds = geoRounds,
            flagRounds = flagRounds,
            songRounds = songRounds,
            vibeRounds = vibeRounds,
        )

        if (playMode != ArcadePlayMode.PASS_AND_PLAY) {
            startRoundTimer(roundSecs)
        } else {
            timerJob?.cancel()
        }
    }

    fun confirmPassAndPlayTurnReady() {
        val current = _state.value
        if (current.stage != ArcadeStage.HANDOFF) return
        val roundSecs = roundDurationSeconds(current.gameType)
        _state.update {
            it.copy(
                stage = ArcadeStage.PLAYING,
                secondsRemaining = roundSecs,
                roundStartedAtMs = System.currentTimeMillis(),
                pendingPinLat = null,
                pendingPinLon = null,
                usedGeoHint = false,
            )
        }
        startRoundTimer(roundSecs)
    }

    fun selectMapPin(lat: Double, lon: Double) {
        _state.update {
            if (it.stage != ArcadeStage.PLAYING || it.gameType != ArcadeGameType.WORLD_PIN) it
            else it.copy(pendingPinLat = lat, pendingPinLon = lon)
        }
    }

    fun useGeoHint() {
        _state.update {
            if (it.stage != ArcadeStage.PLAYING || it.gameType != ArcadeGameType.WORLD_PIN) it
            else it.copy(usedGeoHint = true)
        }
    }

    fun lockInGeoGuess() {
        val current = _state.value
        if (current.stage != ArcadeStage.PLAYING || current.gameType != ArcadeGameType.WORLD_PIN) return
        val lat = current.pendingPinLat ?: return
        val lon = current.pendingPinLon ?: return
        val landmark = current.currentLandmark ?: return
        val activePlayer = actingPlayer(current) ?: return
        if (current.geoGuesses.any { it.playerId == activePlayer.playerId }) return

        val km = GeoMath.distanceKm(lat, lon, landmark.lat, landmark.lon)
        val pts = GeoMath.geoScoreForDistanceKm(km, current.usedGeoHint)
        val nearest = PartyArcadeData.nearestCountry(lat, lon)

        val guess = WorldPinGuess(
            playerId = activePlayer.playerId,
            playerName = activePlayer.name,
            colorArgb = activePlayer.colorArgb,
            lat = lat,
            lon = lon,
            nearestCountry = nearest.name,
            nearestFlag = nearest.flag,
            distanceKm = km,
            points = pts,
        )

        playCue(ToneGenerator.TONE_PROP_BEEP, 75)
        recordGeoGuess(guess)

        if (current.playMode == ArcadePlayMode.PARTY_LIVE) {
            ListenTogether.sendArcadeEvent(
                ArcadeWireEnvelope(
                    matchId = current.matchId,
                    gameType = current.gameType.id,
                    action = ArcadeWireEnvelope.ACTION_SUBMIT_GEO,
                    senderId = activePlayer.playerId,
                    senderName = activePlayer.name,
                    roundIndex = current.roundIndex,
                    lat = lat,
                    lon = lon,
                    pointsDelta = pts,
                    distanceKm = km,
                    sentAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun recordGeoGuess(guess: WorldPinGuess) {
        val updatedGuesses = (_state.value.geoGuesses.filterNot { it.playerId == guess.playerId } + guess)
        _state.update { st ->
            st.copy(
                geoGuesses = updatedGuesses,
                pendingPinLat = if (st.playMode == ArcadePlayMode.PASS_AND_PLAY) null else st.pendingPinLat,
                pendingPinLon = if (st.playMode == ArcadePlayMode.PASS_AND_PLAY) null else st.pendingPinLon,
                players = st.players.map { p ->
                    if (p.playerId == guess.playerId) p.copy(hasAnsweredCurrentRound = true) else p
                },
            )
        }
        maybeAdvanceOrReveal()
    }

    fun submitQuizChoice(choiceIndex: Int) {
        val current = _state.value
        if (current.stage != ArcadeStage.PLAYING) return
        val correctIndex = when (current.gameType) {
            ArcadeGameType.ATLAS_BLITZ -> current.currentFlagQuestion?.correctIndex
            ArcadeGameType.SONG_BLITZ -> current.currentSongQuestion?.correctIndex
            else -> null
        } ?: return
        val activePlayer = actingPlayer(current) ?: return
        if (current.quizSubmissions.any { it.playerId == activePlayer.playerId }) return

        val elapsedMs = (System.currentTimeMillis() - current.roundStartedAtMs).coerceIn(300L, 20_000L)
        val isCorrect = choiceIndex == correctIndex
        val speedBonus = if (isCorrect) ((15_000L - elapsedMs).coerceAtLeast(0L) / 30L).toInt() else 0
        val streakBonus = if (isCorrect) (activePlayer.streak * 120).coerceAtMost(480) else 0
        val pts = if (isCorrect) 650 + speedBonus + streakBonus else 0

        val submission = QuizSubmission(
            playerId = activePlayer.playerId,
            playerName = activePlayer.name,
            colorArgb = activePlayer.colorArgb,
            choiceIndex = choiceIndex,
            isCorrect = isCorrect,
            points = pts,
            responseMs = elapsedMs,
        )

        playCue(if (isCorrect) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 90)
        recordQuizSubmission(submission)

        if (current.playMode == ArcadePlayMode.PARTY_LIVE) {
            ListenTogether.sendArcadeEvent(
                ArcadeWireEnvelope(
                    matchId = current.matchId,
                    gameType = current.gameType.id,
                    action = ArcadeWireEnvelope.ACTION_SUBMIT_QUIZ,
                    senderId = activePlayer.playerId,
                    senderName = activePlayer.name,
                    roundIndex = current.roundIndex,
                    choiceIndex = choiceIndex,
                    pointsDelta = pts,
                    responseMs = elapsedMs,
                    sentAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun recordQuizSubmission(submission: QuizSubmission) {
        _state.update { st ->
            st.copy(
                quizSubmissions = st.quizSubmissions.filterNot { it.playerId == submission.playerId } + submission,
                players = st.players.map { p ->
                    if (p.playerId == submission.playerId) p.copy(hasAnsweredCurrentRound = true) else p
                },
            )
        }
        maybeAdvanceOrReveal()
    }

    fun submitVibe(percent: Int, vibeWord: String) {
        val current = _state.value
        if (current.stage != ArcadeStage.PLAYING || current.gameType != ArcadeGameType.VIBE_SYNC) return
        val activePlayer = actingPlayer(current) ?: return
        if (current.vibeSubmissions.any { it.playerId == activePlayer.playerId }) return

        val cleanedWord = vibeWord.trim().take(24).ifBlank { "Pure Vibes" }
        val submission = VibeSubmission(
            playerId = activePlayer.playerId,
            playerName = activePlayer.name,
            colorArgb = activePlayer.colorArgb,
            percent = percent.coerceIn(0, 100),
            vibeWord = cleanedWord,
            points = 0, // computed collaboratively on reveal!
        )

        recordVibeSubmission(submission)

        if (current.playMode == ArcadePlayMode.PARTY_LIVE) {
            ListenTogether.sendArcadeEvent(
                ArcadeWireEnvelope(
                    matchId = current.matchId,
                    gameType = current.gameType.id,
                    action = ArcadeWireEnvelope.ACTION_SUBMIT_VIBE,
                    senderId = activePlayer.playerId,
                    senderName = activePlayer.name,
                    roundIndex = current.roundIndex,
                    sliderPercent = submission.percent,
                    wordText = cleanedWord,
                    sentAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun recordVibeSubmission(submission: VibeSubmission) {
        _state.update { st ->
            st.copy(
                vibeSubmissions = st.vibeSubmissions.filterNot { it.playerId == submission.playerId } + submission,
                players = st.players.map { p ->
                    if (p.playerId == submission.playerId) p.copy(hasAnsweredCurrentRound = true) else p
                },
            )
        }
        maybeAdvanceOrReveal()
    }

    private fun actingPlayer(st: ArcadeMatchState): ArcadePlayerScore? {
        return if (st.playMode == ArcadePlayMode.PASS_AND_PLAY) {
            st.players.getOrNull(st.activeTurnIndex)
        } else {
            st.players.firstOrNull { it.isYou } ?: st.players.firstOrNull()
        }
    }

    private fun maybeAdvanceOrReveal() {
        val st = _state.value
        if (st.stage != ArcadeStage.PLAYING) return

        if (st.playMode == ArcadePlayMode.PASS_AND_PLAY) {
            val nextIdx = st.activeTurnIndex + 1
            if (nextIdx < st.players.size) {
                timerJob?.cancel()
                _state.update {
                    it.copy(
                        activeTurnIndex = nextIdx,
                        stage = ArcadeStage.HANDOFF,
                        pendingPinLat = null,
                        pendingPinLon = null,
                        usedGeoHint = false,
                    )
                }
            } else {
                revealRound(broadcast = false)
            }
            return
        }

        val humansAllDone = st.players.filter { !it.isBot }.all { it.hasAnsweredCurrentRound }
        if (humansAllDone) {
            revealRound(broadcast = st.playMode == ArcadePlayMode.PARTY_LIVE)
        }
    }

    fun revealRound(broadcast: Boolean = true) {
        val current = _state.value
        if (current.stage == ArcadeStage.ROUND_REVEAL || current.stage == ArcadeStage.PODIUM) return
        timerJob?.cancel()

        // Generate bot entries for any bot players before scoring
        val rng = Random(current.seed + current.roundIndex * 7919L)
        when (current.gameType) {
            ArcadeGameType.WORLD_PIN -> {
                val landmark = current.currentLandmark ?: return
                val allGuesses = current.geoGuesses.toMutableList()
                current.players.filter { it.isBot }.forEachIndexed { idx, bot ->
                    if (allGuesses.none { it.playerId == bot.playerId }) {
                        val isExpert = idx == 0
                        val errKm = PartyArcadeData.botDistanceErrorKm(rng, isExpert)
                        val bearing = rng.nextDouble() * Math.PI * 2.0
                        val dLat = (errKm / 111.0) * cos(bearing)
                        val cosLat = cos(Math.toRadians(landmark.lat)).coerceAtLeast(0.25)
                        val dLon = (errKm / (111.0 * cosLat)) * sin(bearing)
                        val bLat = (landmark.lat + dLat).coerceIn(-75.0, 78.0)
                        val bLon = (((landmark.lon + dLon) + 540.0) % 360.0) - 180.0
                        val actualKm = GeoMath.distanceKm(bLat, bLon, landmark.lat, landmark.lon)
                        val nearest = PartyArcadeData.nearestCountry(bLat, bLon)
                        allGuesses += WorldPinGuess(
                            playerId = bot.playerId,
                            playerName = bot.name,
                            colorArgb = bot.colorArgb,
                            lat = bLat,
                            lon = bLon,
                            nearestCountry = nearest.name,
                            nearestFlag = nearest.flag,
                            distanceKm = actualKm,
                            points = GeoMath.geoScoreForDistanceKm(actualKm),
                        )
                    }
                }
                val sorted = allGuesses.sortedBy { it.distanceKm }
                val winnerId = sorted.firstOrNull()?.playerId
                val finalGuesses = sorted.map { g ->
                    if (g.playerId == winnerId && sorted.size > 1) {
                        val bonus = GeoMath.closestBonusForDistanceKm(g.distanceKm)
                        g.copy(isClosestWinner = true, points = g.points + bonus)
                    } else {
                        g
                    }
                }
                val updatedPlayers = current.players.map { p ->
                    val guess = finalGuesses.firstOrNull { it.playerId == p.playerId }
                    val gained = guess?.points ?: 0
                    p.copy(
                        totalPoints = p.totalPoints + gained,
                        lastRoundPoints = gained,
                        lastDistanceKm = guess?.distanceKm,
                        hasAnsweredCurrentRound = true,
                    )
                }
                playCue(ToneGenerator.TONE_PROP_BEEP2, 120)
                _state.update {
                    it.copy(
                        stage = ArcadeStage.ROUND_REVEAL,
                        geoGuesses = finalGuesses,
                        players = updatedPlayers,
                    )
                }
            }

            ArcadeGameType.ATLAS_BLITZ, ArcadeGameType.SONG_BLITZ -> {
                val correctIndex = if (current.gameType == ArcadeGameType.ATLAS_BLITZ) {
                    current.currentFlagQuestion?.correctIndex ?: 0
                } else {
                    current.currentSongQuestion?.correctIndex ?: 0
                }
                val allSubs = current.quizSubmissions.toMutableList()
                current.players.filter { it.isBot }.forEachIndexed { idx, bot ->
                    if (allSubs.none { it.playerId == bot.playerId }) {
                        val accuracy = if (idx == 0) 0.78 else 0.58
                        val right = rng.nextDouble() < accuracy
                        val choice = if (right) correctIndex else ((correctIndex + 1 + rng.nextInt(3)) % 4)
                        val respMs = 2400L + rng.nextLong(5500L)
                        val pts = if (right) 650 + ((15_000L - respMs) / 35L).toInt() else 0
                        allSubs += QuizSubmission(
                            playerId = bot.playerId,
                            playerName = bot.name,
                            colorArgb = bot.colorArgb,
                            choiceIndex = choice,
                            isCorrect = right,
                            points = pts,
                            responseMs = respMs,
                        )
                    }
                }
                val updatedPlayers = current.players.map { p ->
                    val sub = allSubs.firstOrNull { it.playerId == p.playerId }
                    val gained = sub?.points ?: 0
                    val nextStreak = if (sub?.isCorrect == true) p.streak + 1 else 0
                    p.copy(
                        totalPoints = p.totalPoints + gained,
                        lastRoundPoints = gained,
                        streak = nextStreak,
                        hasAnsweredCurrentRound = true,
                    )
                }
                _state.update {
                    it.copy(
                        stage = ArcadeStage.ROUND_REVEAL,
                        quizSubmissions = allSubs.sortedByDescending { s -> s.points },
                        players = updatedPlayers,
                    )
                }
            }

            ArcadeGameType.VIBE_SYNC -> {
                val allVibes = current.vibeSubmissions.toMutableList()
                val baseTarget = current.currentVibePrompt?.targetPercent ?: 68
                current.players.filter { it.isBot }.forEachIndexed { idx, bot ->
                    if (allVibes.none { it.playerId == bot.playerId }) {
                        val spread = if (idx == 0) rng.nextInt(-14, 15) else rng.nextInt(-24, 25)
                        val pct = (baseTarget + spread).coerceIn(5, 98)
                        val words = listOf("Electric", "Smooth", "Midnight", "Gold", "Kinetic", "Dreamy")
                        allVibes += VibeSubmission(
                            playerId = bot.playerId,
                            playerName = bot.name,
                            colorArgb = bot.colorArgb,
                            percent = pct,
                            vibeWord = words[rng.nextInt(words.size)],
                            points = 0,
                        )
                    }
                }
                val avgPercent = if (allVibes.isNotEmpty()) {
                    allVibes.map { it.percent }.average().toInt()
                } else {
                    baseTarget
                }
                val scoredVibes = allVibes.map { v ->
                    val diff = abs(v.percent - avgPercent)
                    val pts = (1000 - diff * 16).coerceIn(100, 1000)
                    v.copy(points = pts)
                }.sortedByDescending { it.points }
                val updatedPlayers = current.players.map { p ->
                    val sub = scoredVibes.firstOrNull { it.playerId == p.playerId }
                    val gained = sub?.points ?: 0
                    p.copy(
                        totalPoints = p.totalPoints + gained,
                        lastRoundPoints = gained,
                        hasAnsweredCurrentRound = true,
                    )
                }
                _state.update {
                    it.copy(
                        stage = ArcadeStage.ROUND_REVEAL,
                        vibeSubmissions = scoredVibes,
                        players = updatedPlayers,
                    )
                }
            }
        }

        if (broadcast && current.playMode == ArcadePlayMode.PARTY_LIVE) {
            val myPlayer = current.players.firstOrNull { it.isYou } ?: return
            ListenTogether.sendArcadeEvent(
                ArcadeWireEnvelope(
                    matchId = current.matchId,
                    gameType = current.gameType.id,
                    action = ArcadeWireEnvelope.ACTION_REVEAL_ROUND,
                    senderId = myPlayer.playerId,
                    senderName = myPlayer.name,
                    roundIndex = current.roundIndex,
                    sentAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun nextRound(broadcast: Boolean = true) {
        val current = _state.value
        val nextIdx = current.roundIndex + 1
        if (nextIdx >= current.totalRounds) {
            timerJob?.cancel()
            playCue(ToneGenerator.TONE_PROP_BEEP2, 180)
            _state.update { it.copy(stage = ArcadeStage.PODIUM) }
            if (broadcast && current.playMode == ArcadePlayMode.PARTY_LIVE) {
                val me = current.players.firstOrNull { it.isYou } ?: return
                ListenTogether.sendArcadeEvent(
                    ArcadeWireEnvelope(
                        matchId = current.matchId,
                        gameType = current.gameType.id,
                        action = ArcadeWireEnvelope.ACTION_FINISH_MATCH,
                        senderId = me.playerId,
                        senderName = me.name,
                        roundIndex = current.roundIndex,
                        sentAtMs = System.currentTimeMillis(),
                    ),
                )
            }
            return
        }

        val roundSecs = roundDurationSeconds(current.gameType)
        _state.update { st ->
            st.copy(
                roundIndex = nextIdx,
                activeTurnIndex = 0,
                stage = if (st.playMode == ArcadePlayMode.PASS_AND_PLAY) ArcadeStage.HANDOFF else ArcadeStage.PLAYING,
                secondsRemaining = roundSecs,
                roundStartedAtMs = System.currentTimeMillis(),
                pendingPinLat = null,
                pendingPinLon = null,
                usedGeoHint = false,
                geoGuesses = emptyList(),
                quizSubmissions = emptyList(),
                vibeSubmissions = emptyList(),
                players = st.players.map { it.copy(hasAnsweredCurrentRound = false, lastRoundPoints = 0) },
            )
        }

        if (current.playMode != ArcadePlayMode.PASS_AND_PLAY) {
            startRoundTimer(roundSecs)
        } else {
            timerJob?.cancel()
        }

        if (broadcast && current.playMode == ArcadePlayMode.PARTY_LIVE) {
            val me = current.players.firstOrNull { it.isYou } ?: return
            ListenTogether.sendArcadeEvent(
                ArcadeWireEnvelope(
                    matchId = current.matchId,
                    gameType = current.gameType.id,
                    action = ArcadeWireEnvelope.ACTION_NEXT_ROUND,
                    senderId = me.playerId,
                    senderName = me.name,
                    roundIndex = nextIdx,
                    sentAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun startRoundTimer(seconds: Int) {
        timerJob?.cancel()
        timerJob = scope.launch {
            var left = seconds
            while (isActive && left > 0) {
                delay(1000L)
                left -= 1
                _state.update { it.copy(secondsRemaining = left) }
            }
            if (isActive && _state.value.stage == ArcadeStage.PLAYING) {
                revealRound(broadcast = false)
            }
        }
    }

    private fun handleIncomingEnvelope(env: ArcadeWireEnvelope) {
        val current = _state.value
        val party = ListenTogether.state.value
        if (!party.inParty) return

        when (env.action) {
            ArcadeWireEnvelope.ACTION_START_MATCH -> {
                val gameType = ArcadeGameType.fromId(env.gameType)
                val pack = WorldLandmarkPack.fromId(env.landmarkPack)
                val myId = party.you?.memberId?.takeIf { it.isNotBlank() } ?: "local_you"
                val myName = party.you?.displayName?.takeIf { it.isNotBlank() }
                    ?: ListenTogether.nickname().takeIf { it.isNotBlank() }
                    ?: "You"
                val players = party.members.mapIndexed { index, m ->
                    ArcadePlayerScore(
                        playerId = m.memberId,
                        name = m.displayName.ifBlank { "Player ${index + 1}" },
                        avatarUrl = m.avatarUrl,
                        colorArgb = PartyArcadeData.PLAYER_COLORS[index % PartyArcadeData.PLAYER_COLORS.size],
                        isBot = false,
                        isYou = m.memberId == myId,
                    )
                }.ifEmpty {
                    buildList {
                        add(
                            ArcadePlayerScore(
                                playerId = myId,
                                name = myName,
                                avatarUrl = ListenTogether.myAvatarUrl(),
                                colorArgb = PartyArcadeData.PLAYER_COLORS[0],
                                isBot = false,
                                isYou = true,
                            ),
                        )
                        if (env.senderId.isNotBlank() && env.senderId != myId) {
                            add(
                                ArcadePlayerScore(
                                    playerId = env.senderId,
                                    name = env.senderName.ifBlank { "Host" },
                                    colorArgb = PartyArcadeData.PLAYER_COLORS[1],
                                    isBot = false,
                                    isYou = false,
                                ),
                            )
                        }
                    }
                }
                startMatchWithSpec(
                    matchId = env.matchId,
                    gameType = gameType,
                    playMode = ArcadePlayMode.PARTY_LIVE,
                    landmarkPack = pack,
                    seed = env.seed,
                    totalRounds = env.roundCount,
                    players = players,
                )
                _state.update {
                    it.copy(statusBanner = "${env.senderName} started ${gameType.title}!")
                }
            }

            ArcadeWireEnvelope.ACTION_SUBMIT_GEO -> {
                if (env.matchId != current.matchId || env.roundIndex != current.roundIndex) return
                val lat = env.lat ?: return
                val lon = env.lon ?: return
                val landmark = current.currentLandmark ?: return
                val km = GeoMath.distanceKm(lat, lon, landmark.lat, landmark.lon)
                val pts = if (env.pointsDelta > 0) env.pointsDelta else GeoMath.geoScoreForDistanceKm(km)
                val nearest = PartyArcadeData.nearestCountry(lat, lon)
                val playerColor = current.players.firstOrNull { it.playerId == env.senderId }?.colorArgb
                    ?: PartyArcadeData.PLAYER_COLORS[1]
                recordGeoGuess(
                    WorldPinGuess(
                        playerId = env.senderId,
                        playerName = env.senderName,
                        colorArgb = playerColor,
                        lat = lat,
                        lon = lon,
                        nearestCountry = nearest.name,
                        nearestFlag = nearest.flag,
                        distanceKm = km,
                        points = pts,
                    ),
                )
            }

            ArcadeWireEnvelope.ACTION_SUBMIT_QUIZ -> {
                if (env.matchId != current.matchId || env.roundIndex != current.roundIndex) return
                val choice = env.choiceIndex ?: return
                val correct = when (current.gameType) {
                    ArcadeGameType.ATLAS_BLITZ -> current.currentFlagQuestion?.correctIndex
                    ArcadeGameType.SONG_BLITZ -> current.currentSongQuestion?.correctIndex
                    else -> null
                } ?: return
                val playerColor = current.players.firstOrNull { it.playerId == env.senderId }?.colorArgb
                    ?: PartyArcadeData.PLAYER_COLORS[1]
                recordQuizSubmission(
                    QuizSubmission(
                        playerId = env.senderId,
                        playerName = env.senderName,
                        colorArgb = playerColor,
                        choiceIndex = choice,
                        isCorrect = choice == correct,
                        points = env.pointsDelta,
                        responseMs = env.responseMs,
                    ),
                )
            }

            ArcadeWireEnvelope.ACTION_SUBMIT_VIBE -> {
                if (env.matchId != current.matchId || env.roundIndex != current.roundIndex) return
                val pct = env.sliderPercent ?: return
                val playerColor = current.players.firstOrNull { it.playerId == env.senderId }?.colorArgb
                    ?: PartyArcadeData.PLAYER_COLORS[1]
                recordVibeSubmission(
                    VibeSubmission(
                        playerId = env.senderId,
                        playerName = env.senderName,
                        colorArgb = playerColor,
                        percent = pct,
                        vibeWord = env.wordText.orEmpty().ifBlank { "Vibe" },
                        points = 0,
                    ),
                )
            }

            ArcadeWireEnvelope.ACTION_REVEAL_ROUND -> {
                if (env.matchId == current.matchId && env.roundIndex == current.roundIndex) {
                    revealRound(broadcast = false)
                }
            }

            ArcadeWireEnvelope.ACTION_NEXT_ROUND -> {
                if (env.matchId == current.matchId && env.roundIndex > current.roundIndex) {
                    nextRound(broadcast = false)
                }
            }

            ArcadeWireEnvelope.ACTION_FINISH_MATCH -> {
                if (env.matchId == current.matchId) {
                    timerJob?.cancel()
                    _state.update { it.copy(stage = ArcadeStage.PODIUM) }
                }
            }
        }
    }

    private fun roundDurationSeconds(type: ArcadeGameType): Int = when (type) {
        ArcadeGameType.WORLD_PIN -> 35
        ArcadeGameType.ATLAS_BLITZ -> 15
        ArcadeGameType.SONG_BLITZ -> 15
        ArcadeGameType.VIBE_SYNC -> 22
    }
}

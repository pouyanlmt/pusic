package com.music.bitchord.data.listentogether

import kotlinx.serialization.Serializable
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Mini-games playable inside Listen Together parties, Pass & Play, or vs Bots. */
enum class ArcadeGameType(
    val id: String,
    val title: String,
    val tagline: String,
    val badge: String,
) {
    WORLD_PIN(
        id = "world_pin",
        title = "World Pin",
        tagline = "Spot iconic landmarks & pin the closest km on the world map",
        badge = "GEO DUEL",
    ),
    ATLAS_BLITZ(
        id = "atlas_blitz",
        title = "Atlas Blitz",
        tagline = "Fast-paced flags, capitals & world regions showdown",
        badge = "SPEED",
    ),
    SONG_BLITZ(
        id = "song_blitz",
        title = "Song Blitz",
        tagline = "Music trivia powered by your party queue & global hits",
        badge = "MUSIC",
    ),
    VIBE_SYNC(
        id = "vibe_sync",
        title = "Vibe Sync",
        tagline = "Match wavelengths on the current song's mood & energy",
        badge = "CO-OP",
    );

    companion object {
        fun fromId(id: String): ArcadeGameType =
            entries.firstOrNull { it.id == id } ?: WORLD_PIN
    }
}

enum class ArcadePlayMode {
    /** Real-time synced over Listen Together WebSocket with connected friends. */
    PARTY_LIVE,
    /** 2–4 friends take turns on one device with privacy handoff. */
    PASS_AND_PLAY,
    /** Instant 1-player match against two calibrated AI challengers. */
    SOLO_VS_BOTS,
}

enum class LandmarkSilhouette {
    TOWER,
    AMPHITHEATER,
    MOUNTAIN_PAGODA,
    DOME_PALACE,
    PYRAMIDS,
    STATUE,
    OPERA_SAILS,
    MOUNTAIN_RUINS,
    BRIDGE,
    SKYSCRAPER,
    CLOCK_TOWER,
    CANYON_TEMPLE,
    CATHEDRAL,
    ISLAND_DOMES,
    TEMPLE_SPIRES,
}

data class WorldCountry(
    val name: String,
    val code: String,
    val flag: String,
    val lat: Double,
    val lon: Double,
    /** 1 = always visible, 2 = visible >= 1.45x zoom, 3 = visible >= 2.3x zoom */
    val tier: Int = 1,
    val continent: String = "",
)

enum class WorldLandmarkPack(
    val id: String,
    val label: String,
    val description: String,
) {
    ALL("all", "All World", "Global mix of wonders, skylines & coasts"),
    WONDERS("wonders", "Ancient & Wonders", "Pyramids, ruins, temples & iconic monuments"),
    SKYLINES("skylines", "Icons & Skylines", "Towers, bridges, cathedrals & modern marvels"),
    NATURE_COAST("nature", "Peaks & Coasts", "Volcanoes, cliff villages, harbors & mountains");

    companion object {
        fun fromId(id: String): WorldLandmarkPack =
            entries.firstOrNull { it.id == id } ?: ALL
    }
}

data class WorldLandmark(
    val id: String,
    val name: String,
    val city: String,
    val country: String,
    val flag: String,
    val lat: Double,
    val lon: Double,
    val clueText: String,
    val silhouette: LandmarkSilhouette,
    val imageUrl: String,
    val pack: WorldLandmarkPack = WorldLandmarkPack.ALL,
)

data class FlagChallengeQuestion(
    val id: String,
    val country: String,
    val flag: String,
    val region: String,
    val prompt: String,
    val options: List<String>,
    val correctIndex: Int,
)

data class MusicTriviaQuestion(
    val id: String,
    val category: String,
    val prompt: String,
    val options: List<String>,
    val correctIndex: Int,
    val artworkUrl: String? = null,
)

data class VibePrompt(
    val id: String,
    val title: String,
    val subtitle: String,
    val leftLabel: String,
    val rightLabel: String,
    val targetPercent: Int? = null,
)

data class ArcadePlayerScore(
    val playerId: String,
    val name: String,
    val avatarUrl: String? = null,
    val colorArgb: Long,
    val isBot: Boolean = false,
    val isYou: Boolean = false,
    val totalPoints: Int = 0,
    val lastRoundPoints: Int = 0,
    val lastDistanceKm: Double? = null,
    val streak: Int = 0,
    val hasAnsweredCurrentRound: Boolean = false,
)

data class WorldPinGuess(
    val playerId: String,
    val playerName: String,
    val colorArgb: Long,
    val lat: Double,
    val lon: Double,
    val nearestCountry: String,
    val nearestFlag: String,
    val distanceKm: Double,
    val points: Int,
    val isClosestWinner: Boolean = false,
)

data class QuizSubmission(
    val playerId: String,
    val playerName: String,
    val colorArgb: Long,
    val choiceIndex: Int,
    val isCorrect: Boolean,
    val points: Int,
    val responseMs: Long,
)

data class VibeSubmission(
    val playerId: String,
    val playerName: String,
    val colorArgb: Long,
    val percent: Int,
    val vibeWord: String,
    val points: Int,
)

@Serializable
data class ArcadeWireEnvelope(
    val matchId: String,
    val gameType: String,
    val action: String,
    val senderId: String,
    val senderName: String,
    val roundIndex: Int = 0,
    val roundCount: Int = 5,
    val seed: Long = 0L,
    val lat: Double? = null,
    val lon: Double? = null,
    val choiceIndex: Int? = null,
    val sliderPercent: Int? = null,
    val wordText: String? = null,
    val pointsDelta: Int = 0,
    val distanceKm: Double? = null,
    val responseMs: Long = 0L,
    val sentAtMs: Long = 0L,
    val landmarkPack: String = WorldLandmarkPack.ALL.id,
) {
    companion object {
        const val ACTION_START_MATCH = "start_match"
        const val ACTION_SUBMIT_GEO = "submit_geo"
        const val ACTION_SUBMIT_QUIZ = "submit_quiz"
        const val ACTION_SUBMIT_VIBE = "submit_vibe"
        const val ACTION_REVEAL_ROUND = "reveal_round"
        const val ACTION_NEXT_ROUND = "next_round"
        const val ACTION_FINISH_MATCH = "finish_match"
    }
}

object GeoMath {
    private const val EARTH_RADIUS_KM = 6371.0

    /** Great-circle Haversine distance in kilometers between two lat/lon points. */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = (sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2.0) * sin(dLon / 2.0)).coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_KM * c
    }

    /**
     * Fair proximity-weighted GeoGuesser score (0..5000):
     * - <= 25 km: full 5,000 pts
     * - 25..3,000 km: exponential drop-off (~2,585 at 500 km, ~1,290 at 1,000 km, ~322 at 2,000 km, ~80 at 3,000 km)
     * - 3,000..4,500 km: linear taper down to 0 pts
     * - > 4,500 km (wrong continent / across ocean): 0 pts
     */
    fun geoScoreForDistanceKm(km: Double, usedHint: Boolean = false): Int {
        val raw = when {
            km <= 25.0 -> 5000
            km <= 3000.0 -> (5000.0 * exp(-(km - 25.0) / 720.0)).roundToInt().coerceIn(0, 5000)
            km < 4500.0 -> (((4500.0 - km) / 1500.0) * 80.0).roundToInt().coerceIn(0, 80)
            else -> 0
        }
        return if (usedHint) (raw * 0.85).roundToInt().coerceAtLeast(0) else raw
    }

    /**
     * Closest-pin victory bonus only awarded when the closest guess is reasonably near
     * the target, so a very distant guess cannot win unearned bonus points.
     */
    fun closestBonusForDistanceKm(km: Double): Int = when {
        km <= 250.0 -> 250
        km <= 1000.0 -> 150
        km <= 2500.0 -> 75
        else -> 0
    }

    fun formatDistance(km: Double): String = when {
        km < 1.0 -> "< 1 km"
        km < 100.0 -> "${km.roundToInt()} km"
        else -> "%,d km".format(km.roundToInt())
    }

    fun formatDistanceWithMiles(km: Double): String {
        val miles = (km * 0.621371).roundToInt()
        val miStr = if (miles < 1) "< 1 mi" else "%,d mi".format(miles)
        return "${formatDistance(km)} · $miStr"
    }

    fun formatLatLon(lat: Double, lon: Double): String {
        val latDir = if (lat >= 0) "N" else "S"
        val lonDir = if (lon >= 0) "E" else "W"
        return "%.1f°%s, %.1f°%s".format(kotlin.math.abs(lat), latDir, kotlin.math.abs(lon), lonDir)
    }
}

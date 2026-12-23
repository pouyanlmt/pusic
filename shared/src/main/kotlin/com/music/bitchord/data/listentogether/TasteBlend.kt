package com.music.bitchord.data.listentogether

import com.music.bitchord.data.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

@Serializable
data class PartyTasteTrack(
    val videoId: String,
    val title: String = "",
    val artist: String = "",
    val thumbnailUrl: String? = null,
    val durationMs: Long? = null,
    val plays: Int = 1,
    val ms: Long = 0L,
) {
    fun toSong(): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationText = durationMs?.takeIf { it > 0L }?.let { totalMs ->
            val totalSec = totalMs / 1000L
            "%d:%02d".format(totalSec / 60L, totalSec % 60L)
        },
    )

    fun toPartyTrack(): PartyTrack = PartyTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationMs = durationMs,
        fromAutoplay = false,
    )
}

@Serializable
data class PartyTasteArtist(
    val name: String,
    val artworkUrl: String? = null,
    val browseId: String? = null,
    val plays: Int = 1,
    val ms: Long = 0L,
)

@Serializable
data class PartyTasteProfile(
    val memberId: String = "",
    val displayName: String = "",
    val avatarUrl: String? = null,
    val topArtists: List<PartyTasteArtist> = emptyList(),
    val topTracks: List<PartyTasteTrack> = emptyList(),
    val topGenres: List<String> = emptyList(),
    val peakHour: Int? = null,
    val generatedAtMs: Long = 0L,
) {
    val isEmpty: Boolean
        get() = topTracks.isEmpty() && topArtists.isEmpty()
}

enum class BlendTrackOrigin {
    BOTH,
    YOU,
    FRIEND,
}

@Serializable
data class TasteMatchBreakdown(
    val matchPercent: Int,
    val label: String,
    val sharedArtists: List<String> = emptyList(),
    val sharedTrackIds: Set<String> = emptySet(),
    val sharedGenres: List<String> = emptyList(),
    val sameListeningVibe: Boolean = false,
    val yourPeakHour: Int? = null,
    val friendPeakHour: Int? = null,
)

@Serializable
data class BlendTrack(
    val track: PartyTasteTrack,
    val origin: BlendTrackOrigin,
    val sourceName: String,
    val score: Int = 0,
)

@Serializable
data class PartyBlendResult(
    val friendKey: String,
    val friendName: String,
    val friendAvatarUrl: String? = null,
    val match: TasteMatchBreakdown,
    val tracks: List<BlendTrack>,
    val generatedAtMs: Long = 0L,
)

object TasteBlendEngine {
    const val SHARE_CODE_PREFIX = "PCHORD-TASTE:"

    private val shareJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun computeBlend(
        you: PartyTasteProfile,
        friend: PartyTasteProfile,
        friendKey: String = friend.memberId.ifBlank { "imported:${friend.displayName}" },
        maxTracks: Int = 25,
    ): PartyBlendResult {
        val yourArtists = you.topArtists.filter { it.name.isNotBlank() }
        val friendArtists = friend.topArtists.filter { it.name.isNotBlank() }

        val yourArtistByKey = yourArtists.associateBy { norm(it.name) }
        val friendArtistByKey = friendArtists.associateBy { norm(it.name) }

        val sharedArtistKeys = yourArtistByKey.keys.intersect(friendArtistByKey.keys)
        val sharedArtists = sharedArtistKeys
            .mapNotNull { key ->
                val a = yourArtistByKey[key]
                val b = friendArtistByKey[key]
                val name = a?.name ?: b?.name ?: return@mapNotNull null
                val combinedWeight = (a?.plays ?: 0) + (b?.plays ?: 0)
                name to combinedWeight
            }
            .sortedByDescending { it.second }
            .map { it.first }

        val yourTracks = you.topTracks.filter { it.videoId.isNotBlank() }
        val friendTracks = friend.topTracks.filter { it.videoId.isNotBlank() }

        val yourTrackById = yourTracks.associateBy { it.videoId }
        val yourTrackBySig = yourTracks.associateBy { trackSig(it) }

        val sharedTrackKeys = linkedSetOf<String>()
        val bothTracks = mutableListOf<BlendTrack>()
        val seenIds = hashSetOf<String>()
        val seenSigs = hashSetOf<String>()

        friendTracks.forEachIndexed { idx, ft ->
            val match = yourTrackById[ft.videoId] ?: yourTrackBySig[trackSig(ft)]
            if (match != null) {
                val chosen = if (match.thumbnailUrl != null) match else ft
                if (seenIds.add(chosen.videoId) && seenSigs.add(trackSig(chosen))) {
                    sharedTrackKeys.add(chosen.videoId)
                    sharedTrackKeys.add(ft.videoId)
                    val score = 1000 - idx + match.plays + ft.plays
                    bothTracks += BlendTrack(
                        track = chosen,
                        origin = BlendTrackOrigin.BOTH,
                        sourceName = "Both of you",
                        score = score,
                    )
                }
            }
        }

        val yourGenresByKey = you.topGenres.filter { it.isNotBlank() }.associateBy { norm(it) }
        val friendGenresByKey = friend.topGenres.filter { it.isNotBlank() }.associateBy { norm(it) }
        val sharedGenres = yourGenresByKey.keys
            .intersect(friendGenresByKey.keys)
            .mapNotNull { yourGenresByKey[it] ?: friendGenresByKey[it] }

        val hourDiff = circularHourDiff(you.peakHour, friend.peakHour)
        val sameListeningVibe = hourDiff != null && hourDiff <= 3

        val matchPercent = if (you.isEmpty || friend.isEmpty) {
            0
        } else {
            val artistDenom = minOf(yourArtistByKey.size, friendArtistByKey.size).coerceAtLeast(1)
            val artistRatio = (sharedArtistKeys.size.toDouble() / artistDenom).coerceIn(0.0, 1.0)

            val trackDenom = minOf(yourTracks.size, friendTracks.size).coerceAtLeast(1)
            val trackRatio = (bothTracks.size.toDouble() / trackDenom).coerceIn(0.0, 1.0)

            val genreRatio = if (yourGenresByKey.isNotEmpty() && friendGenresByKey.isNotEmpty()) {
                val genreDenom = minOf(yourGenresByKey.size, friendGenresByKey.size).coerceAtLeast(1)
                (sharedGenres.size.toDouble() / genreDenom).coerceIn(0.0, 1.0)
            } else {
                // Soft fallback when genre metadata has not resolved for one profile
                (artistRatio * 0.6 + 0.25).coerceIn(0.0, 1.0)
            }

            val vibeRatio = when {
                hourDiff == null -> 0.5
                hourDiff <= 2 -> 1.0
                hourDiff <= 4 -> 0.7
                hourDiff <= 7 -> 0.45
                else -> 0.2
            }

            val weighted = (artistRatio * 0.45) + (trackRatio * 0.25) + (genreRatio * 0.20) + (vibeRatio * 0.10)
            // Scale meaningful non-empty listening profiles into 22..99
            (22.0 + weighted * 77.0).roundToInt().coerceIn(18, 99)
        }

        val matchLabel = when {
            matchPercent >= 85 -> "Sonic Soulmates"
            matchPercent >= 70 -> "Kindred Frequencies"
            matchPercent >= 52 -> "Harmonic Balance"
            matchPercent >= 34 -> "Fresh Crossover"
            else -> "Opposites Attract"
        }

        // Prioritize tracks from shared artists when picking alternating user picks
        val sharedArtistSet = sharedArtistKeys
        val friendDisplayName = friend.displayName.ifBlank { "Friend" }
        val yourLabel = you.displayName.ifBlank { "You" }

        val rankedYourPicks = yourTracks
            .filterNot { seenIds.contains(it.videoId) || seenSigs.contains(trackSig(it)) }
            .sortedByDescending { track ->
                val bonus = if (norm(track.artist) in sharedArtistSet) 10_000 else 0
                bonus + track.plays * 10 + (track.ms / 60_000L).toInt()
            }

        val rankedFriendPicks = friendTracks
            .filterNot { seenIds.contains(it.videoId) || seenSigs.contains(trackSig(it)) }
            .sortedByDescending { track ->
                val bonus = if (norm(track.artist) in sharedArtistSet) 10_000 else 0
                bonus + track.plays * 10 + (track.ms / 60_000L).toInt()
            }

        val mixedTracks = mutableListOf<BlendTrack>()
        mixedTracks.addAll(bothTracks.sortedByDescending { it.score })

        var i = 0
        var j = 0
        var turnYou = true
        while (mixedTracks.size < maxTracks && (i < rankedYourPicks.size || j < rankedFriendPicks.size)) {
            if (turnYou && i < rankedYourPicks.size) {
                val t = rankedYourPicks[i++]
                if (seenIds.add(t.videoId) && seenSigs.add(trackSig(t))) {
                    mixedTracks += BlendTrack(
                        track = t,
                        origin = BlendTrackOrigin.YOU,
                        sourceName = yourLabel,
                        score = t.plays,
                    )
                }
            } else if (!turnYou && j < rankedFriendPicks.size) {
                val t = rankedFriendPicks[j++]
                if (seenIds.add(t.videoId) && seenSigs.add(trackSig(t))) {
                    mixedTracks += BlendTrack(
                        track = t,
                        origin = BlendTrackOrigin.FRIEND,
                        sourceName = friendDisplayName,
                        score = t.plays,
                    )
                }
            } else if (i < rankedYourPicks.size) {
                val t = rankedYourPicks[i++]
                if (seenIds.add(t.videoId) && seenSigs.add(trackSig(t))) {
                    mixedTracks += BlendTrack(
                        track = t,
                        origin = BlendTrackOrigin.YOU,
                        sourceName = yourLabel,
                        score = t.plays,
                    )
                }
            } else if (j < rankedFriendPicks.size) {
                val t = rankedFriendPicks[j++]
                if (seenIds.add(t.videoId) && seenSigs.add(trackSig(t))) {
                    mixedTracks += BlendTrack(
                        track = t,
                        origin = BlendTrackOrigin.FRIEND,
                        sourceName = friendDisplayName,
                        score = t.plays,
                    )
                }
            }
            turnYou = !turnYou
        }

        return PartyBlendResult(
            friendKey = friendKey,
            friendName = friendDisplayName,
            friendAvatarUrl = friend.avatarUrl,
            match = TasteMatchBreakdown(
                matchPercent = matchPercent,
                label = matchLabel,
                sharedArtists = sharedArtists.take(8),
                sharedTrackIds = sharedTrackKeys,
                sharedGenres = sharedGenres.take(6),
                sameListeningVibe = sameListeningVibe,
                yourPeakHour = you.peakHour,
                friendPeakHour = friend.peakHour,
            ),
            tracks = mixedTracks.take(maxTracks),
            generatedAtMs = System.currentTimeMillis(),
        )
    }

    fun encodeShareCode(profile: PartyTasteProfile): String {
        val compact = profile.copy(
            topArtists = profile.topArtists.take(12).map { it.copy(artworkUrl = null) },
            topTracks = profile.topTracks.take(16).map { it.copy(thumbnailUrl = null) },
            topGenres = profile.topGenres.take(6),
        )
        val rawJson = shareJson.encodeToString(PartyTasteProfile.serializer(), compact)
        val compressed = ByteArrayOutputStream().use { out ->
            GZIPOutputStream(out).use { gzip ->
                gzip.write(rawJson.toByteArray(Charsets.UTF_8))
            }
            out.toByteArray()
        }
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(compressed)
        return SHARE_CODE_PREFIX + encoded
    }

    fun decodeShareCode(raw: String): PartyTasteProfile? {
        val markerIdx = raw.indexOf(SHARE_CODE_PREFIX, ignoreCase = true)
        val token = if (markerIdx >= 0) {
            raw.substring(markerIdx + SHARE_CODE_PREFIX.length)
                .trim()
                .takeWhile { !it.isWhitespace() }
        } else {
            raw.trim()
        }
        if (token.isEmpty()) return null
        return runCatching {
            val bytes = Base64.getUrlDecoder().decode(token)
            val jsonText = runCatching {
                GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(Charsets.UTF_8).readText()
            }.getOrElse {
                bytes.toString(Charsets.UTF_8)
            }
            shareJson.decodeFromString(PartyTasteProfile.serializer(), jsonText)
        }.getOrNull()?.takeIf { it.displayName.isNotBlank() || !it.isEmpty }
    }

    private fun norm(text: String): String =
        text.trim().lowercase(Locale.ROOT).replace(WHITESPACE_REGEX, " ")

    private fun trackSig(track: PartyTasteTrack): String =
        "${norm(track.title)}|${norm(track.artist)}"

    private fun circularHourDiff(a: Int?, b: Int?): Int? {
        if (a == null || b == null) return null
        val diff = abs(a - b) % 24
        return minOf(diff, 24 - diff)
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}

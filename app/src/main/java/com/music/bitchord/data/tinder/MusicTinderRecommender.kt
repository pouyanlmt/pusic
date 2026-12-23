package com.music.bitchord.data.tinder

import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UserPlaylist
import com.music.bitchord.data.spotify.LocalPlaylistStore
import com.music.bitchord.data.stats.ArtistFacts
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.ReplayPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale

data class TinderUserTasteProfile(
    val topArtists: Map<String, Double>,
    val preferredGenres: Map<String, Double>,
    val listenedVideoIds: Set<String>,
    val likedVideoIds: Set<String>,
    val savedPlaylistVideoIds: Set<String>,
    val seedSongs: List<Song>,
)

/**
 * Modular personalization & real-catalogue discovery engine for Music Tinder.
 *
 * Separates:
 * 1. [buildTasteProfile]: aggregates ListeningStats, LikeState, ArtistFacts genres,
 *    saved playlists, and MusicTinderStore swipe feedback.
 * 2. [CandidateFetcher]: queries real tracks from YouTube Music across radio queues,
 *    mood/genre shelves, new releases, and targeted filtered searches.
 * 3. [CandidateScorer]: scores and ranks real tracks by mode + personalization signals,
 *    strictly excluding rejected/previously swiped tracks.
 */
object MusicTinderRecommender {

    val POPULAR_GENRES = listOf(
        "Pop", "Rock", "Hip-Hop", "R&B", "Indie", "Electronic",
        "Jazz", "Lo-Fi", "Metal", "Classical", "Folk", "Soul",
        "Latin", "K-Pop", "Ambient", "Blues", "Country", "Reggae",
    )

    val MOODS = listOf(
        "Chill", "Focus", "Feel Good", "Melancholic", "Workout",
        "Party", "Romantic", "Late Night", "Dreamy", "Driving",
    )

    val DECADES = listOf(
        "2020s", "2010s", "2000s", "1990s", "1980s", "1970s", "1960s",
    )

    val LANGUAGES = listOf(
        "English", "Spanish", "Japanese", "Korean", "French",
        "Hindi", "Persian", "Arabic", "German", "Instrumental",
    )

    suspend fun fetchRecommendations(
        mode: TinderDiscoveryMode,
        filters: TinderFilterPreferences,
        userPlaylists: List<UserPlaylist>,
        alreadyQueuedIds: Set<String> = emptySet(),
        limit: Int = 28,
    ): List<TinderCardItem> = withContext(Dispatchers.IO) {
        val profile = buildTasteProfile(userPlaylists)
        val excluded = MusicTinderStore.knownSwipedIds() + alreadyQueuedIds

        val rawCandidates = fetchCandidates(mode, filters, profile, excluded)
        val distinctCandidates = rawCandidates
            .filter { it.song.videoId.isNotBlank() && it.song.videoId !in excluded }
            .distinctBy { it.song.videoId }

        scoreAndRank(
            candidates = distinctCandidates,
            mode = mode,
            filters = filters,
            profile = profile,
        ).take(limit)
    }

    suspend fun buildTasteProfile(userPlaylists: List<UserPlaylist>): TinderUserTasteProfile = coroutineScope {
        val summaryDeferred = async { runCatching { ListeningStats.summary(ReplayPeriod.ALL_TIME) }.getOrNull() }
        val historyDeferred = async { YtMusicRepository.recentHistory().getOrNull().orEmpty() }

        val summary = summaryDeferred.await()
        val ytHistory = historyDeferred.await()
        val (tinderArtistWeights, tinderGenreWeights) = MusicTinderStore.snapshotWeights()

        val artistScores = linkedMapOf<String, Double>()
        summary?.artists?.take(30)?.forEachIndexed { index, artist ->
            val weight = ((30 - index) / 30.0) * 3.0
            val k = artist.title.trim().lowercase(Locale.ROOT)
            if (k.isNotEmpty()) artistScores[k] = (artistScores[k] ?: 0.0) + weight
        }
        tinderArtistWeights.forEach { (artist, weight) ->
            artistScores[artist] = (artistScores[artist] ?: 0.0) + weight
        }

        val genreScores = linkedMapOf<String, Double>()
        summary?.genres?.forEachIndexed { index, g ->
            val weight = ((15 - index).coerceAtLeast(1) / 15.0) * 2.5
            val k = g.title.trim().lowercase(Locale.ROOT)
            if (k.isNotEmpty()) genreScores[k] = (genreScores[k] ?: 0.0) + weight
        }
        tinderGenreWeights.forEach { (genre, weight) ->
            genreScores[genre] = (genreScores[genre] ?: 0.0) + weight
        }

        val likedOverrideIds = LikeState.overrides.value
            .filterValues { it == LikeStatus.LIKE }
            .keys

        val localSavedSongs = LocalPlaylistStore.playlists.value.flatMap { it.songs }
        val savedPlaylistIds = localSavedSongs.mapTo(HashSet()) { it.videoId }

        val listenedIds = buildSet {
            summary?.songs?.forEach { add(it.song.videoId) }
            ytHistory.forEach { add(it.videoId) }
        }

        val tinderLiked = MusicTinderStore.likedSongs.value.map { it.song.toSong() }
        val seedSongs = (tinderLiked + summary?.songs?.map { it.song }.orEmpty() + ytHistory + localSavedSongs)
            .distinctBy { it.videoId }
            .take(20)

        // Also sample user playlist tracks silently if we need more seeds
        if (seedSongs.size < 4 && userPlaylists.isNotEmpty()) {
            val firstPl = userPlaylists.first()
            val extra = YtMusicRepository.browseSongs(firstPl.browseId).getOrNull()?.songs.orEmpty()
            return@coroutineScope TinderUserTasteProfile(
                topArtists = artistScores,
                preferredGenres = genreScores,
                listenedVideoIds = listenedIds,
                likedVideoIds = likedOverrideIds,
                savedPlaylistVideoIds = savedPlaylistIds + extra.map { it.videoId },
                seedSongs = (seedSongs + extra).distinctBy { it.videoId }.take(20),
            )
        }

        TinderUserTasteProfile(
            topArtists = artistScores,
            preferredGenres = genreScores,
            listenedVideoIds = listenedIds,
            likedVideoIds = likedOverrideIds,
            savedPlaylistVideoIds = savedPlaylistIds,
            seedSongs = seedSongs,
        )
    }

    private data class CandidateSourceTrack(
        val song: Song,
        val inferredGenre: String?,
        val releaseYear: String?,
        val originReason: String,
    )

    private suspend fun fetchCandidates(
        mode: TinderDiscoveryMode,
        filters: TinderFilterPreferences,
        profile: TinderUserTasteProfile,
        excluded: Set<String>,
    ): List<CandidateSourceTrack> = coroutineScope {
        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<CandidateSourceTrack>>>()

        // 1. Explicit filter-driven searches when any filter is set
        if (filters.hasActiveFilters) {
            val queries = buildFilterQueries(filters)
            queries.take(3).forEach { q ->
                jobs += async {
                    val rows = YtMusicRepository.search(q, SearchFilter.SONGS).getOrNull().orEmpty()
                    rows.mapNotNull { res ->
                        val song = when (res) {
                            is SearchResult.Track -> res.song
                            is SearchResult.TopTrack -> res.song
                            is SearchResult.Browse -> null
                        } ?: return@mapNotNull null
                        CandidateSourceTrack(
                            song = song,
                            inferredGenre = filters.genres.firstOrNull() ?: ArtistFacts.genresFor(song.artist).firstOrNull(),
                            releaseYear = filters.decade,
                            originReason = "Matches your ${filters.genres.firstOrNull() ?: filters.mood ?: filters.decade ?: "filter"} picks",
                        )
                    }
                }
            }
        }

        // 2. Mode-specific real music provider queries
        when (mode) {
            TinderDiscoveryMode.SIMILAR_FAVORITES -> {
                val seeds = profile.seedSongs.shuffled().take(3)
                seeds.forEach { seed ->
                    jobs += async {
                        val radio = YtMusicRepository.radio(seed.videoId, preferVideo = false).getOrNull().orEmpty()
                        radio.filterNot { it.videoId == seed.videoId }.map { s ->
                            CandidateSourceTrack(
                                song = s,
                                inferredGenre = ArtistFacts.genresFor(s.artist).firstOrNull(),
                                releaseYear = null,
                                originReason = "Similar to ${seed.title}",
                            )
                        }
                    }
                }
                val topArtist = profile.topArtists.entries
                    .filter { it.value > 0.0 }
                    .maxByOrNull { it.value }?.key
                if (!topArtist.isNullOrBlank()) {
                    jobs += async {
                        searchSongs("$topArtist essentials", "Because you listen to $topArtist", filters.genres.firstOrNull())
                    }
                }
            }

            TinderDiscoveryMode.DISCOVER_NEW -> {
                val seed = profile.seedSongs.shuffled().firstOrNull()
                if (seed != null) {
                    jobs += async {
                        val radio = YtMusicRepository.radio(seed.videoId, preferVideo = false).getOrNull().orEmpty()
                        radio.filterNot { it.videoId in profile.listenedVideoIds }.map { s ->
                            CandidateSourceTrack(
                                song = s,
                                inferredGenre = ArtistFacts.genresFor(s.artist).firstOrNull(),
                                releaseYear = null,
                                originReason = "Recommended from your listening mix",
                            )
                        }
                    }
                }
                jobs += async {
                    val picks = YtMusicRepository.quickPicks(excludeSongIds = excluded + profile.listenedVideoIds)
                        .getOrNull().orEmpty()
                    picks.map { s ->
                        CandidateSourceTrack(
                            song = s,
                            inferredGenre = ArtistFacts.genresFor(s.artist).firstOrNull(),
                            releaseYear = null,
                            originReason = "Fresh Quick Pick",
                        )
                    }
                }
                jobs += async {
                    val newReleases = YtMusicRepository.homeSupplement("FEmusic_new_releases").getOrNull().orEmpty()
                    val firstAlbumId = newReleases.asSequence()
                        .flatMap { it.items.asSequence() }
                        .mapNotNull { it.browseId?.takeIf { id -> id.startsWith("MPRE") } }
                        .shuffled()
                        .firstOrNull()
                    val directSongs = newReleases.asSequence()
                        .flatMap { it.items.asSequence() }
                        .mapNotNull { item ->
                            item.videoId?.let { vid ->
                                Song(vid, item.title, item.subtitle, thumbnailUrl = item.thumbnailUrl)
                            }
                        }
                        .toList()
                    val albumSongs = if (firstAlbumId != null) {
                        YtMusicRepository.browseSongs(firstAlbumId).getOrNull()?.songs.orEmpty()
                    } else emptyList()
                    (directSongs + albumSongs).map { s ->
                        CandidateSourceTrack(
                            song = s,
                            inferredGenre = ArtistFacts.genresFor(s.artist).firstOrNull(),
                            releaseYear = null,
                            originReason = "New Release",
                        )
                    }
                }
            }

            TinderDiscoveryMode.HIDDEN_GEMS -> {
                val prefGenre = filters.genres.firstOrNull()
                    ?: profile.preferredGenres.keys.shuffled().firstOrNull()
                    ?: "indie"
                val queries = listOf(
                    "underrated $prefGenre deep cuts",
                    "$prefGenre b-sides hidden gems",
                )
                queries.forEach { q ->
                    jobs += async { searchSongs(q, "Hidden Gem · $prefGenre", prefGenre) }
                }
                val deepSeed = profile.seedSongs.drop(profile.seedSongs.size / 2).shuffled().firstOrNull()
                if (deepSeed != null) {
                    jobs += async {
                        val radio = YtMusicRepository.radio(deepSeed.videoId).getOrNull().orEmpty()
                        radio.drop(4).map { s ->
                            CandidateSourceTrack(
                                song = s,
                                inferredGenre = ArtistFacts.genresFor(s.artist).firstOrNull() ?: prefGenre,
                                releaseYear = null,
                                originReason = "Deep cut radio from ${deepSeed.artist}",
                            )
                        }
                    }
                }
            }

            TinderDiscoveryMode.RANDOM -> {
                jobs += async {
                    val moodSections = YtMusicRepository.moodAndGenres().getOrNull().orEmpty()
                    val randomMood = moodSections.flatMap { it.items }.shuffled().firstOrNull()
                    if (randomMood != null) {
                        val shelves = YtMusicRepository.moodGenreShelves(randomMood.browseId, randomMood.params)
                            .getOrNull().orEmpty()
                        val playlistId = shelves.flatMap { it.items }
                            .mapNotNull { it.browseId?.takeIf { id -> id.startsWith("VL") || id.startsWith("RD") } }
                            .shuffled()
                            .firstOrNull()
                        if (playlistId != null) {
                            YtMusicRepository.browseSongs(playlistId).getOrNull()?.songs.orEmpty().map { s ->
                                CandidateSourceTrack(
                                    song = s,
                                    inferredGenre = randomMood.title,
                                    releaseYear = null,
                                    originReason = "Random Spin · ${randomMood.title}",
                                )
                            }
                        } else emptyList()
                    } else emptyList()
                }
                val fallbackGenre = POPULAR_GENRES.shuffled().first()
                jobs += async {
                    searchSongs("$fallbackGenre best songs", "Random Discovery · $fallbackGenre", fallbackGenre)
                }
            }

            TinderDiscoveryMode.DIFFERENT_GENRES -> {
                val userKnownGenres = profile.preferredGenres.keys.map { it.lowercase(Locale.ROOT) }.toSet()
                val unexplored = POPULAR_GENRES.filter { it.lowercase(Locale.ROOT) !in userKnownGenres }
                    .ifEmpty { POPULAR_GENRES }
                val targetGenre = filters.genres.firstOrNull() ?: unexplored.shuffled().first()
                val secondGenre = filters.genres.getOrNull(1) ?: unexplored.shuffled().last()
                jobs += async {
                    searchSongs("$targetGenre essential tracks", "New Genre · $targetGenre", targetGenre)
                }
                if (secondGenre != targetGenre) {
                    jobs += async {
                        searchSongs("$secondGenre best music", "New Genre · $secondGenre", secondGenre)
                    }
                }
            }
        }

        // If mood or energy filter is chosen without explicit tracks yet, pull matching Mood/Genre playlist
        if (filters.mood != null || filters.energy != TinderEnergyLevel.ANY) {
            jobs += async {
                val moodKeyword = filters.mood ?: when (filters.energy) {
                    TinderEnergyLevel.CHILL -> "chill acoustic ambient"
                    TinderEnergyLevel.BALANCED -> "feel good groove"
                    TinderEnergyLevel.HIGH -> "workout energy upbeat"
                    TinderEnergyLevel.ANY -> ""
                }
                if (moodKeyword.isNotBlank()) {
                    searchSongs("$moodKeyword music", "Mood · $moodKeyword", filters.genres.firstOrNull())
                } else emptyList()
            }
        }

        val collected = jobs.awaitAll().flatten()

        // Safety net if all feeds returned thin results
        if (collected.size < 6) {
            val fallback = YtMusicRepository.quickPicks(excludeSongIds = excluded).getOrNull().orEmpty()
            return@coroutineScope collected + fallback.map { s ->
                CandidateSourceTrack(
                    song = s,
                    inferredGenre = ArtistFacts.genresFor(s.artist).firstOrNull(),
                    releaseYear = null,
                    originReason = "Recommended Pick",
                )
            }
        }
        collected
    }

    private suspend fun searchSongs(
        query: String,
        reason: String,
        genre: String?,
    ): List<CandidateSourceTrack> {
        val rows = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull().orEmpty()
        return rows.mapNotNull { res ->
            val song = when (res) {
                is SearchResult.Track -> res.song
                is SearchResult.TopTrack -> res.song
                is SearchResult.Browse -> null
            } ?: return@mapNotNull null
            CandidateSourceTrack(
                song = song,
                inferredGenre = genre ?: ArtistFacts.genresFor(song.artist).firstOrNull(),
                releaseYear = null,
                originReason = reason,
            )
        }
    }

    internal fun buildFilterQueries(filters: TinderFilterPreferences): List<String> {
        val energyHint = when (filters.energy) {
            TinderEnergyLevel.ANY -> null
            TinderEnergyLevel.CHILL -> "chill mellow"
            TinderEnergyLevel.BALANCED -> "groove"
            TinderEnergyLevel.HIGH -> "upbeat energetic"
        }

        val queries = mutableListOf<String>()
        if (filters.preferredArtists.isNotEmpty()) {
            filters.preferredArtists.take(2).forEach { artist ->
                val base = listOfNotNull(artist, filters.genres.firstOrNull(), filters.mood, filters.decade)
                    .joinToString(" ")
                queries += "$base songs".trim()
            }
        }

        val general = listOfNotNull(
            filters.decade,
            filters.language,
            filters.genres.joinToString(" ").takeIf { it.isNotBlank() },
            filters.mood,
            energyHint,
        ).joinToString(" ")
        if (general.isNotBlank()) {
            queries += "$general music"
        }
        return queries.distinct()
    }

    private fun scoreAndRank(
        candidates: List<CandidateSourceTrack>,
        mode: TinderDiscoveryMode,
        filters: TinderFilterPreferences,
        profile: TinderUserTasteProfile,
    ): List<TinderCardItem> {
        return candidates.map { candidate ->
            val song = candidate.song
            val artistKey = song.artist.trim().lowercase(Locale.ROOT)
            val genreKey = candidate.inferredGenre?.trim()?.lowercase(Locale.ROOT)

            var score = 0.0
            // 1. Artist affinity (from listening history + Tinder likes/skips)
            val artistWeight = profile.topArtists[artistKey] ?: 0.0
            when (mode) {
                TinderDiscoveryMode.SIMILAR_FAVORITES -> score += artistWeight * 2.0
                TinderDiscoveryMode.DISCOVER_NEW -> {
                    // Reward fresh tracks from complementary or positive-weight artists
                    score += if (song.videoId !in profile.listenedVideoIds) 3.0 else -4.0
                    score += artistWeight.coerceIn(-3.0, 4.0)
                }
                TinderDiscoveryMode.HIDDEN_GEMS -> {
                    score += if (song.videoId !in profile.listenedVideoIds) 4.0 else -5.0
                    if (song.videoId !in profile.likedVideoIds) score += 1.5
                }
                TinderDiscoveryMode.DIFFERENT_GENRES -> {
                    score += if (genreKey != null && genreKey !in profile.preferredGenres) 4.5 else -1.5
                    score += if (song.videoId !in profile.listenedVideoIds) 2.5 else -3.0
                }
                TinderDiscoveryMode.RANDOM -> {
                    score += kotlin.random.Random.nextDouble(0.0, 5.0)
                }
            }

            // 2. Genre affinity
            if (genreKey != null && mode != TinderDiscoveryMode.DIFFERENT_GENRES) {
                score += (profile.preferredGenres[genreKey] ?: 0.0) * 1.4
            }

            // 3. Explicit user filter boosts
            if (filters.preferredArtists.any { song.artist.contains(it, ignoreCase = true) }) {
                score += 6.0
            }
            if (filters.genres.any { g -> candidate.inferredGenre?.contains(g, ignoreCase = true) == true }) {
                score += 4.0
            }

            // 4. Filter out songs already saved/liked from Discoveries
            if (song.videoId in profile.likedVideoIds && mode != TinderDiscoveryMode.SIMILAR_FAVORITES) {
                score -= 2.5
            }

            // 5. Artwork & duration quality heuristic
            if (!song.thumbnailUrl.isNullOrBlank()) score += 1.0
            if (filters.energy == TinderEnergyLevel.HIGH && song.durationSeconds() in 120..260) score += 0.5

            // Small jitter to keep swipe sessions fresh
            score += kotlin.random.Random.nextDouble(0.0, 1.2)

            TinderCardItem(
                song = song,
                genre = candidate.inferredGenre,
                releaseYear = candidate.releaseYear,
                reason = candidate.originReason,
                score = score,
            )
        }.sortedByDescending { it.score }
    }

    private fun Song.durationSeconds(): Int {
        val text = durationText ?: return 0
        val parts = text.split(':').mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }
}

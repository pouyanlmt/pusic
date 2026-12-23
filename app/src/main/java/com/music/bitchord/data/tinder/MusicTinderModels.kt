package com.music.bitchord.data.tinder

import com.music.bitchord.data.model.Song
import kotlinx.serialization.Serializable

enum class TinderDiscoveryMode(val label: String, val subtitle: String) {
    DISCOVER_NEW("Discover New", "Fresh tracks balanced around your taste"),
    SIMILAR_FAVORITES("Similar to Favorites", "Close matches to artists & songs you love"),
    HIDDEN_GEMS("Hidden Gems", "Deep cuts, rising releases & overlooked tracks"),
    RANDOM("Random Discovery", "Wide, unpredictable musical exploration"),
    DIFFERENT_GENRES("Explore Genres", "Step outside your usual rotation"),
}

enum class TinderEnergyLevel(val label: String) {
    ANY("Any Energy"),
    CHILL("Chill & Mellow"),
    BALANCED("Groovy & Balanced"),
    HIGH("High Energy & Upbeat"),
}

@Serializable
data class TinderFilterPreferences(
    val genres: List<String> = emptyList(),
    val mood: String? = null,
    val energy: TinderEnergyLevel = TinderEnergyLevel.ANY,
    val decade: String? = null,
    val language: String? = null,
    val preferredArtists: List<String> = emptyList(),
) {
    val hasActiveFilters: Boolean
        get() = genres.isNotEmpty() || !mood.isNullOrBlank() ||
            energy != TinderEnergyLevel.ANY || !decade.isNullOrBlank() ||
            !language.isNullOrBlank() || preferredArtists.isNotEmpty()

    val activeCount: Int
        get() = listOfNotNull(
            genres.takeIf { it.isNotEmpty() },
            mood?.takeIf { it.isNotBlank() },
            energy.takeIf { it != TinderEnergyLevel.ANY },
            decade?.takeIf { it.isNotBlank() },
            language?.takeIf { it.isNotBlank() },
            preferredArtists.takeIf { it.isNotEmpty() },
        ).size
}

enum class TinderSwipeAction {
    LIKE,
    SKIP,
}

@Serializable
data class TinderStoredSong(
    val videoId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val albumName: String? = null,
    val albumId: String? = null,
    val thumbnailUrl: String? = null,
    val durationText: String? = null,
    val isExplicit: Boolean = false,
) {
    fun toSong(): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        artistId = artistId,
        albumName = albumName,
        albumId = albumId,
        thumbnailUrl = thumbnailUrl,
        durationText = durationText,
        isExplicit = isExplicit,
    )

    companion object {
        fun fromSong(song: Song): TinderStoredSong = TinderStoredSong(
            videoId = song.videoId,
            title = song.title,
            artist = song.artist,
            artistId = song.artistId,
            albumName = song.albumName,
            albumId = song.albumId,
            thumbnailUrl = song.thumbnailUrl,
            durationText = song.durationText,
            isExplicit = song.isExplicit == true,
        )
    }
}

@Serializable
data class TinderDiscoveryEntry(
    val id: String,
    val song: TinderStoredSong,
    val genre: String? = null,
    val reason: String? = null,
    val action: TinderSwipeAction,
    val timestampMs: Long,
)

data class TinderCardItem(
    val song: Song,
    val genre: String?,
    val releaseYear: String?,
    val reason: String,
    val score: Double = 0.0,
)

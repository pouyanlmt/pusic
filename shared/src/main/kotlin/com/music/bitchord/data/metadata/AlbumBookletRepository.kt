package com.music.bitchord.data.metadata

import com.music.bitchord.data.SongCredit
import com.music.bitchord.data.SongInfoRepository
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.lyrics.LyricsRepository
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class BookletEditorialSection(
    val heading: String,
    val body: String,
    val sourceLabel: String,
)

data class BookletImage(
    val url: String,
    val caption: String,
    val sourceLabel: String,
)

data class BookletCreditGroup(
    val role: String,
    val names: List<String>,
)

data class BookletStudioRecord(
    val name: String,
    val role: String,
    val location: String?,
    val dates: String?,
)

data class BookletReleaseInfo(
    val releaseDate: String?,
    val labels: List<String>,
    val country: String?,
    val formats: List<String>,
    val catalogNumbers: List<String>,
    val barcode: String?,
    val genres: List<String>,
    val editionNote: String?,
)

data class BookletTrackEntry(
    val trackNumber: Int,
    val song: Song,
    val credits: List<BookletCreditGroup>,
    val editorialDescription: String?,
)

data class BookletTrackLyricsState(
    val lines: List<String>,
    val sourceLabel: String?,
    val available: Boolean,
)

data class AlbumBookletData(
    val albumBrowseId: String,
    val title: String,
    val artist: String,
    val year: String?,
    val coverUrl: String?,
    val introductionConcept: BookletEditorialSection?,
    val creationStory: BookletEditorialSection?,
    val recordingProductionNotes: BookletEditorialSection?,
    val galleryImages: List<BookletImage>,
    val songwritersAndComposers: List<BookletCreditGroup>,
    val producersAndFeatured: List<BookletCreditGroup>,
    val musiciansAndInstrumentalists: List<BookletCreditGroup>,
    val recordingStudios: List<BookletStudioRecord>,
    val releaseInfo: BookletReleaseInfo,
    val tracks: List<BookletTrackEntry>,
    val verifiedSources: List<String>,
)

object AlbumBookletRepository {
    private val cache = ConcurrentHashMap<String, AlbumBookletData>()

    suspend fun load(
        browseId: String,
        title: String,
        artist: String,
        coverUrl: String?,
        year: String?,
        initialDescription: String?,
        initialSongs: List<Song>,
    ): AlbumBookletData = coroutineScope {
        val cacheKey = "$browseId|${initialSongs.size}"
        cache[cacheKey]?.let { return@coroutineScope it }

        val albumPageDeferred = async {
            if (initialSongs.isEmpty() || initialDescription.isNullOrBlank()) {
                YtMusicRepository.browseSongs(browseId).getOrNull()
            } else {
                null
            }
        }
        val mbDeferred = async { MusicBrainzClient.findAlbumRelease(title, artist) }

        val albumPage = albumPageDeferred.await()
        val songs = initialSongs.ifEmpty { albumPage?.songs.orEmpty() }
        val resolvedDescription = initialDescription?.takeIf { it.isNotBlank() }
            ?: albumPage?.description?.takeIf { it.isNotBlank() }
        val resolvedTitle = title.ifBlank { albumPage?.header?.title.orEmpty() }
        val resolvedArtist = artist.ifBlank {
            songs.firstOrNull()?.artist
                ?: albumPage?.header?.subtitle?.split("•", "·")?.firstOrNull()?.trim().orEmpty()
        }
        val resolvedCover = coverUrl ?: albumPage?.header?.thumbnailUrl ?: songs.firstOrNull()?.thumbnailUrl

        val mbRelease = mbDeferred.await()

        val caaDeferred = async {
            mbRelease?.releaseGroupMbid?.let { MusicBrainzClient.fetchCoverArtGallery(it) }.orEmpty()
        }
        val wikiDeferred = async {
            WikipediaClient.fetchAlbumArticle(mbRelease?.wikipediaUrl, resolvedTitle, resolvedArtist)
        }
        val artistPromoDeferred = async {
            if (resolvedArtist.isNotBlank()) {
                WikipediaClient.fetchArtistArticle(null, resolvedArtist)?.imageUrl
            } else null
        }

        val caaImages = caaDeferred.await()
        val wiki = wikiDeferred.await()
        val artistPromoUrl = artistPromoDeferred.await()

        val gallery = buildList {
            if (!resolvedCover.isNullOrBlank()) {
                add(BookletImage(resolvedCover, "Album Cover Artwork", "YouTube Music"))
            }
            caaImages.forEach { caa ->
                if (none { it.url == caa.url }) {
                    val label = caa.comment ?: caa.types.joinToString(" · ")
                    add(BookletImage(caa.url, label, "Cover Art Archive"))
                }
            }
            if (!artistPromoUrl.isNullOrBlank() && none { it.url == artistPromoUrl }) {
                add(BookletImage(artistPromoUrl, "$resolvedArtist — Artist Portrait", "Wikimedia Commons"))
            }
        }

        val wikiSections = wiki?.sections.orEmpty()
        val introText = resolvedDescription ?: wiki?.summary ?: findSection(wikiSections, listOf("background", "overview", "concept"))
        val introSource = when {
            !resolvedDescription.isNullOrBlank() -> "YouTube Music"
            wiki != null -> "Wikipedia"
            else -> ""
        }
        val introSection = introText?.takeIf { it.isNotBlank() }?.let {
            BookletEditorialSection(
                heading = "Album Introduction & Concept",
                body = trimEditorial(it),
                sourceLabel = introSource,
            )
        }

        val creationBody = findSection(
            wikiSections,
            listOf("background", "development", "writing", "creation", "origins", "composition", "music and lyrics"),
        )?.takeIf { it != introText }
        val creationSection = creationBody?.let {
            BookletEditorialSection(
                heading = "Album Creation Story",
                body = trimEditorial(it),
                sourceLabel = "Wikipedia",
            )
        }

        val recordingBody = findSection(
            wikiSections,
            listOf("recording", "production", "recording and production", "mixing"),
        )
        val recordingSection = recordingBody?.let {
            BookletEditorialSection(
                heading = "Recording & Production Notes",
                body = trimEditorial(it),
                sourceLabel = "Wikipedia",
            )
        }

        // Extract per-track editorial notes from Wikipedia "Songs" / "Track listing" / track-titled sections if present.
        val songsSectionText = findSection(wikiSections, listOf("songs", "music and lyrics", "track listing"))

        val trackEntries = songs.mapIndexed { idx, song ->
            val normalizedTrack = MusicBrainzClient.normalizeTitle(song.title)
            val mbCredits = mbRelease?.trackCreditsByTitle?.get(normalizedTrack)
                ?.map { (role, names) -> BookletCreditGroup(role, names) }
                .orEmpty()
            val trackEditorial = extractTrackEditorialNote(song.title, wikiSections, songsSectionText)
            BookletTrackEntry(
                trackNumber = idx + 1,
                song = song.copy(albumName = song.albumName ?: resolvedTitle),
                credits = mbCredits,
                editorialDescription = trackEditorial,
            )
        }

        val releaseInfo = BookletReleaseInfo(
            releaseDate = mbRelease?.date ?: year,
            labels = mbRelease?.labels.orEmpty(),
            country = mbRelease?.country,
            formats = mbRelease?.formats.orEmpty(),
            catalogNumbers = mbRelease?.catalogNumbers.orEmpty(),
            barcode = mbRelease?.barcode,
            genres = mbRelease?.genres.orEmpty(),
            editionNote = mbRelease?.disambiguation,
        )

        val studios = mbRelease?.studios?.map {
            val dates = listOfNotNull(it.begin, it.end).distinct().joinToString(" – ").takeIf { d -> d.isNotBlank() }
            BookletStudioRecord(
                name = it.name,
                role = it.role,
                location = it.location,
                dates = dates,
            )
        }.orEmpty()

        val verifiedSources = buildList {
            if (songs.isNotEmpty() || !resolvedDescription.isNullOrBlank()) add("YouTube Music")
            if (mbRelease != null) add("MusicBrainz")
            if (caaImages.isNotEmpty()) add("Cover Art Archive")
            if (wiki != null) add("Wikipedia")
        }

        AlbumBookletData(
            albumBrowseId = browseId,
            title = resolvedTitle,
            artist = resolvedArtist,
            year = year ?: mbRelease?.date?.take(4),
            coverUrl = resolvedCover,
            introductionConcept = introSection,
            creationStory = creationSection,
            recordingProductionNotes = recordingSection,
            galleryImages = gallery,
            songwritersAndComposers = mbRelease?.songwritersAndComposers.toCreditGroups(),
            producersAndFeatured = mbRelease?.producersAndFeatured.toCreditGroups(),
            musiciansAndInstrumentalists = mbRelease?.musiciansAndInstrumentalists.toCreditGroups(),
            recordingStudios = studios,
            releaseInfo = releaseInfo,
            tracks = trackEntries,
            verifiedSources = verifiedSources,
        ).also { cache[cacheKey] = it }
    }

    suspend fun loadTrackExtraCredits(song: Song): List<BookletCreditGroup> {
        val info = SongInfoRepository.load(song)
        return info.credits.map { c: SongCredit -> BookletCreditGroup(c.role, c.names) }
    }

    suspend fun loadTrackLyrics(song: Song, albumTitle: String): BookletTrackLyricsState {
        // Respect copyright: exclude web scrapers like Genius/Megalobiz, use synced/catalogue providers if available.
        val allowedSources = LyricsSource.entries
            .filterNot { it == LyricsSource.GENIUS || it == LyricsSource.MEGALOBIZ || it.hidden }
            .toSet()
        val result = runCatching {
            LyricsRepository.lyrics(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                durationMs = 0L,
                album = albumTitle,
                sources = allowedSources,
            )
        }.getOrNull()

        val lines = result?.lines
            ?.map { it.text.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        return if (lines.isNotEmpty()) {
            BookletTrackLyricsState(
                lines = lines,
                sourceLabel = result?.source?.name?.lowercase(Locale.ROOT)?.replace('_', ' ')
                    ?.replaceFirstChar { it.titlecase(Locale.ROOT) },
                available = true,
            )
        } else {
            BookletTrackLyricsState(
                lines = emptyList(),
                sourceLabel = null,
                available = false,
            )
        }
    }

    private fun Map<String, Set<String>>?.toCreditGroups(): List<BookletCreditGroup> =
        this?.entries?.map { BookletCreditGroup(it.key, it.value.toList()) }.orEmpty()

    private fun findSection(sections: Map<String, String>, keywords: List<String>): String? {
        for (kw in keywords) {
            sections.entries.firstOrNull { (heading, _) ->
                heading.lowercase(Locale.ROOT).contains(kw)
            }?.value?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun extractTrackEditorialNote(
        trackTitle: String,
        sections: Map<String, String>,
        songsSectionText: String?,
    ): String? {
        val clean = trackTitle.replace(Regex("\\s*\\(.*?\\)|\\s*\\[.*?]"), "").trim()
        if (clean.length < 3) return null
        // Check if a subsection specifically matches the track title
        sections.entries.firstOrNull { (heading, _) ->
            heading.equals(clean, ignoreCase = true) || heading.contains("\"$clean\"", ignoreCase = true)
        }?.value?.takeIf { it.isNotBlank() }?.let { return trimEditorial(it, maxChars = 420) }

        val prose = songsSectionText ?: return null
        val quoted = Regex("""[^.\n]*"\Q$clean\E"[^.\n]*(?:\.[^.\n]*){0,2}\.""", RegexOption.IGNORE_CASE)
            .find(prose)?.value?.trim()
        return quoted?.takeIf { it.length > 25 }
    }

    private fun trimEditorial(text: String, maxChars: Int = 1400): String {
        val clean = text.replace(Regex("\n{3,}"), "\n\n").trim()
        if (clean.length <= maxChars) return clean
        val cut = clean.lastIndexOf('.', maxChars).takeIf { it > maxChars / 2 } ?: maxChars
        return clean.substring(0, cut + 1).trim()
    }
}

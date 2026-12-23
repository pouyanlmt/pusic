package com.music.bitchord.data.metadata

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal data class MbArtistMatch(
    val mbid: String,
    val name: String,
    val sortName: String?,
    val type: String?,
    val country: String?,
    val areaName: String?,
    val disambiguation: String?,
    val beginDate: String?,
    val endDate: String?,
    val ended: Boolean,
    val wikipediaUrl: String?,
    val wikidataQid: String?,
    val tags: List<String>,
)

internal data class MbReleaseGroup(
    val mbid: String,
    val title: String,
    val primaryType: String?,
    val secondaryTypes: List<String>,
    val firstReleaseDate: String?,
    val disambiguation: String?,
    val artistCredit: String?,
)

internal data class MbArtistRelation(
    val type: String,
    val targetName: String,
    val targetMbid: String?,
    val direction: String?,
    val begin: String?,
    val end: String?,
    val attributes: List<String>,
)

internal data class MbEventRelation(
    val mbid: String,
    val name: String,
    val type: String?,
    val beginDate: String?,
    val endDate: String?,
    val cancelled: Boolean,
    val role: String?,
    val disambiguation: String?,
)

internal data class MbArtistProfile(
    val match: MbArtistMatch,
    val releaseGroups: List<MbReleaseGroup>,
    val artistRelations: List<MbArtistRelation>,
    val eventRelations: List<MbEventRelation>,
)

internal data class MbReleaseDetails(
    val releaseMbid: String,
    val releaseGroupMbid: String?,
    val title: String,
    val date: String?,
    val country: String?,
    val status: String?,
    val barcode: String?,
    val labels: List<String>,
    val catalogNumbers: List<String>,
    val formats: List<String>,
    val disambiguation: String?,
    val genres: List<String>,
    val wikipediaUrl: String?,
    val wikidataQid: String?,
    val producersAndFeatured: Map<String, Set<String>>,
    val songwritersAndComposers: Map<String, Set<String>>,
    val musiciansAndInstrumentalists: Map<String, Set<String>>,
    val studios: List<MbStudioPlace>,
    val trackCreditsByTitle: Map<String, List<Pair<String, List<String>>>>,
)

internal data class MbStudioPlace(
    val name: String,
    val role: String,
    val location: String?,
    val begin: String?,
    val end: String?,
)

internal data class CaaImage(
    val url: String,
    val types: List<String>,
    val comment: String?,
)

/**
 * Unauthenticated MusicBrainz WS/2 and Cover Art Archive client with caching
 * and strict matching to avoid conflating homonymous artists or releases.
 */
internal object MusicBrainzClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val releaseCache = ConcurrentHashMap<String, MbReleaseDetails>()
    private val artistCache = ConcurrentHashMap<String, MbArtistProfile>()
    private val caaCache = ConcurrentHashMap<String, List<CaaImage>>()

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    suspend fun findArtistProfile(
        artistName: String,
        knownReleaseTitles: List<String> = emptyList(),
    ): MbArtistProfile? {
        val cleanName = artistName.trim()
        if (cleanName.isBlank()) return null
        val cacheKey = cleanName.lowercase(Locale.ROOT)
        artistCache[cacheKey]?.let { return it }

        val query = encode("artist:\"$cleanName\"")
        val searchBody = MetadataHttpClient.getJson(
            "https://musicbrainz.org/ws/2/artist?query=$query&fmt=json&limit=8",
            isMusicBrainz = true,
        ) ?: return null

        val root = runCatching { json.parseToJsonElement(searchBody).asObj() }.getOrNull() ?: return null
        val candidates = root.arr("artists").mapNotNull { it.asObj() }
        if (candidates.isEmpty()) return null

        val normalizedKnown = knownReleaseTitles
            .map { normalizeTitle(it) }
            .filter { it.length >= 2 }
            .toSet()

        // Prefer exact name match, and when multiple exact-name artists exist, check release overlap if needed.
        val ranked = candidates.sortedByDescending { artistObj ->
            val name = artistObj.str("name").orEmpty()
            val score = artistObj.int("score") ?: 0
            val exactBonus = if (normalizeTitle(name) == normalizeTitle(cleanName)) 1000 else 0
            score + exactBonus
        }

        val candidatePool = ranked.take(if (normalizedKnown.isEmpty()) 1 else 3)
        var bestProfile: MbArtistProfile? = null
        var bestOverlap = -1

        for (candidate in candidatePool) {
            val mbid = candidate.str("id") ?: continue
            val detail = fetchArtistProfileByMbid(mbid) ?: continue
            if (normalizedKnown.isEmpty()) {
                bestProfile = detail
                break
            }
            val rgTitles = detail.releaseGroups.map { normalizeTitle(it.title) }.toSet()
            val overlap = rgTitles.count { rg ->
                rg in normalizedKnown || normalizedKnown.any { known -> known.contains(rg) || rg.contains(known) }
            }
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                bestProfile = detail
            }
            if (overlap > 0 && normalizeTitle(detail.match.name) == normalizeTitle(cleanName)) {
                break
            }
        }

        return bestProfile?.also { artistCache[cacheKey] = it }
    }

    private suspend fun fetchArtistProfileByMbid(mbid: String): MbArtistProfile? {
        val detailBody = MetadataHttpClient.getJson(
            "https://musicbrainz.org/ws/2/artist/$mbid?inc=url-rels+artist-rels+event-rels+tags+genres&fmt=json",
            isMusicBrainz = true,
        ) ?: return null
        val root = runCatching { json.parseToJsonElement(detailBody).asObj() }.getOrNull() ?: return null

        val lifeSpan = root.obj("life-span")
        val area = root.obj("area")?.str("name")
            ?: root.obj("begin-area")?.str("name")

        var wikipediaUrl: String? = null
        var wikidataQid: String? = null
        val artistRels = mutableListOf<MbArtistRelation>()
        val eventRels = mutableListOf<MbEventRelation>()

        for (rel in root.arr("relations").mapNotNull { it.asObj() }) {
            val targetType = rel.str("target-type")
            val relType = rel.str("type").orEmpty()
            when (targetType) {
                "url" -> {
                    val url = rel.obj("url")?.str("resource").orEmpty()
                    if (relType == "wikipedia" || (wikipediaUrl == null && "en.wikipedia.org/wiki/" in url)) {
                        wikipediaUrl = url
                    } else if (relType == "wikidata" && url.contains("wikidata.org/wiki/")) {
                        wikidataQid = url.substringAfterLast("/").takeIf { it.startsWith("Q") }
                    }
                }
                "artist" -> {
                    val target = rel.obj("artist") ?: continue
                    val targetName = target.str("name")?.takeIf { it.isNotBlank() } ?: continue
                    artistRels += MbArtistRelation(
                        type = relType,
                        targetName = targetName,
                        targetMbid = target.str("id"),
                        direction = rel.str("direction"),
                        begin = rel.str("begin"),
                        end = rel.str("end"),
                        attributes = rel.arr("attributes").mapNotNull { it.asStr() },
                    )
                }
                "event" -> {
                    val ev = rel.obj("event") ?: continue
                    val evName = ev.str("name")?.takeIf { it.isNotBlank() } ?: continue
                    val evSpan = ev.obj("life-span")
                    eventRels += MbEventRelation(
                        mbid = ev.str("id").orEmpty(),
                        name = evName,
                        type = ev.str("type"),
                        beginDate = evSpan?.str("begin") ?: rel.str("begin"),
                        endDate = evSpan?.str("end") ?: rel.str("end"),
                        cancelled = ev.bool("cancelled") ?: false,
                        role = relType,
                        disambiguation = ev.str("disambiguation"),
                    )
                }
            }
        }

        val tags = (root.arr("genres") + root.arr("tags"))
            .mapNotNull { it.asObj()?.str("name") }
            .distinct()

        // Fetch release-groups separately to get up to 100 entries with first-release-date
        val rgBody = MetadataHttpClient.getJson(
            "https://musicbrainz.org/ws/2/release-group?artist=$mbid&limit=100&fmt=json",
            isMusicBrainz = true,
        )
        val rgRoot = rgBody?.let { runCatching { json.parseToJsonElement(it).asObj() }.getOrNull() }
        val releaseGroups = rgRoot?.arr("release-groups")?.mapNotNull { el ->
            val obj = el.asObj() ?: return@mapNotNull null
            val title = obj.str("title") ?: return@mapNotNull null
            MbReleaseGroup(
                mbid = obj.str("id") ?: return@mapNotNull null,
                title = title,
                primaryType = obj.str("primary-type"),
                secondaryTypes = obj.arr("secondary-types").mapNotNull { it.asStr() },
                firstReleaseDate = obj.str("first-release-date"),
                disambiguation = obj.str("disambiguation"),
                artistCredit = obj.artistCreditString(),
            )
        }.orEmpty()

        val match = MbArtistMatch(
            mbid = mbid,
            name = root.str("name").orEmpty(),
            sortName = root.str("sort-name"),
            type = root.str("type"),
            country = root.str("country"),
            areaName = area,
            disambiguation = root.str("disambiguation"),
            beginDate = lifeSpan?.str("begin"),
            endDate = lifeSpan?.str("end"),
            ended = lifeSpan?.bool("ended") ?: false,
            wikipediaUrl = wikipediaUrl,
            wikidataQid = wikidataQid,
            tags = tags,
        )

        return MbArtistProfile(
            match = match,
            releaseGroups = releaseGroups,
            artistRelations = artistRels,
            eventRelations = eventRels,
        )
    }

    suspend fun findAlbumRelease(
        albumTitle: String,
        artistName: String,
    ): MbReleaseDetails? {
        val cleanTitle = albumTitle.trim()
        val cleanArtist = artistName.trim()
        if (cleanTitle.isBlank()) return null
        val cacheKey = "${cleanTitle.lowercase(Locale.ROOT)}|${cleanArtist.lowercase(Locale.ROOT)}"
        releaseCache[cacheKey]?.let { return it }

        val queryStr = buildString {
            append("releasegroup:\"")
            append(cleanTitle.replace("\"", ""))
            append("\"")
            if (cleanArtist.isNotBlank()) {
                append(" AND artist:\"")
                append(cleanArtist.replace("\"", ""))
                append("\"")
            }
        }
        val body = MetadataHttpClient.getJson(
            "https://musicbrainz.org/ws/2/release-group?query=${encode(queryStr)}&fmt=json&limit=8",
            isMusicBrainz = true,
        ) ?: return null

        val root = runCatching { json.parseToJsonElement(body).asObj() }.getOrNull() ?: return null
        val rgs = root.arr("release-groups").mapNotNull { it.asObj() }
        val chosenRg = rgs.maxByOrNull { rg ->
            val title = rg.str("title").orEmpty()
            val artist = rg.artistCreditString().orEmpty()
            val score = rg.int("score") ?: 0
            var bonus = 0
            if (normalizeTitle(title) == normalizeTitle(cleanTitle)) bonus += 400
            if (cleanArtist.isNotBlank() && artist.contains(cleanArtist, ignoreCase = true)) bonus += 300
            if (rg.str("primary-type").equals("Album", ignoreCase = true)) bonus += 150
            if (rg.arr("secondary-types").isEmpty()) bonus += 50
            score + bonus
        } ?: return null

        val rgId = chosenRg.str("id") ?: return null
        val rgDetailsBody = MetadataHttpClient.getJson(
            "https://musicbrainz.org/ws/2/release-group/$rgId?inc=releases+url-rels+tags+genres&fmt=json",
            isMusicBrainz = true,
        ) ?: return null
        val rgDetails = runCatching { json.parseToJsonElement(rgDetailsBody).asObj() }.getOrNull() ?: return null

        var rgWikiUrl: String? = null
        var rgWikidata: String? = null
        for (rel in rgDetails.arr("relations").mapNotNull { it.asObj() }) {
            if (rel.str("target-type") == "url") {
                val url = rel.obj("url")?.str("resource").orEmpty()
                if (rel.str("type") == "wikipedia" || (rgWikiUrl == null && "en.wikipedia.org/wiki/" in url)) {
                    rgWikiUrl = url
                } else if (rel.str("type") == "wikidata" && url.contains("wikidata.org/wiki/")) {
                    rgWikidata = url.substringAfterLast("/").takeIf { it.startsWith("Q") }
                }
            }
        }
        val rgGenres = (rgDetails.arr("genres") + rgDetails.arr("tags"))
            .mapNotNull { it.asObj()?.str("name") }
            .distinct()

        // Pick best official release from the release group
        val releaseObjs = rgDetails.arr("releases").mapNotNull { it.asObj() }
        val bestReleaseObj = releaseObjs.sortedWith(
            compareByDescending<JsonObject> { it.str("status").equals("Official", ignoreCase = true) }
                .thenByDescending { !it.str("date").isNullOrBlank() }
                .thenBy { it.str("date") ?: "9999" },
        ).firstOrNull() ?: return null

        val releaseId = bestReleaseObj.str("id") ?: return null
        val relBody = MetadataHttpClient.getJson(
            "https://musicbrainz.org/ws/2/release/$releaseId" +
                "?inc=recordings+artist-credits+work-rels+artist-rels+recording-rels+place-rels+labels+url-rels&fmt=json",
            isMusicBrainz = true,
        ) ?: return null
        val relRoot = runCatching { json.parseToJsonElement(relBody).asObj() }.getOrNull() ?: return null

        val labels = mutableListOf<String>()
        val catalogNumbers = mutableListOf<String>()
        for (li in relRoot.arr("label-info").mapNotNull { it.asObj() }) {
            li.obj("label")?.str("name")?.takeIf { it.isNotBlank() && it != "[no label]" }?.let { labels += it }
            li.str("catalog-number")?.takeIf { it.isNotBlank() }?.let { catalogNumbers += it }
        }

        val formats = relRoot.arr("media").mapNotNull { media ->
            val obj = media.asObj() ?: return@mapNotNull null
            val fmt = obj.str("format")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val trackCount = obj.int("track-count")
            if (trackCount != null && trackCount > 0) "$fmt ($trackCount tracks)" else fmt
        }.distinct()

        val producersAndFeatured = linkedMapOf<String, LinkedHashSet<String>>()
        val songwritersAndComposers = linkedMapOf<String, LinkedHashSet<String>>()
        val musiciansAndInstrumentalists = linkedMapOf<String, LinkedHashSet<String>>()
        val studiosMap = linkedMapOf<String, MbStudioPlace>()
        val trackCreditsByTitle = linkedMapOf<String, List<Pair<String, List<String>>>>()

        fun addCredit(target: MutableMap<String, LinkedHashSet<String>>, role: String, person: String) {
            val cleanRole = formatRole(role)
            if (cleanRole.isNotBlank() && person.isNotBlank()) {
                target.getOrPut(cleanRole) { linkedSetOf() }.add(person)
            }
        }

        fun processRelations(relations: JsonArray, perTrackAcc: MutableMap<String, LinkedHashSet<String>>? = null) {
            for (relEl in relations) {
                val rel = relEl.asObj() ?: continue
                val targetType = rel.str("target-type") ?: continue
                val type = rel.str("type").orEmpty()
                val attrs = rel.arr("attributes").mapNotNull { it.asStr() }
                val typeLower = type.lowercase(Locale.ROOT)
                when (targetType) {
                    "artist" -> {
                        val artistObj = rel.obj("artist") ?: continue
                        val name = artistObj.str("name")?.takeIf { it.isNotBlank() } ?: continue
                        val roleLabel = when {
                            attrs.isNotEmpty() && (typeLower == "instrument" || typeLower == "vocal") ->
                                "${attrs.joinToString(", ")} (${typeLower})"
                            attrs.isNotEmpty() -> "$type (${attrs.joinToString(", ")})"
                            else -> type
                        }
                        perTrackAcc?.getOrPut(formatRole(roleLabel)) { linkedSetOf() }?.add(name)
                        when {
                            typeLower in PRODUCER_ROLES || typeLower.contains("producer") ->
                                addCredit(producersAndFeatured, roleLabel, name)
                            typeLower in WRITER_ROLES ->
                                addCredit(songwritersAndComposers, roleLabel, name)
                            typeLower in INSTRUMENT_ROLES || attrs.isNotEmpty() ->
                                addCredit(musiciansAndInstrumentalists, roleLabel, name)
                            typeLower in STUDIO_PERSON_ROLES ->
                                addCredit(producersAndFeatured, roleLabel, name)
                        }
                    }
                    "work" -> {
                        val work = rel.obj("work") ?: continue
                        for (workRelEl in work.arr("relations")) {
                            val workRel = workRelEl.asObj() ?: continue
                            if (workRel.str("target-type") == "artist") {
                                val wName = workRel.obj("artist")?.str("name")?.takeIf { it.isNotBlank() } ?: continue
                                val wType = workRel.str("type").orEmpty()
                                perTrackAcc?.getOrPut(formatRole(wType)) { linkedSetOf() }?.add(wName)
                                addCredit(songwritersAndComposers, wType, wName)
                            }
                        }
                    }
                    "place" -> {
                        val place = rel.obj("place") ?: continue
                        val pName = place.str("name")?.takeIf { it.isNotBlank() } ?: continue
                        val loc = place.obj("area")?.str("name")
                        val key = "${pName.lowercase(Locale.ROOT)}|${typeLower}"
                        studiosMap.putIfAbsent(
                            key,
                            MbStudioPlace(
                                name = pName,
                                role = formatRole(type),
                                location = loc,
                                begin = rel.str("begin"),
                                end = rel.str("end"),
                            ),
                        )
                    }
                }
            }
        }

        processRelations(relRoot.arr("relations"))

        // Featured artists at release level
        relRoot.arr("artist-credit").mapNotNull { it.asObj() }.forEachIndexed { index, ac ->
            if (index > 0) {
                ac.obj("artist")?.str("name")?.takeIf { it.isNotBlank() }?.let { feat ->
                    addCredit(producersAndFeatured, "Featured Artist", feat)
                }
            }
        }

        // Per-track recordings
        for (media in relRoot.arr("media").mapNotNull { it.asObj() }) {
            for (track in media.arr("tracks").mapNotNull { it.asObj() }) {
                val trackTitle = track.str("title").orEmpty()
                val perTrack = linkedMapOf<String, LinkedHashSet<String>>()
                val recording = track.obj("recording")
                if (recording != null) {
                    processRelations(recording.arr("relations"), perTrack)
                }
                if (trackTitle.isNotBlank() && perTrack.isNotEmpty()) {
                    trackCreditsByTitle[normalizeTitle(trackTitle)] =
                        perTrack.entries.map { it.key to it.value.toList() }
                }
            }
        }

        val details = MbReleaseDetails(
            releaseMbid = releaseId,
            releaseGroupMbid = rgId,
            title = relRoot.str("title") ?: cleanTitle,
            date = relRoot.str("date")?.takeIf { it.isNotBlank() } ?: rgDetails.str("first-release-date"),
            country = relRoot.str("country")?.takeIf { it.isNotBlank() },
            status = relRoot.str("status")?.takeIf { it.isNotBlank() },
            barcode = relRoot.str("barcode")?.takeIf { it.isNotBlank() },
            labels = labels.distinct(),
            catalogNumbers = catalogNumbers.distinct(),
            formats = formats,
            disambiguation = relRoot.str("disambiguation")?.takeIf { it.isNotBlank() },
            genres = rgGenres,
            wikipediaUrl = rgWikiUrl,
            wikidataQid = rgWikidata,
            producersAndFeatured = producersAndFeatured,
            songwritersAndComposers = songwritersAndComposers,
            musiciansAndInstrumentalists = musiciansAndInstrumentalists,
            studios = studiosMap.values.toList(),
            trackCreditsByTitle = trackCreditsByTitle,
        )
        releaseCache[cacheKey] = details
        return details
    }

    /**
     * Fetches official cover/packaging images from Cover Art Archive.
     * Deliberately excludes scanned booklet pages ("Booklet" / "Liner") to respect
     * copyright and licensing restrictions.
     */
    suspend fun fetchCoverArtGallery(releaseGroupMbid: String): List<CaaImage> {
        caaCache[releaseGroupMbid]?.let { return it }
        val body = MetadataHttpClient.getJson(
            "https://coverartarchive.org/release-group/$releaseGroupMbid",
            isMusicBrainz = false,
        ) ?: return emptyList()
        val root = runCatching { json.parseToJsonElement(body).asObj() }.getOrNull() ?: return emptyList()
        val images = root.arr("images").mapNotNull { el ->
            val obj = el.asObj() ?: return@mapNotNull null
            val types = obj.arr("types").mapNotNull { it.asStr() }
            if (types.any { t ->
                    t.contains("booklet", ignoreCase = true) || t.contains("liner", ignoreCase = true)
                }
            ) {
                return@mapNotNull null
            }
            val thumbnails = obj.obj("thumbnails")
            val bestUrl = thumbnails?.str("1200")
                ?: thumbnails?.str("large")
                ?: obj.str("image")
                ?: return@mapNotNull null
            CaaImage(
                url = bestUrl.replace("http://", "https://"),
                types = types.ifEmpty { listOf("Cover Artwork") },
                comment = obj.str("comment")?.takeIf { it.isNotBlank() },
            )
        }.take(6)
        caaCache[releaseGroupMbid] = images
        return images
    }

    private fun formatRole(raw: String): String = raw.trim()
        .replace('-', ' ')
        .replace(Regex("\\s+"), " ")
        .split(' ')
        .joinToString(" ") { word ->
            if (word.startsWith("(")) word
            else word.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }

    internal fun normalizeTitle(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("\\(.*?\\)|\\[.*?]"), "")
            .replace(Regex("[^a-z0-9]"), "")

    private val PRODUCER_ROLES = setOf(
        "producer", "co-producer", "executive producer", "vocal producer", "featured",
    )
    private val WRITER_ROLES = setOf(
        "composer", "lyricist", "writer", "arranger", "librettist", "orchestrator", "translator",
    )
    private val INSTRUMENT_ROLES = setOf(
        "instrument", "vocal", "performer", "chorus master", "conductor",
    )
    private val STUDIO_PERSON_ROLES = setOf(
        "engineer", "mix", "mastering", "recording", "audio", "programming", "sound",
    )

    private fun JsonElement.asObj(): JsonObject? = this as? JsonObject
    private fun JsonElement.asStr(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.artistCreditString(): String? =
        arr("artist-credit").joinToString("") { el ->
            val o = el.asObj() ?: return@joinToString ""
            val name = o.str("name") ?: o.obj("artist")?.str("name").orEmpty()
            val join = o.str("joinphrase").orEmpty()
            name + join
        }.takeIf { it.isNotBlank() }
}

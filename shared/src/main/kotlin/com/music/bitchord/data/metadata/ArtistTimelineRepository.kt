package com.music.bitchord.data.metadata

import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class TimelineCategory {
    EARLY_CAREER,
    ALBUM,
    SINGLE_EP,
    COLLABORATION,
    TOUR,
    ACHIEVEMENT,
    TRANSITION,
}

data class TimelineEvent(
    val id: String,
    val sortDate: String,
    val displayDate: String,
    val year: Int?,
    val title: String,
    val description: String,
    val category: TimelineCategory,
    val artworkUrl: String?,
    val browseId: String?,
    val browseType: BrowseType?,
    val sourceLabel: String,
)

data class ArtistTimelineData(
    val artistName: String,
    val originAndFormed: String?,
    val activeSpan: String?,
    val events: List<TimelineEvent>,
    val verifiedSources: List<String>,
)

object ArtistTimelineRepository {
    private val cache = ConcurrentHashMap<String, ArtistTimelineData>()

    suspend fun load(
        artistBrowseId: String,
        artistName: String,
        shelves: List<HomeShelf>,
        artistDescription: String?,
    ): ArtistTimelineData = coroutineScope {
        val shelfItems = shelves.flatMap { it.items }
        val knownReleaseTitles = shelfItems.map { it.title }
        val cacheKey = "${artistBrowseId}|${artistName.lowercase(Locale.ROOT)}|${shelfItems.size}"
        cache[cacheKey]?.let { return@coroutineScope it }

        val mbProfileDeferred = async {
            MusicBrainzClient.findArtistProfile(artistName, knownReleaseTitles)
        }
        val mbProfile = mbProfileDeferred.await()

        val wikiDeferred = async {
            WikipediaClient.fetchArtistArticle(mbProfile?.match?.wikipediaUrl, artistName)
        }
        val awardsDeferred = async {
            WikipediaClient.fetchWikidataAwards(mbProfile?.match?.wikidataQid)
        }

        val wiki = wikiDeferred.await()
        val awards = awardsDeferred.await()

        val events = mutableListOf<TimelineEvent>()
        val seenKeys = HashSet<String>()

        fun addEvent(event: TimelineEvent) {
            val dedupKey = "${event.category.name}|${MusicBrainzClient.normalizeTitle(event.title)}|${event.year ?: 0}"
            if (seenKeys.add(dedupKey)) {
                events += event
            }
        }

        // Index YTMusic shelf items so MusicBrainz releases get live BitChord artwork & browseIds
        val ytLookup = shelfItems
            .filter { it.browseId?.startsWith("MPRE") == true }
            .associateBy { MusicBrainzClient.normalizeTitle(it.title) }

        // 1. Early career / debut & band origins from MusicBrainz life-span + Wikipedia Early life
        val mbMatch = mbProfile?.match
        val beginDate = mbMatch?.beginDate?.takeIf { it.isNotBlank() }
        if (beginDate != null) {
            val beginYear = extractYear(beginDate)
            val areaText = listOfNotNull(mbMatch.areaName, mbMatch.country).distinct().joinToString(", ")
            val verb = if (mbMatch.type.equals("Group", ignoreCase = true)) "Group formed" else "Career origins"
            val earlyNote = wiki?.sections?.entries
                ?.firstOrNull { (k, _) ->
                    val l = k.lowercase(Locale.ROOT)
                    l.contains("early life") || l.contains("formation") || l.contains("background") || l.contains("origins")
                }?.value?.let { firstSentences(it, 2) }
            addEvent(
                TimelineEvent(
                    id = "origin_${mbMatch.mbid}",
                    sortDate = normalizeSortDate(beginDate),
                    displayDate = formatDisplayDate(beginDate),
                    year = beginYear,
                    title = if (areaText.isNotBlank()) "$verb in $areaText" else verb,
                    description = earlyNote ?: (mbMatch.disambiguation?.takeIf { it.isNotBlank() }
                        ?: "MusicBrainz artist timeline origin record for ${mbMatch.name}."),
                    category = TimelineCategory.EARLY_CAREER,
                    artworkUrl = wiki?.imageUrl,
                    browseId = null,
                    browseType = null,
                    sourceLabel = if (earlyNote != null) "MusicBrainz · Wikipedia" else "MusicBrainz",
                ),
            )
        }

        // 2. MusicBrainz release groups (Albums, Singles, EPs) cross-linked to YouTube Music items
        val matchedYtNorms = HashSet<String>()
        mbProfile?.releaseGroups.orEmpty().forEach { rg ->
            val date = rg.firstReleaseDate?.takeIf { it.isNotBlank() } ?: return@forEach
            val year = extractYear(date) ?: return@forEach
            val norm = MusicBrainzClient.normalizeTitle(rg.title)
            val ytItem = ytLookup[norm]
            if (ytItem != null) matchedYtNorms += norm

            val primary = rg.primaryType.orEmpty().lowercase(Locale.ROOT)
            val secondary = rg.secondaryTypes.map { it.lowercase(Locale.ROOT) }
            val category = when {
                primary == "single" || primary == "ep" -> TimelineCategory.SINGLE_EP
                primary == "album" -> TimelineCategory.ALBUM
                else -> TimelineCategory.ALBUM
            }
            val typeTag = buildList {
                rg.primaryType?.let { add(it) }
                addAll(rg.secondaryTypes)
            }.joinToString(" · ").ifBlank { "Release" }

            addEvent(
                TimelineEvent(
                    id = "rg_${rg.mbid}",
                    sortDate = normalizeSortDate(date),
                    displayDate = formatDisplayDate(date),
                    year = year,
                    title = rg.title,
                    description = buildString {
                        append(typeTag)
                        rg.disambiguation?.takeIf { it.isNotBlank() }?.let { append(" — $it") }
                    },
                    category = category,
                    artworkUrl = ytItem?.thumbnailUrl,
                    browseId = ytItem?.browseId,
                    browseType = ytItem?.browseId?.let { BrowseType.ALBUM },
                    sourceLabel = if (ytItem != null) "MusicBrainz · Pusic" else "MusicBrainz",
                ),
            )
        }

        // 3. Any remaining YTMusic releases not matched in MusicBrainz (keeping year from subtitle)
        shelves.forEach { shelf ->
            val shelfLower = shelf.title.lowercase(Locale.ROOT)
            shelf.items.forEach { item ->
                val browseId = item.browseId?.takeIf { it.startsWith("MPRE") } ?: return@forEach
                val norm = MusicBrainzClient.normalizeTitle(item.title)
                if (norm in matchedYtNorms) return@forEach
                val year = Regex("""\b(19|20)\d{2}\b""").find(item.subtitle)?.value?.toIntOrNull()
                val isSingleOrEp = shelfLower.contains("single") ||
                    item.subtitle.contains("single", ignoreCase = true) ||
                    Regex("""\bep\b""", RegexOption.IGNORE_CASE).containsMatchIn(item.subtitle)
                addEvent(
                    TimelineEvent(
                        id = "yt_$browseId",
                        sortDate = year?.toString()?.let { "$it-01-01" } ?: "0000-00-00",
                        displayDate = year?.toString() ?: "Release",
                        year = year,
                        title = item.title,
                        description = item.subtitle.ifBlank { shelf.title },
                        category = if (isSingleOrEp) TimelineCategory.SINGLE_EP else TimelineCategory.ALBUM,
                        artworkUrl = item.thumbnailUrl,
                        browseId = browseId,
                        browseType = BrowseType.ALBUM,
                        sourceLabel = "YouTube Music",
                    ),
                )
            }
        }

        // 4. Collaborations & group/band career transitions from MusicBrainz artist-rels
        mbProfile?.artistRelations.orEmpty().forEachIndexed { index, rel ->
            val relType = rel.type.lowercase(Locale.ROOT)
            val date = rel.begin?.takeIf { it.isNotBlank() } ?: rel.end?.takeIf { it.isNotBlank() }
            val year = date?.let(::extractYear)
            val isTransition = relType.contains("member") || relType.contains("founder") ||
                relType.contains("renamed") || relType.contains("split")
            val isCollab = relType.contains("collaboration") || relType.contains("supporting") ||
                relType.contains("tribute") || relType.contains("subgroup")
            if (!isTransition && !isCollab) return@forEachIndexed

            val category = if (isTransition) TimelineCategory.TRANSITION else TimelineCategory.COLLABORATION
            val title = if (isTransition) {
                "${formatLabel(rel.type)}: ${rel.targetName}"
            } else {
                "Collaboration with ${rel.targetName}"
            }
            val span = listOfNotNull(rel.begin, rel.end).distinct().joinToString(" – ").ifBlank { null }
            val desc = buildString {
                append(formatLabel(rel.type))
                if (rel.attributes.isNotEmpty()) append(" (${rel.attributes.joinToString(", ")})")
                if (span != null) append(" · $span")
            }
            addEvent(
                TimelineEvent(
                    id = "arel_${index}_${rel.targetMbid ?: rel.targetName}",
                    sortDate = date?.let(::normalizeSortDate) ?: "9999-12-31",
                    displayDate = date?.let(::formatDisplayDate) ?: "Milestone",
                    year = year,
                    title = title,
                    description = desc,
                    category = category,
                    artworkUrl = null,
                    browseId = null,
                    browseType = null,
                    sourceLabel = "MusicBrainz",
                ),
            )
        }

        // 5. Concert Tours & Live Events from MusicBrainz event-rels + Wikipedia Touring section
        mbProfile?.eventRelations.orEmpty().filterNot { it.cancelled }.forEach { ev ->
            val date = ev.beginDate?.takeIf { it.isNotBlank() } ?: return@forEach
            val year = extractYear(date) ?: return@forEach
            addEvent(
                TimelineEvent(
                    id = "ev_${ev.mbid}_${ev.name}",
                    sortDate = normalizeSortDate(date),
                    displayDate = formatDisplayDate(date),
                    year = year,
                    title = ev.name,
                    description = listOfNotNull(ev.type, ev.role, ev.disambiguation).joinToString(" · ")
                        .ifBlank { "Confirmed live appearance / tour event" },
                    category = TimelineCategory.TOUR,
                    artworkUrl = null,
                    browseId = null,
                    browseType = null,
                    sourceLabel = "MusicBrainz Events",
                ),
            )
        }

        // Parse dated tour mentions or career milestones from Wikipedia if MusicBrainz had few tours/transitions
        wiki?.sections.orEmpty().forEach { (heading, body) ->
            val hLower = heading.lowercase(Locale.ROOT)
            val category = when {
                hLower.contains("tour") || hLower.contains("concert") -> TimelineCategory.TOUR
                hLower.contains("award") || hLower.contains("honour") || hLower.contains("achievement") -> TimelineCategory.ACHIEVEMENT
                hLower.contains("breakthrough") || hLower.contains("solo") || hLower.contains("hiatus") || hLower.contains("departure") -> TimelineCategory.TRANSITION
                else -> null
            } ?: return@forEach
            val year = Regex("""\b(19[5-9]\d|20[0-2]\d)\b""").find("$heading $body")?.value?.toIntOrNull()
            addEvent(
                TimelineEvent(
                    id = "wiki_${heading.hashCode()}",
                    sortDate = year?.let { "$it-06-01" } ?: "9999-01-01",
                    displayDate = year?.toString() ?: heading,
                    year = year,
                    title = heading,
                    description = firstSentences(body, 2),
                    category = category,
                    artworkUrl = wiki?.imageUrl,
                    browseId = null,
                    browseType = null,
                    sourceLabel = "Wikipedia",
                ),
            )
        }

        // 6. Verified Wikidata Awards (P166)
        awards.forEach { award ->
            val year = award.year
            addEvent(
                TimelineEvent(
                    id = "award_${award.name}_${year ?: 0}",
                    sortDate = year?.let { "$it-11-01" } ?: "9999-11-01",
                    displayDate = year?.toString() ?: "Honour",
                    year = year,
                    title = award.name,
                    description = "Verified award / recognition recorded for ${mbMatch?.name ?: artistName}.",
                    category = TimelineCategory.ACHIEVEMENT,
                    artworkUrl = null,
                    browseId = null,
                    browseType = null,
                    sourceLabel = "Wikidata",
                ),
            )
        }

        // Chronological base sort: undated items at the end unless dated
        val sortedChronological = events.sortedWith(
            compareBy<TimelineEvent> { it.year == null }
                .thenBy { it.sortDate }
                .thenBy { it.title },
        )

        val originArea = listOfNotNull(mbMatch?.areaName, mbMatch?.country).distinct().joinToString(", ")
            .takeIf { it.isNotBlank() }
        val activeSpan = if (beginDate != null) {
            val endText = mbMatch.endDate?.takeIf { it.isNotBlank() }
                ?: if (mbMatch.ended == true) "Past" else "Present"
            "${beginDate.take(4)} – $endText"
        } else {
            val years = sortedChronological.mapNotNull { it.year }
            if (years.isNotEmpty()) "${years.min()} – ${years.max()}" else null
        }

        val sources = buildList {
            if (mbProfile != null) add("MusicBrainz")
            if (ytLookup.isNotEmpty() || !artistDescription.isNullOrBlank()) add("YouTube Music")
            if (wiki != null) add("Wikipedia")
            if (awards.isNotEmpty()) add("Wikidata")
        }

        ArtistTimelineData(
            artistName = mbMatch?.name ?: artistName,
            originAndFormed = originArea,
            activeSpan = activeSpan,
            events = sortedChronological,
            verifiedSources = sources,
        ).also { cache[cacheKey] = it }
    }

    private fun extractYear(date: String): Int? =
        Regex("""\b(19\d{2}|20\d{2})\b""").find(date)?.value?.toIntOrNull()

    private fun normalizeSortDate(date: String): String = when {
        date.matches(Regex("""\d{4}-\d{2}-\d{2}""")) -> date
        date.matches(Regex("""\d{4}-\d{2}""")) -> "$date-01"
        date.matches(Regex("""\d{4}""")) -> "$date-01-01"
        else -> {
            val y = extractYear(date)
            if (y != null) "$y-01-01" else "9999-12-31"
        }
    }

    private fun formatDisplayDate(date: String): String {
        val parts = date.split('-')
        val year = parts.getOrNull(0) ?: return date
        val month = parts.getOrNull(1)?.toIntOrNull()
        val monthName = when (month) {
            1 -> "Jan"
            2 -> "Feb"
            3 -> "Mar"
            4 -> "Apr"
            5 -> "May"
            6 -> "Jun"
            7 -> "Jul"
            8 -> "Aug"
            9 -> "Sep"
            10 -> "Oct"
            11 -> "Nov"
            12 -> "Dec"
            else -> null
        }
        val day = parts.getOrNull(2)?.toIntOrNull()
        return when {
            monthName != null && day != null -> "$monthName $day, $year"
            monthName != null -> "$monthName $year"
            else -> year
        }
    }

    private fun formatLabel(raw: String): String = raw
        .replace('-', ' ')
        .trim()
        .replaceFirstChar { it.titlecase(Locale.ROOT) }

    private fun firstSentences(text: String, count: Int): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        val sentenceRegex = Regex("""[^.!?]+[.!?]""")
        val sentences = sentenceRegex.findAll(clean).take(count).map { it.value.trim() }.toList()
        return if (sentences.isNotEmpty()) sentences.joinToString(" ") else clean.take(260)
    }
}

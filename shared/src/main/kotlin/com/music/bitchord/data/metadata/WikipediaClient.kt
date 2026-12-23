package com.music.bitchord.data.metadata

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal data class WikipediaArticle(
    val title: String,
    val summary: String?,
    val sections: Map<String, String>,
    val imageUrl: String?,
)

internal data class WikidataAward(
    val name: String,
    val year: Int?,
)

internal object WikipediaClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val articleCache = ConcurrentHashMap<String, WikipediaArticle>()
    private val awardCache = ConcurrentHashMap<String, List<WikidataAward>>()

    private fun encodePath(title: String): String =
        URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20")

    private fun encodeParam(v: String): String = URLEncoder.encode(v, "UTF-8")

    fun extractTitleFromUrl(url: String?): String? {
        val raw = url?.takeIf { "wikipedia.org/wiki/" in it } ?: return null
        val slug = raw.substringAfter("/wiki/").substringBefore("#").substringBefore("?")
        return java.net.URLDecoder.decode(slug, "UTF-8").replace('_', ' ').takeIf { it.isNotBlank() }
    }

    suspend fun fetchAlbumArticle(
        wikipediaUrl: String?,
        albumTitle: String,
        artistName: String,
    ): WikipediaArticle? {
        val directTitle = extractTitleFromUrl(wikipediaUrl)
        if (directTitle != null) {
            return fetchArticleByTitle(directTitle)
        }
        val queries = listOfNotNull(
            "$albumTitle (${artistName.takeIf { it.isNotBlank() } ?: ""} album)".trim(),
            "$albumTitle (album)",
            if (artistName.isNotBlank()) "$albumTitle $artistName album" else null,
        )
        for (q in queries) {
            val found = searchAndVerifyTitle(
                query = q,
                requiredKeywords = listOf("album", "soundtrack", "ep"),
                mustMention = listOf(albumTitle, artistName).filter { it.isNotBlank() },
            )
            if (found != null) {
                return fetchArticleByTitle(found)
            }
        }
        return null
    }

    suspend fun fetchArtistArticle(
        wikipediaUrl: String?,
        artistName: String,
    ): WikipediaArticle? {
        val directTitle = extractTitleFromUrl(wikipediaUrl)
        if (directTitle != null) {
            return fetchArticleByTitle(directTitle)
        }
        val queries = listOf(
            "$artistName (musician)",
            "$artistName (band)",
            "$artistName (singer)",
            artistName,
        )
        for (q in queries) {
            val found = searchAndVerifyTitle(
                query = q,
                requiredKeywords = listOf("singer", "musician", "band", "rapper", "composer", "songwriter", "album", "discography", "record"),
                mustMention = listOf(artistName),
            )
            if (found != null) {
                return fetchArticleByTitle(found)
            }
        }
        return null
    }

    private suspend fun searchAndVerifyTitle(
        query: String,
        requiredKeywords: List<String>,
        mustMention: List<String>,
    ): String? {
        val body = MetadataHttpClient.getJson(
            "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=${encodeParam(query)}&srlimit=3&format=json",
        ) ?: return null
        val root = runCatching { json.parseToJsonElement(body).asObj() }.getOrNull() ?: return null
        val hits = root.obj("query")?.arr("search").orEmpty().mapNotNull { it.asObj() }
        for (hit in hits) {
            val title = hit.str("title") ?: continue
            val snippet = hit.str("snippet").orEmpty().replace(Regex("<[^>]+>"), "").lowercase(Locale.ROOT)
            val titleLower = title.lowercase(Locale.ROOT)
            val combined = "$titleLower $snippet"
            val mentionsSubject = mustMention.all { m ->
                val token = m.trim().lowercase(Locale.ROOT).take(24)
                token.length < 3 || combined.contains(token)
            }
            val matchesMusic = requiredKeywords.any { combined.contains(it) }
            if (mentionsSubject && matchesMusic) {
                return title
            }
        }
        return null
    }

    suspend fun fetchArticleByTitle(title: String): WikipediaArticle? {
        val key = title.lowercase(Locale.ROOT)
        articleCache[key]?.let { return it }

        val summaryBody = MetadataHttpClient.getJson(
            "https://en.wikipedia.org/api/rest_v1/page/summary/${encodePath(title)}",
        )
        val summaryObj = summaryBody?.let { runCatching { json.parseToJsonElement(it).asObj() }.getOrNull() }
        val resolvedTitle = summaryObj?.str("title") ?: title
        val extractSummary = summaryObj?.str("extract")?.takeIf { it.isNotBlank() }
        val imageUrl = summaryObj?.obj("originalimage")?.str("source")
            ?: summaryObj?.obj("thumbnail")?.str("source")

        val textBody = MetadataHttpClient.getJson(
            "https://en.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&redirects=1&titles=${encodeParam(resolvedTitle)}&format=json",
        ) ?: return extractSummary?.let {
            WikipediaArticle(resolvedTitle, it, emptyMap(), imageUrl).also { a -> articleCache[key] = a }
        }

        val root = runCatching { json.parseToJsonElement(textBody).asObj() }.getOrNull()
        val pages = root?.obj("query")?.obj("pages")
        val fullExtract = pages?.values?.firstOrNull()?.asObj()?.str("extract").orEmpty()
        val parsedSections = parseSections(fullExtract)

        val article = WikipediaArticle(
            title = resolvedTitle,
            summary = extractSummary,
            sections = parsedSections,
            imageUrl = imageUrl,
        )
        articleCache[key] = article
        return article
    }

    suspend fun fetchWikidataAwards(qid: String?): List<WikidataAward> {
        val id = qid?.takeIf { it.startsWith("Q") } ?: return emptyList()
        awardCache[id]?.let { return it }

        val entityBody = MetadataHttpClient.getJson(
            "https://www.wikidata.org/wiki/Special:EntityData/$id.json",
        ) ?: return emptyList()
        val root = runCatching { json.parseToJsonElement(entityBody).asObj() }.getOrNull() ?: return emptyList()
        val entity = root.obj("entities")?.obj(id) ?: return emptyList()
        val claims = entity.obj("claims") ?: return emptyList()
        val p166 = claims.arr("P166").mapNotNull { it.asObj() }
        if (p166.isEmpty()) return emptyList()

        val awardQids = mutableListOf<Pair<String, Int?>>()
        for (claim in p166.take(20)) {
            val awardId = claim.obj("mainsnak")?.obj("datavalue")?.obj("value")?.str("id") ?: continue
            val pointInTime = claim.obj("qualifiers")?.arr("P585")
                ?.firstOrNull()?.asObj()
                ?.obj("datavalue")?.obj("value")?.str("time")
            val year = pointInTime?.let {
                Regex("""([12]\d{3})""").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
            awardQids += awardId to year
        }
        if (awardQids.isEmpty()) return emptyList()

        val idsParam = awardQids.map { it.first }.distinct().joinToString("|")
        val labelsBody = MetadataHttpClient.getJson(
            "https://www.wikidata.org/w/api.php?action=wbgetentities&ids=${encodeParam(idsParam)}&props=labels&languages=en&format=json",
        ) ?: return emptyList()
        val labelsRoot = runCatching { json.parseToJsonElement(labelsBody).asObj() }.getOrNull()
        val entities = labelsRoot?.obj("entities")

        val resolved = awardQids.mapNotNull { (awardId, year) ->
            val label = entities?.obj(awardId)?.obj("labels")?.obj("en")?.str("value") ?: return@mapNotNull null
            WikidataAward(name = label, year = year)
        }.distinctBy { it.name.lowercase(Locale.ROOT) to it.year }

        awardCache[id] = resolved
        return resolved
    }

    internal fun parseSections(extract: String): Map<String, String> {
        if (extract.isBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        var currentHeading = "Introduction"
        val currentText = StringBuilder()

        fun flush() {
            val body = currentText.toString().trim()
            if (body.isNotBlank()) {
                result[currentHeading] = body
            }
            currentText.clear()
        }

        val headingRegex = Regex("^={2,4}\\s*(.+?)\\s*={2,4}$")
        for (line in extract.lineSequence()) {
            val match = headingRegex.matchEntire(line.trim())
            if (match != null) {
                flush()
                currentHeading = match.groupValues[1].trim()
            } else {
                currentText.appendLine(line)
            }
        }
        flush()
        return result
    }

    private fun JsonElement.asObj(): JsonObject? = this as? JsonObject
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}

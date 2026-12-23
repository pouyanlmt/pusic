package com.music.bitchord.data.metadata

import com.music.bitchord.data.Http
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shared HTTP client and polite rate-limiter for open music databases
 * (MusicBrainz, Cover Art Archive, Wikipedia, Wikidata).
 */
internal object MetadataHttpClient {
    const val USER_AGENT = "Pusic/1.0 (https://pusic.app)"
    private const val MB_SPACING_MS = 1_050L

    private val client = HttpClient(OkHttp) {
        engine { preconfigured = Http.client }
        install(HttpTimeout) {
            requestTimeoutMillis = 15_000
            connectTimeoutMillis = 10_000
        }
    }

    private val mbMutex = Mutex()
    private var lastMbCallAt = 0L

    suspend fun getJson(url: String, isMusicBrainz: Boolean = false): String? = withContext(Dispatchers.IO) {
        try {
            if (isMusicBrainz) {
                mbMutex.withLock {
                    val elapsed = System.currentTimeMillis() - lastMbCallAt
                    if (elapsed in 0 until MB_SPACING_MS) {
                        delay(MB_SPACING_MS - elapsed)
                    }
                    lastMbCallAt = System.currentTimeMillis()
                }
            }
            val response = client.get(url) {
                header("User-Agent", USER_AGENT)
                header("Accept", "application/json")
            }
            if (response.status.value in 200..299) {
                response.bodyAsText()
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

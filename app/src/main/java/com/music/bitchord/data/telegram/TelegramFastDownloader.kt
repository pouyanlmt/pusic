package com.music.bitchord.data.telegram

import com.music.bitchord.data.Http
import com.music.bitchord.data.innertube.PlayerClient
import com.music.bitchord.data.innertube.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * High-speed parallel range downloader tailored for Telegram audio delivery.
 *
 * Unlike [com.music.bitchord.download.Downloader.fetch], which pulls one 512KB–1MB
 * googlevideo range at a time sequentially (paying a full RTT + TCP slow-start per chunk),
 * this slices the track into client-safe disjoint ranges and pulls 4–6 of them concurrently
 * directly into a pre-allocated file via positional [java.nio.channels.FileChannel.write].
 *
 * On high-latency or VPN/restricted networks this cuts download time dramatically while
 * preserving exact [PlayerClient] headers and range ceilings so googlevideo stays happy.
 */
internal object TelegramFastDownloader {

    private const val MIN_PARALLEL_BYTES = 768L * 1024L
    private const val MAX_CHUNK_BYTES = 1024L * 1024L
    private const val BUFFER_BYTES = 128 * 1024
    private const val DIRECT_BUFFER_BYTES = 256 * 1024
    private const val PROGRESS_EMIT_INTERVAL_MS = 100L
    private const val MAX_CHUNK_RETRIES = 2
    private val REFUSAL_CODES = setOf(403, 404, 410)

    private data class ByteRange(val start: Long, val endInclusive: Long) {
        val length: Long get() = endInclusive - start + 1L
    }

    sealed interface Result {
        data class Success(val bytesWritten: Long) : Result
        data class Refused(val httpCode: Int) : Result
        data class Failed(val cause: Throwable?) : Result
    }

    /**
     * Fetches a googlevideo (or range-capable) audio [url] into [outFile] using up to
     * [parallelism] concurrent range requests. Falls back cleanly to a single GET if
     * the server does not advertise a content length or ignores `Range` with HTTP 200.
     */
    suspend fun fetchParallel(
        url: String,
        outFile: File,
        headers: Map<String, String> = StreamResolver.mediaHeadersFor(url),
        parallelism: Int = 6,
        onProgress: (written: Long, total: Long) -> Unit = { _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val isGoogleVideo = url.toHttpUrlOrNull()?.host?.endsWith("googlevideo.com") == true
        if (!isGoogleVideo) {
            return@withContext fetchDirectFast(url, headers, outFile, onProgress)
        }

        val total = resolveContentLength(url, headers)
        if (total == null || total <= 0L) {
            return@withContext fetchDirectFast(url, headers, outFile, onProgress)
        }

        val safeChunkSize = minOf(MAX_CHUNK_BYTES, PlayerClient.rangeBytesFor(url)).coerceAtLeast(256L * 1024L)
        if (total < MIN_PARALLEL_BYTES || parallelism <= 1) {
            return@withContext fetchSequentialRanges(url, headers, total, safeChunkSize, outFile, onProgress)
        }

        val ranges = buildList {
            var pos = 0L
            while (pos < total) {
                val end = minOf(pos + safeChunkSize - 1L, total - 1L)
                add(ByteRange(pos, end))
                pos = end + 1L
            }
        }

        val workerCount = minOf(parallelism, ranges.size)
        val nextIndex = AtomicInteger(0)
        val bytesWritten = AtomicLong(0L)
        val lastEmitMs = AtomicLong(0L)
        val serverIgnoredRange = AtomicBoolean(false)
        val refusedCode = AtomicInteger(0)
        val firstFailure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)

        fun emitProgress(force: Boolean = false) {
            val done = bytesWritten.get().coerceAtMost(total)
            val now = System.currentTimeMillis()
            val prev = lastEmitMs.get()
            if (force || done >= total || now - prev >= PROGRESS_EMIT_INTERVAL_MS) {
                if (force || lastEmitMs.compareAndSet(prev, now)) {
                    onProgress(done, total)
                }
            }
        }

        outFile.parentFile?.mkdirs()
        runCatching {
            RandomAccessFile(outFile, "rw").use { raf ->
                raf.setLength(total)
                val channel = raf.channel

                coroutineScope {
                    val jobs = List(workerCount) {
                        launch(Dispatchers.IO) {
                            val buffer = ByteArray(BUFFER_BYTES)
                            while (true) {
                                coroutineContext.ensureActive()
                                if (refusedCode.get() != 0 || firstFailure.get() != null || serverIgnoredRange.get()) {
                                    break
                                }
                                val idx = nextIndex.getAndIncrement()
                                if (idx >= ranges.size) break
                                val range = ranges[idx]

                                var chunkDone = 0L
                                var attempt = 0
                                while (chunkDone < range.length) {
                                    coroutineContext.ensureActive()
                                    if (refusedCode.get() != 0 || firstFailure.get() != null || serverIgnoredRange.get()) {
                                        return@launch
                                    }

                                    val reqStart = range.start + chunkDone
                                    val request = Request.Builder()
                                        .url(url)
                                        .header("Range", "bytes=$reqStart-${range.endInclusive}")
                                        .apply { headers.forEach { (k, v) -> header(k, v) } }
                                        .build()

                                    try {
                                        Http.client.newCall(request).execute().use { response ->
                                            if (response.code in REFUSAL_CODES) {
                                                refusedCode.compareAndSet(0, response.code)
                                                return@launch
                                            }
                                            if (response.code == 200 && range.start == 0L && range.endInclusive < total - 1L) {
                                                serverIgnoredRange.set(true)
                                                return@launch
                                            }
                                            if (response.code !in 200..299) {
                                                throw IOException("HTTP ${response.code} for range $reqStart-${range.endInclusive}")
                                            }
                                            val body = response.body ?: throw IOException("Empty response body")
                                            val stream = body.byteStream()
                                            var readThisAttempt = 0L
                                            while (chunkDone < range.length) {
                                                coroutineContext.ensureActive()
                                                if (refusedCode.get() != 0 || firstFailure.get() != null || serverIgnoredRange.get()) {
                                                    return@launch
                                                }
                                                val wanted = minOf(buffer.size.toLong(), range.length - chunkDone).toInt()
                                                val read = stream.read(buffer, 0, wanted)
                                                if (read == -1) break
                                                val byteBuf = ByteBuffer.wrap(buffer, 0, read)
                                                var writePos = range.start + chunkDone
                                                while (byteBuf.hasRemaining()) {
                                                    writePos += channel.write(byteBuf, writePos)
                                                }
                                                chunkDone += read
                                                readThisAttempt += read
                                                bytesWritten.addAndGet(read.toLong())
                                                emitProgress()
                                            }
                                            if (readThisAttempt == 0L) {
                                                throw IOException("Stalled range at $reqStart")
                                            }
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        attempt++
                                        if (attempt >= MAX_CHUNK_RETRIES) {
                                            firstFailure.compareAndSet(null, e)
                                            return@launch
                                        }
                                    }
                                }
                            }
                        }
                    }
                    jobs.forEach { it.join() }
                }
            }
        }.onFailure { err ->
            if (err is CancellationException) {
                runCatching { outFile.delete() }
                throw err
            }
            runCatching { outFile.delete() }
            return@withContext Result.Failed(err)
        }

        if (serverIgnoredRange.get()) {
            runCatching { outFile.delete() }
            return@withContext fetchDirectFast(url, headers, outFile, onProgress)
        }
        val refused = refusedCode.get()
        if (refused != 0) {
            runCatching { outFile.delete() }
            return@withContext Result.Refused(refused)
        }
        val failure = firstFailure.get()
        if (failure != null || bytesWritten.get() < total || !outFile.exists() || outFile.length() != total) {
            runCatching { outFile.delete() }
            return@withContext Result.Failed(failure ?: IOException("Incomplete download: ${bytesWritten.get()}/$total"))
        }

        emitProgress(force = true)
        Result.Success(total)
    }

    private suspend fun fetchSequentialRanges(
        url: String,
        headers: Map<String, String>,
        total: Long,
        chunkSize: Long,
        outFile: File,
        onProgress: (written: Long, total: Long) -> Unit,
    ): Result {
        var pos = 0L
        var lastEmit = 0L
        val buffer = ByteArray(BUFFER_BYTES)
        return try {
            outFile.outputStream().buffered(DIRECT_BUFFER_BYTES).use { sink ->
                while (pos < total) {
                    coroutineContext.ensureActive()
                    val end = minOf(pos + chunkSize - 1L, total - 1L)
                    val request = Request.Builder()
                        .url(url)
                        .header("Range", "bytes=$pos-$end")
                        .apply { headers.forEach { (k, v) -> header(k, v) } }
                        .build()
                    Http.client.newCall(request).execute().use { response ->
                        if (response.code in REFUSAL_CODES) {
                            runCatching { outFile.delete() }
                            return Result.Refused(response.code)
                        }
                        if (response.code !in 200..299) {
                            throw IOException("HTTP ${response.code}")
                        }
                        val stream = response.body?.byteStream() ?: throw IOException("Empty response")
                        var got = 0L
                        val target = end - pos + 1L
                        while (got < target) {
                            coroutineContext.ensureActive()
                            val wanted = minOf(buffer.size.toLong(), target - got).toInt()
                            val read = stream.read(buffer, 0, wanted)
                            if (read == -1) break
                            sink.write(buffer, 0, read)
                            got += read
                            pos += read
                            val now = System.currentTimeMillis()
                            if (pos >= total || now - lastEmit >= PROGRESS_EMIT_INTERVAL_MS) {
                                lastEmit = now
                                onProgress(pos, total)
                            }
                        }
                        if (got == 0L) throw IOException("Download stalled at $pos")
                    }
                }
                sink.flush()
            }
            Result.Success(pos)
        } catch (e: CancellationException) {
            runCatching { outFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            Result.Failed(e)
        }
    }

    suspend fun fetchDirectFast(
        url: String,
        headers: Map<String, String>,
        outFile: File,
        onProgress: (written: Long, total: Long) -> Unit = { _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        try {
            Http.client.newCall(request).execute().use { response ->
                if (response.code in REFUSAL_CODES) {
                    return@withContext Result.Refused(response.code)
                }
                if (response.code !in 200..299) {
                    return@withContext Result.Failed(IOException("HTTP ${response.code}"))
                }
                val body = response.body ?: return@withContext Result.Failed(IOException("Empty response"))
                val total = response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                val buffer = ByteArray(DIRECT_BUFFER_BYTES)
                var written = 0L
                var lastEmit = 0L
                outFile.parentFile?.mkdirs()
                outFile.outputStream().buffered(DIRECT_BUFFER_BYTES).use { sink ->
                    val source = body.byteStream()
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = source.read(buffer)
                        if (read == -1) break
                        sink.write(buffer, 0, read)
                        written += read
                        if (total != null) {
                            val now = System.currentTimeMillis()
                            if (written >= total || now - lastEmit >= PROGRESS_EMIT_INTERVAL_MS) {
                                lastEmit = now
                                onProgress(written, total)
                            }
                        }
                    }
                    sink.flush()
                }
                if (total != null && written < total) {
                    runCatching { outFile.delete() }
                    return@withContext Result.Failed(IOException("Truncated download: $written/$total"))
                }
                if (written <= 0L) {
                    runCatching { outFile.delete() }
                    return@withContext Result.Failed(IOException("Empty download"))
                }
                Result.Success(written)
            }
        } catch (e: CancellationException) {
            runCatching { outFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            Result.Failed(e)
        }
    }

    private fun resolveContentLength(url: String, headers: Map<String, String>): Long? {
        url.toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull()
            ?.takeIf { it > 0L }
            ?.let { return it }

        return runCatching {
            val probe = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-0")
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .build()
            Http.client.newCall(probe).execute().use { resp ->
                if (resp.code == 206) {
                    resp.header("Content-Range")?.substringAfter('/', "")?.toLongOrNull()?.takeIf { it > 0L }
                } else if (resp.code in 200..299) {
                    resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}

package com.music.bitchord.data.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File

private const val RECORDER_TAG = "VoiceClipRecorder"

/**
 * Captures short mono AAC/MPEG-4 clips for lyric/melody song matching.
 * Caller must already hold [android.Manifest.permission.RECORD_AUDIO].
 */
class VoiceClipRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    val isRecording: Boolean
        get() = recorder != null

    val elapsedMs: Long
        get() = if (recorder != null) (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L) else 0L

    fun start(): Result<Unit> {
        cancel()
        val file = File(context.cacheDir, "song_finder_${System.currentTimeMillis()}.m4a")
        val instance = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context.applicationContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
        } catch (e: Exception) {
            return Result.failure(e)
        }

        return try {
            instance.setAudioSource(MediaRecorder.AudioSource.MIC)
            instance.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            instance.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            instance.setAudioChannels(1)
            instance.setAudioSamplingRate(44_100)
            instance.setAudioEncodingBitRate(64_000)
            instance.setMaxDuration(MAX_RECORD_DURATION_MS)
            instance.setOutputFile(file.absolutePath)
            instance.prepare()
            instance.start()
            recorder = instance
            outputFile = file
            startedAtMs = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(RECORDER_TAG, "Failed to start MediaRecorder", e)
            runCatching { instance.reset() }
            runCatching { instance.release() }
            runCatching { file.delete() }
            recorder = null
            outputFile = null
            Result.failure(e)
        }
    }

    /** Normalized microphone level in `0f..1f` for waveform/ring feedback. */
    fun normalizedAmplitude(): Float {
        val r = recorder ?: return 0f
        return try {
            (r.maxAmplitude / 22_000f).coerceIn(0f, 1f)
        } catch (_: Exception) {
            0f
        }
    }

    /**
     * Stops recording and returns the encoded `audio/mp4` bytes along with elapsed duration.
     * Deletes the temporary cache file immediately after reading.
     */
    fun stopAndRead(): Pair<ByteArray, Long>? {
        val r = recorder ?: return null
        val file = outputFile
        val elapsed = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
        recorder = null
        outputFile = null

        try {
            r.stop()
        } catch (e: RuntimeException) {
            Log.w(RECORDER_TAG, "MediaRecorder stop failed (clip may be too short)", e)
        } finally {
            runCatching { r.reset() }
            runCatching { r.release() }
        }

        if (file == null || !file.exists()) return null
        return try {
            val bytes = file.readBytes()
            bytes to elapsed
        } catch (e: Exception) {
            Log.e(RECORDER_TAG, "Failed to read recorded clip", e)
            null
        } finally {
            runCatching { file.delete() }
        }
    }

    fun cancel() {
        val r = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (r != null) {
            runCatching { r.stop() }
            runCatching { r.reset() }
            runCatching { r.release() }
        }
        if (file != null && file.exists()) {
            runCatching { file.delete() }
        }
    }

    companion object {
        const val MAX_RECORD_DURATION_MS = 15_000
        const val MIN_RECORD_DURATION_MS = 900L
        const val AUDIO_MIME_TYPE = "audio/mp4"
    }
}

package com.music.bitchord.playback

import androidx.media3.common.PlaybackException
import com.music.bitchord.data.innertube.StreamResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicLong

/**
 * A user-facing playback problem: either an auto-skip notice for a track that
 * could not be played, or a persistent failure when playback stopped and needs
 * the listener to tap Retry.
 */
data class PlaybackIssue(
    val id: Long,
    val videoId: String?,
    val trackTitle: String?,
    val message: String,
    val isSkipNotice: Boolean,
    val canRetry: Boolean,
)

/**
 * Process-wide channel from [PlaybackService] to the player banners, plus
 * plain-English formatting for Media3 [PlaybackException]s.
 */
object PlaybackIssues {
    private const val MAX_CAUSE_DEPTH = 8
    private val nextId = AtomicLong(1L)

    private val _current = MutableStateFlow<PlaybackIssue?>(null)
    val current: StateFlow<PlaybackIssue?> = _current.asStateFlow()

    fun reportSkip(videoId: String?, trackTitle: String?, reason: String) {
        _current.value = PlaybackIssue(
            id = nextId.getAndIncrement(),
            videoId = videoId,
            trackTitle = trackTitle?.takeIf { it.isNotBlank() },
            message = reason,
            isSkipNotice = true,
            canRetry = false,
        )
    }

    fun reportFailure(videoId: String?, trackTitle: String?, message: String, canRetry: Boolean = true) {
        _current.value = PlaybackIssue(
            id = nextId.getAndIncrement(),
            videoId = videoId,
            trackTitle = trackTitle?.takeIf { it.isNotBlank() },
            message = message,
            isSkipNotice = false,
            canRetry = canRetry,
        )
    }

    fun dismiss(id: Long) {
        if (_current.value?.id == id) {
            _current.value = null
        }
    }

    fun clear() {
        _current.value = null
    }

    /** Clears a sticky failure once playback resumes successfully, leaving brief skip notices to auto-dismiss. */
    fun clearFailureOnly() {
        val active = _current.value ?: return
        if (!active.isSkipNotice) {
            _current.value = null
        }
    }

    /** Turns a Media3 [PlaybackException] into a clear, user-readable message. */
    fun friendlyMessage(error: PlaybackException): String {
        unwrapPermanentReason(error)?.let { return it }
        unwrapNetworkMessage(error)?.let { return it }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                "Can't connect right now. Check your internet and try again."
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Connection timed out while loading this track."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "YouTube refused this stream. Tap Retry to try another server."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "This file is no longer available on your device."
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                "Couldn't read this file due to missing permission."
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
                "Couldn't load this track right now. Tap Retry to try again."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            -> "This audio format couldn't be opened. Tap Retry to switch streams."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> "Your device couldn't decode this stream."
            PlaybackException.ERROR_CODE_TIMEOUT ->
                "Loading took too long. Tap Retry to try again."
            PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
            PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
            -> "This track is protected and can't be played here."
            else -> "Couldn't play this track. Tap Retry to try again."
        }
    }

    private fun unwrapPermanentReason(error: Throwable?): String? {
        var cause = error
        var depth = 0
        while (cause != null && depth++ < MAX_CAUSE_DEPTH) {
            if (cause is StreamResolver.PermanentlyUnplayableException) {
                return cause.message?.takeIf { it.isNotBlank() } ?: "This track cannot be played."
            }
            cause = cause.cause?.takeIf { it !== cause }
        }
        return null
    }

    private fun unwrapNetworkMessage(error: Throwable?): String? {
        var cause = error
        var depth = 0
        while (cause != null && depth++ < MAX_CAUSE_DEPTH) {
            when (cause) {
                is UnknownHostException ->
                    return "You appear to be offline. Check your connection and try again."
                is SocketTimeoutException ->
                    return "Connection timed out while loading this track."
            }
            cause = cause.cause?.takeIf { it !== cause }
        }
        return null
    }
}

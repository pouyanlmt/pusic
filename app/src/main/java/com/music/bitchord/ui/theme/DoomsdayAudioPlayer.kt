package com.music.bitchord.ui.theme

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.annotation.RawRes
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.AppThemeColor

/**
 * Plays the bundled Doomsday audio clips:
 * - [play]: plays the Doomsday theme audio whenever the user selects the Doomsday
 *   theme or opens the app while it is active (never plays when turned off).
 * - [playDoctorDoom]: plays Doctor Doom's voice clip when the user selects or taps
 *   the Doctor Doom mask.
 */
object DoomsdayAudioPlayer {
    private enum class AudioKind {
        DOOMSDAY_THEME,
        DOCTOR_DOOM_MASK,
        IRON_MAN_MASK,
    }

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activePlayer: MediaPlayer? = null
    private var activeKind: AudioKind? = null

    @Volatile
    private var hasPlayedSessionIntro = false

    fun playSessionIntroIfNeeded(context: Context) {
        if (AppSettings.themeColor.value != AppThemeColor.DOOMSDAY) {
            stopThemeIntro()
            return
        }
        if (hasPlayedSessionIntro) return
        hasPlayedSessionIntro = true
        play(context)
    }

    fun resetSessionIntro() {
        hasPlayedSessionIntro = false
    }

    fun play(context: Context) {
        if (AppSettings.themeColor.value != AppThemeColor.DOOMSDAY) {
            stopThemeIntro()
            return
        }
        hasPlayedSessionIntro = true
        playRaw(
            context = context,
            resId = R.raw.doomsday_intro,
            kind = AudioKind.DOOMSDAY_THEME,
            requireDoomsdayTheme = true,
        )
    }

    fun playDoctorDoom(context: Context) {
        playRaw(
            context = context,
            resId = R.raw.doctor_doom_voice,
            kind = AudioKind.DOCTOR_DOOM_MASK,
            requireDoomsdayTheme = false,
        )
    }

    fun playIronMan(context: Context) {
        playRaw(
            context = context,
            resId = R.raw.iron_man_voice,
            kind = AudioKind.IRON_MAN_MASK,
            requireDoomsdayTheme = false,
        )
    }

    fun stopThemeIntro() {
        synchronized(lock) {
            if (activeKind == AudioKind.DOOMSDAY_THEME) {
                releaseActiveLocked()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            releaseActiveLocked()
        }
    }

    private fun playRaw(
        context: Context,
        @RawRes resId: Int,
        kind: AudioKind,
        requireDoomsdayTheme: Boolean,
    ) {
        val appContext = context.applicationContext
        val startPlayback = {
            if (!requireDoomsdayTheme || AppSettings.themeColor.value == AppThemeColor.DOOMSDAY) {
                synchronized(lock) {
                    releaseActiveLocked()
                    val player = runCatching {
                        val afd = appContext.resources.openRawResourceFd(resId)
                        MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build()
                            )
                            afd.use { descriptor ->
                                setDataSource(
                                    descriptor.fileDescriptor,
                                    descriptor.startOffset,
                                    descriptor.length,
                                )
                            }
                            setOnCompletionListener { completed ->
                                releasePlayerInstance(completed)
                            }
                            setOnErrorListener { errored, _, _ ->
                                releasePlayerInstance(errored)
                                true
                            }
                            prepare()
                            start()
                        }
                    }.getOrNull()
                    if (player != null) {
                        if (!requireDoomsdayTheme || AppSettings.themeColor.value == AppThemeColor.DOOMSDAY) {
                            activePlayer = player
                            activeKind = kind
                        } else {
                            runCatching {
                                if (player.isPlaying) player.stop()
                                player.release()
                            }
                        }
                    }
                }
            } else {
                stopThemeIntro()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            startPlayback()
        } else {
            mainHandler.post { startPlayback() }
        }
    }

    private fun releasePlayerInstance(target: MediaPlayer) {
        synchronized(lock) {
            if (activePlayer === target) {
                activePlayer = null
                activeKind = null
            }
        }
        runCatching {
            if (target.isPlaying) target.stop()
        }
        runCatching { target.release() }
    }

    private fun releaseActiveLocked() {
        val current = activePlayer ?: return
        activePlayer = null
        activeKind = null
        runCatching {
            if (current.isPlaying) current.stop()
        }
        runCatching { current.release() }
    }
}

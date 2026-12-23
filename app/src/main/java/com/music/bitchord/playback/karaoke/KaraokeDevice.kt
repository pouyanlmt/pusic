package com.music.bitchord.playback.karaoke

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import com.music.bitchord.BuildConfig
import com.music.bitchord.playback.smart.AutomixModels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Checks whether this phone can run the optional AI neural stem separator ([StemSeparator]).
 *
 * Basic Instant Karaoke (real-time stereo Mid/Side + 2-band crossover DSP in
 * `KaraokeProcessor`) works on **every** Android device with 0 MB download and 0 ms wait,
 * so [unsupported] always stays `false` and the mic button is never locked out.
 * [aiMayRun] and [aiVerdict] decide only whether to download and run the heavier ONNX
 * neural stem model on top of Instant Karaoke.
 */
object KaraokeDevice {
    enum class Verdict { Unknown, Capable, TooSlow }

    private val _verdict = MutableStateFlow(Verdict.Unknown)
    val verdict: StateFlow<Verdict> = _verdict.asStateFlow()

    /**
     * Kept `false` so Instant Karaoke is always usable on every phone.
     * Check [aiMayRun] / [aiUnsupported] for optional AI stem separation capability.
     */
    private val _unsupported = MutableStateFlow(false)
    val unsupported: StateFlow<Boolean> = _unsupported.asStateFlow()

    /** Whether optional AI neural stem separation is unavailable on this hardware. */
    private val _aiUnsupported = MutableStateFlow(false)
    val aiUnsupported: StateFlow<Boolean> = _aiUnsupported.asStateFlow()

    /** Whether this phone may download/run the heavy AI neural stem separator. */
    @Volatile var mayRun = true
        private set

    /** True only when the device has enough memory, cores, and 64-bit ABI for AI stems. */
    @Volatile var aiMayRun = false
        private set

    private var prefs: SharedPreferences? = null

    fun install(context: Context) {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { manager?.getMemoryInfo(it) }
        aiMayRun = manager != null &&
            !manager.isLowRamDevice &&
            memory.totalMem >= MIN_MEMORY_BYTES &&
            Runtime.getRuntime().availableProcessors() >= MIN_CORES &&
            Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        mayRun = true
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        // Timed again when the app or the model changes: either may run faster.
        val timedHere = stored.getInt(KEY_VERSION, -1) == BuildConfig.VERSION_CODE &&
            stored.getString(KEY_MODEL, null) == AutomixModels.STEMS.fileName
        _verdict.value = if (timedHere) {
            Verdict.entries.getOrNull(stored.getInt(KEY_VERDICT, 0)) ?: Verdict.Unknown
        } else {
            Verdict.Unknown
        }
        _aiUnsupported.value = !aiMayRun || _verdict.value == Verdict.TooSlow
        _unsupported.value = false
        Log.i(
            TAG,
            "memory ${memory.totalMem / 1_000_000} MB, ${Runtime.getRuntime().availableProcessors()} cores: " +
                "instant=true, aiMayRun=$aiMayRun, verdict=${_verdict.value}",
        )
    }

    /**
     * The first full window's timing for optional AI stems: [audioSeconds] of song prepared
     * in [millis]. A slower phone simply keeps using Instant DSP Karaoke seamlessly.
     */
    fun record(audioSeconds: Double, millis: Long): Verdict {
        if (_verdict.value != Verdict.Unknown) return _verdict.value
        val speed = audioSeconds * 1000.0 / millis.coerceAtLeast(1)
        val verdict = if (speed >= MIN_SPEED) Verdict.Capable else Verdict.TooSlow
        Log.i(TAG, "AI stems separated ${"%.1f".format(audioSeconds)} s in $millis ms (${"%.2f".format(speed)}x): $verdict")
        _verdict.value = verdict
        _aiUnsupported.value = verdict == Verdict.TooSlow
        _unsupported.value = false
        prefs?.edit()
            ?.putInt(KEY_VERDICT, verdict.ordinal)
            ?.putInt(KEY_VERSION, BuildConfig.VERSION_CODE)
            ?.putString(KEY_MODEL, AutomixModels.STEMS.fileName)
            ?.apply()
        return verdict
    }

    private const val TAG = "KaraokeDevice"
    private const val PREFS = "karaoke_device"
    private const val KEY_VERDICT = "verdict"
    private const val KEY_VERSION = "version"
    private const val KEY_MODEL = "model"

    /** An 8 GB phone reports a little under 8e9 bytes, what the system keeps for itself taken off. */
    private const val MIN_MEMORY_BYTES = 7_000_000_000L
    private const val MIN_CORES = 8

    /** How much faster than playback AI stems have to run on the first cool window. */
    private const val MIN_SPEED = 1.6
}

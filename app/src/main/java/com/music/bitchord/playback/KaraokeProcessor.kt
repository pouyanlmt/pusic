package com.music.bitchord.playback

import androidx.media3.common.C
import com.music.bitchord.playback.audio.AudioBlock
import com.music.bitchord.playback.karaoke.StemCut
import com.music.bitchord.playback.karaoke.StemSeparator

/** One track's stems; see [com.music.bitchord.playback.karaoke.KaraokeMasks]. */
fun interface KaraokeMaskSource {
    /**
     * Fills [into] with each stem's share of every bin ([StemSeparator.STEMS] runs of
     * [StemSeparator.BINS]) for [channel] of the frame centred on [trackSample] of a
     * [sampleRate] stream, or returns false while that part isn't ready.
     */
    fun sharesAt(trackSample: Long, sampleRate: Int, channel: Int, into: FloatArray): Boolean
}

/**
 * Karaoke's stage of the [com.music.bitchord.playback.audio.DspChain]: drums, bass, other
 * and vocals each set to their own level.
 *
 * Runs entirely inside [StemCut]'s single 4096-point Hann STFT pass:
 * - Immediately removes center-panned vocals on every stereo device using
 *   [com.music.bitchord.playback.karaoke.InstantKaraokeAnalyzer] (inter-channel phase
 *   coherence + amplitude balance + transient protection + mono safety).
 * - Automatically upgrades to AI neural stem masks from [KaraokeMaskSource] on the exact
 *   same STFT grid as soon as they are ready, with zero latency jump or double-cutting.
 */
class KaraokeProcessor {
    @Volatile var enabled = false

    /** The sliders, in [StemSeparator]'s stem order: 1 as recorded, 0 removed as far as possible. */
    @Volatile var levels: FloatArray = FloatArray(StemSeparator.STEMS) { 1f }

    /** Track time of the next block, in µs, or [C.TIME_UNSET] when the sink can't say. */
    var blockTrackUs = C.TIME_UNSET

    @Volatile private var current: KaraokeMaskSource? = null
    @Volatile private var upcoming: KaraokeMaskSource? = null
    @Volatile private var pastBoundary = false

    private var sampleRate = 0
    private var channels = 0
    private var cut: StemCut? = null
    private var fed = 0L
    private var trackOffset = 0L
    private var scratch = FloatArray(0)

    /** Whether the last block went through Karaoke processing (false on mono or bypassed outputs). */
    @Volatile var running = false
        private set

    /** True while AI neural stem masks are actively driving the cut; false when using stereo STFT DSP. */
    @Volatile var usingAiMasks = false
        private set

    /** How far behind the input the output runs; 0 while not cutting. */
    val latencyUs: Long
        get() = if (cut != null && sampleRate > 0) StemCut.LATENCY * 1_000_000L / sampleRate else 0L

    /** The playing track's masks and the next one's. Called on every track change. */
    fun setSources(current: KaraokeMaskSource?, upcoming: KaraokeMaskSource?) {
        this.current = current
        this.upcoming = upcoming
        pastBoundary = false
    }

    fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate
        channels = channelCount
        cut = null
    }

    fun process(block: AudioBlock) {
        val frames = block.frameCount
        if (!enabled || channels != 2 || sampleRate <= 0 || frames == 0) {
            cut = null
            running = false
            usingAiMasks = false
            return
        }
        running = true
        val active = cut ?: StemCut().also {
            cut = it
            fed = 0
        }
        levels.copyInto(active.levels)
        // Rounded: block times are whole µs, and truncating would jitter the mapping by a sample.
        if (blockTrackUs != C.TIME_UNSET) {
            trackOffset = (blockTrackUs * sampleRate + 500_000L) / 1_000_000L - fed
        }
        if (scratch.size < frames * 2) scratch = FloatArray(frames * 2)
        block.samples.copyInto(scratch, 0, 0, frames * 2)
        val source = if (pastBoundary) upcoming else current
        val offset = trackOffset
        active.process(scratch, frames, block.samples, instantSampleRate = sampleRate) { centre, channel, into ->
            val sample = centre + offset
            source != null && sample >= 0 && source.sharesAt(sample, sampleRate, channel, into)
        }
        fed += frames
        usingAiMasks = source != null && active.usedMasks
    }

    /** A new track has begun gaplessly on this sink. */
    fun onStreamBoundary() {
        pastBoundary = true
    }

    /** A seek or a skip: the audio starts again, and the service's current track is the one playing. */
    fun flush() {
        cut?.reset()
        fed = 0
        pastBoundary = false
    }

    fun reset() {
        cut = null
        running = false
        usingAiMasks = false
        sampleRate = 0
        channels = 0
    }
}

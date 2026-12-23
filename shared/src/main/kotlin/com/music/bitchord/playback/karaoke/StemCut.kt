package com.music.bitchord.playback.karaoke

import com.music.bitchord.playback.karaoke.StemSeparator.Companion.BINS
import com.music.bitchord.playback.karaoke.StemSeparator.Companion.STEMS
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * Karaoke's mixer: sets drums, bass, other and vocals to their own levels in a stream of
 * interleaved PCM, frame by frame.
 *
 * Uses AI neural stem shares from [StemSeparator] whenever available for a frame; otherwise
 * seamlessly runs [InstantKaraokeAnalyzer] directly inside the very same 4096-point Hann
 * STFT loop (zero extra latency, true complex stereo Mid/Side phase-coherence vocal removal
 * with transient protection and mono safety).
 *
 * Output is the input [LATENCY] samples later. Wherever the last four frames were all left
 * untouched (every level at 1) the output is that delayed input itself rather than its
 * resynthesis, so Karaoke at 100% is the original audio bit for bit.
 */
class StemCut(private val channels: Int = 2) {
    /** The sliders, in [StemSeparator]'s stem order: 1 as recorded, 0 gone. */
    val levels = FloatArray(STEMS) { 1f }

    /** The levels actually in use, gliding toward [levels] a frame at a time. */
    val applied = FloatArray(STEMS) { 1f }

    /** True when the most recent hop used AI stem masks rather than instant stereo STFT DSP. */
    var usedMasks = false
        private set

    private var position = 0L
    private var filled = 0
    private var cutFrames = 0
    private var aiBlend = 0f
    private var instantSampleRate = 0

    private val history = Array(channels) { FloatArray(FFT) }
    private val sum = Array(channels) { FloatArray(FFT) }
    private val ready = Array(channels) { FloatArray(HOP) }
    private val re = Array(channels) { FloatArray(FFT) }
    private val im = Array(channels) { FloatArray(FFT) }
    private val channelShares = Array(channels) { FloatArray(STEMS * BINS) }
    private val instantAnalyzer = InstantKaraokeAnalyzer()

    /** Forgets everything; the next sample in is track sample [startSample] (after a seek). */
    fun reset(startSample: Long = 0) {
        position = startSample
        filled = 0
        cutFrames = 0
        aiBlend = 0f
        usedMasks = false
        levels.copyInto(applied)
        for (c in 0 until channels) {
            history[c].fill(0f)
            sum[c].fill(0f)
            ready[c].fill(0f)
        }
        instantAnalyzer.reset()
    }

    /**
     * Processes [frames] interleaved frames from [input] into [output]. [sharesAt] fills one
     * channel's shares, [STEMS] runs of [BINS] each in 0..1, for the frame centred on a track
     * sample, or returns false when it has none for it yet.
     *
     * When [instantSampleRate] > 0 and [channels] == 2, frames without AI masks are processed
     * immediately by [InstantKaraokeAnalyzer] inside the same STFT pass.
     */
    fun process(
        input: FloatArray,
        frames: Int,
        output: FloatArray,
        instantSampleRate: Int = 0,
        sharesAt: (centreSample: Long, channel: Int, into: FloatArray) -> Boolean,
    ) {
        if (instantSampleRate > 0 && this.instantSampleRate != instantSampleRate) {
            this.instantSampleRate = instantSampleRate
            instantAnalyzer.configure(instantSampleRate)
        }
        for (i in 0 until frames) {
            for (c in 0 until channels) {
                history[c][FFT - HOP + filled] = input[i * channels + c]
                output[i * channels + c] = ready[c][filled]
            }
            if (++filled == HOP) {
                filled = 0
                position += HOP
                frame(sharesAt)
            }
        }
    }

    private fun frame(sharesAt: (Long, Int, FloatArray) -> Boolean) {
        var untouched = true
        for (s in 0 until STEMS) {
            val step = levels[s] - applied[s]
            applied[s] = if (abs(step) < SETTLED) levels[s] else applied[s] + step * GLIDE
            if (applied[s] != 1f) untouched = false
        }
        val centre = position - FFT / 2
        val useInstantFallback = channels == 2 && instantSampleRate > 0

        if (untouched) {
            aiBlend += AI_BLEND_STEP * (0f - aiBlend)
            usedMasks = false
            for (c in 0 until channels) {
                val x = history[c]
                val acc = sum[c]
                for (t in 0 until FFT) acc[t] += x[t] * WINDOW[t] * WINDOW[t] / OVERLAP
            }
            advanceBuffers()
            return
        }

        // Check whether AI neural stem masks are ready for every channel on this frame.
        var allAiReady = true
        for (c in 0 until channels) {
            if (!sharesAt(centre, c, channelShares[c])) {
                allAiReady = false
                break
            }
        }

        var cut = false
        if (allAiReady) {
            cut = true
            usedMasks = true
            aiBlend = (aiBlend + AI_BLEND_STEP).coerceAtMost(1f)
            for (c in 0 until channels) {
                forwardFft(c)
                applyAiMask(c, channelShares[c], blendWeight = 1f)
                inverseFftAndAccumulate(c)
            }
        } else if (useInstantFallback) {
            cut = true
            usedMasks = false
            aiBlend = (aiBlend - AI_BLEND_STEP).coerceAtLeast(0f)
            forwardFft(0)
            forwardFft(1)
            instantAnalyzer.processStereoSpectrum(
                reL = re[0],
                imL = im[0],
                reR = re[1],
                imR = im[1],
                appliedLevels = applied,
                dspStrength = 1f,
            )
            inverseFftAndAccumulate(0)
            inverseFftAndAccumulate(1)
        } else {
            usedMasks = false
            aiBlend = (aiBlend - AI_BLEND_STEP).coerceAtLeast(0f)
            for (c in 0 until channels) {
                val x = history[c]
                val acc = sum[c]
                for (t in 0 until FFT) acc[t] += x[t] * WINDOW[t] * WINDOW[t] / OVERLAP
            }
        }

        if (cut) cutFrames = FFT / HOP
        advanceBuffers()
    }

    private fun forwardFft(c: Int) {
        val x = history[c]
        val r = re[c]
        val i = im[c]
        for (t in 0 until FFT) {
            r[t] = x[t] * WINDOW[t]
            i[t] = 0f
        }
        KaraokeFft.transform(r, i, inverse = false)
    }

    private fun applyAiMask(c: Int, shares: FloatArray, blendWeight: Float) {
        val r = re[c]
        val i = im[c]
        for (k in 0 until BINS) {
            var kept = 0f
            var total = 0f
            for (s in 0 until STEMS) {
                val share = shares[s * BINS + k]
                kept += applied[s] * share
                total += share
            }
            val rawKeep = if (total > 0f) kept / total else 1f
            val keep = 1f + (rawKeep - 1f) * blendWeight
            r[k] *= keep
            i[k] *= keep
        }
    }

    private fun inverseFftAndAccumulate(c: Int) {
        val r = re[c]
        val i = im[c]
        val acc = sum[c]
        for (k in 1 until FFT / 2) {
            r[FFT - k] = r[k]
            i[FFT - k] = -i[k]
        }
        KaraokeFft.transform(r, i, inverse = true)
        for (t in 0 until FFT) acc[t] += r[t] * WINDOW[t] / OVERLAP
    }

    private fun advanceBuffers() {
        for (c in 0 until channels) {
            // The block leaving now is covered by this frame and the three before it.
            (if (cutFrames > 0) sum[c] else history[c]).copyInto(ready[c], 0, 0, HOP)
            sum[c].copyInto(sum[c], 0, HOP, FFT)
            sum[c].fill(0f, FFT - HOP, FFT)
            history[c].copyInto(history[c], 0, HOP, FFT)
        }
        if (cutFrames > 0) cutFrames--
    }

    companion object {
        const val FFT = StemSeparator.FFT
        const val HOP = StemSeparator.HOP

        /** Samples between a sample going in and the same sample coming out. */
        const val LATENCY = FFT

        private const val OVERLAP = 1.5f
        private const val GLIDE = 0.5f
        private const val SETTLED = 0.01f
        private const val AI_BLEND_STEP = 0.25f

        private val WINDOW = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / FFT)).toFloat() }
    }
}

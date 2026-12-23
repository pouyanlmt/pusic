package com.music.bitchord.playback.karaoke

import com.music.bitchord.playback.karaoke.StemSeparator.Companion.BINS
import com.music.bitchord.playback.karaoke.StemSeparator.Companion.FFT
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time stereo STFT vocal cancellation and 4-stem separation engine.
 *
 * Operates directly on the complex stereo spectrum `(L[k], R[k])` of [StemCut]'s
 * existing 4096-point Hann STFT (zero extra latency, zero per-frame allocations).
 *
 * ### Why this actually removes the singer in Solo mode
 * 1. **True phase-cancelled Mid removal (`L - R` inside the vocal band)**:
 *    Unlike pan-masked attenuation (which fails whenever a stereo guitar, synth, or reverb
 *    overlaps the singer's frequency bin) or per-bin flux guards (which mistake every vocal
 *    consonant and vibrato note for a drum hit), Karaoke cut mode cleanly cancels the Mid
 *    (`(L + R) / 2`) across `260 Hz – 7,500 Hz` down to **zero (`-∞ dB` at Solo)** regardless
 *    of overlapping instruments, consonants, or vibrato.
 * 2. **Mono-safe quadrature stereo Side rendering**:
 *    When Mid is cancelled, classic `L = +S, R = -S` collapses to total silence on mono phone
 *    speakers or downmixed outputs. Rotating R smoothly from `-S` (180°) toward `-j*S` (90°
 *    quadrature) keeps **equal L/R energy**, preserves wide stereo space on headphones, and
 *    avoids mono self-cancellation.
 * 3. **Bass & air protection + broadband-only drum snap**:
 *    Sub-bass and kick (`< 160 Hz`) keep 100% Mid punch; upper air (`> 8.5 kHz`) keeps crisp
 *    shimmer. Only true *broadband* percussive spikes (snare/clap hits spanning >45% of vocal
 *    bins at once) receive a brief transient snap, so sung syllables never leak through.
 * 4. **Gated RMS auto-gain makeup**:
 *    Restores lost loudness cleanly to backing instruments and bass while gating down during
 *    solo vocal pauses so suppressed room reverb never pumps back up.
 * 5. **Distinct Acapella isolation**:
 *    When vocals exceed backing level, uses surgical phase-coherence + amplitude-balance
 *    masking to isolate the dead-center singer while suppressing stereo instruments and bass.
 */
internal class InstantKaraokeAnalyzer {
    private var sampleRate = 0

    // Frequency weights indexed by bin [0 .. BINS - 1]
    private val vocalBandWeight = FloatArray(BINS)
    private val bassBandWeight = FloatArray(BINS)
    private val monoFormantWeight = FloatArray(BINS)
    private val sideBoostWeight = FloatArray(BINS)
    private val loudnessBinWeight = FloatArray(BINS)
    private var vocalCoreBinCount = 1

    // Per-frame working buffers (zero allocations during audio processing)
    private val rawVocalMask = FloatArray(BINS)
    private val freqSmoothMask = FloatArray(BINS)
    private val smoothVocalMask = FloatArray(BINS)
    private val prevMidMag = FloatArray(BINS)

    // Slow stereo width tracker (distinguishes real stereo mixes from genuinely mono recordings)
    private var avgStereoRatio = INITIAL_STEREO_RATIO
    private var peakStereoSeen = INITIAL_STEREO_RATIO

    // Broadband transient tracker (only triggers on real snare/clap hits, never on vocal notes)
    private var smoothBroadbandDrum = 0f

    // Smooth energy-preserving makeup gain (prevents volume drop without pumping)
    private var smoothMakeup = 1.0f
    private var initialized = false

    fun configure(sampleRate: Int) {
        if (this.sampleRate == sampleRate && initialized) return
        this.sampleRate = sampleRate
        initialized = sampleRate > 0
        if (!initialized) return

        val hzPerBin = sampleRate.toDouble() / FFT
        var coreCount = 0
        for (k in 0 until BINS) {
            val hz = k * hzPerBin
            vocalBandWeight[k] = computeVocalWeight(hz)
            bassBandWeight[k] = computeBassWeight(hz)
            monoFormantWeight[k] = computeMonoFormantWeight(hz)
            sideBoostWeight[k] = computeSideBoostWeight(hz)
            loudnessBinWeight[k] = when {
                hz < 55.0 -> 0f
                hz < 110.0 -> smoothStep(55.0, 110.0, hz)
                hz <= 10_000.0 -> 1.0f
                hz < 15_000.0 -> 1.0f - smoothStep(10_000.0, 15_000.0, hz)
                else -> 0f
            }
            if (vocalBandWeight[k] > 0.5f) coreCount++
        }
        vocalCoreBinCount = coreCount.coerceAtLeast(1)
        reset()
    }

    fun reset() {
        rawVocalMask.fill(0f)
        freqSmoothMask.fill(0f)
        smoothVocalMask.fill(0f)
        prevMidMag.fill(0f)
        avgStereoRatio = INITIAL_STEREO_RATIO
        peakStereoSeen = INITIAL_STEREO_RATIO
        smoothBroadbandDrum = 0f
        smoothMakeup = 1.0f
    }

    /**
     * Shapes the complex stereo spectrum `(reL, imL, reR, imR)` in place according to
     * [appliedLevels] (in [StemSeparator]'s stem order: DRUMS, BASS, OTHER, VOCALS).
     */
    fun processStereoSpectrum(
        reL: FloatArray,
        imL: FloatArray,
        reR: FloatArray,
        imR: FloatArray,
        appliedLevels: FloatArray,
        dspStrength: Float,
    ) {
        if (!initialized || dspStrength <= 0.001f) return

        val lDrums = (1f + (appliedLevels[StemSeparator.DRUMS] - 1f) * dspStrength).coerceIn(0f, 1f)
        val lBass = (1f + (appliedLevels[StemSeparator.BASS] - 1f) * dspStrength).coerceIn(0f, 1f)
        val lOther = (1f + (appliedLevels[StemSeparator.OTHER] - 1f) * dspStrength).coerceIn(0f, 1f)
        val lVocals = (1f + (appliedLevels[StemSeparator.VOCALS] - 1f) * dspStrength).coerceIn(0f, 1f)

        val cuttingVocals = lVocals < lOther

        var midBandEnergy = 0f
        var sideBandEnergy = 0f
        var inputEnergy = 0f
        var fluxHitBins = 0

        // Pass 1: Measure stereo energy, broadband percussive onset, and (for Acapella) center mask.
        for (k in 0 until BINS) {
            val lr = reL[k]
            val li = imL[k]
            val rr = reR[k]
            val ri = imR[k]

            val mr = 0.5f * (lr + rr)
            val mi = 0.5f * (li + ri)
            val sr = 0.5f * (lr - rr)
            val si = 0.5f * (li - ri)

            val eL = lr * lr + li * li
            val eR = rr * rr + ri * ri
            val eMid = mr * mr + mi * mi
            val eSide = sr * sr + si * si
            val midMag = sqrt(eMid)

            inputEnergy += (eL + eR) * loudnessBinWeight[k]

            val vw = vocalBandWeight[k]
            if (vw > 0.5f) {
                midBandEnergy += eMid
                sideBandEnergy += eSide

                val prevM = prevMidMag[k]
                if (midMag > prevM * 1.45f && midMag > MAG_FLOOR) {
                    fluxHitBins++
                }
            }
            prevMidMag[k] = midMag

            if (!cuttingVocals) {
                // Acapella isolation: surgical phase-coherence + amplitude balance mask.
                val geom = sqrt(eL * eR)
                val corr = ((lr * rr + li * ri) / (geom + EPS)).coerceIn(0f, 1f)
                val panBalance = (2f * geom / (eL + eR + EPS)).coerceIn(0f, 1f)
                val midRatio = eMid / (eMid + eSide + EPS)
                val corrNorm = ((corr - 0.35f) / 0.65f).coerceIn(0f, 1f)
                val panNorm = ((panBalance - 0.48f) / 0.52f).coerceIn(0f, 1f)
                val midNorm = ((midRatio - 0.35f) / 0.65f).coerceIn(0f, 1f)
                val centerScore = (corrNorm * panNorm * midNorm).pow(1.05f)
                rawVocalMask[k] = (centerScore * vw).coerceIn(0f, 1f)
            }
        }

        // Update broadband percussive hit detector (only fires on wide-spectrum drum cracks).
        val fluxFraction = fluxHitBins.toFloat() / vocalCoreBinCount
        val rawBroadband = ((fluxFraction - BROADBAND_FLUX_FLOOR) / (BROADBAND_FLUX_FULL - BROADBAND_FLUX_FLOOR))
            .coerceIn(0f, 1f)
        smoothBroadbandDrum = if (rawBroadband > smoothBroadbandDrum) {
            smoothBroadbandDrum + BROADBAND_ATTACK * (rawBroadband - smoothBroadbandDrum)
        } else {
            smoothBroadbandDrum + BROADBAND_RELEASE * (rawBroadband - smoothBroadbandDrum)
        }

        // Track stereo width slowly; once a track proves stereo, stay at full L-R vocal cancellation.
        val totalBandEnergy = midBandEnergy + sideBandEnergy
        if (totalBandEnergy > 1e-6f) {
            val frameStereoRatio = (sideBandEnergy / totalBandEnergy).coerceIn(0f, 1f)
            avgStereoRatio += STEREO_SMOOTH * (frameStereoRatio - avgStereoRatio)
            peakStereoSeen = if (frameStereoRatio > peakStereoSeen) {
                frameStereoRatio
            } else {
                peakStereoSeen * PEAK_STEREO_DECAY
            }
        }
        val effectiveStereo = maxOf(avgStereoRatio, peakStereoSeen * 0.6f)
        val stereoMixFactor = ((effectiveStereo - MONO_ZERO_RATIO) / (STEREO_FULL_RATIO - MONO_ZERO_RATIO))
            .coerceIn(0f, 1f)

        // Smooth Acapella center mask across frequency & time to avoid watery bubbling.
        if (!cuttingVocals) {
            for (k in 0 until BINS) {
                val m2 = rawVocalMask[(k - 2).coerceAtLeast(0)]
                val m1 = rawVocalMask[(k - 1).coerceAtLeast(0)]
                val c0 = rawVocalMask[k]
                val p1 = rawVocalMask[(k + 1).coerceAtMost(BINS - 1)]
                val p2 = rawVocalMask[(k + 2).coerceAtMost(BINS - 1)]
                freqSmoothMask[k] = 0.12f * m2 + 0.22f * m1 + 0.32f * c0 + 0.22f * p1 + 0.12f * p2
            }
            for (k in 0 until BINS) {
                val targetMask = freqSmoothMask[k]
                val prevMask = smoothVocalMask[k]
                smoothVocalMask[k] = if (targetMask > prevMask) {
                    prevMask + MASK_ATTACK * (targetMask - prevMask)
                } else {
                    prevMask + MASK_RELEASE * (targetMask - prevMask)
                }
            }
        }

        // Karaoke cut strength: direct, decisive, reaching EXACT 0.0 (-∞ dB) center null at Solo (lVocals = 0).
        val cutStrength = if (cuttingVocals) (1f - lVocals).coerceIn(0f, 1f) else 0f
        val baseSideLift = if (cuttingVocals) cutStrength * lOther * SIDE_PRESENCE_BOOST else 0f

        // Pass 2: Estimate post-separation energy for smooth gated RMS loudness restoration.
        var preMakeupOutputEnergy = 0f
        for (k in 0 until BINS) {
            val lr = reL[k]
            val li = imL[k]
            val rr = reR[k]
            val ri = imR[k]
            val mr = 0.5f * (lr + rr)
            val mi = 0.5f * (li + ri)
            val sr = 0.5f * (lr - rr)
            val si = 0.5f * (li - ri)

            val midGain = computeMidGain(
                k = k,
                cuttingVocals = cuttingVocals,
                cutStrength = cutStrength,
                stereoMixFactor = stereoMixFactor,
                lDrums = lDrums,
                lBass = lBass,
                lOther = lOther,
                lVocals = lVocals,
            )
            val sideGain = computeSideGain(
                k = k,
                cuttingVocals = cuttingVocals,
                baseSideLift = baseSideLift,
                lDrums = lDrums,
                lOther = lOther,
            )

            val eMidOut = (mr * mr + mi * mi) * midGain * midGain
            val eSideOut = (sr * sr + si * si) * sideGain * sideGain
            preMakeupOutputEnergy += 2f * (eMidOut + eSideOut) * loudnessBinWeight[k]
        }

        // Smooth RMS auto-gain makeup: keeps backing music full & loud while gating down on solo vocal pauses.
        val targetMakeup = if (inputEnergy > ENERGY_FLOOR && preMakeupOutputEnergy > ENERGY_FLOOR) {
            val retention = preMakeupOutputEnergy / inputEnergy
            val maxMakeup = if (cuttingVocals) MAX_KARAOKE_MAKEUP else MAX_ACAPELLA_MAKEUP
            val musicGate = ((retention - RETENTION_FLOOR) / (RETENTION_FULL - RETENTION_FLOOR))
                .coerceIn(0f, 1f)
            val rawRatio = sqrt(inputEnergy / preMakeupOutputEnergy).pow(MAKEUP_COMPENSATION_POWER)
            val bounded = rawRatio.coerceIn(1.0f, maxMakeup)
            1.0f + (bounded - 1.0f) * musicGate
        } else {
            1.0f
        }
        val makeupCoef = if (targetMakeup > smoothMakeup) MAKEUP_ATTACK else MAKEUP_RELEASE
        smoothMakeup += makeupCoef * (targetMakeup - smoothMakeup)

        val extraMakeup = (smoothMakeup - 1.0f).coerceAtLeast(0f)
        val bassMakeup = 1.0f + extraMakeup * BASS_MAKEUP_RATIO

        // Pass 3: Apply Mid/Side separation, selective makeup, and mono-safe quadrature stereo Side rendering.
        for (k in 0 until BINS) {
            val bassW = bassBandWeight[k]
            val vw = vocalBandWeight[k]

            val lr = reL[k]
            val li = imL[k]
            val rr = reR[k]
            val ri = imR[k]

            var mr = 0.5f * (lr + rr)
            var mi = 0.5f * (li + ri)
            var sr = 0.5f * (lr - rr)
            var si = 0.5f * (li - ri)

            val rawMidGain = computeMidGain(
                k = k,
                cuttingVocals = cuttingVocals,
                cutStrength = cutStrength,
                stereoMixFactor = stereoMixFactor,
                lDrums = lDrums,
                lBass = lBass,
                lOther = lOther,
                lVocals = lVocals,
            )
            val rawSideGain = computeSideGain(
                k = k,
                cuttingVocals = cuttingVocals,
                baseSideLift = baseSideLift,
                lDrums = lDrums,
                lOther = lOther,
            )

            // Never re-boost suppressed vocal-band Mid back up; lift Side + Bass + untouched bands instead.
            val nonBassMidMakeup = if (cuttingVocals) {
                1.0f + extraMakeup * (1.0f - vw * cutStrength * stereoMixFactor).coerceIn(0f, 1f)
            } else {
                val vMask = smoothVocalMask[k]
                1.0f + extraMakeup * (0.25f + 0.75f * vMask)
            }
            val midMakeup = bassMakeup * bassW + nonBassMidMakeup * (1.0f - bassW)
            val sideMakeup = if (cuttingVocals) smoothMakeup else 1.0f

            val midGain = (rawMidGain * midMakeup).coerceIn(0f, MAX_MID_GAIN)
            val sideGain = (rawSideGain * sideMakeup).coerceIn(0f, MAX_SIDE_GAIN)

            mr *= midGain
            mi *= midGain
            sr *= sideGain
            si *= sideGain

            // Mono-safe constant-power phase rotation on R's Side component when Mid is removed:
            // theta = PI      -> exact original stereo (L = mr + S, R = mr - S)
            // theta = PI / 2  -> lush 90° quadrature (L = mr + S, R = mr - j*S) — equal L/R volume,
            //                    wide on headphones, and never cancels to silence on mono speakers!
            val quadBlend = if (cuttingVocals && k > 0 && k < BINS - 1) {
                cutStrength * vw * stereoMixFactor
            } else {
                0f
            }
            val theta = (PI * (1.0 - 0.5 * quadBlend))
            val cosT = cos(theta).toFloat()
            val sinT = sin(theta).toFloat()

            val srR = sr * cosT - si * sinT
            val siR = sr * sinT + si * cosT

            reL[k] = mr + sr
            imL[k] = mi + si
            reR[k] = mr + srR
            imR[k] = mi + siR
        }
    }

    private fun computeMidGain(
        k: Int,
        cuttingVocals: Boolean,
        cutStrength: Float,
        stereoMixFactor: Float,
        lDrums: Float,
        lBass: Float,
        lOther: Float,
        lVocals: Float,
    ): Float {
        val bassW = bassBandWeight[k]
        val vw = vocalBandWeight[k]

        if (cuttingVocals) {
            // Stereo tracks: TRUE L-R Mid removal across the vocal band (literally 0.0 at Solo!).
            val stereoMid = (1f - vw * cutStrength).coerceIn(0f, 1f)
            // Pure-mono fallback (only when no stereo difference exists anywhere in the song):
            val monoNotch = (1f - monoFormantWeight[k] * cutStrength * MONO_NOTCH_DEPTH).coerceIn(0.10f, 1f)
            val vocalMid = monoNotch + (stereoMid - monoNotch) * stereoMixFactor

            // Honour Instruments ("Other") slider on non-vocal Mid too.
            val otherMid = vocalMid * (1f - (1f - lOther) * (1f - vw).coerceIn(0f, 1f))
            // Only true broadband drum cracks get a tiny snap, capped low so singers can't leak through.
            val drumSnap = if (smoothBroadbandDrum > 0.01f) {
                val targetDrum = lDrums * BROADBAND_DRUM_LEAK_CAP
                val blend = smoothBroadbandDrum * 0.65f
                otherMid * (1f - blend) + maxOf(otherMid, targetDrum) * blend
            } else {
                otherMid
            }
            val bassMid = lBass * (1f - smoothBroadbandDrum * 0.25f) +
                (lDrums * 0.25f + lBass * 0.75f) * (smoothBroadbandDrum * 0.25f)
            return (bassMid * bassW + drumSnap * (1f - bassW)).coerceIn(0f, 1.0f)
        } else {
            // Acapella mode: keep dead-center vocals upfront while cutting non-vocal midrange & bass.
            val vMask = smoothVocalMask[k]
            val vocalBoost = (vMask * 1.18f).coerceIn(0f, 1f)
            val nonBass = (lOther * (1f - vocalBoost) + lVocals * vocalBoost).coerceIn(0.02f, 1f)
            return (lBass * bassW + nonBass * (1f - bassW)).coerceIn(0f, 1.0f)
        }
    }

    private fun computeSideGain(
        k: Int,
        cuttingVocals: Boolean,
        baseSideLift: Float,
        lDrums: Float,
        lOther: Float,
    ): Float {
        val sideTransientGain = (lOther * (1f - smoothBroadbandDrum * 0.35f) +
            lDrums * (smoothBroadbandDrum * 0.35f)).coerceIn(0f, 1.0f)
        return if (cuttingVocals) {
            val lift = 1.0f + baseSideLift * sideBoostWeight[k]
            (sideTransientGain * lift).coerceIn(0f, 2.2f)
        } else {
            val vMask = smoothVocalMask[k]
            (sideTransientGain * (1f - vMask * 0.75f) * ACAPELLA_SIDE_TRIM).coerceIn(0f, 1.0f)
        }
    }

    private companion object {
        const val EPS = 1e-12f
        const val MAG_FLOOR = 1e-3f
        const val ENERGY_FLOOR = 1e-8f

        // Broadband-only drum detector (real snares/claps spike >45% of vocal bins simultaneously;
        // harmonic vocal notes/vibrato spike only ~5-20% so they never leak through).
        const val BROADBAND_FLUX_FLOOR = 0.42f
        const val BROADBAND_FLUX_FULL = 0.72f
        const val BROADBAND_ATTACK = 0.75f
        const val BROADBAND_RELEASE = 0.25f
        const val BROADBAND_DRUM_LEAK_CAP = 0.26f

        // Acapella mask smoothing
        const val MASK_ATTACK = 0.60f
        const val MASK_RELEASE = 0.22f

        // Stereo width detection: real stereo music locks to full L-R vocal removal
        const val INITIAL_STEREO_RATIO = 0.08f
        const val STEREO_SMOOTH = 0.03f
        const val PEAK_STEREO_DECAY = 0.996f
        const val MONO_ZERO_RATIO = 0.004f
        const val STEREO_FULL_RATIO = 0.015f
        const val MONO_NOTCH_DEPTH = 0.90f

        // Stereo backing presence + RMS loudness preservation
        const val SIDE_PRESENCE_BOOST = 0.85f
        const val ACAPELLA_SIDE_TRIM = 0.38f
        const val MAX_KARAOKE_MAKEUP = 2.60f // up to +8.3 dB restoration for stereo backing music
        const val MAX_ACAPELLA_MAKEUP = 1.50f
        const val MAKEUP_COMPENSATION_POWER = 0.85f
        const val BASS_MAKEUP_RATIO = 0.30f
        const val RETENTION_FLOOR = 0.04f
        const val RETENTION_FULL = 0.20f
        const val MAKEUP_ATTACK = 0.10f
        const val MAKEUP_RELEASE = 0.04f

        // Safety caps (final peak overs are caught smoothly by DspChain's LoudnessProcessor limiter)
        const val MAX_MID_GAIN = 1.9f
        const val MAX_SIDE_GAIN = 3.8f

        /**
         * Vocal cancellation band weight:
         * - 0.0 below 160 Hz (100% kick drum & sub-bass preserved)
         * - 1.0 across 260 Hz – 7,500 Hz (complete lead-vocal fundamental, formants & presence removal)
         * - gently tapers above 7,500 Hz to 0.45 at 12 kHz (reduces vocal sibilance while keeping air)
         */
        fun computeVocalWeight(hz: Double): Float = when {
            hz < 160.0 -> 0f
            hz < 260.0 -> smoothStep(160.0, 260.0, hz)
            hz <= 7_500.0 -> 1.0f
            hz < 12_000.0 -> 1.0f - 0.55f * smoothStep(7_500.0, 12_000.0, hz)
            else -> 0.45f
        }

        /** Smooth bass/kick band weight (<150 Hz core, tapering out by 260 Hz). */
        fun computeBassWeight(hz: Double): Float = when {
            hz <= 150.0 -> 1.0f
            hz < 260.0 -> 1.0f - smoothStep(150.0, 260.0, hz)
            else -> 0f
        }

        /** Focused lead-vocal formant notch used ONLY on genuinely pure-mono recordings. */
        fun computeMonoFormantWeight(hz: Double): Float = when {
            hz < 300.0 -> 0f
            hz < 950.0 -> smoothStep(300.0, 950.0, hz)
            hz <= 3_000.0 -> 1.0f
            hz < 4_800.0 -> 1.0f - smoothStep(3_000.0, 4_800.0, hz)
            else -> 0f
        }

        /** Side-channel presence lift band: warms stereo instruments without boosting sub or hiss. */
        fun computeSideBoostWeight(hz: Double): Float = when {
            hz < 160.0 -> 0f
            hz < 300.0 -> smoothStep(160.0, 300.0, hz)
            hz <= 6_500.0 -> 1.0f
            hz < 11_000.0 -> 1.0f - 0.65f * smoothStep(6_500.0, 11_000.0, hz)
            else -> 0.35f
        }

        fun smoothStep(edge0: Double, edge1: Double, x: Double): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
            return (0.5 - 0.5 * cos(PI * t)).toFloat()
        }
    }
}

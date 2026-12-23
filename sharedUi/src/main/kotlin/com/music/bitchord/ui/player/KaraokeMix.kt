package com.music.bitchord.ui.player

import kotlin.math.abs

/** The four parts Karaoke splits a song into, each with its own slider. */
enum class KaraokeStem { Vocals, Drums, Bass, Other }

/** One-tap vocal/instrument mixes inside the Karaoke control popup. */
enum class KaraokePreset(val mix: KaraokeMix, val testTag: String) {
    Solo(KaraokeMix(vocals = 0f, drums = 1f, bass = 1f, other = 1f), "karaoke_preset_solo"),
    Guide(KaraokeMix(vocals = 0.3f, drums = 1f, bass = 1f, other = 1f), "karaoke_preset_guide"),
    Acapella(KaraokeMix(vocals = 1f, drums = 0.1f, bass = 0.1f, other = 0.1f), "karaoke_preset_acapella"),
}

/** Karaoke's four levels, 1 as recorded and 0 gone; kept across launches. */
data class KaraokeMix(
    val vocals: Float = 0f,
    val drums: Float = 1f,
    val bass: Float = 1f,
    val other: Float = 1f,
) {
    operator fun get(stem: KaraokeStem): Float = when (stem) {
        KaraokeStem.Vocals -> vocals
        KaraokeStem.Drums -> drums
        KaraokeStem.Bass -> bass
        KaraokeStem.Other -> other
    }

    fun with(stem: KaraokeStem, level: Float): KaraokeMix = when (stem) {
        KaraokeStem.Vocals -> copy(vocals = level)
        KaraokeStem.Drums -> copy(drums = level)
        KaraokeStem.Bass -> copy(bass = level)
        KaraokeStem.Other -> copy(other = level)
    }

    fun matches(other: KaraokeMix, tolerance: Float = 0.04f): Boolean =
        abs(vocals - other.vocals) <= tolerance &&
            abs(drums - other.drums) <= tolerance &&
            abs(bass - other.bass) <= tolerance &&
            abs(this.other - other.other) <= tolerance
}

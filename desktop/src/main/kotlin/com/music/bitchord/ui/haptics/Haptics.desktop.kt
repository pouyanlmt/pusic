package com.music.bitchord.ui.haptics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

class Haptics {
    fun play(haptic: Haptic) = Unit
    fun playPlayback(haptic: Haptic) = Unit
}

@Composable
fun rememberHaptics(): Haptics = remember { Haptics() }

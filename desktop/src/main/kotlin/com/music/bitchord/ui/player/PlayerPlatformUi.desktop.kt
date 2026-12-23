package com.music.bitchord.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import java.util.Locale

internal fun uptimeMillis(): Long = System.nanoTime() / 1_000_000L

internal val renderEffectBlurSupported: Boolean = true

internal val supportsLyricStripMarquee: Boolean = true

@Composable
internal fun KeepScreenOn(enabled: Boolean) = Unit

@Composable
internal fun appLanguageTag(): String = Locale.getDefault().toLanguageTag()

@Composable
fun PlayerBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

internal val drawerFollowsListScroll: Boolean = false

internal fun DrawScope.clipShiftedDown(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    dy: Float,
    block: DrawScope.() -> Unit,
) {
    clipRect(left = left, top = top, right = right, bottom = bottom) {
        translate(top = dy) { block() }
    }
}

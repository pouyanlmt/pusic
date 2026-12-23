package com.music.bitchord.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.bg_dune_part_3
import org.jetbrains.compose.resources.painterResource
import kotlin.math.PI
import kotlin.math.sin

private val SpiceGold = Color(0xFFF2B544)
private val SpiceAmber = Color(0xFFC86D24)
private val FremenCyan = Color(0xFF47C5FF)

private data class SpiceMote(
    val xSeed: Float,
    val ySeed: Float,
    val speed: Float,
    val radiusDp: Float,
    val phase: Float,
    val isBlueIbad: Boolean,
)

/**
 * Full-screen atmospheric *Dune: Part Three* (Arrakis) background featuring
 * high-resolution golden desert sunset photography, gentle cinematic pan/drift,
 * solar corona pulse, and drifting spice-gold motes.
 */
@Composable
fun DuneThemeBackground(
    enabled: Boolean,
    animate: Boolean,
    isPlaying: Boolean,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = enabled,
        enter = fadeIn(tween(420)),
        exit = fadeOut(tween(260)),
        modifier = modifier,
    ) {
        val drift: Float
        val pulse: Float
        if (animate) {
            val transition = rememberInfiniteTransition(label = "duneBackdropMotion")
            val animDrift by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 18000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "duneSpiceDrift",
            )
            val animPulse by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = if (isPlaying) 3000 else 4800, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "duneSunPulse",
            )
            drift = animDrift
            pulse = animPulse
        } else {
            drift = 0.25f
            pulse = 0.5f
        }

        val playBoost by animateFloatAsState(
            targetValue = if (isPlaying) 1f else 0f,
            animationSpec = tween(durationMillis = 480),
            label = "dunePlayBoost",
        )

        val motes = remember {
            List(28) { i ->
                val f = i * 0.6180339f
                SpiceMote(
                    xSeed = (f % 1f),
                    ySeed = ((i * 0.3712f) % 1f),
                    speed = 0.45f + (i % 5) * 0.14f,
                    radiusDp = 1.1f + (i % 4) * 0.55f,
                    phase = (i * 1.17f),
                    isBlueIbad = i % 9 == 0,
                )
            }
        }

        val bgColor = MaterialTheme.colorScheme.background
        val photoScale = if (animate) 1.04f + 0.035f * sin(drift * 2f * PI.toFloat()) else 1.04f
        val photoPanX = if (animate) sin(drift * 2f * PI.toFloat()) * 14f else 0f
        val photoAlpha = if (darkTheme) 0.46f + 0.06f * playBoost else 0.30f + 0.04f * playBoost

        Box(modifier = Modifier.fillMaxSize()) {
            // High-resolution Erg Chebbi / Sahara golden sunset dunes
            Image(
                painter = painterResource(Res.drawable.bg_dune_part_3),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(horizontalBias = -0.32f, verticalBias = 0.15f),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = photoAlpha
                        scaleX = photoScale
                        scaleY = photoScale
                        translationX = photoPanX
                    },
            )

            // Solar horizon glow, Fremen sky wash, spice motes, and readability scrims
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val sunCenter = Offset(w * 0.34f, h * 0.28f)

                // Warm Arrakis sun corona pulsing softly with playback
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to SpiceGold.copy(alpha = (if (darkTheme) 0.20f else 0.18f) + 0.06f * pulse + 0.05f * playBoost),
                        0.38f to SpiceAmber.copy(alpha = if (darkTheme) 0.14f else 0.10f),
                        1f to Color.Transparent,
                        center = sunCenter,
                        radius = maxOf(w, h) * 0.56f,
                    ),
                    center = sunCenter,
                    radius = maxOf(w, h) * 0.56f,
                )

                // Subtle Eyes-of-Ibad cyan hint along upper dusk edge
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to FremenCyan.copy(alpha = if (darkTheme) 0.07f else 0.06f),
                        0.26f to Color.Transparent,
                        endY = h * 0.35f,
                    ),
                )

                // Drifting spice-gold wind motes across the dunes
                if (animate || playBoost > 0f) {
                    val alphaMul = (if (darkTheme) 0.42f else 0.28f) + 0.18f * playBoost
                    motes.forEach { mote ->
                        val px = ((mote.xSeed + drift * mote.speed) % 1f) * w
                        val py = ((mote.ySeed - drift * mote.speed * 0.22f + 1f) % 1f) * h +
                            sin((drift * 2f * PI + mote.phase).toFloat()) * 10f
                        val twinkle = 0.45f + 0.55f * sin((drift * 4f * PI + mote.phase).toFloat())
                        val r = mote.radiusDp * density
                        drawCircle(
                            color = (if (mote.isBlueIbad) FremenCyan else SpiceGold).copy(
                                alpha = (alphaMul * twinkle).coerceIn(0f, 0.72f),
                            ),
                            radius = r,
                            center = Offset(px, py),
                        )
                    }
                }

                // Readability scrims keeping foreground Liquid Glass & text crisp
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to bgColor.copy(alpha = if (darkTheme) 0.54f else 0.64f),
                        0.26f to bgColor.copy(alpha = if (darkTheme) 0.20f else 0.36f),
                        0.66f to bgColor.copy(alpha = if (darkTheme) 0.34f else 0.48f),
                        1f to bgColor.copy(alpha = if (darkTheme) 0.86f else 0.88f),
                        endY = h,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        0.45f to Color.Transparent,
                        1f to bgColor.copy(alpha = if (darkTheme) 0.44f else 0.34f),
                        center = Offset(w * 0.5f, h * 0.46f),
                        radius = maxOf(w, h) * 0.74f,
                    ),
                )
            }
        }
    }
}

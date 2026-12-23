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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.avengers_doomsday_logo
import com.music.bitchord.sharedui.resources.bg_doomsday_god_emperor
import com.music.bitchord.sharedui.resources.mask_doctor_doom
import com.music.bitchord.sharedui.resources.mask_god_emperor_doom
import com.music.bitchord.sharedui.resources.mask_iron_man
import org.jetbrains.compose.resources.painterResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Selectable character masks and insignias celebrating *Avengers: Doomsday*.
 */
enum class DoomsdayEmblem {
    DOCTOR_DOOM,
    GOD_EMPEROR_DOOM,
    IRON_MAN,
    CAPTAIN_AMERICA,
    THOR,
    HULK,
    SPIDER_MAN,
}

/**
 * Selectable Home screen logo representation when Avengers: Doomsday theme is active.
 */
enum class DoomsdayHomeLogoChoice {
    MASK,
    DOOMSDAY_LOGO,
    APP_LOGO,
}

/**
 * Selectable background artwork when the *Avengers: Doomsday* theme is active.
 */
enum class DoomsdayBackgroundChoice {
    CLASSIC_EMBLEM,
    GOD_EMPEROR_THRONE,
}

private val DoomEmerald = Color(0xFF2EE88A)
private val DoomEmeraldBright = Color(0xFFA7FFD2)
private val GodEmperorGold = Color(0xFFE5B44B)
private val GodEmperorSilver = Color(0xFFEAF2F8)

/**
 * Standalone frameless character mask emblem — zero border, box, or text.
 */
@Composable
fun DoomsdayMaskBadge(
    emblem: DoomsdayEmblem,
    themeActive: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) {
    // Keep themeActive in signature cleanly for call-site compatibility
    @Suppress("UNUSED_VARIABLE")
    val ignored = themeActive
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .testTag("doomsday_mask_badge")
            .then(
                if (onClick != null) {
                    Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
    ) {
        DoomsdayEmblemArt(
            emblem = emblem,
            contentDescription = contentDescription,
            modifier = Modifier.size(size),
        )
    }
}

/**
 * Interactive Play/Pause emblem used inside the MiniPlayer strictly when the
 * Avengers: Doomsday theme is active. Displays the static frameless mask with
 * clear Playing vs Paused state feedback.
 */
@Composable
fun DoomsdayPlayPauseEmblemButton(
    emblem: DoomsdayEmblem,
    isPlaying: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
    emblemSize: Dp = 32.dp,
    badgeScale: Float = 1f,
) {
    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .testTag("doomsday_mini_play_pause_button")
            .semantics { this.contentDescription = contentDescription },
    ) {
        if (isPlaying) {
            Canvas(modifier = Modifier.size(emblemSize + 8.dp)) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to primaryColor.copy(alpha = 0.24f),
                        0.72f to primaryColor.copy(alpha = 0.08f),
                        1f to Color.Transparent,
                    ),
                )
            }
        }
        DoomsdayEmblemArt(
            emblem = emblem,
            contentDescription = null,
            modifier = Modifier
                .size(emblemSize)
                .graphicsLayer {
                    alpha = if (isPlaying) 1f else 0.62f
                    scaleX = badgeScale
                    scaleY = badgeScale
                },
        )
    }
}

/**
 * Synced full-screen *Avengers: Doomsday* background watermark & emerald aura
 * rendered behind app content when the Doomsday theme is active.
 */
@Composable
fun DoomsdayThemeBackground(
    enabled: Boolean,
    animate: Boolean,
    isPlaying: Boolean,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    backgroundChoice: DoomsdayBackgroundChoice = DoomsdayBackgroundChoice.CLASSIC_EMBLEM,
) {
    AnimatedVisibility(
        visible = enabled,
        enter = fadeIn(tween(380)),
        exit = fadeOut(tween(260)),
        modifier = modifier,
    ) {
        val pulse: Float
        val sweep: Float
        if (animate) {
            val transition = rememberInfiniteTransition(label = "doomsdayBackdropMotion")
            val animPulse by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = if (isPlaying) 2400 else 3800, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "doomsdayBackdropPulse",
            )
            val animSweep by transition.animateFloat(
                initialValue = -0.3f,
                targetValue = 1.3f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 6200, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "doomsdayBackdropSweep",
            )
            pulse = animPulse
            sweep = animSweep
        } else {
            pulse = 0.5f
            sweep = 0.4f
        }
        val playBoost by animateFloatAsState(
            targetValue = if (isPlaying) 1f else 0f,
            animationSpec = tween(durationMillis = 420),
            label = "doomsdayBackdropPlayBoost",
        )

        val bgColor = MaterialTheme.colorScheme.background
        val primaryColor = MaterialTheme.colorScheme.primary
        val containerColor = MaterialTheme.colorScheme.primaryContainer
        val baseAlpha = if (darkTheme) {
            0.24f + 0.05f * pulse + 0.04f * playBoost
        } else {
            0.18f + 0.04f * pulse + 0.03f * playBoost
        }
        val logoScale = if (animate) 1f + 0.028f * pulse + 0.015f * playBoost else 1f

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
        ) {
            if (backgroundChoice == DoomsdayBackgroundChoice.GOD_EMPEROR_THRONE) {
                val throneScale = if (animate) 1.03f + 0.03f * pulse + 0.015f * playBoost else 1.03f
                val throneAlpha = if (darkTheme) 0.42f + 0.05f * playBoost else 0.28f + 0.04f * playBoost
                Image(
                    painter = painterResource(Res.drawable.bg_doomsday_god_emperor),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = throneAlpha
                            scaleX = throneScale
                            scaleY = throneScale
                        },
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    // Imperial gold & emerald atmospheric sheen
                    drawRect(
                        brush = Brush.radialGradient(
                            0f to GodEmperorGold.copy(alpha = if (darkTheme) 0.14f + 0.05f * pulse else 0.10f),
                            0.55f to primaryColor.copy(alpha = if (darkTheme) 0.10f else 0.06f),
                            1f to Color.Transparent,
                            center = Offset(w * 0.5f, h * 0.44f),
                            radius = maxOf(w, h) * 0.62f,
                        ),
                    )
                    if (animate) {
                        val bandX = w * sweep
                        drawRect(
                            brush = Brush.linearGradient(
                                0f to Color.Transparent,
                                0.5f to GodEmperorGold.copy(alpha = if (darkTheme) 0.07f else 0.04f),
                                1f to Color.Transparent,
                                start = Offset(bandX - w * 0.3f, 0f),
                                end = Offset(bandX + w * 0.3f, h),
                            ),
                        )
                    }
                    // Strong top/bottom scrims keep UI text & glass surfaces crisp over the throne artwork
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to bgColor.copy(alpha = if (darkTheme) 0.58f else 0.68f),
                            0.28f to bgColor.copy(alpha = if (darkTheme) 0.24f else 0.42f),
                            0.68f to bgColor.copy(alpha = if (darkTheme) 0.40f else 0.52f),
                            1f to bgColor.copy(alpha = if (darkTheme) 0.86f else 0.88f),
                            endY = h,
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            0.42f to Color.Transparent,
                            1f to bgColor.copy(alpha = if (darkTheme) 0.46f else 0.38f),
                            center = Offset(w * 0.5f, h * 0.48f),
                            radius = maxOf(w, h) * 0.72f,
                        ),
                    )
                }
            } else {
                // Synced Latverian emerald energy aura & light sweep
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val center = Offset(w * 0.5f, h * 0.46f)
                    val haloRadius = maxOf(w, h) * 0.52f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to primaryColor.copy(alpha = (if (darkTheme) 0.20f else 0.14f) + 0.06f * pulse + 0.05f * playBoost),
                            0.45f to containerColor.copy(alpha = if (darkTheme) 0.25f else 0.16f),
                            1f to Color.Transparent,
                            center = center,
                            radius = haloRadius,
                        ),
                        center = center,
                        radius = haloRadius,
                    )
                    if (animate) {
                        val bandX = w * sweep
                        drawRect(
                            brush = Brush.linearGradient(
                                0f to Color.Transparent,
                                0.5f to primaryColor.copy(alpha = if (darkTheme) 0.06f else 0.04f),
                                1f to Color.Transparent,
                                start = Offset(bandX - w * 0.35f, 0f),
                                end = Offset(bandX + w * 0.35f, h),
                            ),
                        )
                    }
                }

                // Centered Doomsday emblem watermark
                Image(
                    painter = painterResource(Res.drawable.avengers_doomsday_logo),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .widthIn(max = 390.dp)
                        .aspectRatio(1f)
                        .offset(y = (-22).dp)
                        .graphicsLayer {
                            alpha = baseAlpha
                            scaleX = logoScale
                            scaleY = logoScale
                        },
                )

                // Soft vignette blending bottom & outer edges cleanly into theme background
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to bgColor.copy(alpha = 0.16f),
                            0.28f to Color.Transparent,
                            0.72f to Color.Transparent,
                            1f to bgColor.copy(alpha = 0.60f),
                            endY = h,
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            0.55f to Color.Transparent,
                            1f to bgColor.copy(alpha = 0.30f),
                            center = Offset(w * 0.5f, h * 0.46f),
                            radius = maxOf(w, h) * 0.68f,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Multi-layered 3D-shaded sculpted artwork for Doctor Doom and
 * Avengers character masks/emblems.
 */
@Composable
fun DoomsdayEmblemArt(
    emblem: DoomsdayEmblem,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }

    Box(
        modifier = modifier.then(semanticsModifier),
    ) {
        when (emblem) {
            DoomsdayEmblem.DOCTOR_DOOM -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    // Deep dark shadow strictly behind interior nose/mouth vents so background never peeks through
                    drawOval(
                        color = Color(0xFF0A0E0C),
                        topLeft = Offset(w * 0.37f, h * 0.56f),
                        size = Size(w * 0.26f, h * 0.22f),
                    )
                    // Dark eye socket cavities + static Latverian emerald eyes behind mask_doctor_doom
                    val eyeY = h * 0.441f
                    val eyeCenters = listOf(Offset(w * 0.328f, eyeY), Offset(w * 0.664f, eyeY))
                    eyeCenters.forEach { center ->
                        drawOval(
                            color = Color(0xFF080D0B),
                            topLeft = Offset(center.x - w * 0.095f, center.y - h * 0.048f),
                            size = Size(w * 0.19f, h * 0.096f),
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to DoomEmeraldBright.copy(alpha = 0.78f),
                                0.45f to DoomEmerald.copy(alpha = 0.52f),
                                1f to Color.Transparent,
                                center = center,
                                radius = w * 0.092f,
                            ),
                            center = center,
                            radius = w * 0.092f,
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.45f),
                            radius = w * 0.014f,
                            center = center,
                        )
                    }
                }
                Image(
                    painter = painterResource(Res.drawable.mask_doctor_doom),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            DoomsdayEmblem.GOD_EMPEROR_DOOM -> {
                Image(
                    painter = painterResource(Res.drawable.mask_god_emperor_doom),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            DoomsdayEmblem.IRON_MAN -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val eyeY = h * 0.506f
                    val eyeCenters = listOf(Offset(w * 0.352f, eyeY), Offset(w * 0.654f, eyeY))
                    val arcGlow = Color(0xFFFFF8DC)
                    val arcHalo = Color(0xFFFFDF7A)
                    eyeCenters.forEach { center ->
                        drawOval(
                            color = Color(0xFF1A1612),
                            topLeft = Offset(center.x - w * 0.075f, center.y - h * 0.032f),
                            size = Size(w * 0.15f, h * 0.064f),
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to Color.White,
                                0.42f to arcGlow.copy(alpha = 0.88f),
                                0.78f to arcHalo.copy(alpha = 0.68f),
                                1f to Color.Transparent,
                                center = center,
                                radius = w * 0.078f,
                            ),
                            center = center,
                            radius = w * 0.078f,
                        )
                    }
                }
                Image(
                    painter = painterResource(Res.drawable.mask_iron_man),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    when (emblem) {
                        DoomsdayEmblem.CAPTAIN_AMERICA -> drawRealisticCaptainAmericaShield()
                        DoomsdayEmblem.THOR -> drawRealisticThorCrest()
                        DoomsdayEmblem.HULK -> drawRealisticHulkCrest()
                        DoomsdayEmblem.SPIDER_MAN -> drawRealisticSpiderManMask()
                        else -> Unit
                    }
                }
            }
        }
    }
}

/**
 * Decorative Latverian armor lines, corner brackets, and subtle emerald aura
 * rendered behind the Appearance Doctor Doom showcase card.
 */
@Composable
fun DoctorDoomBackdropCanvas(
    modifier: Modifier = Modifier,
    accent: Color = DoomEmerald,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawCircle(
            brush = Brush.radialGradient(
                0f to accent.copy(alpha = 0.24f),
                0.7f to accent.copy(alpha = 0.05f),
                1f to Color.Transparent,
                center = Offset(w * 0.84f, h * 0.24f),
                radius = maxOf(w, h) * 0.65f,
            ),
        )
        val seamColor = accent.copy(alpha = 0.14f)
        drawLine(
            color = seamColor,
            start = Offset(w * 0.56f, 0f),
            end = Offset(w * 0.38f, h),
            strokeWidth = 1.2.dp.toPx(),
        )
        drawLine(
            color = seamColor.copy(alpha = 0.08f),
            start = Offset(w * 0.61f, 0f),
            end = Offset(w * 0.43f, h),
            strokeWidth = 0.8.dp.toPx(),
        )
        val inset = 10.dp.toPx()
        val arm = 16.dp.toPx()
        val strokeW = 1.5.dp.toPx()
        val bracketColor = accent.copy(alpha = 0.48f)
        drawLine(bracketColor, Offset(inset, inset), Offset(inset + arm, inset), strokeW)
        drawLine(bracketColor, Offset(inset, inset), Offset(inset, inset + arm), strokeW)
        drawLine(bracketColor, Offset(w - inset, h - inset), Offset(w - inset - arm, h - inset), strokeW)
        drawLine(bracketColor, Offset(w - inset, h - inset), Offset(w - inset, h - inset - arm), strokeW)
        val rivetRadius = 2.dp.toPx()
        drawCircle(bracketColor.copy(alpha = 0.6f), rivetRadius, Offset(inset + 5.dp.toPx(), inset + 5.dp.toPx()))
        drawCircle(bracketColor.copy(alpha = 0.6f), rivetRadius, Offset(w - inset - 5.dp.toPx(), h - inset - 5.dp.toPx()))
    }
}

private fun DrawScope.drawRealisticCaptainAmericaShield() {
    val w = size.width
    val h = size.height
    val center = Offset(w * 0.5f, h * 0.5f)
    val maxR = size.minDimension * 0.47f

    // Concentric brushed-metal Vibranium rings
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xFFEF4444),
            0.85f to Color(0xFFB91C1C),
            1f to Color(0xFF7F1D1D),
            center = center,
            radius = maxR,
        ),
        radius = maxR,
        center = center,
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xFFF8FAFC),
            0.78f to Color(0xFFCBD5E1),
            1f to Color(0xFF64748B),
            center = center,
            radius = maxR * 0.79f,
        ),
        radius = maxR * 0.79f,
        center = center,
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xFFEF4444),
            0.75f to Color(0xFFDC2626),
            1f to Color(0xFF991B1B),
            center = center,
            radius = maxR * 0.58f,
        ),
        radius = maxR * 0.58f,
        center = center,
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xFF2563EB),
            0.75f to Color(0xFF1D4ED8),
            1f to Color(0xFF1E3A8A),
            center = center,
            radius = maxR * 0.37f,
        ),
        radius = maxR * 0.37f,
        center = center,
    )

    // Anisotropic spun-metal brushed highlights
    drawCircle(
        brush = Brush.sweepGradient(
            0f to Color.White.copy(alpha = 0.22f),
            0.25f to Color.Transparent,
            0.5f to Color.White.copy(alpha = 0.20f),
            0.75f to Color.Black.copy(alpha = 0.18f),
            1f to Color.White.copy(alpha = 0.22f),
            center = center,
        ),
        radius = maxR,
        center = center,
    )

    // Beveled metallic 3D 5-point star
    val starOuter = maxR * 0.33f
    val starInner = starOuter * 0.39f
    for (i in 0 until 5) {
        val outerAngle = -PI / 2.0 + i * (2.0 * PI / 5.0)
        val innerRightAngle = outerAngle + (PI / 5.0)
        val innerLeftAngle = outerAngle - (PI / 5.0)
        val outerPt = Offset(center.x + (starOuter * cos(outerAngle)).toFloat(), center.y + (starOuter * sin(outerAngle)).toFloat())
        val innerRightPt = Offset(center.x + (starInner * cos(innerRightAngle)).toFloat(), center.y + (starInner * sin(innerRightAngle)).toFloat())
        val innerLeftPt = Offset(center.x + (starInner * cos(innerLeftAngle)).toFloat(), center.y + (starInner * sin(innerLeftAngle)).toFloat())

        // Light facet
        drawPath(
            path = Path().apply {
                moveTo(center.x, center.y)
                lineTo(outerPt.x, outerPt.y)
                lineTo(innerLeftPt.x, innerLeftPt.y)
                close()
            },
            color = Color(0xFFF8FAFC),
        )
        // Shadow facet
        drawPath(
            path = Path().apply {
                moveTo(center.x, center.y)
                lineTo(outerPt.x, outerPt.y)
                lineTo(innerRightPt.x, innerRightPt.y)
                close()
            },
            color = Color(0xFFCBD5E1),
        )
    }
    drawCircle(
        color = Color(0xFFF8FAFC).copy(alpha = 0.55f),
        radius = maxR,
        center = center,
        style = Stroke(width = w * 0.015f),
    )
}

private fun DrawScope.drawRealisticThorCrest() {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f

    // Ambient Asgardian storm glow behind Mjolnir
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0xFF38BDF8).copy(alpha = 0.16f),
            0.78f to Color.Transparent,
            center = Offset(cx, h * 0.42f),
            radius = w * 0.54f,
        ),
    )

    // Swept feathered Asgardian helm wings in brushed silver
    val leftWing = Path().apply {
        moveTo(w * 0.25f, h * 0.46f)
        cubicTo(w * 0.10f, h * 0.34f, w * 0.05f, h * 0.16f, w * 0.14f, h * 0.09f)
        cubicTo(w * 0.18f, h * 0.20f, w * 0.24f, h * 0.28f, w * 0.30f, h * 0.33f)
        close()
    }
    val rightWing = Path().apply {
        moveTo(w * 0.75f, h * 0.46f)
        cubicTo(w * 0.90f, h * 0.34f, w * 0.95f, h * 0.16f, w * 0.86f, h * 0.09f)
        cubicTo(w * 0.82f, h * 0.20f, w * 0.76f, h * 0.28f, w * 0.70f, h * 0.33f)
        close()
    }
    val wingBrush = Brush.verticalGradient(0f to Color(0xFFF1F5F9), 1f to Color(0xFF64748B))
    drawPath(leftWing, wingBrush)
    drawPath(rightWing, wingBrush)

    // Leather-wrapped ribbed handle + Uru pommel
    drawRoundRect(
        brush = Brush.horizontalGradient(0f to Color(0xFF451A03), 0.5f to Color(0xFFB45309), 1f to Color(0xFF451A03)),
        topLeft = Offset(w * 0.45f, h * 0.48f),
        size = Size(w * 0.10f, h * 0.41f),
        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
    )
    for (y in listOf(0.56f, 0.65f, 0.74f, 0.82f)) {
        drawLine(
            color = Color(0xFF290F02),
            start = Offset(w * 0.45f, h * y),
            end = Offset(w * 0.55f, h * (y + 0.02f)),
            strokeWidth = w * 0.016f,
        )
    }
    drawCircle(Color(0xFF94A3B8), w * 0.055f, Offset(cx, h * 0.90f))

    // Forged Uru hammer head with chamfered steel faces
    val hammerHead = Path().apply {
        moveTo(w * 0.24f, h * 0.20f)
        lineTo(w * 0.76f, h * 0.20f)
        lineTo(w * 0.81f, h * 0.27f)
        lineTo(w * 0.81f, h * 0.44f)
        lineTo(w * 0.76f, h * 0.50f)
        lineTo(w * 0.24f, h * 0.50f)
        lineTo(w * 0.19f, h * 0.44f)
        lineTo(w * 0.19f, h * 0.27f)
        close()
    }
    drawPath(
        path = hammerHead,
        brush = Brush.horizontalGradient(
            0f to Color(0xFF475569),
            0.28f to Color(0xFFCBD5E1),
            0.52f to Color(0xFFF8FAFC),
            0.78f to Color(0xFF94A3B8),
            1f to Color(0xFF334155),
        ),
    )
    drawPath(
        path = hammerHead,
        color = Color(0xFF7DD3FC).copy(alpha = 0.60f),
        style = Stroke(width = w * 0.018f, join = StrokeJoin.Round),
    )

    // Static lightning bolt across Mjolnir
    val bolt = Path().apply {
        moveTo(w * 0.59f, h * 0.06f)
        lineTo(w * 0.39f, h * 0.36f)
        lineTo(w * 0.51f, h * 0.36f)
        lineTo(w * 0.41f, h * 0.68f)
        lineTo(w * 0.63f, h * 0.31f)
        lineTo(w * 0.50f, h * 0.31f)
        close()
    }
    drawPath(bolt, color = Color(0xFF38BDF8).copy(alpha = 0.64f), style = Stroke(width = w * 0.036f, join = StrokeJoin.Round))
    drawPath(bolt, color = Color(0xFFF0F9FF).copy(alpha = 0.92f))
}

private fun DrawScope.drawRealisticHulkCrest() {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f

    // Anatomical Hulk face silhouette (wide jaw, heavy cheekbones, brow ridge)
    val facePath = Path().apply {
        moveTo(cx, h * 0.10f)
        cubicTo(w * 0.72f, h * 0.10f, w * 0.80f, h * 0.25f, w * 0.79f, h * 0.48f)
        lineTo(w * 0.81f, h * 0.60f)
        cubicTo(w * 0.79f, h * 0.76f, w * 0.70f, h * 0.89f, w * 0.60f, h * 0.92f)
        quadraticTo(cx, h * 0.94f, w * 0.40f, h * 0.92f)
        cubicTo(w * 0.30f, h * 0.89f, w * 0.21f, h * 0.76f, w * 0.19f, h * 0.60f)
        lineTo(w * 0.21f, h * 0.48f)
        cubicTo(w * 0.20f, h * 0.25f, w * 0.28f, h * 0.10f, cx, h * 0.10f)
        close()
    }
    drawPath(
        path = facePath,
        brush = Brush.radialGradient(
            0f to Color(0xFF4ADE80),
            0.55f to Color(0xFF16A34A),
            1f to Color(0xFF052E16),
            center = Offset(cx, h * 0.42f),
            radius = w * 0.52f,
        ),
    )

    // Jagged wild dark hair crown
    val hair = Path().apply {
        moveTo(w * 0.20f, h * 0.37f)
        cubicTo(w * 0.18f, h * 0.18f, w * 0.26f, h * 0.09f, w * 0.34f, h * 0.07f)
        lineTo(w * 0.44f, h * 0.16f)
        lineTo(w * 0.53f, h * 0.06f)
        lineTo(w * 0.64f, h * 0.14f)
        lineTo(w * 0.73f, h * 0.09f)
        cubicTo(w * 0.80f, h * 0.18f, w * 0.81f, h * 0.27f, w * 0.80f, h * 0.37f)
        quadraticTo(cx, h * 0.27f, w * 0.20f, h * 0.37f)
        close()
    }
    drawPath(hair, color = Color(0xFF041B0D))

    // Furrowed heavy brow & cheekbone shadow seams
    drawPath(
        path = Path().apply {
            moveTo(w * 0.27f, h * 0.39f)
            lineTo(cx, h * 0.45f)
            lineTo(w * 0.73f, h * 0.39f)
        },
        color = Color(0xFF052E16),
        style = Stroke(width = w * 0.042f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = Path().apply {
            moveTo(w * 0.26f, h * 0.58f)
            quadraticTo(w * 0.35f, h * 0.63f, w * 0.37f, h * 0.74f)
        },
        color = Color(0xFF064E3B).copy(alpha = 0.65f),
        style = Stroke(width = w * 0.022f, cap = StrokeCap.Round),
    )
    drawPath(
        path = Path().apply {
            moveTo(w * 0.74f, h * 0.58f)
            quadraticTo(w * 0.65f, h * 0.63f, w * 0.63f, h * 0.74f)
        },
        color = Color(0xFF064E3B).copy(alpha = 0.65f),
        style = Stroke(width = w * 0.022f, cap = StrokeCap.Round),
    )

    // Gamma eyes
    val eyeGlow = Color(0xFFBBF7D0).copy(alpha = 0.60f)
    drawCircle(eyeGlow, w * 0.08f, Offset(w * 0.37f, h * 0.485f))
    drawCircle(eyeGlow, w * 0.08f, Offset(w * 0.63f, h * 0.485f))
    drawCircle(Color(0xFFECFCCB).copy(alpha = 0.92f), w * 0.036f, Offset(w * 0.37f, h * 0.485f))
    drawCircle(Color(0xFFECFCCB).copy(alpha = 0.92f), w * 0.036f, Offset(w * 0.63f, h * 0.485f))

    // Clenched teeth grimace
    val mouthBox = Path().apply {
        moveTo(w * 0.35f, h * 0.68f)
        lineTo(w * 0.65f, h * 0.68f)
        lineTo(w * 0.62f, h * 0.775f)
        lineTo(w * 0.38f, h * 0.775f)
        close()
    }
    drawPath(mouthBox, color = Color(0xFFDCFCE7))
    drawPath(mouthBox, color = Color(0xFF052E16), style = Stroke(width = w * 0.024f, join = StrokeJoin.Round))
    for (i in -2..2) {
        val tx = cx + i * (w * 0.044f)
        drawLine(Color(0xFF14532D), Offset(tx, h * 0.685f), Offset(tx, h * 0.77f), strokeWidth = w * 0.010f)
    }
}

private fun DrawScope.drawRealisticSpiderManMask() {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f

    // Anatomical 3D curved scarlet mask silhouette
    val maskShape = Path().apply {
        moveTo(cx, h * 0.06f)
        cubicTo(w * 0.77f, h * 0.06f, w * 0.87f, h * 0.28f, w * 0.83f, h * 0.57f)
        cubicTo(w * 0.79f, h * 0.78f, w * 0.65f, h * 0.92f, cx, h * 0.94f)
        cubicTo(w * 0.35f, h * 0.92f, w * 0.21f, h * 0.78f, w * 0.17f, h * 0.57f)
        cubicTo(w * 0.13f, h * 0.28f, w * 0.23f, h * 0.06f, cx, h * 0.06f)
        close()
    }
    drawPath(
        path = maskShape,
        brush = Brush.radialGradient(
            0f to Color(0xFFEF4444),
            0.58f to Color(0xFFDC2626),
            1f to Color(0xFF600B0B),
            center = Offset(cx, h * 0.40f),
            radius = w * 0.55f,
        ),
    )

    // Anatomical web convergence clipped cleanly to mask silhouette
    val noseNode = Offset(cx, h * 0.55f)
    val webColor = Color(0xFF280505).copy(alpha = 0.72f)
    val webW = w * 0.015f
    clipPath(maskShape) {
        for (rFactor in listOf(0.18f, 0.36f, 0.56f, 0.78f)) {
            drawCircle(
                color = webColor,
                radius = w * rFactor,
                center = noseNode,
                style = Stroke(width = webW),
            )
        }
        for (i in 0 until 12) {
            val angle = i * (PI / 6.0)
            drawLine(
                color = webColor,
                start = noseNode,
                end = Offset(
                    noseNode.x + (w * 0.70f * cos(angle)).toFloat(),
                    noseNode.y + (w * 0.70f * sin(angle)).toFloat(),
                ),
                strokeWidth = webW,
            )
        }
    }
    drawPath(
        path = maskShape,
        color = Color(0xFF991B1B),
        style = Stroke(width = w * 0.016f),
    )

    // Expressive Spider-Man eye lenses: thick sculpted black frames + luminous white inner lenses
    val leftLens = Path().apply {
        moveTo(w * 0.21f, h * 0.34f)
        quadraticTo(w * 0.37f, h * 0.38f, w * 0.455f, h * 0.51f)
        quadraticTo(w * 0.41f, h * 0.65f, w * 0.26f, h * 0.60f)
        quadraticTo(w * 0.20f, h * 0.50f, w * 0.21f, h * 0.34f)
        close()
    }
    val rightLens = Path().apply {
        moveTo(w * 0.79f, h * 0.34f)
        quadraticTo(w * 0.63f, h * 0.38f, w * 0.545f, h * 0.51f)
        quadraticTo(w * 0.59f, h * 0.65f, w * 0.74f, h * 0.60f)
        quadraticTo(w * 0.80f, h * 0.50f, w * 0.79f, h * 0.34f)
        close()
    }
    val lensBrush = Brush.verticalGradient(
        0f to Color.White,
        0.7f to Color(0xFFE2E8F0),
        1f to Color(0xFF94A3B8),
    )
    drawPath(leftLens, brush = lensBrush)
    drawPath(rightLens, brush = lensBrush)
    drawPath(leftLens, color = Color(0xFF090D16), style = Stroke(width = w * 0.048f, join = StrokeJoin.Round))
    drawPath(rightLens, color = Color(0xFF090D16), style = Stroke(width = w * 0.048f, join = StrokeJoin.Round))
}

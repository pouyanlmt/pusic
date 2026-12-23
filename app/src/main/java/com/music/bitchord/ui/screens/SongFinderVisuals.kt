package com.music.bitchord.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.ai.RankedSongMatch
import com.music.bitchord.data.ai.SimilaritySearchResult
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Full-bleed atmospheric stage backdrop with drifting radial spotlights and subtle sonic arcs.
 */
@Composable
fun FinderStageBackdrop(
    isActive: Boolean,
    isRecording: Boolean,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val secondary = MaterialTheme.colorScheme.secondary
    val error = MaterialTheme.colorScheme.error

    val infinite = rememberInfiniteTransition(label = "stage_backdrop")
    val drift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 6500 else 13000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spotlight_drift",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (isRecording) 0.30f else if (isActive) 0.24f else 0.16f,
        animationSpec = tween(420),
        label = "spotlight_intensity",
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val spotA = Offset(
            x = w * (0.22f + 0.16f * cos(drift)),
            y = h * (0.16f + 0.06f * sin(drift)),
        )
        val spotB = Offset(
            x = w * (0.82f - 0.14f * sin(drift)),
            y = h * (0.34f + 0.08f * cos(drift * 0.8f)),
        )
        val spotC = Offset(
            x = w * (0.50f + 0.18f * cos(drift * 0.6f + 1.2f)),
            y = h * 0.72f,
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf((if (isRecording) error else primary).copy(alpha = glowAlpha), Color.Transparent),
                center = spotA,
                radius = w * 0.78f,
            ),
            radius = w * 0.78f,
            center = spotA,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiary.copy(alpha = glowAlpha * 0.82f), Color.Transparent),
                center = spotB,
                radius = w * 0.65f,
            ),
            radius = w * 0.65f,
            center = spotB,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondary.copy(alpha = glowAlpha * 0.55f), Color.Transparent),
                center = spotC,
                radius = w * 0.70f,
            ),
            radius = w * 0.70f,
            center = spotC,
        )
    }
}

/**
 * Bold entertainment hero banner featuring a spinning vinyl / radar disc.
 */
@Composable
fun VinylRadarHeroHeader(
    isSpinningFast: Boolean,
    isRecording: Boolean,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val error = MaterialTheme.colorScheme.error
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh

    val infinite = rememberInfiniteTransition(label = "vinyl_spin")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isSpinningFast) 2400 else 9500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "vinyl_angle",
    )

    val accent = if (isRecording) error else primary

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = surfaceHigh.copy(alpha = 0.72f),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(accent.copy(alpha = 0.55f), tertiary.copy(alpha = 0.25f), Color.Transparent),
            ),
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.16f),
                            tertiary.copy(alpha = 0.08f),
                            Color.Transparent,
                        ),
                    ),
                )
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier.size(74.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .rotate(spin),
                ) {
                    val r = size.minDimension / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    // Outer vinyl body
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.90f),
                                Color(0xFF1A1A22),
                                tertiary.copy(alpha = 0.85f),
                                Color(0xFF1A1A22),
                                accent.copy(alpha = 0.90f),
                            ),
                        ),
                        radius = r,
                        center = center,
                    )
                    // Vinyl groove rings
                    listOf(0.84f, 0.70f, 0.56f).forEach { factor ->
                        drawCircle(
                            color = Color.White.copy(alpha = 0.14f),
                            radius = r * factor,
                            center = center,
                            style = Stroke(width = 1.2.dp.toPx()),
                        )
                    }
                    // Center glowing label
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent, tertiary.copy(alpha = 0.8f)),
                            center = center,
                            radius = r * 0.42f,
                        ),
                        radius = r * 0.38f,
                        center = center,
                    )
                    // Radar sweep notch
                    drawArc(
                        color = Color.White.copy(alpha = 0.65f),
                        startAngle = -35f,
                        sweepAngle = 55f,
                        useCenter = false,
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                        topLeft = Offset(center.x - r * 0.84f, center.y - r * 0.84f),
                        size = Size(r * 1.68f, r * 1.68f),
                    )
                }
                Icon(
                    imageVector = if (isRecording) Icons.Rounded.GraphicEq else Icons.Rounded.Radar,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.20f),
                ) {
                    Text(
                        text = if (isRecording) "LIVE ON AIR" else "SOUND RADAR • TOP 5",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
                Text(
                    text = "Name that track.",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.song_finder_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}

/**
 * Interactive 28-bar radial equalizer + pulsing sonar radar orb for Voice mode.
 */
@Composable
fun VoiceRadarVisualizerOrb(
    isRecording: Boolean,
    isAnalyzing: Boolean,
    elapsedSeconds: Int,
    amplitude: Float,
    onRecordClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val error = MaterialTheme.colorScheme.error
    val accent = if (isRecording) error else primary

    val infinite = rememberInfiniteTransition(label = "voice_radar")
    val pulseA by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "pulse_a",
    )
    val pulseB by infinite.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "pulse_b",
    )
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "wave_phase",
    )
    val smoothAmp by animateFloatAsState(
        targetValue = if (isRecording) amplitude.coerceIn(0.08f, 1f) else 0.06f,
        animationSpec = tween(85),
        label = "smooth_amp",
    )
    val sweepProgress by animateFloatAsState(
        targetValue = if (isRecording) (elapsedSeconds / 15f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(250),
        label = "sweep_progress",
    )

    Box(
        modifier = modifier.size(216.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f

            // Expanding sonar rings
            listOf(pulseA, pulseB % 1f).forEach { p ->
                val ringR = maxR * (0.42f + p * 0.56f)
                val alpha = (1f - p) * if (isRecording) 0.42f else 0.22f
                drawCircle(
                    color = accent.copy(alpha = alpha),
                    radius = ringR,
                    center = center,
                    style = Stroke(width = if (isRecording) 2.5.dp.toPx() else 1.5.dp.toPx()),
                )
            }

            // 28-bar radial dancing equalizer ring
            val barCount = 28
            val baseR = maxR * 0.52f
            for (i in 0 until barCount) {
                val angleRad = (i * (2f * PI / barCount)).toFloat()
                val dynamicWave = if (isRecording) {
                    (0.35f + 0.65f * kotlin.math.abs(sin(wavePhase * 2f + i * 0.65f))) * (0.35f + smoothAmp * 1.15f)
                } else {
                    0.18f + 0.22f * kotlin.math.abs(sin(wavePhase + i * 0.45f))
                }
                val barLen = maxR * (0.05f + 0.20f * dynamicWave.coerceIn(0f, 1.35f))
                val start = Offset(
                    x = center.x + baseR * cos(angleRad),
                    y = center.y + baseR * sin(angleRad),
                )
                val end = Offset(
                    x = center.x + (baseR + barLen) * cos(angleRad),
                    y = center.y + (baseR + barLen) * sin(angleRad),
                )
                val barColor = if (i % 2 == 0) accent else tertiary
                drawLine(
                    color = barColor.copy(alpha = if (isRecording) 0.90f else 0.50f),
                    start = start,
                    end = end,
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // 15s recording sweep arc
            if (isRecording && sweepProgress > 0f) {
                val arcR = maxR * 0.46f
                drawArc(
                    brush = Brush.sweepGradient(listOf(error, tertiary, primary)),
                    startAngle = -90f,
                    sweepAngle = sweepProgress * 360f,
                    useCenter = false,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                    topLeft = Offset(center.x - arcR, center.y - arcR),
                    size = Size(arcR * 2f, arcR * 2f),
                )
            }
        }

        // Tactile central record/stop orb
        val orbScale by animateFloatAsState(
            targetValue = if (isRecording) 1f + smoothAmp * 0.14f else 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
            label = "orb_scale",
        )
        Surface(
            shape = CircleShape,
            shadowElevation = 14.dp,
            color = Color.Transparent,
            modifier = Modifier
                .size(86.dp)
                .scale(orbScale)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = if (isRecording) {
                            listOf(error, tertiary)
                        } else {
                            listOf(primary, tertiary)
                        },
                    ),
                )
                .clickable(enabled = !isAnalyzing, onClick = onRecordClick)
                .testTag("finder_record_button"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (isRecording) {
                        stringResource(R.string.song_finder_record_stop)
                    } else {
                        stringResource(R.string.song_finder_record_start)
                    },
                    tint = Color.White,
                    modifier = Modifier.size(38.dp),
                )
            }
        }
    }
}

/**
 * Animated equalizer scanner card with cycling detective messages & live source pills.
 */
@Composable
fun ScanningEqualizerCard(
    isAudio: Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val statusLines = remember(isAudio) {
        if (isAudio) {
            listOf(
                "Listening to melody & vocals…",
                "Transcribing heard lyrics…",
                "Cross-checking Genius & LRCLIB…",
                "Ranking top 5 closest matches…",
            )
        } else {
            listOf(
                "Scanning Genius lyric vaults…",
                "Checking LRCLIB live database…",
                "Searching YouTube Music catalog…",
                "Ranking top 5 closest matches…",
            )
        }
    }
    var stepIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(statusLines) {
        while (true) {
            delay(1300L)
            stepIndex = (stepIndex + 1) % statusLines.size
        }
    }

    val infinite = rememberInfiniteTransition(label = "scan_eq")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "eq_phase",
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
        border = BorderStroke(
            1.dp,
            Brush.horizontalGradient(listOf(primary.copy(alpha = 0.6f), tertiary.copy(alpha = 0.5f))),
        ),
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Canvas(modifier = Modifier.size(width = 40.dp, height = 28.dp)) {
                    val bars = 6
                    val gap = size.width / bars
                    for (i in 0 until bars) {
                        val frac = 0.25f + 0.72f * kotlin.math.abs(sin(phase + i * 0.75f))
                        val bh = size.height * frac
                        val x = i * gap + gap * 0.5f
                        drawLine(
                            brush = Brush.verticalGradient(listOf(tertiary, primary)),
                            start = Offset(x, size.height / 2f - bh / 2f),
                            end = Offset(x, size.height / 2f + bh / 2f),
                            strokeWidth = 4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isAudio) "RADAR LOCKING ON…" else "HUNTING THE TRACK…",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp,
                        color = primary,
                    )
                    Text(
                        text = statusLines[stepIndex],
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onCancel) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.song_finder_record_cancel),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val sources = listOf("Genius", "LRCLIB", "YT Music", "AI Rank")
                sources.forEachIndexed { idx, name ->
                    val lit = idx <= stepIndex
                    Surface(
                        shape = CircleShape,
                        color = if (lit) primary.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHighest,
                        border = if (lit) BorderStroke(1.dp, primary.copy(alpha = 0.55f)) else null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (lit) FontWeight.Bold else FontWeight.Medium,
                            color = if (lit) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.padding(vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Engaging 3-step showcase card shown when idle so the screen feels alive before the first search.
 */
@Composable
fun FinderHowItWorksStrip(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "HOW IT WORKS",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.2.sp,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HowStepTile(Icons.Rounded.Lyrics, "1", "Type or Hum", "Lyrics, sing or speaker", Modifier.weight(1f))
                HowStepTile(Icons.Rounded.Radar, "2", "4-Engine Scan", "Genius, LRC, YT & AI", Modifier.weight(1f))
                HowStepTile(Icons.Rounded.WorkspacePremium, "3", "Top 5 Reveal", "Ranked % match", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HowStepTile(
    icon: ImageVector,
    step: String,
    title: String,
    caption: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "#$step",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

/**
 * Animated circular similarity gauge used on the #1 Winner Spotlight card.
 */
@Composable
fun SimilarityRingGauge(
    percent: Int,
    accentColor: Color,
    secondaryColor: Color,
    sizeDp: Dp = 68.dp,
    modifier: Modifier = Modifier,
) {
    var trigger by remember(percent) { mutableStateOf(false) }
    LaunchedEffect(percent) { trigger = true }
    val sweep by animateFloatAsState(
        targetValue = if (trigger) (percent / 100f).coerceIn(0f, 1f) * 360f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
        label = "ring_sweep",
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)

    Box(modifier = modifier.size(sizeDp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 6.dp.toPx()
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke),
            )
            drawArc(
                brush = Brush.sweepGradient(listOf(accentColor, secondaryColor, accentColor)),
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "MATCH",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 0.6.sp),
                fontWeight = FontWeight.Bold,
                color = accentColor,
            )
        }
    }
}

/**
 * Dramatic full-bleed blurred-artwork #1 Winner Spotlight Card with crown badge & ring gauge.
 */
@Composable
fun WinnerSpotlightCard(
    match: RankedSongMatch,
    resultSummary: SimilaritySearchResult,
    isCurrentlyPlaying: Boolean,
    isTelegramConfigured: Boolean,
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    onSendTelegram: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh

    var visible by remember(match.song.videoId) { mutableStateOf(false) }
    LaunchedEffect(match.song.videoId) { visible = true }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(320)) + slideInVertically(spring(dampingRatio = 0.78f)) { it / 5 },
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = surfaceColor,
            shadowElevation = 10.dp,
            border = BorderStroke(
                width = 1.5.dp,
                brush = Brush.linearGradient(listOf(primary, tertiary, primary.copy(alpha = 0.4f))),
            ),
            modifier = modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .clip(RoundedCornerShape(28.dp))
                .clickable(onClick = onPlay),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Full-bleed blurred artwork backdrop
                if (!match.song.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = match.song.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .matchParentSize()
                            .alpha(0.32f)
                            .blur(26.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    surfaceColor.copy(alpha = 0.45f),
                                    surfaceColor.copy(alpha = 0.92f),
                                ),
                            ),
                        ),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = primary,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WorkspacePremium,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "#1 BEST MATCH",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }

                        if (resultSummary.heardInput.isNotBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                            ) {
                                Text(
                                    text = "“${resultSummary.heardInput.take(22)}${if (resultSummary.heardInput.length > 22) "…" else ""}”",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(86.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!match.song.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = match.song.thumbnailUrl,
                                    contentDescription = match.song.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(34.dp))
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = match.song.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isCurrentlyPlaying) primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = match.song.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        SimilarityRingGauge(
                            percent = match.similarityPercent,
                            accentColor = primary,
                            secondaryColor = tertiary,
                            sizeDp = 68.dp,
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.70f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = match.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = onPlay,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = primary),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("finder_play_0"),
                        ) {
                            Icon(
                                imageVector = if (isCurrentlyPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isCurrentlyPlaying) "Playing #1" else "Play #1 Match",
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }

                        OutlinedButton(
                            onClick = onQueue,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .heightIn(min = 50.dp)
                                .testTag("finder_queue_0"),
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.song_finder_queue))
                        }

                        if (isTelegramConfigured) {
                            IconButton(
                                onClick = onSendTelegram,
                                modifier = Modifier.testTag("finder_telegram_0"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Send,
                                    contentDescription = stringResource(R.string.song_finder_send_telegram),
                                    tint = primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Chart-style runner-up card (#2–#5) with oversized translucent rank watermark and animated bar.
 */
@Composable
fun RunnerUpChartCard(
    rank: Int,
    match: RankedSongMatch,
    isCurrentlyPlaying: Boolean,
    isTelegramConfigured: Boolean,
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    onSendTelegram: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = when {
        match.similarityPercent >= 80 -> MaterialTheme.colorScheme.tertiary
        match.similarityPercent >= 60 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondary
    }

    var revealed by remember(match.song.videoId, rank) { mutableStateOf(false) }
    LaunchedEffect(match.song.videoId, rank) {
        delay((rank - 1) * 70L)
        revealed = true
    }
    val barFraction by animateFloatAsState(
        targetValue = if (revealed) (match.similarityPercent / 100f).coerceIn(0.06f, 1f) else 0f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessLow),
        label = "runner_bar_$rank",
    )

    AnimatedVisibility(
        visible = revealed,
        enter = fadeIn(tween(260)) + slideInVertically(spring(dampingRatio = 0.82f)) { it / 4 },
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.90f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.24f)),
            modifier = modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .clip(RoundedCornerShape(22.dp))
                .clickable(onClick = onPlay),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Big subtle magazine rank watermark
                Text(
                    text = "0$rank",
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Black,
                    color = accent.copy(alpha = 0.08f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 12.dp, top = 2.dp),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!match.song.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = match.song.thumbnailUrl,
                                    contentDescription = match.song.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null)
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "#$rank",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Black,
                                    color = accent,
                                )
                                Text(
                                    text = match.song.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCurrentlyPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                text = match.song.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = accent.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = "${match.similarityPercent}%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    // Glowing animated similarity meter
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(barFraction)
                                .height(7.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(accent.copy(alpha = 0.55f), accent),
                                    ),
                                ),
                        )
                    }

                    Text(
                        text = match.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = onPlay,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("finder_play_${rank - 1}"),
                        ) {
                            Icon(
                                imageVector = if (isCurrentlyPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.song_finder_play), fontWeight = FontWeight.SemiBold)
                        }

                        OutlinedButton(
                            onClick = onQueue,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("finder_queue_${rank - 1}"),
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.song_finder_queue))
                        }

                        if (isTelegramConfigured) {
                            IconButton(
                                onClick = onSendTelegram,
                                modifier = Modifier.testTag("finder_telegram_${rank - 1}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Send,
                                    contentDescription = stringResource(R.string.song_finder_send_telegram),
                                    tint = accent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.music.bitchord.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.music.bitchord.data.listentogether.ArcadeGameType
import com.music.bitchord.data.listentogether.ArcadeMatchState
import com.music.bitchord.data.listentogether.ArcadePlayMode
import com.music.bitchord.data.listentogether.ArcadeStage
import com.music.bitchord.data.listentogether.GeoMath
import com.music.bitchord.data.listentogether.LandmarkSilhouette
import com.music.bitchord.data.listentogether.PartyArcadeController
import com.music.bitchord.data.listentogether.WorldLandmark
import com.music.bitchord.ui.components.WorldMapCanvas
import kotlin.math.roundToInt

/**
 * WORLD PIN (GeoGuesser-style worldwide landmark game):
 * Shows real internet photographs of world landmarks, lets players search countries,
 * zoom & pan with a live 2.8x magnifier loupe + precision crosshair,
 * and scores by exact Haversine km proximity.
 */
@Composable
internal fun WorldPinGameStage(state: ArcadeMatchState) {
    val landmark = state.currentLandmark ?: return
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val isReveal = state.stage == ArcadeStage.ROUND_REVEAL
    var photoExpanded by remember(state.roundIndex) { mutableStateOf(false) }

    val actingPlayer = if (state.playMode == ArcadePlayMode.PASS_AND_PLAY) {
        state.activeTurnPlayer
    } else {
        state.players.firstOrNull { it.isYou } ?: state.players.firstOrNull()
    }
    val alreadyLockedIn = actingPlayer != null &&
        state.geoGuesses.any { it.playerId == actingPlayer.playerId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Landmark Photo Clue Card
        LandmarkPhotoCard(
            landmark = landmark,
            expanded = photoExpanded,
            revealed = isReveal,
            usedHint = state.usedGeoHint,
            onToggleExpand = { photoExpanded = !photoExpanded },
            onRequestHint = { PartyArcadeController.useGeoHint() },
        )

        AnimatedVisibility(visible = state.usedGeoHint && !isReveal) {
            Text(
                text = "Clue: ${landmark.clueText}",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.primaryContainer.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        // 2. Interactive World Map (takes remaining flexible space)
        WorldMapCanvas(
            pendingLat = state.pendingPinLat,
            pendingLon = state.pendingPinLon,
            revealTarget = if (isReveal) landmark else null,
            guesses = if (isReveal) state.geoGuesses else emptyList(),
            interactive = !isReveal && !alreadyLockedIn,
            onMapTap = { lat, lon -> PartyArcadeController.selectMapPin(lat, lon) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (isReveal) 0.56f else 1f)
                .testTag("world_pin_map"),
        )

        // 3. Action Footer OR Reveal Scorecard
        if (!isReveal) {
            if (alreadyLockedIn) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceContainer)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Pin locked! Waiting for party (${state.geoGuesses.size}/${state.players.count { !it.isBot }})…",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        PartyArcadeController.revealRound()
                    }) {
                        Text("Reveal Now")
                    }
                }
            } else {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        PartyArcadeController.lockInGeoGuess()
                    },
                    enabled = state.pendingPinLat != null,
                    shape = RoundedCornerShape(percent = 50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("world_pin_lock_in_button"),
                ) {
                    Icon(Icons.Rounded.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.pendingPinLat != null) "Lock In Pin" else "Tap Map or Drop Crosshair",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        } else {
            // Reveal Panel with sorted KM proximity & points
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.44f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainer)
                    .border(0.75.dp, scheme.outline.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${landmark.flag} ${landmark.name} · ${landmark.city}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.geoGuesses.forEachIndexed { idx, guess ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (guess.isClosestWinner) scheme.primary.copy(alpha = 0.14f)
                                    else scheme.surfaceContainerHigh.copy(alpha = 0.65f),
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Color(guess.colorArgb)),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append("#${idx + 1} ${guess.playerName}")
                                        if (guess.isClosestWinner) append(" · 🏆 Closest")
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val farPenalty = guess.distanceKm > 3500.0
                                Text(
                                    text = "${guess.nearestFlag} ${guess.nearestCountry} · ${GeoMath.formatDistanceWithMiles(guess.distanceKm)}" +
                                        if (farPenalty) " · Too far" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (farPenalty) scheme.error else scheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = if (guess.points > 0) "+${guess.points} pts" else "0 pts",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = when {
                                    guess.points == 0 -> scheme.onSurfaceVariant
                                    guess.isClosestWinner -> scheme.primary
                                    else -> scheme.onSurface
                                },
                            )
                        }
                    }
                }
                Button(
                    onClick = { PartyArcadeController.nextRound() },
                    shape = RoundedCornerShape(percent = 50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("world_pin_next_button"),
                ) {
                    Text(
                        text = if (state.hasNextRound) "Next Destination" else "View Final Podium",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun LandmarkPhotoCard(
    landmark: WorldLandmark,
    expanded: Boolean,
    revealed: Boolean,
    usedHint: Boolean,
    onToggleExpand: () -> Unit,
    onRequestHint: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val cardHeight = if (expanded) 240.dp else 156.dp
    var retrySeed by remember(landmark.id) { mutableIntStateOf(0) }

    val photoRequest = remember(landmark.id, landmark.imageUrl, retrySeed) {
        val urlWithRetry = if (retrySeed == 0) {
            landmark.imageUrl
        } else {
            val sep = if ('?' in landmark.imageUrl) '&' else '?'
            "${landmark.imageUrl}${sep}retry=$retrySeed"
        }
        ImageRequest.Builder(context)
            .data(urlWithRetry)
            .size(1200, 900)
            .crossfade(true)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(cardHeight)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainerHigh)
            .border(0.75.dp, scheme.outline.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
            .clickable(onClick = onToggleExpand),
    ) {
        SubcomposeAsyncImage(
            model = photoRequest,
            contentDescription = if (revealed) landmark.name else "Mystery world landmark",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            loading = {
                Box(modifier = Modifier.fillMaxSize()) {
                    LandmarkVectorScene(landmark.silhouette)
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.58f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = Color.White,
                            strokeWidth = 1.8.dp,
                        )
                        Text(
                            text = "Loading real photo…",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            },
            error = {
                Box(modifier = Modifier.fillMaxSize()) {
                    LandmarkVectorScene(landmark.silhouette)
                    Row(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
                            .clickable { retrySeed += 1 }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reload landmark photo",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "Tap to reload photo",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }
            },
        )

        // Bottom readability scrim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                    ),
                ),
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (revealed) {
                    "${landmark.flag} ${landmark.name}, ${landmark.country}"
                } else {
                    "Where in the world is this place?"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = "Toggle photo size",
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }

        if (!revealed && !usedHint) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(onClick = onRequestHint)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lightbulb,
                    contentDescription = null,
                    tint = Color(0xFFFACC15),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Hint (-15%)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

/** Rich multi-layer illustrated scenes for all 15 landmark archetypes (with subtle loading shimmer). */
@Composable
private fun LandmarkVectorScene(silhouette: LandmarkSilhouette) {
    val scheme = MaterialTheme.colorScheme
    val shimmerTransition = rememberInfiniteTransition(label = "landmarkShimmer")
    val shimmerShift by shimmerTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(2100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerOffset",
    )

    val (skyTop, skyMid, skyBottom) = when (silhouette) {
        LandmarkSilhouette.PYRAMIDS, LandmarkSilhouette.CANYON_TEMPLE -> Triple(
            Color(0xFF451A03), Color(0xFFB45309), Color(0xFFFCD34D),
        )
        LandmarkSilhouette.ISLAND_DOMES, LandmarkSilhouette.OPERA_SAILS, LandmarkSilhouette.BRIDGE -> Triple(
            Color(0xFF0C4A6E), Color(0xFF0284C7), Color(0xFFFDE68A),
        )
        LandmarkSilhouette.MOUNTAIN_PAGODA, LandmarkSilhouette.MOUNTAIN_RUINS -> Triple(
            Color(0xFF1E1B4B), Color(0xFF4338CA), Color(0xFFFDBA74),
        )
        LandmarkSilhouette.SKYSCRAPER, LandmarkSilhouette.TOWER, LandmarkSilhouette.CLOCK_TOWER -> Triple(
            Color(0xFF0F172A), Color(0xFF334155), Color(0xFFFB7185),
        )
        else -> Triple(
            Color(0xFF1E3A5F), Color(0xFF4A6FA5), Color(0xFFE09F67),
        )
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(skyTop, skyMid, skyBottom))),
    ) {
        val w = size.width
        val h = size.height
        val horizon = h * 0.76f
        val cx = w * 0.5f
        val silDark = Color(0xFF0F172A)
        val silMid = Color(0xFF1E293B)

        // Sun / Moon + soft glow halo
        val celestialX = w * 0.76f
        val celestialY = h * 0.28f
        drawCircle(
            color = Color(0xFFFEF08A).copy(alpha = 0.22f),
            radius = minOf(w, h) * 0.22f,
            center = Offset(celestialX, celestialY),
        )
        drawCircle(
            color = Color(0xFFFEF3C7).copy(alpha = 0.90f),
            radius = minOf(w, h) * 0.12f,
            center = Offset(celestialX, celestialY),
        )

        // Distant mountain / cloud depth band
        val ridge = Path().apply {
            moveTo(0f, horizon)
            lineTo(w * 0.18f, horizon - h * 0.14f)
            lineTo(w * 0.42f, horizon - h * 0.05f)
            lineTo(w * 0.72f, horizon - h * 0.16f)
            lineTo(w, horizon - h * 0.04f)
            lineTo(w, horizon)
            close()
        }
        drawPath(ridge, silMid.copy(alpha = 0.35f))

        // Ground / Water base
        drawRect(silDark, topLeft = Offset(0f, horizon), size = Size(w, h - horizon))

        when (silhouette) {
            LandmarkSilhouette.OPERA_SAILS -> {
                for (i in -1..1) {
                    val sx = cx + i * w * 0.13f
                    val path = Path().apply {
                        moveTo(sx - w * 0.09f, horizon)
                        quadraticTo(sx - w * 0.01f, h * 0.28f, sx + w * 0.10f, horizon)
                        close()
                    }
                    drawPath(path, Color(0xFFF8FAFC))
                }
                // Harbor reflection shimmer
                drawLine(Color.White.copy(alpha = 0.3f), Offset(cx - w * 0.2f, h * 0.85f), Offset(cx + w * 0.2f, h * 0.85f), strokeWidth = 2.dp.toPx())
            }

            LandmarkSilhouette.BRIDGE -> {
                val rustRed = Color(0xFFDC2626)
                drawRect(rustRed, Offset(cx - w * 0.23f, h * 0.20f), Size(9.dp.toPx(), horizon - h * 0.20f))
                drawRect(rustRed, Offset(cx + w * 0.20f, h * 0.20f), Size(9.dp.toPx(), horizon - h * 0.20f))
                val cable = Path().apply {
                    moveTo(0f, h * 0.45f)
                    quadraticTo(cx - w * 0.22f, h * 0.22f, cx, h * 0.56f)
                    quadraticTo(cx + w * 0.21f, h * 0.22f, w, h * 0.45f)
                }
                drawPath(cable, rustRed, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
                drawLine(rustRed, Offset(0f, h * 0.60f), Offset(w, h * 0.60f), strokeWidth = 5.dp.toPx())
            }

            LandmarkSilhouette.PYRAMIDS -> {
                val mainPyr = Path().apply {
                    moveTo(cx - w * 0.28f, horizon)
                    lineTo(cx - w * 0.04f, h * 0.26f)
                    lineTo(cx + w * 0.18f, horizon)
                    close()
                }
                val smallPyr = Path().apply {
                    moveTo(cx + w * 0.06f, horizon)
                    lineTo(cx + w * 0.22f, h * 0.38f)
                    lineTo(cx + w * 0.36f, horizon)
                    close()
                }
                drawPath(mainPyr, Color(0xFF92400E))
                drawPath(smallPyr, Color(0xFF78350F))
            }

            LandmarkSilhouette.AMPHITHEATER -> {
                drawRect(Color(0xFF9A6B4A), Offset(cx - w * 0.26f, h * 0.36f), Size(w * 0.52f, horizon - h * 0.36f))
                for (row in 0..1) {
                    for (col in -3..3) {
                        drawCircle(
                            color = skyMid.copy(alpha = 0.7f),
                            radius = 5.dp.toPx(),
                            center = Offset(cx + col * w * 0.065f, h * (0.48f + row * 0.14f)),
                        )
                    }
                }
            }

            LandmarkSilhouette.MOUNTAIN_PAGODA -> {
                val peak = Path().apply {
                    moveTo(cx - w * 0.35f, horizon)
                    lineTo(cx, h * 0.20f)
                    lineTo(cx + w * 0.35f, horizon)
                    close()
                }
                drawPath(peak, silMid)
                val snowCap = Path().apply {
                    moveTo(cx - w * 0.10f, h * 0.36f)
                    lineTo(cx, h * 0.20f)
                    lineTo(cx + w * 0.10f, h * 0.36f)
                    close()
                }
                drawPath(snowCap, Color(0xFFF8FAFC))
                // Foreground 3-tier pagoda silhouette
                for (tier in 0..2) {
                    val ty = horizon - (tier + 1) * h * 0.11f
                    val tw = w * (0.11f - tier * 0.02f)
                    drawRect(Color(0xFF991B1B), Offset(cx - w * 0.24f - tw / 2f, ty), Size(tw, h * 0.07f))
                }
            }

            LandmarkSilhouette.DOME_PALACE -> {
                drawRect(Color(0xFFF1F5F9), Offset(cx - w * 0.20f, h * 0.45f), Size(w * 0.40f, horizon - h * 0.45f))
                drawCircle(Color(0xFFF8FAFC), radius = w * 0.11f, center = Offset(cx, h * 0.42f))
                drawRect(Color(0xFFE2E8F0), Offset(cx - w * 0.28f, h * 0.34f), Size(6.dp.toPx(), horizon - h * 0.34f))
                drawRect(Color(0xFFE2E8F0), Offset(cx + w * 0.26f, h * 0.34f), Size(6.dp.toPx(), horizon - h * 0.34f))
            }

            LandmarkSilhouette.STATUE -> {
                drawRect(silMid, Offset(cx - w * 0.06f, h * 0.56f), Size(w * 0.12f, horizon - h * 0.56f))
                drawRect(Color(0xFF14B8A6), Offset(cx - w * 0.03f, h * 0.28f), Size(w * 0.06f, h * 0.28f))
                drawCircle(Color(0xFF14B8A6), radius = 7.dp.toPx(), center = Offset(cx, h * 0.25f))
                drawLine(Color(0xFFFDE047), Offset(cx + w * 0.03f, h * 0.32f), Offset(cx + w * 0.09f, h * 0.16f), strokeWidth = 3.dp.toPx())
            }

            LandmarkSilhouette.MOUNTAIN_RUINS -> {
                for (step in 0..3) {
                    val sw = w * (0.48f - step * 0.09f)
                    drawRect(Color(0xFF475569), Offset(cx - sw / 2f, horizon - (step + 1) * h * 0.10f), Size(sw, h * 0.08f))
                }
            }

            LandmarkSilhouette.CANYON_TEMPLE -> {
                drawRect(Color(0xFF7C2D12), Offset(0f, h * 0.14f), Size(w * 0.26f, horizon - h * 0.14f))
                drawRect(Color(0xFF7C2D12), Offset(w * 0.74f, h * 0.14f), Size(w * 0.26f, horizon - h * 0.14f))
                drawRect(Color(0xFFFB7185).copy(alpha = 0.78f), Offset(cx - w * 0.12f, h * 0.32f), Size(w * 0.24f, horizon - h * 0.32f))
            }

            LandmarkSilhouette.CATHEDRAL -> {
                for (sp in -2..2) {
                    val sx = cx + sp * w * 0.065f
                    val topY = if (sp == 0) h * 0.14f else h * (0.24f + kotlin.math.abs(sp) * 0.06f)
                    val spire = Path().apply {
                        moveTo(sx - w * 0.03f, horizon)
                        lineTo(sx, topY)
                        lineTo(sx + w * 0.03f, horizon)
                        close()
                    }
                    drawPath(spire, silDark)
                }
            }

            LandmarkSilhouette.ISLAND_DOMES -> {
                drawRect(Color(0xFFF8FAFC), Offset(cx - w * 0.24f, h * 0.50f), Size(w * 0.48f, horizon - h * 0.50f))
                drawCircle(Color(0xFF0284C7), radius = w * 0.08f, center = Offset(cx - w * 0.08f, h * 0.46f))
                drawCircle(Color(0xFF0369A1), radius = w * 0.065f, center = Offset(cx + w * 0.10f, h * 0.48f))
            }

            LandmarkSilhouette.TEMPLE_SPIRES -> {
                for (i in -2..2) {
                    val tx = cx + i * w * 0.08f
                    val ty = h * (0.24f + kotlin.math.abs(i) * 0.08f)
                    val lotus = Path().apply {
                        moveTo(tx - w * 0.035f, horizon)
                        lineTo(tx, ty)
                        lineTo(tx + w * 0.035f, horizon)
                        close()
                    }
                    drawPath(lotus, Color(0xFF334155))
                }
            }

            LandmarkSilhouette.SKYSCRAPER, LandmarkSilhouette.TOWER, LandmarkSilhouette.CLOCK_TOWER -> {
                val tower = Path().apply {
                    moveTo(cx - w * 0.09f, horizon)
                    lineTo(cx - w * 0.015f, h * 0.14f)
                    lineTo(cx + w * 0.015f, h * 0.14f)
                    lineTo(cx + w * 0.09f, horizon)
                    close()
                }
                drawPath(tower, silDark)
                if (silhouette == LandmarkSilhouette.CLOCK_TOWER) {
                    drawCircle(Color(0xFFFEF08A), radius = 8.dp.toPx(), center = Offset(cx, h * 0.36f))
                }
            }
        }

        // Subtle shimmer sweep across background while image loads
        val shimmerX = w * shimmerShift
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.09f), Color.Transparent),
                startX = shimmerX - w * 0.22f,
                endX = shimmerX + w * 0.22f,
            ),
            topLeft = Offset.Zero,
            size = size,
        )

        drawLine(
            color = scheme.primary.copy(alpha = 0.50f),
            start = Offset(0f, horizon),
            end = Offset(w, horizon),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/**
 * Shared speed-quiz stage for ATLAS BLITZ (Flags & Capitals) and SONG BLITZ (Music Trivia).
 */
@Composable
internal fun QuizBlitzGameStage(state: ArcadeMatchState) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val isReveal = state.stage == ArcadeStage.ROUND_REVEAL
    val actingPlayer = if (state.playMode == ArcadePlayMode.PASS_AND_PLAY) {
        state.activeTurnPlayer
    } else {
        state.players.firstOrNull { it.isYou } ?: state.players.firstOrNull()
    }
    val mySubmission = actingPlayer?.let { p -> state.quizSubmissions.firstOrNull { it.playerId == p.playerId } }

    val promptText: String
    val badgeLabel: String
    val heroFlag: String?
    val options: List<String>
    val correctIndex: Int

    if (state.gameType == ArcadeGameType.ATLAS_BLITZ) {
        val q = state.currentFlagQuestion ?: return
        promptText = q.prompt
        badgeLabel = q.region
        heroFlag = q.flag
        options = q.options
        correctIndex = q.correctIndex
    } else {
        val q = state.currentSongQuestion ?: return
        promptText = q.prompt
        badgeLabel = q.category
        heroFlag = null
        options = q.options
        correctIndex = q.correctIndex
    }

    val progress by animateFloatAsState(
        targetValue = (state.secondsRemaining / 15f).coerceIn(0f, 1f),
        animationSpec = tween(350),
        label = "quizTimer",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!isReveal) {
            LinearProgressIndicator(
                progress = { progress },
                color = if (state.secondsRemaining <= 5) scheme.error else scheme.primary,
                trackColor = scheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
            )
        }

        // Player live status pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.players.forEach { p ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(scheme.surfaceContainer)
                        .border(0.75.dp, Color(p.colorArgb).copy(alpha = 0.65f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(p.colorArgb)),
                    )
                    Text(
                        text = "${p.name}: ${p.totalPoints}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                    )
                    if (p.streak >= 2) {
                        Icon(
                            imageVector = Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            tint = Color(0xFFF97316),
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    if (p.hasAnsweredCurrentRound && !isReveal) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }

        // Question Hero Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(scheme.primaryContainer.copy(alpha = 0.72f), scheme.surfaceContainer),
                    ),
                )
                .border(1.dp, scheme.outline.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Badge(badgeLabel)
            if (heroFlag != null) {
                Text(
                    text = heroFlag,
                    fontSize = 68.sp,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            Text(
                text = promptText,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }

        // 4 Answer Options
        options.forEachIndexed { idx, label ->
            val pickedThis = mySubmission?.choiceIndex == idx
            val isCorrectOption = idx == correctIndex
            val bg = when {
                isReveal && isCorrectOption -> Color(0xFF16A34A).copy(alpha = 0.22f)
                isReveal && pickedThis && !isCorrectOption -> scheme.error.copy(alpha = 0.20f)
                pickedThis -> scheme.primaryContainer
                else -> scheme.surfaceContainer
            }
            val border = when {
                isReveal && isCorrectOption -> Color(0xFF16A34A)
                isReveal && pickedThis && !isCorrectOption -> scheme.error
                pickedThis -> scheme.primary
                else -> scheme.outline.copy(alpha = 0.6f)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .border(1.25.dp, border, RoundedCornerShape(14.dp))
                    .clickable(enabled = !isReveal && mySubmission == null) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        PartyArcadeController.submitQuizChoice(idx)
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (isReveal) {
                    val voters = state.quizSubmissions.filter { it.choiceIndex == idx }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        voters.forEach { v ->
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(v.colorArgb)),
                            )
                        }
                    }
                }
            }
        }

        if (isReveal) {
            Button(
                onClick = { PartyArcadeController.nextRound() },
                shape = RoundedCornerShape(percent = 50),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text(
                    text = if (state.hasNextRound) "Next Question" else "See Final Podium",
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * VIBE SYNC: Play WITH each other — match wavelengths on the current song's mood slider & vibe tag!
 */
@Composable
internal fun VibeSyncGameStage(state: ArcadeMatchState) {
    val prompt = state.currentVibePrompt ?: return
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val isReveal = state.stage == ArcadeStage.ROUND_REVEAL
    val actingPlayer = if (state.playMode == ArcadePlayMode.PASS_AND_PLAY) {
        state.activeTurnPlayer
    } else {
        state.players.firstOrNull { it.isYou } ?: state.players.firstOrNull()
    }
    val alreadySubmitted = actingPlayer != null &&
        state.vibeSubmissions.any { it.playerId == actingPlayer.playerId }

    var sliderPos by remember(state.roundIndex, actingPlayer?.playerId) { mutableFloatStateOf(50f) }
    val presetWords = remember { listOf("Electric", "Dreamy", "Midnight", "Iconic", "Hype", "Chill") }
    var selectedWord by remember(state.roundIndex, actingPlayer?.playerId) { mutableStateOf(presetWords.first()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.linearGradient(
                        listOf(scheme.primaryContainer.copy(alpha = 0.8f), scheme.surfaceContainer),
                    ),
                )
                .border(1.dp, scheme.outline.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Badge("CREW WAVELENGTH")
            Text(
                text = prompt.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = scheme.onSurface,
            )
            Text(
                text = prompt.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        }

        if (!isReveal) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainer)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "${sliderPos.roundToInt()}%",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = scheme.primary,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                Slider(
                    value = sliderPos,
                    onValueChange = { sliderPos = it },
                    valueRange = 0f..100f,
                    enabled = !alreadySubmitted,
                    colors = SliderDefaults.colors(
                        thumbColor = scheme.primary,
                        activeTrackColor = scheme.primary,
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(prompt.leftLabel, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    Text(prompt.rightLabel, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                }

                Text(
                    text = "Pick a 1-word vibe tag",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presetWords.forEach { word ->
                        val active = selectedWord == word
                        Box(
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) scheme.primary else scheme.surfaceContainerHigh)
                                .clickable(enabled = !alreadySubmitted) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedWord = word
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = word,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) scheme.onPrimary else scheme.onSurface,
                            )
                        }
                    }
                }
            }

            if (alreadySubmitted) {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        PartyArcadeController.revealRound()
                    },
                    shape = RoundedCornerShape(percent = 50),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Text("Reveal Crew Wavelength Now", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        PartyArcadeController.submitVibe(sliderPos.roundToInt(), selectedWord)
                    },
                    shape = RoundedCornerShape(percent = 50),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text("Lock In Vibe (${sliderPos.roundToInt()}%)", fontWeight = FontWeight.Bold)
                }
            }
        } else {
            val avg = if (state.vibeSubmissions.isNotEmpty()) {
                state.vibeSubmissions.map { it.percent }.average().roundToInt()
            } else {
                50
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainer)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Party Wavelength Average: $avg%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary,
                )
                state.vibeSubmissions.forEach { sub ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(sub.colorArgb)),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "${sub.playerName} · ${sub.percent}%",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "Tag: \"${sub.vibeWord}\"",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "+${sub.points} pts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = scheme.primary,
                        )
                    }
                }
            }

            Button(
                onClick = { PartyArcadeController.nextRound() },
                shape = RoundedCornerShape(percent = 50),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(
                    text = if (state.hasNextRound) "Next Vibe Check" else "View Final Podium",
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

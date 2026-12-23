package com.music.bitchord.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.music.bitchord.data.listentogether.GeoMath
import com.music.bitchord.data.listentogether.PartyArcadeData
import com.music.bitchord.data.listentogether.WorldCountry
import com.music.bitchord.data.listentogether.WorldLandmark
import com.music.bitchord.data.listentogether.WorldPinGuess
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val MAP_LAT_MAX = 82.0
private const val MAP_LAT_MIN = -58.0
private const val MAP_MIN_ZOOM = 1.0f
private const val MAP_MAX_ZOOM = 10.0f

/**
 * Interactive pinch-zoomable, pannable world map Canvas with:
 * - Theme-synced ocean depth gradient, lat/lon graticule & subtle compass rose
 * - Detailed vector continents & islands with soft coastal glow
 * - Quick country search & smooth camera fly-to
 * - Precision center crosshair reticle + 1-tap "Pin Crosshair" drop button
 * - Live corner 2.8x magnifying zoom lens (loupe) while touching or fine-aiming
 * - Zoom-progressive country names with anti-overlap culling & tapped country highlight
 * - Sequential flight-arc reveal animation with km + mi tags & safe canvas-clamped labels
 */
@Composable
fun WorldMapCanvas(
    pendingLat: Double?,
    pendingLon: Double?,
    revealTarget: WorldLandmark?,
    guesses: List<WorldPinGuess>,
    interactive: Boolean,
    onMapTap: (lat: Double, lon: Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var activeRegionId by remember { mutableStateOf("world") }
    var highlightedCountryCode by remember { mutableStateOf<String?>(null) }

    // Country Search state
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val searchResults by remember(searchQuery) {
        derivedStateOf { PartyArcadeData.searchCountries(searchQuery, limit = 7) }
    }

    // Active touch pointer (drives corner precision zoom loupe & slide-aiming when unzoomed)
    var touchPoint by remember { mutableStateOf<Offset?>(null) }
    var isUnzoomedSliding by remember { mutableStateOf(false) }

    // Single coordinated camera animation Job to prevent parallel Animatable races
    var cameraJob by remember { mutableStateOf<Job?>(null) }
    val animProgress = remember { Animatable(0f) }

    val pulseTransition = rememberInfiniteTransition(label = "pinPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pinPulseScale",
    )
    val revealProgress by animateFloatAsState(
        targetValue = if (revealTarget != null) 1f else 0f,
        animationSpec = tween(950, easing = FastOutSlowInEasing),
        label = "geoRevealProgress",
    )

    val textMeasurer = rememberTextMeasurer()

    val oceanTop = remember(scheme, isDark) {
        if (isDark) lerp(Color(0xFF061321), scheme.primaryContainer, 0.28f)
        else lerp(Color(0xFFD5ECFC), scheme.primaryContainer, 0.25f)
    }
    val oceanMid = remember(scheme, isDark) {
        if (isDark) lerp(Color(0xFF0A1D32), scheme.surface, 0.22f)
        else lerp(Color(0xFFC4E3FA), scheme.surface, 0.18f)
    }
    val oceanBottom = remember(scheme, isDark) {
        if (isDark) lerp(Color(0xFF071525), scheme.surface, 0.40f)
        else lerp(Color(0xFFB5D8F5), scheme.surface, 0.35f)
    }
    val landFill = remember(scheme, isDark) {
        if (isDark) lerp(Color(0xFF1D3349), scheme.primaryContainer, 0.26f)
        else lerp(Color(0xFFF6F1E6), scheme.surfaceContainerLowest, 0.45f)
    }
    val landCoastGlow = remember(scheme, isDark) {
        scheme.primary.copy(alpha = if (isDark) 0.20f else 0.18f)
    }
    val landStroke = remember(scheme, isDark) {
        scheme.primary.copy(alpha = if (isDark) 0.56f else 0.62f)
    }
    val gridColor = remember(scheme, isDark) {
        if (isDark) Color.White.copy(alpha = 0.065f) else Color.Black.copy(alpha = 0.065f)
    }
    val labelTextColor = remember(isDark) {
        if (isDark) Color(0xFFEAF2FA).copy(alpha = 0.90f) else Color(0xFF172636).copy(alpha = 0.90f)
    }
    val labelPillColor = remember(isDark) {
        if (isDark) Color(0xFF08121E).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.80f)
    }

    val tappedCountry = remember(pendingLat, pendingLon) {
        if (pendingLat != null && pendingLon != null) {
            PartyArcadeData.nearestCountry(pendingLat, pendingLon)
        } else {
            null
        }
    }

    fun screenToLatLon(screenPoint: Offset, z: Float, p: Offset, size: IntSize): Pair<Double, Double> {
        val w = size.width.toFloat().coerceAtLeast(1f)
        val h = size.height.toFloat().coerceAtLeast(1f)
        val cx = w / 2f
        val cy = h / 2f
        val mapX = (screenPoint.x - cx - p.x) / z + cx
        val mapY = (screenPoint.y - cy - p.y) / z + cy
        val lon = ((mapX / w) * 360.0 - 180.0).coerceIn(-180.0, 180.0)
        val lat = (MAP_LAT_MAX - (mapY / h) * (MAP_LAT_MAX - MAP_LAT_MIN))
            .coerceIn(MAP_LAT_MIN, MAP_LAT_MAX)
        return lat to lon
    }

    // Current map crosshair center in geographic coordinates
    val crosshairLatLon by remember {
        derivedStateOf {
            if (canvasSize.width > 0 && canvasSize.height > 0) {
                screenToLatLon(
                    Offset(canvasSize.width / 2f, canvasSize.height / 2f),
                    zoom,
                    pan,
                    canvasSize,
                )
            } else {
                18.0 to 8.0
            }
        }
    }

    val crosshairCountry by remember {
        derivedStateOf {
            PartyArcadeData.nearestCountry(crosshairLatLon.first, crosshairLatLon.second)
        }
    }

    fun clampPan(rawPan: Offset, z: Float, size: IntSize): Offset {
        if (size.width <= 0 || size.height <= 0) return Offset.Zero
        val maxX = (((size.width * z) - size.width) / 2f).coerceAtLeast(0f)
        val maxY = (((size.height * z) - size.height) / 2f).coerceAtLeast(0f)
        return Offset(
            x = rawPan.x.coerceIn(-maxX, maxX),
            y = rawPan.y.coerceIn(-maxY, maxY),
        )
    }

    fun animateCameraTo(targetLat: Double, targetLon: Double, targetZoom: Float, regionId: String) {
        activeRegionId = regionId
        val w = canvasSize.width.toFloat()
        val h = canvasSize.height.toFloat()
        val clampedZoom = targetZoom.coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
        if (w <= 0f || h <= 0f) {
            zoom = clampedZoom
            pan = Offset.Zero
            return
        }
        val cx = w / 2f
        val cy = h / 2f
        val baseX = ((targetLon + 180.0) / 360.0 * w).toFloat()
        val baseY = ((MAP_LAT_MAX - targetLat) / (MAP_LAT_MAX - MAP_LAT_MIN) * h).toFloat()
        val rawPan = Offset(
            x = -((baseX - cx) * clampedZoom),
            y = -((baseY - cy) * clampedZoom),
        )
        val clamped = clampPan(rawPan, clampedZoom, canvasSize)

        val startZoom = zoom
        val startPan = pan
        cameraJob?.cancel()
        cameraJob = scope.launch {
            animProgress.snapTo(0f)
            animProgress.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) {
                val t = value
                zoom = lerp(startZoom, clampedZoom, t)
                pan = Offset(
                    x = lerp(startPan.x, clamped.x, t),
                    y = lerp(startPan.y, clamped.y, t),
                )
            }
        }
    }

    fun flyToCountry(country: WorldCountry) {
        highlightedCountryCode = country.code
        searchOpen = false
        searchQuery = ""
        keyboard?.hide()
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        animateCameraTo(country.lat, country.lon, 4.2f, "country_${country.code}")
    }

    // Automatically re-frame onto reveal target so players see the pin + flight arc clearly
    LaunchedEffect(revealTarget?.id, canvasSize) {
        if (revealTarget != null && canvasSize.width > 0) {
            searchOpen = false
            touchPoint = null
            isUnzoomedSliding = false
            val closest = guesses.minByOrNull { it.distanceKm }
            val focusLat = if (closest != null) (revealTarget.lat + closest.lat) / 2.0 else revealTarget.lat
            val focusLon = if (closest != null) (revealTarget.lon + closest.lon) / 2.0 else revealTarget.lon
            val spreadKm = closest?.distanceKm ?: 1200.0
            val idealZoom = when {
                spreadKm < 600.0 -> 3.0f
                spreadKm < 2400.0 -> 2.15f
                spreadKm < 5500.0 -> 1.55f
                else -> 1.08f
            }
            animateCameraTo(focusLat, focusLon, idealZoom, "reveal")
        } else if (revealTarget == null && activeRegionId == "reveal") {
            highlightedCountryCode = null
            animateCameraTo(18.0, 8.0, 1.0f, "world")
        }
    }

    fun adjustZoom(factor: Float) {
        cameraJob?.cancel()
        activeRegionId = "custom"
        val prevZoom = zoom.coerceAtLeast(MAP_MIN_ZOOM)
        val nextZoom = (prevZoom * factor).coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
        val ratio = nextZoom / prevZoom
        zoom = nextZoom
        pan = clampPan(pan * ratio, nextZoom, canvasSize)
    }

    val liveLoupeFocus: Pair<Double, Double>? by remember(touchPoint, isUnzoomedSliding, interactive, revealTarget, zoom, pan, canvasSize) {
        derivedStateOf {
            val tp = touchPoint
            if (!interactive || revealTarget != null || tp == null || canvasSize.width <= 0) {
                null
            } else if (zoom <= 1.04f || isUnzoomedSliding) {
                screenToLatLon(tp, zoom, pan, canvasSize)
            } else {
                crosshairLatLon
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(oceanTop, oceanMid, oceanBottom)))
            .border(1.dp, scheme.outline.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
            .onSizeChanged { canvasSize = it }
            .pointerInput(interactive) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    cameraJob?.cancel()
                    val startPos = down.position
                    var totalMoved = 0f
                    var multiTouch = false
                    var lastSinglePos = down.position
                    val startedUnzoomed = zoom <= 1.04f
                    if (interactive) {
                        touchPoint = down.position
                        isUnzoomedSliding = false
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            multiTouch = true
                            touchPoint = null
                            isUnzoomedSliding = false
                            activeRegionId = "custom"
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val prevZoom = zoom.coerceAtLeast(MAP_MIN_ZOOM)
                            val nextZoom = (prevZoom * zoomChange).coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
                            val appliedZoom = nextZoom / prevZoom
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val nextPan = (pan + panChange) * appliedZoom + (centroid - center) * (1f - appliedZoom)
                            zoom = nextZoom
                            pan = clampPan(nextPan, nextZoom, size)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (pressed.size == 1) {
                            val change = pressed.first()
                            val delta = change.position - lastSinglePos
                            lastSinglePos = change.position
                            totalMoved += delta.getDistance()
                            if (interactive) {
                                touchPoint = change.position
                            }
                            if (totalMoved > 10f) {
                                if (!startedUnzoomed && zoom > 1.04f) {
                                    activeRegionId = "custom"
                                    pan = clampPan(pan + delta, zoom, size)
                                    change.consume()
                                } else if (interactive) {
                                    // Unzoomed precision slide-aiming with the magnifying loupe
                                    isUnzoomedSliding = true
                                    change.consume()
                                }
                            }
                        }
                    }

                    val releasePos = lastSinglePos
                    touchPoint = null
                    val wasSlidingPin = isUnzoomedSliding
                    isUnzoomedSliding = false

                    if (interactive && !multiTouch && (totalMoved < 12f || wasSlidingPin) && size.width > 0 && size.height > 0) {
                        val pickPoint = if (wasSlidingPin) releasePos else startPos
                        val (lat, lon) = screenToLatLon(pickPoint, zoom, pan, size)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onMapTap(lat, lon)
                    }
                }
            },
    ) {
        // Primary Interactive Map Canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            drawWorldMapScene(
                canvasW = w,
                canvasH = h,
                zoom = zoom,
                pan = pan,
                scheme = scheme,
                oceanColor = null,
                landFill = landFill,
                landCoastGlow = landCoastGlow,
                landStroke = landStroke,
                gridColor = gridColor,
                labelTextColor = labelTextColor,
                labelPillColor = labelPillColor,
                textMeasurer = textMeasurer,
                highlightedCode = highlightedCountryCode ?: tappedCountry?.code,
                revealTarget = revealTarget,
            )

            // Compass rose watermark in bottom-right
            val roseCenter = Offset(w - 28.dp.toPx(), h - 28.dp.toPx())
            val roseRadius = 15.dp.toPx()
            drawCircle(
                color = scheme.primary.copy(alpha = 0.14f),
                radius = roseRadius,
                center = roseCenter,
                style = Stroke(width = 1.dp.toPx()),
            )
            for (deg in 0 until 360 step 90) {
                val rad = Math.toRadians(deg.toDouble())
                val tip = Offset(
                    roseCenter.x + (cos(rad) * roseRadius * 1.15f).toFloat(),
                    roseCenter.y + (sin(rad) * roseRadius * 1.15f).toFloat(),
                )
                drawLine(scheme.primary.copy(alpha = 0.22f), roseCenter, tip, strokeWidth = 1.2.dp.toPx())
            }

            fun project(lat: Double, lon: Double): Offset {
                val cx = w / 2f
                val cy = h / 2f
                val baseX = ((lon + 180.0) / 360.0 * w).toFloat()
                val baseY = ((MAP_LAT_MAX - lat) / (MAP_LAT_MAX - MAP_LAT_MIN) * h).toFloat()
                return Offset(
                    x = (baseX - cx) * zoom + cx + pan.x,
                    y = (baseY - cy) * zoom + cy + pan.y,
                )
            }

            // Reveal Mode: Sequential geodesic flight arcs + moving beacon + target & player pins
            if (revealTarget != null) {
                val targetPt = project(revealTarget.lat, revealTarget.lon)

                guesses.forEachIndexed { idx, g ->
                    val staggerStart = (idx * 0.14f).coerceAtMost(0.45f)
                    val localT = ((revealProgress - staggerStart) / (1f - staggerStart)).coerceIn(0f, 1f)
                    val guessPt = project(g.lat, g.lon)
                    val ctrlPt = Offset(
                        x = (guessPt.x + targetPt.x) / 2f,
                        y = (guessPt.y + targetPt.y) / 2f - abs(guessPt.x - targetPt.x) * 0.18f,
                    )
                    val oneMinusT = 1f - localT
                    val arcEnd = Offset(
                        x = oneMinusT * oneMinusT * guessPt.x + 2f * oneMinusT * localT * ctrlPt.x + localT * localT * targetPt.x,
                        y = oneMinusT * oneMinusT * guessPt.y + 2f * oneMinusT * localT * ctrlPt.y + localT * localT * targetPt.y,
                    )
                    val partialCtrl = Offset(
                        x = oneMinusT * guessPt.x + localT * ctrlPt.x,
                        y = oneMinusT * guessPt.y + localT * ctrlPt.y,
                    )

                    val pinColor = Color(g.colorArgb)
                    val arc = Path().apply {
                        moveTo(guessPt.x, guessPt.y)
                        quadraticTo(partialCtrl.x, partialCtrl.y, arcEnd.x, arcEnd.y)
                    }
                    drawPath(
                        path = arc,
                        color = pinColor.copy(alpha = 0.92f),
                        style = Stroke(
                            width = if (g.isClosestWinner) 3.2.dp.toPx() else 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 7f)),
                        ),
                    )

                    if (localT in 0.05f..0.97f) {
                        drawCircle(Color.White, radius = 4.5.dp.toPx(), center = arcEnd)
                        drawCircle(pinColor, radius = 3.dp.toPx(), center = arcEnd)
                    }

                    drawCircle(Color.White, radius = 7.5.dp.toPx(), center = guessPt)
                    drawCircle(pinColor, radius = 5.2.dp.toPx(), center = guessPt)

                    val tagText = "${g.playerName.substringBefore(' ')} · ${GeoMath.formatDistance(g.distanceKm)}"
                    val tagLayout = textMeasurer.measure(
                        tagText,
                        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White),
                    )
                    // Safe bounds clamp (prevents IllegalArgumentException on small widths)
                    val maxTx = (w - tagLayout.size.width - 14f).coerceAtLeast(6f)
                    val maxTy = (h - tagLayout.size.height - 10f).coerceAtLeast(6f)
                    val tx = (guessPt.x - tagLayout.size.width / 2f).coerceIn(6f, maxTx)
                    val ty = (guessPt.y + 10.dp.toPx()).coerceIn(6f, maxTy)
                    drawRoundRect(
                        color = pinColor.copy(alpha = 0.94f),
                        topLeft = Offset(tx - 5.dp.toPx(), ty - 2.dp.toPx()),
                        size = Size(tagLayout.size.width + 10.dp.toPx(), tagLayout.size.height + 4.dp.toPx()),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                    )
                    drawText(tagLayout, topLeft = Offset(tx, ty))
                }

                // Target Landmark Beacon
                drawCircle(
                    color = Color(0xFF22C55E).copy(alpha = 0.28f * (2f - pulseScale).coerceIn(0f, 1f)),
                    radius = (17.dp * pulseScale).toPx(),
                    center = targetPt,
                )
                drawCircle(Color.White, radius = 9.5.dp.toPx(), center = targetPt)
                drawCircle(Color(0xFF16A34A), radius = 6.8.dp.toPx(), center = targetPt)

                val targetLabel = "🎯 ${revealTarget.name}"
                val targetLayout = textMeasurer.measure(
                    targetLabel,
                    style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = Color.White),
                )
                val maxLx = (w - targetLayout.size.width - 16f).coerceAtLeast(6f)
                val maxLy = (h - targetLayout.size.height - 12f).coerceAtLeast(6f)
                val lx = (targetPt.x - targetLayout.size.width / 2f).coerceIn(6f, maxLx)
                val ly = (targetPt.y - targetLayout.size.height - 16.dp.toPx()).coerceIn(6f, maxLy)
                drawRoundRect(
                    color = Color(0xFF15803D),
                    topLeft = Offset(lx - 6.dp.toPx(), ly - 3.dp.toPx()),
                    size = Size(targetLayout.size.width + 12.dp.toPx(), targetLayout.size.height + 6.dp.toPx()),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                )
                drawText(targetLayout, topLeft = Offset(lx, ly))
            } else {
                // Active player teardrop-radar beacon for currently selected pin
                if (pendingLat != null && pendingLon != null) {
                    val pinPt = project(pendingLat, pendingLon)
                    drawCircle(
                        color = scheme.primary.copy(alpha = 0.28f * (2f - pulseScale).coerceIn(0f, 1f)),
                        radius = (16.dp * pulseScale).toPx(),
                        center = pinPt,
                    )
                    drawCircle(
                        color = scheme.primary.copy(alpha = 0.16f),
                        radius = 12.dp.toPx(),
                        center = pinPt,
                    )
                    drawCircle(Color.White, radius = 9.dp.toPx(), center = pinPt)
                    drawCircle(scheme.primary, radius = 6.2.dp.toPx(), center = pinPt)
                }

                // Precision Center Crosshair Reticle (when interactive)
                if (interactive) {
                    val reticleCenter = Offset(w / 2f, h / 2f)
                    val outerR = 13.dp.toPx()
                    val armLen = 7.dp.toPx()
                    val gap = 4.dp.toPx()
                    val reticleColor = if (isDark) Color.White.copy(alpha = 0.84f) else scheme.primary.copy(alpha = 0.88f)
                    drawCircle(
                        color = reticleColor.copy(alpha = 0.22f),
                        radius = outerR,
                        center = reticleCenter,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    drawLine(
                        color = reticleColor,
                        start = Offset(reticleCenter.x - outerR - armLen * 0.4f, reticleCenter.y),
                        end = Offset(reticleCenter.x - gap, reticleCenter.y),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = reticleColor,
                        start = Offset(reticleCenter.x + gap, reticleCenter.y),
                        end = Offset(reticleCenter.x + outerR + armLen * 0.4f, reticleCenter.y),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = reticleColor,
                        start = Offset(reticleCenter.x, reticleCenter.y - outerR - armLen * 0.4f),
                        end = Offset(reticleCenter.x, reticleCenter.y - gap),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = reticleColor,
                        start = Offset(reticleCenter.x, reticleCenter.y + gap),
                        end = Offset(reticleCenter.x, reticleCenter.y + outerR + armLen * 0.4f),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = scheme.primary,
                        radius = 2.2.dp.toPx(),
                        center = reticleCenter,
                    )
                }
            }
        }

        // Top Bar: Region Quick-Jump Pills + Country Search Trigger OR Expanded Country Search Panel
        if (revealTarget == null) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(start = 8.dp, top = 8.dp, end = 60.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!searchOpen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Country Search trigger pill
                        Row(
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .clip(RoundedCornerShape(50))
                                .background(scheme.primaryContainer.copy(alpha = 0.94f))
                                .border(0.75.dp, scheme.primary.copy(alpha = 0.7f), RoundedCornerShape(50))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    searchOpen = true
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("world_map_country_search_open"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search country",
                                tint = scheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Find Country",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onPrimaryContainer,
                            )
                        }

                        PartyArcadeData.MAP_REGION_PRESETS.forEach { preset ->
                            val selected = activeRegionId == preset.id
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (selected) scheme.primary.copy(alpha = 0.94f)
                                        else scheme.surface.copy(alpha = 0.88f),
                                    )
                                    .border(
                                        width = 0.75.dp,
                                        color = if (selected) scheme.primary else scheme.outline.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(50),
                                    )
                                    .clickable {
                                        highlightedCountryCode = null
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        animateCameraTo(preset.centerLat, preset.centerLon, preset.zoom, preset.id)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .testTag("world_map_region_${preset.id}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) scheme.onPrimary else scheme.onSurface,
                                )
                            }
                        }
                    }
                } else {
                    // Expanded Country Search Input + Quick Results
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 360.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(scheme.surface.copy(alpha = 0.96f))
                            .border(1.dp, scheme.primary.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surfaceContainerHigh)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                cursorBrush = SolidColor(scheme.primary),
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    color = scheme.onSurface,
                                    fontWeight = FontWeight.Medium,
                                ),
                                decorationBox = { inner ->
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Type country or continent (e.g. Switzerland, Asia)…",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    inner()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("world_map_country_search_input"),
                            )
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        searchOpen = false
                                        searchQuery = ""
                                        keyboard?.hide()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close country search",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        if (searchResults.isEmpty()) {
                            Text(
                                text = "No matching country found. Try a broader name or region.",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 160.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                searchResults.forEach { country ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(scheme.surfaceContainerLow)
                                            .clickable { flyToCountry(country) }
                                            .padding(horizontal = 10.dp, vertical = 7.dp)
                                            .testTag("world_map_country_result_${country.code}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "${country.flag} ${country.name}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (country.continent.isNotBlank()) {
                                            Text(
                                                text = country.continent,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top-right Zoom Controls (+ / - / Reset)
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MapZoomButton(
                icon = Icons.Rounded.Add,
                contentDescription = "Zoom in",
                onClick = { adjustZoom(1.5f) },
            )
            MapZoomButton(
                icon = Icons.Rounded.Remove,
                contentDescription = "Zoom out",
                onClick = { adjustZoom(1f / 1.5f) },
            )
            if (zoom > 1.05f) {
                MapZoomButton(
                    icon = Icons.Rounded.MyLocation,
                    contentDescription = "Reset map zoom",
                    onClick = {
                        highlightedCountryCode = null
                        animateCameraTo(18.0, 8.0, 1.0f, "world")
                    },
                )
            }
        }

        // Corner 2.8x Magnifying Zoom Loupe (visible while finger is down / aiming)
        AnimatedVisibility(
            visible = liveLoupeFocus != null && !searchOpen,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 10.dp, top = 48.dp),
        ) {
            val focus = liveLoupeFocus
            if (focus != null && canvasSize.width > 0 && canvasSize.height > 0) {
                val loupeSize = 108.dp
                val loupeZoom = (zoom * 2.65f).coerceIn(2.65f, 18.0f)
                val nearest = remember(focus) {
                    PartyArcadeData.nearestCountry(focus.first, focus.second)
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(loupeSize)
                            .clip(CircleShape)
                            .background(Brush.verticalGradient(listOf(oceanTop, oceanMid, oceanBottom)))
                            .border(2.2.dp, scheme.primary, CircleShape),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val mapW = canvasSize.width.toFloat().coerceAtLeast(1f)
                            val mapH = canvasSize.height.toFloat().coerceAtLeast(1f)
                            val loupeRadius = size.minDimension / 2f
                            val focusBaseX = ((focus.second + 180.0) / 360.0 * mapW).toFloat()
                            val focusBaseY = ((MAP_LAT_MAX - focus.first) / (MAP_LAT_MAX - MAP_LAT_MIN) * mapH).toFloat()

                            fun projectLoupe(lat: Double, lon: Double): Offset {
                                val bx = ((lon + 180.0) / 360.0 * mapW).toFloat()
                                val by = ((MAP_LAT_MAX - lat) / (MAP_LAT_MAX - MAP_LAT_MIN) * mapH).toFloat()
                                return Offset(
                                    x = (bx - focusBaseX) * loupeZoom + loupeRadius,
                                    y = (by - focusBaseY) * loupeZoom + loupeRadius,
                                )
                            }

                            drawWorldMapCustomProjection(
                                canvasW = size.width,
                                canvasH = size.height,
                                zoom = loupeZoom,
                                landFill = landFill,
                                landCoastGlow = landCoastGlow,
                                landStroke = landStroke,
                                gridColor = gridColor,
                                labelTextColor = labelTextColor,
                                labelPillColor = labelPillColor,
                                scheme = scheme,
                                textMeasurer = textMeasurer,
                                highlightedCode = nearest.code,
                                projectFn = ::projectLoupe,
                            )

                            // Loupe precision crosshair tip
                            val c = Offset(size.width / 2f, size.height / 2f)
                            drawLine(
                                color = scheme.primary.copy(alpha = 0.85f),
                                start = Offset(c.x - 12.dp.toPx(), c.y),
                                end = Offset(c.x - 3.dp.toPx(), c.y),
                                strokeWidth = 1.4.dp.toPx(),
                            )
                            drawLine(
                                color = scheme.primary.copy(alpha = 0.85f),
                                start = Offset(c.x + 3.dp.toPx(), c.y),
                                end = Offset(c.x + 12.dp.toPx(), c.y),
                                strokeWidth = 1.4.dp.toPx(),
                            )
                            drawLine(
                                color = scheme.primary.copy(alpha = 0.85f),
                                start = Offset(c.x, c.y - 12.dp.toPx()),
                                end = Offset(c.x, c.y - 3.dp.toPx()),
                                strokeWidth = 1.4.dp.toPx(),
                            )
                            drawLine(
                                color = scheme.primary.copy(alpha = 0.85f),
                                start = Offset(c.x, c.y + 3.dp.toPx()),
                                end = Offset(c.x, c.y + 12.dp.toPx()),
                                strokeWidth = 1.4.dp.toPx(),
                            )
                            drawCircle(Color.White, radius = 3.2.dp.toPx(), center = c)
                            drawCircle(scheme.primary, radius = 2.dp.toPx(), center = c)
                        }
                    }
                    Text(
                        text = "${nearest.flag} ${nearest.name}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(scheme.primary.copy(alpha = 0.94f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // Bottom HUD: Active Pin / Crosshair Status + 1-Tap "Drop at Crosshair" Pill
        val statusText = when {
            revealTarget != null -> "${revealTarget.flag} ${revealTarget.city}, ${revealTarget.country}"
            pendingLat != null && pendingLon != null && tappedCountry != null ->
                "Pinned: ${tappedCountry.flag} ${tappedCountry.name} · ${GeoMath.formatLatLon(pendingLat, pendingLon)}"
            else -> "Aim: ${crosshairCountry.flag} ${crosshairCountry.name} (${"%.1fx".format(zoom)})"
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surface.copy(alpha = 0.92f))
                    .border(0.75.dp, scheme.outline.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Place,
                    contentDescription = null,
                    tint = if (revealTarget != null) Color(0xFF16A34A) else scheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (interactive && revealTarget == null) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.primary.copy(alpha = 0.95f))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onMapTap(crosshairLatLon.first, crosshairLatLon.second)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("world_map_pin_crosshair_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GpsFixed,
                        contentDescription = "Drop pin at crosshair",
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Drop Crosshair",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimary,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawWorldMapScene(
    canvasW: Float,
    canvasH: Float,
    zoom: Float,
    pan: Offset,
    scheme: androidx.compose.material3.ColorScheme,
    oceanColor: Color?,
    landFill: Color,
    landCoastGlow: Color,
    landStroke: Color,
    gridColor: Color,
    labelTextColor: Color,
    labelPillColor: Color,
    textMeasurer: TextMeasurer,
    highlightedCode: String?,
    revealTarget: WorldLandmark?,
) {
    if (oceanColor != null) {
        drawRect(oceanColor)
    }
    val cx = canvasW / 2f
    val cy = canvasH / 2f
    fun project(lat: Double, lon: Double): Offset {
        val baseX = ((lon + 180.0) / 360.0 * canvasW).toFloat()
        val baseY = ((MAP_LAT_MAX - lat) / (MAP_LAT_MAX - MAP_LAT_MIN) * canvasH).toFloat()
        return Offset(
            x = (baseX - cx) * zoom + cx + pan.x,
            y = (baseY - cy) * zoom + cy + pan.y,
        )
    }
    drawWorldMapCustomProjection(
        canvasW = canvasW,
        canvasH = canvasH,
        zoom = zoom,
        landFill = landFill,
        landCoastGlow = landCoastGlow,
        landStroke = landStroke,
        gridColor = gridColor,
        labelTextColor = labelTextColor,
        labelPillColor = labelPillColor,
        scheme = scheme,
        textMeasurer = textMeasurer,
        highlightedCode = if (revealTarget == null) highlightedCode else null,
        projectFn = ::project,
    )
}

private fun DrawScope.drawWorldMapCustomProjection(
    canvasW: Float,
    canvasH: Float,
    zoom: Float,
    landFill: Color,
    landCoastGlow: Color,
    landStroke: Color,
    gridColor: Color,
    labelTextColor: Color,
    labelPillColor: Color,
    scheme: androidx.compose.material3.ColorScheme,
    textMeasurer: TextMeasurer,
    highlightedCode: String?,
    projectFn: (Double, Double) -> Offset,
) {
    // 1. Bathymetric graticule lines & Equator
    for (lonDeg in -150..150 step 30) {
        val x = projectFn(0.0, lonDeg.toDouble()).x
        if (x in -10f..(canvasW + 10f)) {
            drawLine(gridColor, Offset(x, 0f), Offset(x, canvasH), strokeWidth = 1.dp.toPx())
        }
    }
    for (latDeg in -30..60 step 30) {
        val y = projectFn(latDeg.toDouble(), 0.0).y
        if (y in -10f..(canvasH + 10f)) {
            val isEquator = latDeg == 0
            drawLine(
                color = if (isEquator) scheme.primary.copy(alpha = 0.28f) else gridColor,
                start = Offset(0f, y),
                end = Offset(canvasW, y),
                strokeWidth = if (isEquator) 1.3.dp.toPx() else 1.dp.toPx(),
                pathEffect = if (isEquator) PathEffect.dashPathEffect(floatArrayOf(12f, 10f)) else null,
            )
        }
    }

    // 2. Continent & island polygons with coastal glow
    PartyArcadeData.WORLD_MAP_CONTINENTS.forEach { polygon ->
        if (polygon.size >= 3) {
            val path = Path()
            polygon.forEachIndexed { idx, (lonF, latF) ->
                val p = projectFn(latF.toDouble(), lonF.toDouble())
                if (idx == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            path.close()
            drawPath(
                path = path,
                color = landCoastGlow,
                style = Stroke(
                    width = (3.4f * (1f + (zoom - 1f) * 0.05f).coerceAtMost(1.8f)).dp.toPx(),
                    join = StrokeJoin.Round,
                    cap = StrokeCap.Round,
                ),
            )
            drawPath(path, color = landFill)
            drawPath(
                path = path,
                color = landStroke,
                style = Stroke(
                    width = (1.15f * (1f + (zoom - 1f) * 0.08f).coerceAtMost(1.8f)).dp.toPx(),
                    join = StrokeJoin.Round,
                    cap = StrokeCap.Round,
                ),
            )
        }
    }

    // 3. Country labels (progressive by zoom with anti-overlap culling)
    val maxTier = when {
        zoom >= 2.25f -> 3
        zoom >= 1.4f -> 2
        else -> 1
    }
    val placedLabelRects = mutableListOf<Rect>()
    val labelStyle = TextStyle(
        fontSize = (9.5f + (zoom - 1f).coerceIn(0f, 3.0f) * 0.7f).sp,
        fontWeight = FontWeight.SemiBold,
        color = labelTextColor,
    )

    PartyArcadeData.WORLD_COUNTRIES.forEach { country ->
        val isHighlighted = highlightedCode == country.code
        if (country.tier <= maxTier || isHighlighted) {
            val pt = projectFn(country.lat, country.lon)
            if (pt.x in -30f..(canvasW + 30f) && pt.y in -20f..(canvasH + 20f)) {
                val label = if (zoom >= 1.7f || isHighlighted) "${country.flag} ${country.name}" else country.name
                val layout = textMeasurer.measure(label, style = labelStyle)
                val padH = 4.dp.toPx()
                val padV = 1.5.dp.toPx()
                val boxW = layout.size.width + padH * 2f
                val boxH = layout.size.height + padV * 2f
                val rect = Rect(
                    left = pt.x - boxW / 2f,
                    top = pt.y - boxH / 2f,
                    right = pt.x + boxW / 2f,
                    bottom = pt.y + boxH / 2f,
                )
                val overlaps = placedLabelRects.any { it.overlaps(rect.inflate(4f)) }
                if (!overlaps || isHighlighted) {
                    placedLabelRects += rect
                    drawRoundRect(
                        color = if (isHighlighted) scheme.primary.copy(alpha = 0.90f) else labelPillColor,
                        topLeft = Offset(rect.left, rect.top),
                        size = Size(rect.width, rect.height),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                    )
                    drawText(
                        textLayoutResult = layout,
                        color = if (isHighlighted) scheme.onPrimary else labelTextColor,
                        topLeft = Offset(rect.left + padH, rect.top + padV),
                    )
                }
            }
        }
    }
}

@Composable
private fun MapZoomButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(scheme.surface.copy(alpha = 0.92f))
                .border(0.75.dp, scheme.outline.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = scheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

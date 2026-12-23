package com.music.bitchord.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * One held row or card: where it sat on screen, and what it looked like.
 *
 * The picture is taken from the item's own drawing, so the menu it lifts
 * into shows exactly the thing that was held — a grid tile as a grid tile, a
 * search row as a search row — rather than a second, generic rendition of
 * the same song. It arrives a frame after the hold, which is why it is state.
 */
@Stable
class HeldItem internal constructor(
    /** The item's bounds in window coordinates. */
    val bounds: Rect,
) {
    var image: ImageBitmap? by mutableStateOf(null)
        internal set
}

/**
 * The last hold, for a menu that wants to lift the held item out of its list
 * rather than slide a sheet up from the bottom.
 *
 * Only a *hold* records anything. The ⋮ on the same row opens the same menu
 * through the same callback, and that path has to hang the menu off the button
 * instead (see [MenuAnchor]) — so the menu's host asks [consume] whether this
 * particular opening came from a finger held on an item, and gets null for
 * everything else.
 *
 * A single slot rather than state threaded through every list: only one item
 * can be held at a time, and the host reads it in the same call stack the hold
 * fired in. The timestamp is the guard against a hold whose host never asked —
 * Downloads' multi-select, or the desktop build — being claimed later by an
 * unrelated tap on a ⋮.
 */
object LongPressOrigin {
    private var held: HeldItem? = null
    private var recordedAt = 0L

    /**
     * The held item's bounds for as long as its picture is being taken, so
     * the ⋮ inside it can step out of the shot — see [leftOutOfHeldPicture].
     */
    internal var capturing: Rect? by mutableStateOf(null)

    internal fun record(item: HeldItem) {
        held = item
        recordedAt = System.nanoTime()
    }

    /** The item this opening was a hold on, or null when it wasn't a hold. */
    fun consume(): HeldItem? {
        val item = held?.takeIf { System.nanoTime() - recordedAt < FRESH_NANOS }
        held = null
        return item
    }

    private const val FRESH_NANOS = 500_000_000L
}

/**
 * [combinedClickable] that also tells [LongPressOrigin] what was held.
 *
 * Nothing is paid until a hold actually lands: the coordinates are kept by
 * reference, and the item's drawing is recorded once, on the frame after the
 * hold, into a layer that is turned into a bitmap and released. The recording
 * sits inside the click's own ripple, so the picture is of the item and not of
 * the press highlight over it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.longPressMenuClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    enabled: Boolean = true,
    liftPadding: PaddingValues = NoLiftPadding,
): Modifier {
    if (onLongClick == null) {
        return this.clickable(enabled = enabled, onClick = onClick)
    }
    val capture = remember { HoldCapture() }
    val longClick = {
        capture.node?.trigger(liftPadding)
        onLongClick()
    }
    return this
        .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = longClick)
        .then(LongPressCaptureElement(capture))
}

private class HoldCapture {
    var node: LongPressCaptureNode? = null
    var pending: HeldItem? = null
    var trimLeft = 0f
    var trimRight = 0f
}

private data class LongPressCaptureElement(
    val capture: HoldCapture,
) : ModifierNodeElement<LongPressCaptureNode>() {
    override fun create() = LongPressCaptureNode(capture)

    override fun update(node: LongPressCaptureNode) {
        node.bind(capture)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "longPressCapture"
    }
}

private class LongPressCaptureNode(
    private var capture: HoldCapture,
) : Modifier.Node(),
    DrawModifierNode,
    LayoutAwareModifierNode,
    CompositionLocalConsumerModifierNode {

    private var coordinates: LayoutCoordinates? = null

    override fun onAttach() {
        capture.node = this
    }

    override fun onDetach() {
        if (capture.node === this) capture.node = null
        coordinates = null
    }

    fun bind(next: HoldCapture) {
        if (capture !== next) {
            if (capture.node === this) capture.node = null
            capture = next
            capture.node = this
        }
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }

    fun trigger(liftPadding: PaddingValues) {
        val coords = coordinates?.takeIf { it.isAttached } ?: return
        val whole = Rect(coords.positionInWindow(), coords.size.toSize())
        val density = currentValueOf(LocalDensity)
        val layoutDirection = currentValueOf(LocalLayoutDirection)
        with(density) {
            capture.trimLeft = liftPadding.calculateLeftPadding(layoutDirection).toPx()
            capture.trimRight = liftPadding.calculateRightPadding(layoutDirection).toPx()
        }
        val item = HeldItem(
            Rect(whole.left + capture.trimLeft, whole.top, whole.right - capture.trimRight, whole.bottom),
        )
        LongPressOrigin.record(item)
        LongPressOrigin.capturing = item.bounds
        capture.pending = item
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val item = capture.pending ?: return
        capture.pending = null
        val graphicsContext = currentValueOf(LocalGraphicsContext)
        val layer = graphicsContext.createGraphicsLayer()
        val trimLeft = capture.trimLeft
        val width = (size.width - trimLeft - capture.trimRight).roundToInt().coerceAtLeast(1)
        layer.record(size = IntSize(width, size.height.roundToInt())) {
            translate(left = -trimLeft) { this@draw.drawContent() }
        }
        coroutineScope.launch {
            try {
                item.image = layer.toImageBitmap()
            } finally {
                graphicsContext.releaseGraphicsLayer(layer)
                if (LongPressOrigin.capturing == item.bounds) LongPressOrigin.capturing = null
            }
        }
    }
}

private val NoLiftPadding = PaddingValues()

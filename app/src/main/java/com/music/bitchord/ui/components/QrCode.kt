package com.music.bitchord.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Renders a crisp, camera-ready QR code off the main thread.
 *
 * Passes `0, 0` to ZXing so it returns the raw QR module matrix (e.g. 29×29)
 * rather than pre-scaling to a dense 256×256 bitmap. Each dark module is painted
 * as a solid contiguous square (with tiny sub-pixel overlap to prevent anti-aliased
 * hairline gaps), guaranteeing instant scanning on iOS and Android cameras even in
 * dim rooms or at sharp angles.
 */
@Composable
fun QrCode(
    content: String,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
    foreground: Color = Color.Black,
    background: Color = Color.White,
    quietZone: Dp = 16.dp,
) {
    val density = LocalDensity.current
    val sidePx = with(density) { (size - quietZone * 2).roundToPx() }.coerceAtLeast(128)

    val image by produceState<ImageBitmap?>(null, content, sidePx, foreground) {
        value = withContext(Dispatchers.Default) {
            renderQr(content, sidePx, foreground, density)
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(18.dp))
            .background(background)
            .padding(quietZone),
    ) {
        AnimatedVisibility(visible = image != null, enter = fadeIn()) {
            image?.let {
                Image(
                    bitmap = it,
                    contentDescription = "QR code",
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private fun renderQr(
    content: String,
    sidePx: Int,
    foreground: Color,
    density: Density,
): ImageBitmap? {
    if (sidePx <= 0 || content.isBlank()) return null
    val matrix = runCatching {
        QRCodeWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            // 0, 0 forces ZXing to return the exact raw module count (e.g. 29×29 or 33×33)
            // instead of upscaling to a fixed pixel grid that breaks module alignment.
            0,
            0,
            mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 0,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            ),
        )
    }.getOrNull() ?: return null

    val modules = matrix.width
    val rows = matrix.height
    if (modules <= 0 || rows <= 0) return null

    val image = ImageBitmap(sidePx, sidePx)
    val side = sidePx.toFloat()
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), Size(side, side)) {
        val cell = side / modules
        // Slight overlap (0.5px) removes white hairline seams between adjacent dark modules
        // caused by fractional pixel coordinates on high-DPI screens.
        val drawSize = cell + 0.5f
        for (y in 0 until rows) {
            for (x in 0 until modules) {
                if (!matrix.get(x, y)) continue
                drawRect(
                    color = foreground,
                    topLeft = Offset(x * cell, y * cell),
                    size = Size(drawSize, drawSize),
                )
            }
        }
    }
    return image
}

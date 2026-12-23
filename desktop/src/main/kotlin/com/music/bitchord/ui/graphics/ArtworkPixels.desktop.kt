package com.music.bitchord.ui.graphics

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import coil3.Image
import coil3.request.ImageRequest
import coil3.toBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo

fun ImageRequest.Builder.forPixelAccess(): ImageRequest.Builder = this

fun Image.toImageBitmap(): ImageBitmap = SkiaImage.makeFromBitmap(toBitmap()).toComposeImageBitmap()

fun imageBitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap {
    val bytes = ByteArray(pixels.size * 4)
    for (i in pixels.indices) {
        val c = pixels[i]
        bytes[i * 4] = (c and 0xFF).toByte()
        bytes[i * 4 + 1] = ((c shr 8) and 0xFF).toByte()
        bytes[i * 4 + 2] = ((c shr 16) and 0xFF).toByte()
        bytes[i * 4 + 3] = ((c shr 24) and 0xFF).toByte()
    }
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)
    return SkiaImage.makeRaster(info, bytes, width * 4).toComposeImageBitmap()
}

// Simple starter version — returns an empty palette until you add a color picker later
fun paletteSwatches(image: ImageBitmap, maxColors: Int, clearFilters: Boolean): List<Swatch> = emptyList()

package com.music.bitchord.ui.graphics

import androidx.compose.ui.graphics.ImageBitmap

fun ImageBitmap.argbPixels(): IntArray =
    IntArray(width * height).also { readPixels(it) }

class Swatch(val rgb: Int, val population: Int)

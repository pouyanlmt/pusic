package com.music.bitchord.ui.theme

import androidx.compose.runtime.Composable

private object NoOrientation : ScreenOrientation {
    override fun landscape() = Unit
    override fun portrait() = Unit
}

@Composable
fun rememberScreenOrientation(): ScreenOrientation = NoOrientation

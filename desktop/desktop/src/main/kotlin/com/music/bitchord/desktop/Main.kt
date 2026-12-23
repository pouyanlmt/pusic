package com.music.bitchord.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Pusic",
        state = rememberWindowState(width = 1280.dp, height = 800.dp),
    ) {
        // Phase 1: confirm the window builds and launches cleanly.
        // Phase 2: replace with your sharedUi root composable + DesktopPlayerHost.
        MaterialTheme {
            Text("Pusic for Windows")
        }
    }
}

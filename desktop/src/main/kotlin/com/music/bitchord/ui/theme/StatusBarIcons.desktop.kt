package com.music.bitchord.ui.theme

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable

@Composable
fun StatusBarIcons(dark: Boolean) = Unit

@Composable
fun HideStatusBar(hidden: Boolean) = Unit

@Composable
fun HideSystemBars(hidden: Boolean) = Unit

@Composable
fun stableStatusBarInsets(): WindowInsets = WindowInsets(0, 0, 0, 0)

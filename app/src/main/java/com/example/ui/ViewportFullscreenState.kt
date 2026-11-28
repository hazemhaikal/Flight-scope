package com.example.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** UI-only flag: 3D view fills the screen, other panels and the bottom navigation are hidden. */
object ViewportFullscreenState {
    var active by mutableStateOf(false)
}

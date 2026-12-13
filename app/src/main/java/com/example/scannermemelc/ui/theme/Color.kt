package com.example.scannermemelc.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// Keep approval recognizable even when the wallpaper palette is red.
internal val ScanGreen: Color
    @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        Color(0xFF67DF96)
    } else {
        Color(0xFF006D39)
    }

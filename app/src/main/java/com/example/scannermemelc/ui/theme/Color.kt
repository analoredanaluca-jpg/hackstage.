package com.example.scannermemelc.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Keep approval recognizable even when the wallpaper palette is red.
internal val ScanGreen: Color
    @Composable get() = if (isSystemInDarkTheme()) Color(0xFF67DF96) else Color(0xFF006D39)

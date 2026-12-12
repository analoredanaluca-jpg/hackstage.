package com.example.scannermemelc.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

@Composable
fun ScannerMemelcTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ScannerColors, typography = Typography, content = content)
}

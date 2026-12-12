package com.example.scannermemelc.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.example.memelcscanare.ui.theme.gateColorScheme

@Composable
fun ScannerMemelcTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = gateColorScheme(), typography = Typography, content = content)
}

package com.example.scannermemelc.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import com.example.memelcscanare.ui.theme.gateColorScheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScannerMemelcTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(colorScheme = gateColorScheme(), typography = Typography, content = content)
}

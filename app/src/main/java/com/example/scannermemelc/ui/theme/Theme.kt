package com.example.scannermemelc.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.example.memelcscanare.ui.theme.gateColorScheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScannerMemelcTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = gateColorScheme(darkTheme)
    MaterialExpressiveTheme(colorScheme = colors, typography = Typography) {
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}

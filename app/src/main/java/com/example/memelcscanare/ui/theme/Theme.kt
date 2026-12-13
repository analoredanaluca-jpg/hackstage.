package com.example.memelcscanare.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color

// Keep operator actions and warnings distinct even on devices with red wallpaper.
private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFA8CAFF),
    onPrimary = Color(0xFF002A61),
    primaryContainer = Color(0xFF15375F),
    onPrimaryContainer = Color(0xFFEAF3FF),
    secondary = Color(0xFF78DFCF),
    onSecondary = Color(0xFF003B35),
    secondaryContainer = Color(0xFF16433F),
    onSecondaryContainer = Color(0xFFBEFFF3),
    background = Color(0xFF0A1421),
    onBackground = Color(0xFFF2F7FF),
    surface = Color(0xFF132234),
    onSurface = Color(0xFFF2F7FF),
    surfaceContainer = Color(0xFF192B40),
    surfaceContainerLow = Color(0xFF132234),
    surfaceContainerHigh = Color(0xFF20344A),
    surfaceContainerHighest = Color(0xFF263B52),
    surfaceVariant = Color(0xFF263B52),
    onSurfaceVariant = Color(0xFFCFDCEC),
    outline = Color(0xFF9EB4CC),
    outlineVariant = Color(0xFF506A85)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF124EC0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4EEFF),
    onPrimaryContainer = Color(0xFF0B2C60),
    secondary = Color(0xFF00665B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8F5EF),
    onSecondaryContainer = Color(0xFF004D44),
    background = Color(0xFFF1F5FA),
    onBackground = Color(0xFF0D2038),
    surface = Color.White,
    onSurface = Color(0xFF0D2038),
    surfaceContainer = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE3EBF6),
    surfaceVariant = Color(0xFFE3EBF6),
    onSurfaceVariant = Color(0xFF384E67),
    outline = Color(0xFF607793),
    outlineVariant = Color(0xFFB5C6D9)
)

@Composable
internal fun gateColorScheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false,
): ColorScheme {
    return when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MemelcScanareTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialExpressiveTheme(
        colorScheme = gateColorScheme(darkTheme, dynamicColor),
        typography = Typography,
        content = content
    )
}

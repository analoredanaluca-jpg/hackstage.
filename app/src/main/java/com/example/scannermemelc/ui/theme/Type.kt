package com.example.scannermemelc.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp
)

val Typography = Typography(
    headlineSmall = style(25, 31, FontWeight.Bold),
    titleLarge = style(22, 28, FontWeight.Bold),
    titleMedium = style(18, 24, FontWeight.SemiBold),
    titleSmall = style(16, 22, FontWeight.SemiBold),
    bodyLarge = style(17, 24),
    bodyMedium = style(16, 22),
    bodySmall = style(15, 21),
    labelLarge = style(16, 21, FontWeight.SemiBold),
    labelMedium = style(15, 20, FontWeight.Medium),
    labelSmall = style(14, 19, FontWeight.Medium)
)

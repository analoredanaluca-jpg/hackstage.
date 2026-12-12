package com.example.questsapp.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Iconițe subțiri, cu contur (stilul de pe site-ul Beach, Please!), în locul emoji-urilor.
 * Grilă 24×24, contur de 2, capete rotunjite. Culoarea se dă din [LineIcon].
 */
object LineIcons {
    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { d ->
                addPath(
                    pathData = addPathNodes(d),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private const val CIRCLE = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z"

    val Check = icon("check", "M20 6L9 17l-5-5")
    val CheckCircle = icon("check_circle", CIRCLE, "M8 12.5l2.8 2.8L16.5 9")
    val Circle = icon("circle", CIRCLE)
    val Clock = icon("clock", CIRCLE, "M12 7v5l3 2")
    val Pin = icon(
        "pin",
        "M12 21s-7-6.2-7-11a7 7 0 0 1 14 0c0 4.8-7 11-7 11z",
        "M12 7.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z",
    )
    val Repeat = icon(
        "repeat",
        "M17 2l4 4-4 4", "M3 11V9a3 3 0 0 1 3-3h15",
        "M7 22l-4-4 4-4", "M21 13v2a3 3 0 0 1-3 3H3",
    )
    val Camera = icon(
        "camera",
        "M4 7h3l2-3h6l2 3h3a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1z",
        "M12 9.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z",
    )
    val Image = icon(
        "image",
        "M5 4h14a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z",
        "M4 16l5-5 4 4 2-2 5 5",
        "M15.5 7.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z",
    )
    val Lock = icon(
        "lock",
        "M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z",
        "M8 11V7a4 4 0 0 1 8 0v4",
    )
    val Alert = icon("alert", "M12 3.5L2.5 20h19z", "M12 10v4", "M12 17h.01")
    val Block = icon("block", CIRCLE, "M5.6 5.6l12.8 12.8")
    /** Simbolul "contactless": undele NFC. */
    val Nfc = icon(
        "nfc",
        "M5 12h.01",
        "M8.5 8.5a5 5 0 0 1 0 7",
        "M12 5.5a9.2 9.2 0 0 1 0 13",
        "M15.5 2.8a13 13 0 0 1 0 18.4",
    )
    val PhoneOff = icon(
        "phone_off",
        "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z",
        "M3 3l18 18",
    )
    val Bag = icon(
        "bag",
        "M6 8h12a1 1 0 0 1 1 1v10a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V9a1 1 0 0 1 1-1z",
        "M9 8V6a3 3 0 0 1 6 0v2",
        "M9 13h6",
    )
    val Sync = icon(
        "sync",
        "M20 11a8 8 0 0 0-14.9-4", "M4 3v4h4",
        "M4 13a8 8 0 0 0 14.9 4", "M20 21v-4h-4",
    )
    val Zap = icon("zap", "M13 2L4 14h7l-1 8 9-12h-7z")
}

@Composable
fun LineIcon(icon: ImageVector, tint: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Icon(icon, contentDescription = null, tint = tint, modifier = modifier.size(size))
}

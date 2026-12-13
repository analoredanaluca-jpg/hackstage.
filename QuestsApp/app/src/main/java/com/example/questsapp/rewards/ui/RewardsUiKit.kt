package com.example.questsapp.rewards.ui

import com.example.questsapp.ui.grain
import com.example.questsapp.ui.APP_GRAIN_ALPHA
import com.example.questsapp.ui.CARD_GRAIN_ALPHA
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.questsapp.rewards.data.ClaimStatus
import com.example.questsapp.rewards.data.RewardCategory
import com.example.questsapp.rewards.data.RewardsConfig
import com.example.questsapp.ui.BORDER
import com.example.questsapp.ui.CARD
import com.example.questsapp.ui.CARD_ELEVATED
import com.example.questsapp.ui.DARK_ON_GREEN
import com.example.questsapp.ui.GREEN
import com.example.questsapp.ui.MUTED
import com.example.questsapp.ui.PINK
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

val GOLD = Color(0xFFFFC43D)
val AMBER_SOFT = Color(0x1AFFC43D)

/** 2500 -> "2,500" */
fun Int.fmt(): String = "%,d".format(Locale.US, this)

/** 2500 -> "2,500 points" */
fun Int.pts(): String = fmt() + " points"

private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)
private val timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss")

fun formatDateTime(epochMillis: Long): String =
    dateFmt.format(Instant.ofEpochMilli(epochMillis).atZone(RewardsConfig.ZONE))

fun formatClock(epochMillis: Long): String =
    timeFmt.format(Instant.ofEpochMilli(epochMillis).atZone(RewardsConfig.ZONE))

fun RewardCategory.accent(): Color = when (this) {
    RewardCategory.INSTANT_PERKS -> GREEN
    RewardCategory.NIBIRU_DEALS -> PINK
    RewardCategory.LEGENDARY -> GOLD
}

fun ClaimStatus.label(): String = when (this) {
    ClaimStatus.CLAIMED_LOCAL -> "SAVED LOCALLY"
    ClaimStatus.SYNCED -> "SYNCED"
    ClaimStatus.REDEEMED -> "USED"
}

@Composable
fun ActionButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    color: Color = GREEN,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(if (enabled) color else CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
            .border(1.dp, if (enabled) color else BORDER, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) DARK_ON_GREEN else MUTED,
            fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp,
        )
    }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .border(1.dp, BORDER, CircleShape)
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
    }
}

/** Dialog întunecat, în stilul aplicației (fără MaterialTheme). */
@Composable
fun DarkDialog(
    onDismiss: () -> Unit,
    secure: Boolean = false,
    fullWidth: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = !fullWidth,
            // Blochează screenshot-urile pe ecranul de validare (anti-abuz).
            securePolicy = if (secure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
        ),
    ) {
        Column(
            Modifier
                .then(if (fullWidth) Modifier.padding(16.dp) else Modifier)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(CARD).grain(CARD_GRAIN_ALPHA)
                .border(1.dp, BORDER, RoundedCornerShape(24.dp))
                .padding(22.dp),
            content = content,
        )
    }
}

/** QR desenat direct în Canvas (fără Bitmap), alb-negru pentru scanare sigură. */
@Composable
fun QrCode(content: String, size: Dp, modifier: Modifier = Modifier) {
    val matrix = remember(content) {
        QRCodeWriter().encode(
            content, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
    }
    Canvas(
        modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
    ) {
        val cell = this.size.width / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) {
                drawRect(Color.Black, topLeft = Offset(x * cell, y * cell), size = Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

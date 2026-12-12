package com.example.questsapp.bagcheck

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private val AMBER = Color(0xFFFFB020)
private val RED = Color(0xFFFF4D4D)
private val AMBER_BG = Color(0xFF16120A)
private val RED_BG = Color(0xFF1A0C0C)

@Composable
fun BagCheckScreen(apiKey: String, modifier: Modifier = Modifier, onResult: (BagResult) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<BagResult?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { decodeSampled(context, uri, 1600) }
            if (bmp != null) { photo = bmp; result = null; error = null } else error = "Nu am putut citi poza."
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) { photo = bmp; result = null; error = null }
    }

    fun verify() {
        val bmp = photo ?: run { error = "Alege o poză mai întâi!"; return }
        error = null
        loading = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) { toJpeg(bmp) }
                val r = BagChecker.check(bytes, "image/jpeg", apiKey)
                result = r
                onResult(r)
            } catch (e: Exception) {
                error = e.message ?: "Nu am putut contacta serverul."
            } finally {
                loading = false
            }
        }
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 56.dp),
    ) {
        // Hero
        Text("⚡ DAILY QUEST · AI", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                append("BAG ")
                withStyle(SpanStyle(color = GREEN)) { append("CHECK") }
            },
            color = Color.White, fontFamily = Anton, fontSize = 52.sp, lineHeight = 62.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Încarcă o poză cu obiectele tale ca să vezi dacă sunt permise la intrare.",
            color = MUTED, fontSize = 14.sp, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(24.dp))

        // Card încărcare poză
        AppCard(textured = true, contentPadding = PaddingValues(20.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinePill("📷 Fă poză", !loading, Modifier.weight(1f)) { cameraLauncher.launch(null) }
                OutlinePill("🖼️ Galerie", !loading, Modifier.weight(1f)) {
                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }

            photo?.let { bmp ->
                val sensitive = result?.sensitiveData == true
                val shown = remember(bmp, sensitive) { if (sensitive) pixelate(bmp) else bmp }
                Spacer(Modifier.height(16.dp))
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = "Poza încărcată",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, BORDER, RoundedCornerShape(16.dp)),
                )
                if (sensitive) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "🔒 Date sensibile detectate — poza a fost blurată automat!",
                        color = RED, fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 19.sp,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(if (loading) GREEN.copy(alpha = 0.5f) else GREEN)
                    .clickable(enabled = !loading) { verify() }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = DARK_ON_GREEN, strokeWidth = 2.dp)
                    }
                    Text(
                        if (loading) "SE VERIFICĂ..." else "VERIFICĂ BAGAJUL →",
                        color = DARK_ON_GREEN, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp,
                    )
                }
            }

            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = RED, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }

        // Rezultat
        result?.let { r ->
            Spacer(Modifier.height(16.dp))
            val accent = overallColor(r.overallStatus)
            AppCard(
                background = overallBg(r.overallStatus),
                borderColor = accent.copy(alpha = 0.4f),
                textured = true,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 22.dp),
            ) {
                Text("REZULTAT", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                Spacer(Modifier.height(6.dp))
                Text(statusLabel(r.overallStatus), color = accent, fontFamily = Anton, fontSize = 30.sp, lineHeight = 36.sp)
                if (r.fastLane) {
                    Spacer(Modifier.height(10.dp))
                    Pill("⚡ ELIGIBIL FAST LANE", GREEN, DARK_ON_GREEN)
                }
                if (r.messageRo.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(r.messageRo, color = Color(0xFFC7CCD6), fontSize = 14.sp, lineHeight = 21.sp)
                }
                if (r.items.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    r.items.forEach { item ->
                        ItemRow(item)
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun OutlinePill(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(CircleShape)
            .background(CARD_ELEVATED)
            .border(1.dp, Color(0x24FFFFFF), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) Color.White else MUTED,
            fontSize = 13.sp, fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ItemRow(item: DetectedItem) {
    val (color, bg, label) = when (item.status) {
        "allowed" -> Triple(GREEN, CARD_FEATURED, "PERMIS")
        "manual_review" -> Triple(AMBER, AMBER_BG, "VERIFICARE")
        else -> Triple(RED, RED_BG, "INTERZIS")
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(shape)
            .background(bg)
            .border(1.dp, color.copy(alpha = 0.25f), shape),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color))
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item.nameRo, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(color.copy(alpha = 0.15f))
                        .border(1.dp, color.copy(alpha = 0.4f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(label, color = color, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
                }
            }
            if (item.reasonRo.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(item.reasonRo, color = MUTED, fontSize = 12.sp, lineHeight = 18.sp)
            }
        }
    }
}

private fun overallColor(s: String) = when (s) {
    "approved" -> GREEN
    "warning_manual_check" -> AMBER
    "prohibited_found" -> RED
    else -> MUTED
}

private fun overallBg(s: String) = when (s) {
    "approved" -> CARD_FEATURED
    "warning_manual_check" -> AMBER_BG
    "prohibited_found" -> RED_BG
    else -> CARD
}

private fun statusLabel(s: String) = when (s) {
    "approved" -> "✅ APROBAT"
    "warning_manual_check" -> "⚠️ VERIFICARE MANUALĂ LA POARTĂ"
    "prohibited_found" -> "⛔ OBIECTE INTERZISE"
    "retake_needed" -> "📷 REFĂ POZA"
    else -> "STATUS: ${s.uppercase()}"
}

/** Decode a gallery image downsampled so the longest side is ~maxSide px (saves memory). */
private fun decodeSampled(context: android.content.Context, uri: Uri, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
}

private fun toJpeg(src: Bitmap, maxSide: Int = 1600): ByteArray {
    val scale = maxSide.toFloat() / maxOf(src.width, src.height)
    val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
    return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}

/** Strong blur: shrink a lot, then scale back up with filtering. */
private fun pixelate(src: Bitmap): Bitmap {
    val small = Bitmap.createScaledBitmap(src, maxOf(1, src.width / 40), maxOf(1, src.height / 40), true)
    return Bitmap.createScaledBitmap(small, src.width, src.height, true)
}
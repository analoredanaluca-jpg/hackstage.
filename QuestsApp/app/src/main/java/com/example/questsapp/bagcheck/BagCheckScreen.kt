package com.example.questsapp.bagcheck

import com.example.questsapp.ui.grain
import com.example.questsapp.ui.APP_GRAIN_ALPHA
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.questsapp.data.QuestPointsConfig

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
            if (bmp != null) { photo = bmp; result = null; error = null } else error = "Couldn't read the photo."
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) { photo = bmp; result = null; error = null }
    }

    fun verify() {
        val bmp = photo ?: run { error = "Pick a photo first!"; return }
        error = null
        loading = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) { toJpeg(bmp) }
                val r = BagChecker.check(bytes, "image/jpeg", apiKey)
                result = r
                onResult(r)
            } catch (e: Exception) {
                error = e.message ?: "Couldn't reach the server."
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
        Text("DAILY QUEST · AI", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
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
            "Upload a photo of your items to see if they're allowed at the gate.",
            color = MUTED, fontSize = 14.sp, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(24.dp))

        // Card încărcare poză
        AppCard(textured = true, contentPadding = PaddingValues(20.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinePill("TAKE PHOTO", !loading, Modifier.weight(1f)) { cameraLauncher.launch(null) }
                OutlinePill("GALLERY", !loading, Modifier.weight(1f)) {
                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }

            photo?.let { bmp ->
                val sensitive = result?.sensitiveData == true
                val shown = remember(bmp, sensitive) { if (sensitive) pixelate(bmp) else bmp }
                Spacer(Modifier.height(16.dp))
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = "Uploaded photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, BORDER, RoundedCornerShape(16.dp)),
                )
                if (sensitive) {
                    Spacer(Modifier.height(10.dp))
                    Pill("SENSITIVE DATA · PHOTO AUTO-BLURRED", RED_BG, RED)
                }
            }

            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(if (loading) GREEN.copy(alpha = 0.5f) else GREEN).grain(APP_GRAIN_ALPHA)
                    .clickable(enabled = !loading) { verify() }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = DARK_ON_GREEN, strokeWidth = 2.dp)
                    }
                    Text(
                        if (loading) "CHECKING..." else "CHECK MY BAG →",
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
                Text("RESULT", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                Spacer(Modifier.height(6.dp))
                Text(statusLabel(r.overallStatus), color = accent, fontFamily = Anton, fontSize = 30.sp, lineHeight = 36.sp)
                if (r.fastLane) {
                    Spacer(Modifier.height(10.dp))
                    Pill("FAST LANE ELIGIBLE", GREEN, DARK_ON_GREEN)
                }
                if (r.messageEn.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(r.messageEn, color = Color(0xFFC7CCD6), fontSize = 14.sp, lineHeight = 21.sp)
                }
                if (r.items.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    r.items.forEach { item ->
                        ItemRow(item)
                        Spacer(Modifier.height(10.dp))
                    }
                }
                // Punctele: doar când tot e rezolvat (aceeași regulă ca în ViewModel).
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(BORDER))
                Spacer(Modifier.height(14.dp))
                if (r.isFullyCleared) {
                    Text(
                        "QUEST COMPLETE · +${QuestPointsConfig.BAG_CHECK} POINTS",
                        color = GREEN, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp,
                    )
                } else {
                    val flagged = r.items.count { it.status != "allowed" }
                    Text("NO POINTS YET", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            r.overallStatus == "retake_needed" || r.items.isEmpty() ->
                                "Retake the photo so every item is clearly visible, then check again."
                            else -> "Leave out or sort the $flagged flagged item${if (flagged == 1) "" else "s"}, then check again. " +
                                "Points are awarded only when every item is allowed."
                        },
                        color = MUTED, fontSize = 13.sp, lineHeight = 19.sp,
                    )
                }
            }
        }

        // Regulamentul: sub cardul cu poza (și sub rezultat, când există).
        Spacer(Modifier.height(16.dp))
        GateRulesCard()
    }
}

// ---------- Regulament acces ----------

private data class RuleGroup(val title: String, val color: Color, val lines: List<String>)

private val GATE_RULES = listOf(
    RuleGroup(
        "ALLOWED", GREEN, listOf(
            "Small bags, fanny packs or mini-backpacks no larger than 29 × 21 × 12 cm (about A4).",
            "Phone, charging cable and a standard pocket power bank.",
            "Wallet, cash, bank cards, keys and an official ID or passport.",
            "Sunglasses, hats, bandanas, tissues, wet wipes and a folded raincoat or poncho.",
            "Compact (non-professional) photo or video cameras.",
        )
    ),
    RuleGroup(
        "SUBJECT TO CHECK", AMBER, listOf(
            "Medication and medical devices (insulin, inhalers, EpiPens, drops): only the daily dose, together with the original prescription or a medical letter.",
            "Lighters, vapes, cigarettes and power banks may be inspected and are admitted at security's discretion.",
        )
    ),
    RuleGroup(
        "NOT ALLOWED", RED, listOf(
            "Bags larger than 29 × 21 × 12 cm.",
            "Cosmetics and make-up, glass of any kind, aerosols and sprays (including pepper spray).",
            "Outside food and drink, bottles, cans, flasks and alcohol.",
            "Knives, scissors, multi-tools, chains, fireworks, lasers and any item that could be used as a projectile.",
            "Umbrellas, chairs, hammocks and flags on poles.",
            "Drones, speakers, megaphones, musical instruments, bikes, scooters and skateboards.",
            "Drugs, psychoactive substances and loose or unlabelled pills.",
        )
    ),
)

/** Regulamentul de acces, pliabil: titlul + condițiile verificării; se deschide pentru lista completă. */
@Composable
private fun GateRulesCard() {
    var open by remember { mutableStateOf(false) }
    AppCard(contentPadding = PaddingValues(20.dp), onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ENTRY RULES", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                Spacer(Modifier.height(4.dp))
                Text("What you can bring", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Text(if (open) "HIDE" else "VIEW", color = GREEN, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Every bag is checked by security at the entrance. This pre-check is for guidance only; the final decision is always made at the gate.",
            color = MUTED, fontSize = 13.sp, lineHeight = 19.sp,
        )
        if (open) {
            GATE_RULES.forEach { g ->
                Spacer(Modifier.height(16.dp))
                Text(g.title, color = g.color, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                Spacer(Modifier.height(6.dp))
                g.lines.forEach { line ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Box(Modifier.padding(top = 7.dp).size(5.dp).clip(CircleShape).background(g.color))
                        Spacer(Modifier.width(10.dp))
                        Text(line, color = Color(0xFFC7CCD6), fontSize = 13.sp, lineHeight = 19.sp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("AT THE GATE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Open your bag before you reach security and keep your ticket wristband visible. Prohibited items are confiscated and are not returned. Refusing the check means entry is refused.",
                color = Color(0xFFC7CCD6), fontSize = 13.sp, lineHeight = 19.sp,
            )
        }
    }
}

@Composable
private fun OutlinePill(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(CircleShape)
            .background(CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
            .border(1.dp, Color(0x24FFFFFF), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val fg = if (enabled) Color.White else MUTED
        Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
    }
}

@Composable
private fun ItemRow(item: DetectedItem) {
    val (color, bg, label) = when (item.status) {
        "allowed" -> Triple(GREEN, CARD_FEATURED, "ALLOWED")
        "manual_review" -> Triple(AMBER, AMBER_BG, "CHECK")
        else -> Triple(RED, RED_BG, "PROHIBITED")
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
                Text(item.nameEn, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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
            if (item.reasonEn.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(item.reasonEn, color = MUTED, fontSize = 12.sp, lineHeight = 18.sp)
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
    "approved" -> "APPROVED"
    "warning_manual_check" -> "MANUAL CHECK AT THE GATE"
    "prohibited_found" -> "PROHIBITED ITEMS FOUND"
    "retake_needed" -> "RETAKE THE PHOTO"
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
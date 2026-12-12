package com.example.questsapp.ui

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.data.QuestPointsConfig
import com.example.questsapp.data.QuestsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

private class ProofPhoto(val bitmap: Bitmap, val hash: String, val takenAt: Long)

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProofScreen(vm: QuestsViewModel, questId: Int, onBack: () -> Unit) {
    val quests by vm.quests.collectAsState()
    val q = quests.first { it.id == questId }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var verified by remember(questId) { mutableStateOf(setOf<Int>()) }
    var codeInput by remember(questId) { mutableStateOf("") }
    var message by remember(questId) { mutableStateOf<String?>(null) }
    val photos = remember(questId) { mutableStateListOf<ProofPhoto>() }

    val nextStep = q.codeSteps.indices.firstOrNull { it !in verified }
    val photosDone = photos.size >= q.photosNeeded
    val locked = !QuestPointsConfig.IGNORE_TIME_WINDOWS && !q.isInWindow()
    val ready = nextStep == null && photosDone && !q.comingSoon && !locked && !q.done

    fun addPhoto(bytes: ByteArray, bmp: Bitmap) {
        val hash = sha256(bytes)
        when {
            photos.size >= q.photosNeeded -> message = "Ai deja toate pozele necesare."
            photos.any { it.hash == hash } -> message = "Aceeași poză nu poate fi folosită de două ori."
            else -> {
                photos.add(ProofPhoto(bmp, hash, System.currentTimeMillis()))
                message = null
            }
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@withContext null
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    ?: return@withContext null
                bytes to bmp
            }
            if (loaded != null) addPhoto(loaded.first, loaded.second) else message = "Nu am putut citi poza."
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp: Bitmap? ->
        if (bmp == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.Default) {
                ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            }
            addPhoto(bytes, bmp)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 56.dp),
    ) {
        Text(
            "← ÎNAPOI", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onBack).padding(vertical = 14.dp),
        )

        Text("SIDEQUEST · +${q.points} PUNCTE", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(8.dp))
        Text(q.title.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 38.sp, lineHeight = 46.sp)
        Spacer(Modifier.height(10.dp))
        Text(q.description, color = MUTED, fontSize = 14.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("📍 ${q.location}")
            if (q.frequencyLabel.isNotBlank()) Chip("🔁 ${q.frequencyLabel}")
        }
        Spacer(Modifier.height(20.dp))

        when {
            q.done -> AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, textured = true, contentPadding = PaddingValues(24.dp)) {
                Text("COMPLETAT ✓", color = GREEN, fontFamily = Anton, fontSize = 30.sp)
                Spacer(Modifier.height(6.dp))
                Text("Ai primit +${q.points} puncte. Poți să te întorci la quest-uri.", color = MUTED, fontSize = 14.sp, lineHeight = 21.sp)
            }

            q.comingSoon -> AppCard(contentPadding = PaddingValues(24.dp)) {
                Text("ÎN CURÂND", color = Color.White, fontFamily = Anton, fontSize = 26.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Are nevoie de două telefoane (NFC sau QR dinamic) și se adaugă într-un pas următor.",
                    color = MUTED, fontSize = 14.sp, lineHeight = 21.sp,
                )
            }

            locked -> AppCard(contentPadding = PaddingValues(24.dp)) {
                Text("INDISPONIBIL ACUM", color = Color.White, fontFamily = Anton, fontSize = 26.sp)
                Spacer(Modifier.height(6.dp))
                Text("Quest-ul e activ doar între ${q.start} și ${q.end}.", color = MUTED, fontSize = 14.sp)
            }

            else -> {
                // Checklist dovezi
                AppCard(textured = true, contentPadding = PaddingValues(20.dp)) {
                    Text("DOVEZI NECESARE", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                    Spacer(Modifier.height(10.dp))
                    q.codeSteps.forEachIndexed { i, label ->
                        Text(
                            "${if (i in verified) "✅" else "⬜"}  $label",
                            color = if (i in verified) GREEN else Color.White,
                            fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                    if (q.photosNeeded > 0) {
                        Text(
                            "${if (photosDone) "✅" else "⬜"}  Poze: ${photos.size}/${q.photosNeeded} — ${q.photoHint}",
                            color = if (photosDone) GREEN else Color.White,
                            fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                }

                // Cod
                if (nextStep != null) {
                    Spacer(Modifier.height(14.dp))
                    AppCard(contentPadding = PaddingValues(20.dp)) {
                        Text(
                            "COD ${nextStep + 1}/${q.codeSteps.size}",
                            color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(CARD_ELEVATED)
                                .border(1.dp, BORDER, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            if (codeInput.isEmpty()) Text("Introdu codul...", color = MUTED, fontSize = 15.sp)
                            BasicTextField(
                                value = codeInput,
                                onValueChange = { codeInput = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                                cursorBrush = SolidColor(GREEN),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (QuestPointsConfig.SHOW_DEMO_HINTS) {
                            val hint = QuestPointsConfig.DEMO_CODES[q.id]?.getOrNull(nextStep)
                            if (hint != null) {
                                Spacer(Modifier.height(6.dp))
                                Text("Cod de test: $hint", color = MUTED, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        ProofButton("VERIFICĂ CODUL →", filled = true, enabled = codeInput.isNotBlank()) {
                            val expected = QuestPointsConfig.DEMO_CODES[q.id]?.getOrNull(nextStep)
                            if (expected != null && codeInput.trim().equals(expected, ignoreCase = true)) {
                                verified = verified + nextStep
                                codeInput = ""
                                message = null
                            } else {
                                message = "Cod invalid. Încearcă din nou."
                            }
                        }
                    }
                }

                // Poze
                if (q.photosNeeded > 0) {
                    Spacer(Modifier.height(14.dp))
                    AppCard(contentPadding = PaddingValues(20.dp)) {
                        Text("POZE", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ProofButton("📷 Fă poză", filled = false, enabled = !photosDone, modifier = Modifier.weight(1f)) { camera.launch(null) }
                            ProofButton("🖼️ Galerie", filled = false, enabled = !photosDone, modifier = Modifier.weight(1f)) {
                                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        }
                        if (photos.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                photos.forEach { p ->
                                    Image(
                                        bitmap = p.bitmap.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(96.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, BORDER, RoundedCornerShape(12.dp)),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Acum se salvează hash-ul și ora pozei și se blochează refolosirea ei. Analiza cu ML Kit (obiecte, fețe, text) se adaugă într-un pas următor.",
                            color = MUTED, fontSize = 12.sp, lineHeight = 18.sp,
                        )
                    }
                }

                message?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = Color(0xFFFF4D4D), fontSize = 13.sp, lineHeight = 19.sp)
                }

                Spacer(Modifier.height(16.dp))
                ProofButton("FINALIZEAZĂ · +${q.points} PUNCTE", filled = true, enabled = ready) {
                    val ok = vm.completeWithPhotos(q.id, photos.map { it.hash })
                    if (!ok) message = "Una dintre poze a mai fost folosită la alt quest."
                }
            }
        }
    }
}

@Composable
private fun ProofButton(
    text: String,
    filled: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = when {
        filled && enabled -> GREEN
        filled -> GREEN.copy(alpha = 0.25f)
        else -> CARD_ELEVATED
    }
    var m = modifier.fillMaxWidth().clip(CircleShape).background(bg)
    if (!filled) m = m.border(1.dp, Color(0x24FFFFFF), CircleShape)
    Box(
        m.clickable(enabled = enabled, onClick = onClick).padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (filled) DARK_ON_GREEN else if (enabled) Color.White else MUTED,
            fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp,
        )
    }
}
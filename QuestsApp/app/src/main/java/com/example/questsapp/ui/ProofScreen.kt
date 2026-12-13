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
import androidx.compose.ui.graphics.vector.ImageVector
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
            photos.size >= q.photosNeeded -> message = "You already have all the photos you need."
            photos.any { it.hash == hash } -> message = "The same photo can't be used twice."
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
            if (loaded != null) addPhoto(loaded.first, loaded.second) else message = "Couldn't read the photo."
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
            "← BACK", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onBack).padding(vertical = 14.dp),
        )

        Text("SIDEQUEST · +${q.points} POINTS", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(8.dp))
        Text(q.title.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 38.sp, lineHeight = 46.sp)
        Spacer(Modifier.height(10.dp))
        Text(q.description, color = MUTED, fontSize = 14.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(14.dp))
        Text(q.location, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text(q.scheduleLine(), color = MUTED, fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))

        when {
            q.done -> AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, textured = true, contentPadding = PaddingValues(24.dp)) {
                Text("COMPLETED", color = GREEN, fontFamily = Anton, fontSize = 30.sp)
                Spacer(Modifier.height(6.dp))
                Text("You earned +${q.points} points. You can head back to your quests.", color = MUTED, fontSize = 14.sp, lineHeight = 21.sp)
            }

            q.comingSoon -> AppCard(contentPadding = PaddingValues(24.dp)) {
                Text("COMING SOON", color = Color.White, fontFamily = Anton, fontSize = 26.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "This needs two phones (NFC or dynamic QR) and is coming in a future update.",
                    color = MUTED, fontSize = 14.sp, lineHeight = 21.sp,
                )
            }

            locked -> AppCard(contentPadding = PaddingValues(24.dp)) {
                Text("NOT AVAILABLE NOW", color = Color.White, fontFamily = Anton, fontSize = 26.sp)
                Spacer(Modifier.height(6.dp))
                Text("This quest is only active between ${q.start} and ${q.end}.", color = MUTED, fontSize = 14.sp)
            }

            else -> {
                // Checklist dovezi
                AppCard(textured = true, contentPadding = PaddingValues(20.dp)) {
                    Text("REQUIRED PROOF", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                    Spacer(Modifier.height(10.dp))
                    q.codeSteps.forEachIndexed { i, label -> ChecklistRow(label, done = i in verified) }
                    if (q.photosNeeded > 0) {
                        ChecklistRow("${q.photoHint}: ${photos.size}/${q.photosNeeded}", done = photosDone)
                        if (q.photosNeeded > 1) {
                            Spacer(Modifier.height(8.dp))
                            ProgressSegments(photos.size, q.photosNeeded)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                when (val left = q.photosNeeded - photos.size) {
                                    0 -> "All photos added. Tap FINISH to get your points."
                                    1 -> "1 more photo to go."
                                    else -> "$left more photos to go."
                                },
                                color = if (photosDone) GREEN else MUTED, fontSize = 12.sp,
                            )
                        }
                    }
                }

                // Cod
                if (nextStep != null) {
                    Spacer(Modifier.height(14.dp))
                    AppCard(contentPadding = PaddingValues(20.dp)) {
                        Text(
                            "CODE ${nextStep + 1}/${q.codeSteps.size}",
                            color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
                                .border(1.dp, BORDER, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            if (codeInput.isEmpty()) Text("Enter the code...", color = MUTED, fontSize = 15.sp)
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
                                Text("Test code: $hint", color = MUTED, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        ProofButton("CHECK CODE →", filled = true, enabled = codeInput.isNotBlank()) {
                            val expected = QuestPointsConfig.DEMO_CODES[q.id]?.getOrNull(nextStep)
                            if (expected != null && codeInput.trim().equals(expected, ignoreCase = true)) {
                                verified = verified + nextStep
                                codeInput = ""
                                message = null
                            } else {
                                message = "Invalid code. Please try again."
                            }
                        }
                    }
                }

                // Poze
                if (q.photosNeeded > 0) {
                    Spacer(Modifier.height(14.dp))
                    AppCard(contentPadding = PaddingValues(20.dp)) {
                        Text("PHOTOS", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ProofButton("TAKE PHOTO", filled = false, enabled = !photosDone, modifier = Modifier.weight(1f)) { camera.launch(null) }
                            ProofButton("GALLERY", filled = false, enabled = !photosDone, modifier = Modifier.weight(1f)) {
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
                                            .size(84.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, BORDER, RoundedCornerShape(12.dp)),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "For now, the photo's hash and time are saved so it can't be reused. ML Kit analysis (objects, faces, text) is coming in a future update.",
                            color = MUTED, fontSize = 12.sp, lineHeight = 18.sp,
                        )
                    }
                }

                message?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = Color(0xFFFF4D4D), fontSize = 13.sp, lineHeight = 19.sp)
                }

                Spacer(Modifier.height(16.dp))
                ProofButton("FINISH · +${q.points} POINTS", filled = true, enabled = ready) {
                    val ok = vm.completeWithPhotos(q.id, photos.map { it.hash })
                    if (!ok) message = "One of these photos was already used for another quest."
                }
            }
        }
    }
}

/** Bară de progres pe segmente (ex. 2 din 3 poze): un segment verde pentru fiecare poză adăugată. */
@Composable
private fun ProgressSegments(done: Int, total: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(if (i < done) GREEN else Color(0x1FFFFFFF))
            )
        }
    }
}

/** Rând din checklist: cerc gol cât timp lipsește, cerc cu ✓ verde când e gata. */
@Composable
private fun ChecklistRow(text: String, done: Boolean) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        LineIcon(if (done) LineIcons.CheckCircle else LineIcons.Circle, if (done) GREEN else MUTED, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, color = if (done) GREEN else Color.White, fontSize = 14.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun ProofButton(
    text: String,
    filled: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val bg = when {
        filled && enabled -> GREEN
        filled -> GREEN.copy(alpha = 0.25f)
        else -> CARD_ELEVATED
    }
    var m = modifier.fillMaxWidth().clip(CircleShape).background(bg).grain(APP_GRAIN_ALPHA)
    if (!filled) m = m.border(1.dp, Color(0x24FFFFFF), CircleShape)
    Box(
        m.clickable(enabled = enabled, onClick = onClick).padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        val fg = if (filled) DARK_ON_GREEN else if (enabled) Color.White else MUTED
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                LineIcon(icon, fg, size = 16.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
        }
    }
}
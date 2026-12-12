package com.example.questsapp.bracelet

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.questsapp.data.QuestsViewModel
import kotlinx.coroutines.launch
import com.example.questsapp.rewards.ui.ActionButton
import com.example.questsapp.rewards.ui.fmt
import com.example.questsapp.ui.*

/** O brățară citită și trecută în cont: `added` = câte puncte au intrat acum în sold. */
private data class Imported(val read: BraceletRead.Points, val added: Int)

@Composable
fun BraceletScreen(vm: QuestsViewModel, onBack: () -> Unit, onOpenRewards: () -> Unit) {
    val activity = LocalContext.current as Activity
    val scope = rememberCoroutineScope()
    val balance by vm.pointsBalance.collectAsState()
    var imported by remember { mutableStateOf<Imported?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val reader = remember(activity) {
        BraceletReader(activity) { read ->
            when (read) {
                is BraceletRead.Error -> error = read.message
                // Punctele de pe brățară intră direct în soldul din aplicație.
                is BraceletRead.Points -> scope.launch {
                    val added = vm.importBraceletPoints(read.tagId, read.points)
                    error = null
                    imported = Imported(read, added)
                }
            }
        }
    }
    var nfc by remember { mutableStateOf(reader.availability()) }

    // Citim doar cât timp ecranul e în față; la revenirea din setări verificăm iar dacă NFC e pornit.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, reader) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    nfc = reader.availability()
                    reader.start()
                }
                Lifecycle.Event.ON_PAUSE -> reader.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) reader.start()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            reader.stop()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 56.dp)
    ) {
        BrandHeader()
        Text(
            "← BACK", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onBack).padding(vertical = 4.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text("NFC · YOUR WRISTBAND", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                append("SCAN YOUR\n")
                withStyle(SpanStyle(color = GREEN)) { append("WRISTBAND") }
            },
            color = Color.White, fontFamily = Anton, fontSize = 44.sp, lineHeight = 54.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Hold your wristband to the back of your phone: the points on the chip go straight into your account and you can spend them on rewards.",
            color = MUTED, fontSize = 14.sp, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(24.dp))

        when (nfc) {
            NfcAvailability.UNSUPPORTED -> NoticeCard(
                icon = LineIcons.PhoneOff,
                title = "This phone doesn't have NFC",
                text = "The wristband can only be read by a phone with NFC. You can check your points at any Beach, Please! stand.",
            )
            NfcAvailability.DISABLED -> NoticeCard(
                icon = LineIcons.Nfc,
                title = "NFC is off",
                text = "Turn on NFC in your settings to scan your wristband.",
                action = "OPEN NFC SETTINGS" to { activity.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) },
            )
            NfcAvailability.AVAILABLE -> {
                imported?.let { PointsCard(it, balance, onOpenRewards) } ?: ScanCard()
                error?.let {
                    Spacer(Modifier.height(14.dp))
                    NoticeCard(icon = LineIcons.Alert, title = "Couldn't read it", text = it, danger = true)
                }
            }
        }
    }
}

@Composable
private fun ScanCard() {
    val pulse = rememberInfiniteTransition(label = "nfc")
    val scale by pulse.animateFloat(
        initialValue = 0.85f, targetValue = 1.25f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "scale",
    )
    val fade by pulse.animateFloat(
        initialValue = 0.6f, targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "alpha",
    )
    AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, textured = true, contentPadding = PaddingValues(28.dp)) {
        Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(120.dp).scale(scale).alpha(fade).clip(CircleShape).border(2.dp, GREEN, CircleShape)
            )
            Box(
                Modifier.size(88.dp).clip(CircleShape).background(GREEN_SOFT).border(1.dp, GREEN_BORDER, CircleShape),
                contentAlignment = Alignment.Center,
            ) { LineIcon(LineIcons.Nfc, GREEN, size = 40.dp) }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "WAITING FOR WRISTBAND…", color = Color.White, fontFamily = Anton, fontSize = 24.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Hold the wristband against the back of your phone for 1–2 seconds.",
            color = MUTED, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PointsCard(imported: Imported, balance: Int, onOpenRewards: () -> Unit) {
    val r = imported.read
    AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, textured = true, contentPadding = PaddingValues(28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineIcon(LineIcons.Check, GREEN, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                if (imported.added > 0) "POINTS ADDED TO YOUR ACCOUNT" else "WRISTBAND READ",
                color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (imported.added > 0) "+${imported.added.fmt()}" else r.points.fmt(),
                color = Color.White, fontFamily = Anton, fontSize = 64.sp, lineHeight = 70.sp,
            )
            Spacer(Modifier.width(8.dp))
            Text("POINTS", color = MUTED, fontFamily = Anton, fontSize = 22.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                imported.added > 0 -> "From your wristband: ${r.points.fmt()} points."
                imported.added == 0 -> "The points on your wristband were already in your account."
                else -> "Your wristband now has ${r.points.fmt()} points; your balance has been updated."
            },
            color = MUTED, fontSize = 13.sp, lineHeight = 19.sp,
        )
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(BORDER))
        Spacer(Modifier.height(16.dp))
        Text("APP BALANCE", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(4.dp))
        Text("${balance.fmt()} POINTS", color = Color.White, fontFamily = Anton, fontSize = 30.sp)
        Spacer(Modifier.height(16.dp))
        ActionButton("SPEND THEM ON REWARDS →", enabled = true, onClick = onOpenRewards)
        Spacer(Modifier.height(10.dp))
        Text("Wristband ID: ${r.tagId} · tap the wristband again to rescan", color = MUTED, fontSize = 11.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun NoticeCard(
    icon: ImageVector,
    title: String,
    text: String,
    danger: Boolean = false,
    action: Pair<String, () -> Unit>? = null,
) {
    val red = Color(0xFFFF8A8A)
    AppCard(
        background = if (danger) Color(0x1AFF4D4D) else CARD_ELEVATED,
        borderColor = if (danger) Color(0x59FF4D4D) else BORDER,
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LineIcon(icon, if (danger) red else GREEN, size = 22.dp, modifier = Modifier.padding(top = 1.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = if (danger) red else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(text, color = MUTED, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
        action?.let { (label, onClick) ->
            Spacer(Modifier.height(14.dp))
            ActionButton(label, enabled = true, onClick = onClick)
        }
    }
}

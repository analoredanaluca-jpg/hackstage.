package com.example.questsapp.bracelet

import android.app.Activity
import android.content.Intent
import android.nfc.Tag
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.questsapp.data.QuestsViewModel
import com.example.questsapp.rewards.ui.ActionButton
import com.example.questsapp.rewards.ui.DarkDialog
import com.example.questsapp.rewards.ui.GhostButton
import com.example.questsapp.rewards.ui.fmt
import com.example.questsapp.ui.*
import com.example.questsapp.data.QuestPointsConfig
import kotlinx.coroutines.launch
import ro.hackstage.band.Booth

/** Prețul simulat pentru deblocarea linkului social (demo, fără plată reală). */
private const val SOCIAL_UNLOCK_PRICE = "10,00 RON"

/** Pașii ecranului: scanare → alegere → (puncte adăugate | personalizare → scriere → salvat). */
private sealed interface Stage {
    data object Scan : Stage
    data class Choose(val scan: BraceletRead.Scanned, val completedBooths: List<Booth> = emptyList()) : Stage
    data class Added(val scan: BraceletRead.Scanned, val added: Int) : Stage
    data class Customize(val scan: BraceletRead.Scanned) : Stage
    data class Writing(val scan: BraceletRead.Scanned, val medical: MedicalProfile, val socialUrl: String?) : Stage
    data class Saved(val scan: BraceletRead.Scanned) : Stage
}

@Composable
fun BraceletScreen(vm: QuestsViewModel, onBack: () -> Unit, onOpenRewards: () -> Unit) {
    val activity = LocalContext.current as Activity
    val scope = rememberCoroutineScope()
    val balance by vm.pointsBalance.collectAsState()
    var stage by remember { mutableStateOf<Stage>(Stage.Scan) }
    var error by remember { mutableStateOf<String?>(null) }
    // Deblocarea linkului social (demo): ține cât timp e deschisă aplicația.
    var socialUnlocked by rememberSaveable { mutableStateOf(false) }
    val currentStage by rememberUpdatedState(stage)

    // Ce face o atingere a brățării depinde de pas: la scanare o citim, la scriere salvăm personalizarea.
    fun onTag(tag: Tag) {
        when (val s = currentStage) {
            Stage.Scan -> {
                val read = readWristband(tag)
                activity.runOnUiThread {
                    when (read) {
                        is BraceletRead.Scanned -> {
                            error = null
                            scope.launch {
                                val completed = vm.syncBoothVisits(read.visits)
                                stage = Stage.Choose(read, completed)
                            }
                        }
                        is BraceletRead.Error -> error = read.message
                    }
                }
            }
            is Stage.Writing -> {
                val result = WristbandWriter.write(tag, s.scan.tagId, s.medical, s.socialUrl)
                activity.runOnUiThread {
                    if (result == WriteResult.Written) {
                        error = null
                        val saved = s.scan.copy(customization = WristbandCustomization(s.medical, s.socialUrl.orEmpty()))
                        stage = Stage.Saved(saved)
                    } else {
                        error = result.userMessage()
                    }
                }
            }
            else -> Unit
        }
    }

    val reader = remember(activity) { BraceletReader(activity) { tag -> onTag(tag) } }
    var nfc by remember { mutableStateOf(reader.availability()) }

    // Citim doar cât timp ecranul e în față; la revenirea din setări verificăm iar dacă NFC e pornit.
    val lifecycleOwner = LocalLifecycleOwner.current
    // Let Android dispatch the next tap after a successful write.
    val interceptTags = stage !is Stage.Saved
    DisposableEffect(lifecycleOwner, reader, interceptTags) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    nfc = reader.availability()
                    if (interceptTags) reader.start()
                }
                Lifecycle.Event.ON_PAUSE -> reader.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            reader.stop()
        }
    }

    // Înapoi: un pas în urmă în ecran, nu direct afară.
    fun stepBack() {
        error = null
        stage = when (val s = stage) {
            Stage.Scan -> { onBack(); Stage.Scan }
            is Stage.Choose -> Stage.Scan
            is Stage.Added -> Stage.Choose(s.scan)
            is Stage.Customize -> Stage.Choose(s.scan)
            is Stage.Writing -> Stage.Customize(s.scan)
            is Stage.Saved -> Stage.Choose(s.scan)
        }
    }
    BackHandler(enabled = stage != Stage.Scan) { stepBack() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 56.dp)
    ) {
        BrandHeader()
        Text(
            "← BACK", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { stepBack() }.padding(vertical = 4.dp),
        )
        Spacer(Modifier.height(16.dp))

        val customizing = stage is Stage.Customize || stage is Stage.Writing || stage is Stage.Saved
        Text(
            if (customizing) "NFC · CUSTOMIZE" else "NFC · YOUR WRISTBAND",
            color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                append(if (customizing) "MAKE IT\n" else "SCAN YOUR\n")
                withStyle(SpanStyle(color = GREEN)) { append(if (customizing) "YOURS" else "WRISTBAND") }
            },
            color = Color.White, fontFamily = Anton, fontSize = 44.sp, lineHeight = 54.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            when (stage) {
                Stage.Scan -> "Hold your wristband to the back of your phone, then choose what to do: add its points to your account or customize it."
                is Stage.Choose, is Stage.Added -> "Wristband found. What do you want to do with it?"
                else -> "Add emergency medical info and your social link. They're saved on the wristband itself, next to your ticket and points, which stay untouched."
            },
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
            NfcAvailability.AVAILABLE -> when (val s = stage) {
                Stage.Scan -> ScanCard("WAITING FOR WRISTBAND…", "Hold the wristband against the back of your phone for 1–2 seconds.")
                is Stage.Choose -> ChooseCard(
                    scan = s.scan,
                    completedBooths = s.completedBooths,
                    onAddPoints = {
                        val points = s.scan.points ?: return@ChooseCard
                        scope.launch {
                            val added = vm.importBraceletPoints(s.scan.tagId, points)
                            stage = Stage.Added(s.scan, added)
                        }
                    },
                    onCustomize = { stage = Stage.Customize(s.scan) },
                    onRescan = { stage = Stage.Scan },
                )
                is Stage.Added -> PointsCard(s.scan, s.added, balance, onOpenRewards, onBackToOptions = { stage = Stage.Choose(s.scan) })
                is Stage.Customize -> CustomizeForm(
                    scan = s.scan,
                    socialUnlocked = socialUnlocked || s.scan.customization.socialLink.isNotBlank(),
                    onUnlockSocial = { socialUnlocked = true },
                    onSave = { medical, url -> error = null; stage = Stage.Writing(s.scan, medical, url) },
                )
                is Stage.Writing -> {
                    ScanCard("TAP TO SAVE…", "Hold the same wristband against your phone again to write your info onto it.")
                    Spacer(Modifier.height(12.dp))
                    GhostButton("CANCEL", onClick = { error = null; stage = Stage.Customize(s.scan) })
                }
                is Stage.Saved -> SavedCard(s.scan, onBackToOptions = { stage = Stage.Choose(s.scan) })
            }
        }

        if (nfc == NfcAvailability.AVAILABLE) error?.let {
            Spacer(Modifier.height(14.dp))
            NoticeCard(icon = LineIcons.Alert, title = "Something went wrong", text = it, danger = true)
        }
    }
}

// ---------- Pasul 1: scanare (neschimbat) ----------

@Composable
private fun ScanCard(title: String, text: String) {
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
            title, color = Color.White, fontFamily = Anton, fontSize = 24.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text,
            color = MUTED, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------- Pasul 2: alegere ----------

@Composable
private fun ChooseCard(
    scan: BraceletRead.Scanned,
    completedBooths: List<Booth>,
    onAddPoints: () -> Unit,
    onCustomize: () -> Unit,
    onRescan: () -> Unit,
) {
    AppCard(background = CARD_ELEVATED, borderColor = Color(0x24FFFFFF)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineIcon(LineIcons.Check, GREEN, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text("WRISTBAND FOUND", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text("ID ${scan.tagId}", color = MUTED, fontSize = 12.sp)
    }
    Spacer(Modifier.height(14.dp))

    val visitedBits = (0..62).filter { (scan.visits and (1L shl it)) != 0L }
    if (visitedBits.isNotEmpty()) {
        AppCard(background = Color(0xFF0A150E), borderColor = GREEN_BORDER) {
            Text("BOOTH STAMPS", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(6.dp))
            visitedBits.forEach { bit ->
                val booth = Booth.entries.find { it.bit == bit }
                val newlyDone = booth != null && booth in completedBooths
                val suffix = when {
                    newlyDone -> " · Completed (+${QuestPointsConfig.BOOTH_VISIT} pts)"
                    booth != null -> " · Completed"
                    else -> ""
                }
                Text("✓ ${Booth.labelFor(bit)}$suffix", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(14.dp))
    }

    val hasPoints = scan.points != null
    OptionCard(
        title = "ADD POINTS",
        sub = scan.points?.let { "${it.fmt()} points on this wristband. Move them into your account and spend them on rewards." }
            ?: "There are no points on this wristband yet.",
        accent = GREEN,
        tint = Color(0xFF0A150E),
        enabled = hasPoints,
        trailing = scan.points?.let { "+${it.fmt()}" },
        onClick = onAddPoints,
    )
    Spacer(Modifier.height(12.dp))
    val custom = scan.customization
    OptionCard(
        title = "CUSTOMIZE",
        sub = if (!custom.medical.isEmpty || custom.socialLink.isNotBlank())
            "Already customized. Edit your emergency medical info or your social link."
        else "Add emergency medical info and your social link to the wristband.",
        accent = PINK,
        tint = Color(0xFF120C14),
        enabled = true,
        onClick = onCustomize,
    )
    Spacer(Modifier.height(14.dp))
    GhostButton("SCAN ANOTHER WRISTBAND", onClick = onRescan)
}

@Composable
private fun OptionCard(
    title: String,
    sub: String,
    accent: Color,
    tint: Color,
    enabled: Boolean,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    AppCard(
        modifier = Modifier.alpha(if (enabled) 1f else 0.5f),
        background = tint,
        borderColor = accent.copy(alpha = 0.35f),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 20.dp),
        onClick = if (enabled) onClick else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontFamily = Anton, fontSize = 28.sp, lineHeight = 33.sp)
                Spacer(Modifier.height(6.dp))
                Text(sub, color = MUTED, fontSize = 13.sp, lineHeight = 19.sp)
            }
            if (trailing != null) Text(trailing, color = accent, fontFamily = Anton, fontSize = 24.sp)
            else ChevronCircle(accent)
        }
    }
}

// ---------- Puncte adăugate ----------

@Composable
private fun PointsCard(
    scan: BraceletRead.Scanned,
    added: Int,
    balance: Int,
    onOpenRewards: () -> Unit,
    onBackToOptions: () -> Unit,
) {
    val points = scan.points ?: 0
    AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, textured = true, contentPadding = PaddingValues(28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineIcon(LineIcons.Check, GREEN, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                if (added > 0) "POINTS ADDED TO YOUR ACCOUNT" else "WRISTBAND READ",
                color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (added > 0) "+${added.fmt()}" else points.fmt(),
                color = Color.White, fontFamily = Anton, fontSize = 64.sp, lineHeight = 70.sp,
            )
            Spacer(Modifier.width(8.dp))
            Text("POINTS", color = MUTED, fontFamily = Anton, fontSize = 22.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                added > 0 -> "From your wristband: ${points.fmt()} points."
                added == 0 -> "The points on your wristband were already in your account."
                else -> "Your wristband now has ${points.fmt()} points; your balance has been updated."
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
        GhostButton("BACK TO OPTIONS", onClick = onBackToOptions)
    }
}

// ---------- Personalizare ----------

@Composable
private fun CustomizeForm(
    scan: BraceletRead.Scanned,
    socialUnlocked: Boolean,
    onUnlockSocial: () -> Unit,
    onSave: (MedicalProfile, String?) -> Unit,
) {
    val existing = scan.customization
    var allergies by rememberSaveable { mutableStateOf(existing.medical.allergies) }
    var conditions by rememberSaveable { mutableStateOf(existing.medical.conditions) }
    var treatment by rememberSaveable { mutableStateOf(existing.medical.treatment) }
    var bloodGroup by rememberSaveable { mutableStateOf(existing.medical.bloodGroup) }
    var contact by rememberSaveable { mutableStateOf(existing.medical.emergencyContact) }
    var social by rememberSaveable { mutableStateOf(existing.socialLink) }
    var platform by rememberSaveable { mutableStateOf(SocialPlatform.INSTAGRAM) }
    var formError by remember { mutableStateOf<String?>(null) }
    var showUnlock by remember { mutableStateOf(false) }

    // Profil medical
    AppCard(background = CARD_ELEVATED, borderColor = Color(0x24FFFFFF)) {
        Text("EMERGENCY MEDICAL INFO", color = Color.White, fontFamily = Anton, fontSize = 22.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Anyone can read these details. If you add a link, phones open it first. Otherwise, compatible NFC readers show the medical text.",
            color = MUTED, fontSize = 12.sp, lineHeight = 17.sp,
        )
        Spacer(Modifier.height(16.dp))
        Field("Allergies", allergies, "e.g. penicillin, peanuts") { allergies = it }
        Field("Medical conditions", conditions, "e.g. asthma, diabetes") { conditions = it }
        Field("Current treatment", treatment, "e.g. insulin, inhaler") { treatment = it }
        Field("Blood group", bloodGroup, "e.g. A+", capitalize = KeyboardCapitalization.Characters) { bloodGroup = it.take(4) }
        Field("Emergency contact (ICE)", contact, "Name and phone number", keyboard = KeyboardType.Phone, last = true) { contact = it }
    }
    Spacer(Modifier.height(14.dp))

    // Link social (blocat până la deblocarea demo)
    AppCard(background = Color(0xFF120C14), borderColor = PINK.copy(alpha = 0.35f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SOCIAL LINK", color = Color.White, fontFamily = Anton, fontSize = 22.sp, modifier = Modifier.weight(1f))
            if (!socialUnlocked) Pill("LOCKED", PINK.copy(alpha = 0.15f), PINK)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Saving your link makes it public on tap. Phones may ask before opening it. Clear the field to remove your link.",
            color = MUTED, fontSize = 12.sp, lineHeight = 17.sp,
        )
        Spacer(Modifier.height(14.dp))
        if (socialUnlocked) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SocialPlatform.entries.forEach { p ->
                    val on = p == platform
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (on) PINK else CARD).grain(APP_GRAIN_ALPHA)
                            .border(1.dp, if (on) PINK else BORDER, CircleShape)
                            .clickable { platform = p }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(p.label, color = if (on) Color.White else Color(0xFFC7CCD6), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Field("Username or link", social, "@yourname or https://…", keyboard = KeyboardType.Uri, last = true, maxLength = 300) { social = it }
        } else {
            ActionButton("UNLOCK · $SOCIAL_UNLOCK_PRICE", enabled = true, color = PINK, onClick = { showUnlock = true })
        }
    }

    formError?.let {
        Spacer(Modifier.height(12.dp))
        Text(it, color = Color(0xFFFF8A8A), fontSize = 13.sp, lineHeight = 19.sp)
    }
    Spacer(Modifier.height(18.dp))
    ActionButton("SAVE TO WRISTBAND →", enabled = true, onClick = {
        val medical = MedicalProfile(allergies, conditions, treatment, bloodGroup, contact)
        val url: String? = if (social.isBlank()) {
            null
        } else {
            when (val r = ContentSanitizer.sanitizeSocialLink(social, platform)) {
                is SanitizationResult.Accepted -> r.httpsUrl
                is SanitizationResult.Rejected -> { formError = r.reason; return@ActionButton }
            }
        }
        if (medical.isEmpty && url == null && existing == WristbandCustomization()) {
            formError = "Fill in at least one field or add a social link."
            return@ActionButton
        }
        formError = null
        onSave(medical, url)
    })

    if (showUnlock) {
        DarkDialog(onDismiss = { showUnlock = false }) {
            Text("DEMO PURCHASE", color = PINK, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(6.dp))
            Text("UNLOCK SOCIAL LINK", color = Color.White, fontFamily = Anton, fontSize = 26.sp, lineHeight = 31.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                "Demo simulation: unlock adding a social link for $SOCIAL_UNLOCK_PRICE. No real payment is made.",
                color = MUTED, fontSize = 13.sp, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(18.dp))
            ActionButton("CONFIRM DEMO", enabled = true, color = PINK, onClick = { onUnlockSocial(); showUnlock = false })
            Spacer(Modifier.height(10.dp))
            GhostButton("CANCEL", onClick = { showUnlock = false })
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    placeholder: String,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalize: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    last: Boolean = false,
    maxLength: Int = 80,
    onChange: (String) -> Unit,
) {
    // Câmpul activ rămâne mereu vizibil deasupra tastaturii: când primește focus și cât timp tastatura
    // se deschide/își schimbă înălțimea, derulăm ecranul până la el.
    val bringIntoView = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(focused, imeBottom) {
        if (focused) {
            delay(50)
            bringIntoView.bringIntoView()
        }
    }

    Text(label.uppercase(), color = MUTED, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier
            .bringIntoViewRequester(bringIntoView)
            .onFocusChanged { focused = it.hasFocus }
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CARD).grain(APP_GRAIN_ALPHA)
            .border(1.dp, BORDER, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) Text(placeholder, color = Color(0xFF5C626D), fontSize = 14.sp)
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(maxLength)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, capitalization = capitalize),
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(GREEN),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (!last) Spacer(Modifier.height(12.dp))
}

@Composable
private fun SavedCard(scan: BraceletRead.Scanned, onBackToOptions: () -> Unit) {
    val c = scan.customization
    AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, textured = true, contentPadding = PaddingValues(28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineIcon(LineIcons.Check, GREEN, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text("SAVED TO YOUR WRISTBAND", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text("YOU'RE ALL SET", color = Color.White, fontFamily = Anton, fontSize = 34.sp, lineHeight = 40.sp)
        Spacer(Modifier.height(10.dp))
        val tapHint = when {
            c.socialLink.isNotBlank() -> "Lift the band and tap again to open the link. Your phone may ask for confirmation."
            !c.medical.isEmpty -> "Lift the band and tap again to read the medical text offline. Other phones may need an NFC text reader."
            else -> "Public details removed."
        }
        Text(tapHint, color = GREEN, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        val m = c.medical
        listOf(
            "Allergies" to m.allergies, "Conditions" to m.conditions, "Treatment" to m.treatment,
            "Blood group" to m.bloodGroup, "Emergency contact" to m.emergencyContact, "Social link" to c.socialLink,
        ).filter { it.second.isNotBlank() }.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(k, color = MUTED, fontSize = 13.sp, modifier = Modifier.width(120.dp))
                Text(v, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Your ticket and points on the wristband were kept as they were.", color = MUTED, fontSize = 12.sp, lineHeight = 17.sp)
        Spacer(Modifier.height(16.dp))
        ActionButton("BACK TO OPTIONS", enabled = true, onClick = onBackToOptions)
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

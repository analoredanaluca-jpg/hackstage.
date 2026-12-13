package com.example.questsapp.rewards.ui

import com.example.questsapp.ui.grain
import com.example.questsapp.ui.APP_GRAIN_ALPHA
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.rewards.data.ClaimStatus
import com.example.questsapp.rewards.data.ClaimedRewardEntity
import com.example.questsapp.rewards.data.RaffleEntryEntity
import com.example.questsapp.rewards.data.RedeemMethod
import com.example.questsapp.rewards.data.RewardsConfig
import com.example.questsapp.ui.Anton
import com.example.questsapp.ui.AppCard
import com.example.questsapp.ui.BORDER
import com.example.questsapp.ui.BrandHeader
import com.example.questsapp.ui.CARD
import com.example.questsapp.ui.CARD_ELEVATED
import com.example.questsapp.ui.DARK_ON_GREEN
import com.example.questsapp.ui.GREEN
import com.example.questsapp.ui.GREEN_SOFT
import com.example.questsapp.ui.LineIcon
import com.example.questsapp.ui.LineIcons
import com.example.questsapp.ui.MUTED
import com.example.questsapp.ui.PINK
import com.example.questsapp.ui.Pill
import com.example.questsapp.ui.SectionTitle
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

@Composable
fun MyVouchersScreen(
    onBack: () -> Unit,
    vm: MyVouchersViewModel = koinViewModel(),
) {
    val state by vm.state.collectAsState()
    val list = if (state.tab == VoucherTab.ACTIVE) state.active else state.usedOrExpired

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 56.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            BrandHeader()
            Text(
                "← BACK", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onBack).padding(vertical = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text("MY VOUCHERS\n& CLAIMS", color = Color.White, fontFamily = Anton, fontSize = 40.sp, lineHeight = 48.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "Your codes are saved on your phone and work without internet. Show them on site and staff will confirm them.",
                color = MUTED, fontSize = 13.sp, lineHeight = 19.sp,
            )
            if (state.pendingSync > 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.clickable(onClick = vm::syncNow).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineIcon(LineIcons.Sync, GREEN, size = 14.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("${state.pendingSync} to sync · TRY NOW", color = GREEN, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VoucherTab.entries.forEach { t ->
                    val count = if (t == VoucherTab.ACTIVE) state.active.size else state.usedOrExpired.size
                    TabButton("${t.label} ($count)", t == state.tab, Modifier.weight(1f)) { vm.setTab(t) }
                }
            }
        }

        if (list.isEmpty()) {
            item {
                AppCard {
                    Text(
                        if (state.tab == VoucherTab.ACTIVE) "No active vouchers. Do quests, earn points and claim a reward!"
                        else "Nothing used or expired yet.",
                        color = MUTED, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        items(list, key = { it.id }) { c ->
            VoucherCard(c, state.now, onUse = { vm.openRedeem(c.id) })
        }

        if (state.tab == VoucherTab.ACTIVE && state.raffleEntries.isNotEmpty()) {
            item { SectionTitle("RAFFLE TICKETS", Modifier.padding(top = 12.dp)) }
            items(state.raffleEntries, key = { it.id }) { RaffleCard(it) }
        }
    }

    state.redeeming?.let { claim ->
        RedeemDialog(
            claim = claim,
            ui = state.redeemUi,
            onSubmitPin = vm::redeem,
            onClose = vm::closeRedeem,
        )
    }
}

@Composable
private fun TabButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (selected) GREEN else CARD).grain(APP_GRAIN_ALPHA)
            .border(1.dp, if (selected) GREEN else BORDER, CircleShape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) DARK_ON_GREEN else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun VoucherCard(c: ClaimedRewardEntity, now: Long, onUse: () -> Unit) {
    val expired = c.isExpired(now)
    val active = c.isActive(now)
    val accent = c.category.accent()

    AppCard(modifier = Modifier.alpha(if (active) 1f else 0.6f), borderColor = if (active) accent.copy(alpha = 0.45f) else BORDER) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(c.rewardTitle.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 21.sp, lineHeight = 26.sp)
                Text(c.category.label, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            when {
                expired -> Pill("EXPIRED", CARD_ELEVATED, MUTED, bordered = true)
                c.status == ClaimStatus.REDEEMED -> Pill(c.status.label(), CARD_ELEVATED, MUTED, bordered = true)
                c.status == ClaimStatus.SYNCED -> Pill(c.status.label(), GREEN_SOFT, GREEN)
                else -> Pill(c.status.label(), Color(0x1AFFC43D), GOLD)
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(c.voucherCode, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
        Spacer(Modifier.height(12.dp))
        InfoLine("How to use", c.redeemMethod.label)
        when {
            c.redeemedAt != null -> InfoLine("Used on", formatDateTime(c.redeemedAt))
            c.expiresAt != null -> InfoLine(if (expired) "Expired on" else "Expires on", formatDateTime(c.expiresAt))
        }
        InfoLine("Claimed on", formatDateTime(c.claimedAt))
        Spacer(Modifier.height(8.dp))
        Text(c.usageInstructions, color = MUTED, fontSize = 12.sp, lineHeight = 17.sp)
        if (active) {
            Spacer(Modifier.height(14.dp))
            ActionButton("USE NOW →", enabled = true, color = accent, onClick = onUse)
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MUTED, fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
}

@Composable
private fun RaffleCard(e: RaffleEntryEntity) {
    AppCard(borderColor = GOLD.copy(alpha = 0.35f)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(e.rewardTitle.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 19.sp, lineHeight = 24.sp)
                Text("${e.tickets} ${if (e.tickets == 1) "ticket" else "tickets"} · ${e.costXp.pts()}", color = MUTED, fontSize = 12.sp)
            }
            if (e.synced) Pill("SYNCED", GREEN_SOFT, GREEN) else Pill("SAVED LOCALLY", Color(0x1AFFC43D), GOLD)
        }
        Spacer(Modifier.height(10.dp))
        InfoLine("Entry code", e.entryCode)
        InfoLine("Entered on", formatDateTime(e.enteredAt))
    }
}

/**
 * Ecranul de validare la predare. Anti-abuz:
 *  - ceas live + inel animat: un screenshot sau o înregistrare veche se vede imediat (ceasul nu merge);
 *  - FLAG_SECURE: Android blochează screenshot-urile pe acest ecran;
 *  - se închide singur după [RewardsConfig.REDEEM_SCREEN_SECONDS];
 *  - doar staff-ul știe PIN-ul care marchează voucherul ca REDEEMED.
 */
@Composable
private fun RedeemDialog(
    claim: ClaimedRewardEntity,
    ui: RedeemUi,
    onSubmitPin: (String) -> Unit,
    onClose: () -> Unit,
) {
    val accent = claim.category.accent()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var secondsLeft by remember(claim.id) { mutableIntStateOf(RewardsConfig.REDEEM_SCREEN_SECONDS) }
    var pin by remember(claim.id) { mutableStateOf("") }
    val done = ui is RedeemUi.Done || claim.status == ClaimStatus.REDEEMED

    LaunchedEffect(claim.id, done) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
            if (!done) {
                secondsLeft--
                if (secondsLeft <= 0) {
                    onClose()
                    break
                }
            }
        }
    }

    val transition = rememberInfiniteTransition(label = "redeem")
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(2_400, easing = LinearEasing)), label = "angle")
    val pulse by transition.animateFloat(0.94f, 1.06f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")

    DarkDialog(onDismiss = onClose, secure = true, fullWidth = true) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(claim.category.label.uppercase(), color = accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(6.dp))
            Text(claim.rewardTitle.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 24.sp, textAlign = TextAlign.Center, lineHeight = 29.sp)
            Spacer(Modifier.height(16.dp))

            if (done) {
                val at = (ui as? RedeemUi.Done)?.at ?: claim.redeemedAt ?: now
                Box(
                    Modifier.size(150.dp).clip(CircleShape).background(GREEN_SOFT).border(2.dp, GREEN, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { LineIcon(LineIcons.Check, GREEN, size = 72.dp) }
                Spacer(Modifier.height(14.dp))
                Text("REDEEMED", color = GREEN, fontFamily = Anton, fontSize = 32.sp)
                Text("Used on ${formatDateTime(at)}", color = MUTED, fontSize = 13.sp)
                Spacer(Modifier.height(20.dp))
                ActionButton("DONE", enabled = true, onClick = onClose)
                return@Column
            }

            // Inel animat + ceas live
            Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().rotate(angle)) {
                    drawArc(
                        brush = Brush.sweepGradient(listOf(accent, PINK, GOLD, accent)),
                        startAngle = 0f, sweepAngle = 360f, useCenter = false,
                        style = Stroke(width = 8.dp.toPx()),
                    )
                }
                if (claim.redeemMethod == RedeemMethod.QR_SCAN) {
                    QrCode("BPV1|${claim.id}|${claim.voucherCode}", size = 132.dp)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.scale(pulse)) {
                        Text(formatClock(now), color = Color.White, fontFamily = Anton, fontSize = 34.sp)
                        Text("LIVE CLOCK", color = accent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                    }
                }
            }
            if (claim.redeemMethod == RedeemMethod.QR_SCAN) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LineIcon(LineIcons.Clock, Color.White, size = 15.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(formatClock(now), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(claim.voucherCode, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(4.dp))
            Text("Closes in ${secondsLeft}s", color = MUTED, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Text(claim.usageInstructions, color = MUTED, fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(18.dp))

            Text("PIN STAFF", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter(Char::isDigit).take(6) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                textStyle = TextStyle(color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, letterSpacing = 8.sp),
                cursorBrush = SolidColor(accent),
                modifier = Modifier
                    .width(180.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
                    .border(1.dp, BORDER, RoundedCornerShape(14.dp))
                    .padding(vertical = 12.dp),
            )
            if (RewardsConfig.SHOW_DEMO_PIN) {
                Spacer(Modifier.height(6.dp))
                Text("Demo: the staff PIN is ${RewardsConfig.DEMO_STAFF_PIN}", color = MUTED, fontSize = 11.sp)
            }
            (ui as? RedeemUi.Error)?.let {
                Spacer(Modifier.height(8.dp))
                Text(it.text, color = Color(0xFFFF6B6B), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
            ActionButton(
                if (ui == RedeemUi.Working) "VALIDATING…" else "CONFIRM (STAFF) → REDEEMED",
                enabled = pin.length >= 4 && ui != RedeemUi.Working,
                color = accent,
                onClick = { onSubmitPin(pin) },
            )
            Spacer(Modifier.height(10.dp))
            GhostButton("CLOSE", onClick = onClose)
        }
    }
}

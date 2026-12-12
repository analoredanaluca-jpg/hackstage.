package com.example.questsapp.rewards.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.rewards.data.RewardKind
import com.example.questsapp.rewards.data.RewardsConfig
import com.example.questsapp.ui.Anton
import com.example.questsapp.ui.AppCard
import com.example.questsapp.ui.BORDER
import com.example.questsapp.ui.BrandHeader
import com.example.questsapp.ui.CARD
import com.example.questsapp.ui.CARD_ELEVATED
import com.example.questsapp.ui.CARD_FEATURED
import com.example.questsapp.ui.Chip
import com.example.questsapp.ui.ChevronCircle
import com.example.questsapp.ui.DARK_ON_GREEN
import com.example.questsapp.ui.GREEN
import com.example.questsapp.ui.GREEN_BORDER
import com.example.questsapp.ui.MUTED
import com.example.questsapp.ui.Pill
import com.example.questsapp.ui.SectionTitle
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

@Composable
fun RewardsScreen(
    onBack: () -> Unit,
    onOpenVouchers: () -> Unit,
    vm: RewardsViewModel = koinViewModel(),
) {
    val state by vm.state.collectAsState()

    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(3_500)
            vm.consumeMessage()
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 56.dp),
        ) {
            item { RewardsHeader(state, onBack, onOpenVouchers) }
            item {
                FilterRow(state.filter, vm::setFilter)
                Spacer(Modifier.height(18.dp))
            }
            if (state.loading) {
                item { Text("Se încarcă recompensele…", color = MUTED, fontSize = 13.sp) }
            }
            var lastCategory: Any? = null
            state.items.forEach { item ->
                if (state.filter == RewardFilter.ALL && item.reward.category != lastCategory) {
                    lastCategory = item.reward.category
                    item(key = "h_${item.reward.category}") {
                        CategoryHeader(item.reward.category.label, item.reward.category.accent())
                    }
                }
                item(key = item.reward.id) {
                    RewardCatalogCard(item, onAction = { vm.openConfirm(item.reward) })
                    Spacer(Modifier.height(14.dp))
                }
            }
        }

        state.message?.let { msg ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(20.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CARD_ELEVATED)
                    .border(1.dp, BORDER, RoundedCornerShape(16.dp))
                    .clickable { vm.consumeMessage() }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    when (val d = state.dialog) {
        is RewardDialog.Confirm -> ConfirmDialog(
            dialog = d, balance = state.balance, busy = state.busy,
            onTickets = vm::setTickets, onConfirm = vm::confirm, onDismiss = vm::dismissDialog,
        )
        is RewardDialog.Claimed -> SuccessDialog(
            title = d.title, headline = "VOUCHER GENERAT", code = d.code,
            detail = d.expiresAt?.let { "Valabil până la ${formatDateTime(it)}" } ?: "Fără dată de expirare",
            onOpenVouchers = { vm.dismissDialog(); onOpenVouchers() }, onDismiss = vm::dismissDialog,
        )
        is RewardDialog.RaffleEntered -> SuccessDialog(
            title = d.title, headline = "AI INTRAT LA TOMBOLĂ", code = d.code,
            detail = "${d.tickets} ${if (d.tickets == 1) "bilet" else "bilete"} înregistrate. Mult noroc!",
            onOpenVouchers = { vm.dismissDialog(); onOpenVouchers() }, onDismiss = vm::dismissDialog,
        )
        null -> Unit
    }
}

@Composable
private fun RewardsHeader(state: RewardsUiState, onBack: () -> Unit, onOpenVouchers: () -> Unit) {
    BrandHeader()
    Text(
        "← ÎNAPOI", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clickable(onClick = onBack).padding(vertical = 4.dp),
    )
    Spacer(Modifier.height(16.dp))
    Text("REWARDS · BEACH, PLEASE! × NIBIRU", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
    Spacer(Modifier.height(8.dp))
    Text(
        buildAnnotatedString {
            append("CHELTUIE-ȚI\n")
            withStyle(SpanStyle(color = GREEN)) { append("PUNCTELE") }
        },
        color = Color.White, fontFamily = Anton, fontSize = 44.sp, lineHeight = 54.sp,
    )
    Spacer(Modifier.height(20.dp))

    AppCard(background = CARD_ELEVATED, borderColor = Color(0x24FFFFFF)) {
        Text("SOLD PUNCTE DISPONIBIL", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(6.dp))
        Text(state.balance.pts(),color = Color.White, fontFamily = Anton, fontSize = 40.sp)
        if (state.pendingSync > 0) {
            Spacer(Modifier.height(4.dp))
            Text("⏳ ${state.pendingSync} operații așteaptă sincronizarea (merg și offline)", color = MUTED, fontSize = 12.sp)
        }
    }
    Spacer(Modifier.height(12.dp))
    AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, onClick = onOpenVouchers) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("MY VOUCHERS & CLAIMS", color = Color.White, fontFamily = Anton, fontSize = 22.sp)
                Text("${state.activeVouchers} active · disponibile și offline", color = MUTED, fontSize = 12.sp)
            }
            ChevronCircle(GREEN)
        }
    }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun FilterRow(selected: RewardFilter, onSelect: (RewardFilter) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RewardFilter.entries.forEach { f ->
            val on = f == selected
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (on) GREEN else CARD)
                    .border(1.dp, if (on) GREEN else BORDER, CircleShape)
                    .clickable { onSelect(f) }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(f.label, color = if (on) DARK_ON_GREEN else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CategoryHeader(text: String, accent: Color) {
    Row(Modifier.padding(top = 10.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.width(10.dp))
        SectionTitle(text.uppercase())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RewardCatalogCard(item: RewardItemUi, onAction: () -> Unit) {
    val r = item.reward
    val accent = r.category.accent()
    val isRaffle = r.kind == RewardKind.RAFFLE

    AppCard(
        modifier = Modifier.alpha(if (item.availability == Availability.SOLD_OUT) 0.55f else 1f),
        background = if (item.canClaim) CARD_FEATURED else CARD,
        borderColor = if (item.canClaim) accent.copy(alpha = 0.55f) else BORDER,
        textured = r.category == com.example.questsapp.rewards.data.RewardCategory.LEGENDARY,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.1f))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(r.emoji, fontSize = 24.sp) }
            Column(Modifier.weight(1f)) {
                Text(r.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                Spacer(Modifier.height(4.dp))
                Text(r.description, color = MUTED, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }

        val chips = buildList {
            if (isRaffle) add("🎟️ Preț per bilet")
            if (item.ticketsOwned > 0) add("✅ Ai ${item.ticketsOwned} ${if (item.ticketsOwned == 1) "bilet" else "bilete"}")
            r.stockRemaining?.let { add(if (it > 0) "📦 Mai sunt $it" else "📦 Epuizat") }
            r.dropWindowLabel()?.let { add("⏰ Drop zilnic $it") }
        }
        if (chips.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { Chip(it) }
            }
        }

        r.disclaimer?.let {
            Spacer(Modifier.height(10.dp))
            Text("ⓘ $it", color = MUTED, fontSize = 11.sp, lineHeight = 16.sp)
        }

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(r.costXp.fmt(), color = if (item.canAfford) accent else Color.White, fontFamily = Anton, fontSize = 30.sp)
                Spacer(Modifier.width(4.dp))
                Text(if (isRaffle) "PUNCTE / BILET" else "PUNCTE",color = MUTED, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
            }
            Pill(r.category.label.uppercase(), accent.copy(alpha = 0.12f), accent)
        }

        if (!item.canAfford) {
            // Cât din drum a parcurs userul până la recompensă.
            val pct = 1f - item.missingXp.toFloat() / r.costXp
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color(0xFF1B2028))) {
                Box(Modifier.fillMaxWidth(pct.coerceIn(0f, 1f)).fillMaxHeight().background(accent.copy(alpha = 0.7f)))
            }
        }

        Spacer(Modifier.height(14.dp))
        val label = when {
            item.availability == Availability.SOLD_OUT -> "EPUIZAT"
            item.availability == Availability.OUTSIDE_WINDOW -> "DROP-UL SE DESCHIDE LA ${r.dropWindowLabel()?.substringBefore(" ")}"
            !item.canAfford -> "🔒 ÎȚI MAI LIPSESC ${item.missingXp.fmt()} PUNCTE"
            isRaffle -> "INTRĂ LA TOMBOLĂ →"
            else -> "CLAIM →"
        }
        ActionButton(label, enabled = item.canClaim, color = accent, onClick = onAction)
    }
}

@Composable
private fun ConfirmDialog(
    dialog: RewardDialog.Confirm,
    balance: Int,
    busy: Boolean,
    onTickets: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val r = dialog.reward
    val isRaffle = r.kind == RewardKind.RAFFLE
    val maxAffordable = (balance / r.costXp).coerceIn(1, RewardsConfig.MAX_TICKETS_PER_ENTRY)
    val total = r.costXp * dialog.tickets
    val after = balance - total

    DarkDialog(onDismiss = onDismiss) {
        Text(r.emoji, fontSize = 36.sp)
        Spacer(Modifier.height(10.dp))
        Text(if (isRaffle) "Intri la tombolă?" else "Confirmi revendicarea?", color = MUTED, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(r.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
        Spacer(Modifier.height(14.dp))

        if (isRaffle) {
            Text("BILETE", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StepperButton("−", enabled = dialog.tickets > 1 && !busy) { onTickets(dialog.tickets - 1) }
                Text("${dialog.tickets}", color = Color.White, fontFamily = Anton, fontSize = 30.sp, modifier = Modifier.width(44.dp), textAlign = TextAlign.Center)
                StepperButton("+", enabled = dialog.tickets < maxAffordable && !busy) { onTickets(dialog.tickets + 1) }
                Text("max $maxAffordable cu soldul actual", color = MUTED, fontSize = 11.sp)
            }
            Spacer(Modifier.height(14.dp))
        }

        SummaryLine("Cost", total.pts())
        SummaryLine("Sold actual", balance.pts())
        SummaryLine("Sold după", after.pts(), highlight = true)
        Spacer(Modifier.height(10.dp))
        Text(
            if (isRaffle) "Punctele cheltuite pe bilete nu se returnează, indiferent de rezultatul extragerii."
            else "Primești un cod unic, vizibil și offline în My Vouchers. Folosește-l la fața locului: ${r.redeemMethod.label.lowercase()}.",
            color = MUTED, fontSize = 12.sp, lineHeight = 17.sp,
        )
        r.disclaimer?.let {
            Spacer(Modifier.height(6.dp))
            Text("ⓘ $it", color = MUTED, fontSize = 11.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.height(18.dp))
        ActionButton(
            if (busy) "SE PROCESEAZĂ…" else if (isRaffle) "CUMPĂR ${dialog.tickets} ${if (dialog.tickets == 1) "BILET" else "BILETE"}" else "CONFIRM CLAIM",
            enabled = !busy && after >= 0,
            color = r.category.accent(),
            onClick = onConfirm,
        )
        Spacer(Modifier.height(10.dp))
        GhostButton("ANULEAZĂ", onClick = onDismiss)
    }
}

@Composable
private fun SummaryLine(label: String, value: String, highlight: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MUTED, fontSize = 13.sp)
        Text(value, color = if (highlight) GREEN else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StepperButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (enabled) CARD_ELEVATED else CARD)
            .border(1.dp, BORDER, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) Color.White else MUTED, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SuccessDialog(
    title: String,
    headline: String,
    code: String,
    detail: String,
    onOpenVouchers: () -> Unit,
    onDismiss: () -> Unit,
) {
    DarkDialog(onDismiss = onDismiss) {
        Text("✓ $headline", color = GREEN, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(8.dp))
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CARD_ELEVATED)
                .border(1.dp, GREEN_BORDER, RoundedCornerShape(14.dp))
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(code, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(detail, color = MUTED, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        ActionButton("VEZI ÎN MY VOUCHERS →", enabled = true, onClick = onOpenVouchers)
        Spacer(Modifier.height(10.dp))
        GhostButton("ÎNCHIDE", onClick = onDismiss)
    }
}

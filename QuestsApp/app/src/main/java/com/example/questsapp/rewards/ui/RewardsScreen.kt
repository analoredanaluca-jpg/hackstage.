package com.example.questsapp.rewards.ui

import com.example.questsapp.ui.grain
import com.example.questsapp.ui.APP_GRAIN_ALPHA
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.onSizeChanged
import com.example.questsapp.R
import com.example.questsapp.ui.BACKDROP_HEIGHT
import com.example.questsapp.ui.PhotoBackdrop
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
import com.example.questsapp.ui.LineIcon
import com.example.questsapp.ui.LineIcons
import com.example.questsapp.ui.MUTED
import com.example.questsapp.ui.Pill
import com.example.questsapp.ui.SectionTitle
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

/** Cât de vizibilă e poza de fundal (poza de la Rewards e de noapte, întunecată, deci poate fi mai opacă). */
private const val REWARDS_BACKDROP_ALPHA = 0.24f

@Composable
fun RewardsScreen(
    onBack: () -> Unit,
    onOpenVouchers: () -> Unit,
    vm: RewardsViewModel = koinViewModel(),
) {
    val state by vm.state.collectAsState()
    var detailsId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(3_500)
            vm.consumeMessage()
        }
    }

    val listState = rememberLazyListState()
    var headerPx by remember { mutableStateOf(0) }

    Box(Modifier.fillMaxSize()) {
        // Poza de fundal sus: urcă odată cu lista și dispare după ce header-ul iese din ecran.
        PhotoBackdrop(
            R.drawable.bg_rewards,
            alpha = REWARDS_BACKDROP_ALPHA,
            modifier = Modifier
                .fillMaxWidth()
                .height(BACKDROP_HEIGHT)
                .graphicsLayer {
                    val off = listState.firstVisibleItemScrollOffset.toFloat()
                    translationY = when (listState.firstVisibleItemIndex) {
                        0 -> -off
                        1 -> -(headerPx + off)
                        else -> -size.height
                    }
                },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 56.dp),
        ) {
            item {
                Column(Modifier.onSizeChanged { headerPx = it.height }) {
                    RewardsHeader(state, onBack, onOpenVouchers)
                }
            }
            item {
                FilterRow(state.filter, vm::setFilter)
                Spacer(Modifier.height(18.dp))
            }
            if (state.loading) {
                item { Text("Loading rewards…", color = MUTED, fontSize = 13.sp) }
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
                    RewardCatalogCard(item, onOpen = { detailsId = item.reward.id })
                    Spacer(Modifier.height(10.dp))
                }
            }
        }

        state.message?.let { msg ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(20.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
                    .border(1.dp, BORDER, RoundedCornerShape(16.dp))
                    .clickable { vm.consumeMessage() }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    state.items.firstOrNull { it.reward.id == detailsId }?.let { item ->
        RewardDetailsDialog(
            item = item,
            onAction = { detailsId = null; vm.openConfirm(item.reward) },
            onDismiss = { detailsId = null },
        )
    }

    when (val d = state.dialog) {
        is RewardDialog.Confirm -> ConfirmDialog(
            dialog = d, balance = state.balance, busy = state.busy,
            onTickets = vm::setTickets, onConfirm = vm::confirm, onDismiss = vm::dismissDialog,
        )
        is RewardDialog.Claimed -> SuccessDialog(
            title = d.title, headline = "VOUCHER CREATED", code = d.code,
            detail = d.expiresAt?.let { "Valid until ${formatDateTime(it)}" } ?: "No expiry date",
            onOpenVouchers = { vm.dismissDialog(); onOpenVouchers() }, onDismiss = vm::dismissDialog,
        )
        is RewardDialog.RaffleEntered -> SuccessDialog(
            title = d.title, headline = "YOU'RE IN THE RAFFLE", code = d.code,
            detail = "${d.tickets} ${if (d.tickets == 1) "ticket" else "tickets"} registered. Good luck!",
            onOpenVouchers = { vm.dismissDialog(); onOpenVouchers() }, onDismiss = vm::dismissDialog,
        )
        null -> Unit
    }
}

@Composable
private fun RewardsHeader(state: RewardsUiState, onBack: () -> Unit, onOpenVouchers: () -> Unit) {
    BrandHeader()
    Text(
        "← BACK", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clickable(onClick = onBack).padding(vertical = 4.dp),
    )
    Spacer(Modifier.height(16.dp))
    Text("REWARDS · BEACH, PLEASE! × NIBIRU", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
    Spacer(Modifier.height(8.dp))
    Text(
        buildAnnotatedString {
            append("SPEND YOUR\n")
            withStyle(SpanStyle(color = GREEN)) { append("POINTS") }
        },
        color = Color.White, fontFamily = Anton, fontSize = 44.sp, lineHeight = 54.sp,
    )
    Spacer(Modifier.height(20.dp))

    AppCard(background = CARD_ELEVATED, borderColor = Color(0x24FFFFFF)) {
        Text("AVAILABLE POINTS BALANCE", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(6.dp))
        Text(state.balance.pts(),color = Color.White, fontFamily = Anton, fontSize = 40.sp)
        if (state.pendingSync > 0) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineIcon(LineIcons.Sync, MUTED, size = 13.dp)
                Spacer(Modifier.width(6.dp))
                Text("${state.pendingSync} actions waiting to sync (they work offline too)", color = MUTED, fontSize = 12.sp)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, onClick = onOpenVouchers) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("MY VOUCHERS & CLAIMS", color = Color.White, fontFamily = Anton, fontSize = 22.sp)
                Text("${state.activeVouchers} active · available offline too", color = MUTED, fontSize = 12.sp)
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
                    .background(if (on) GREEN else CARD).grain(APP_GRAIN_ALPHA)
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

/** Card compact: titlu + o linie de status, prețul în dreapta. Detaliile se deschid la apăsare. */
@Composable
private fun RewardCatalogCard(item: RewardItemUi, onOpen: () -> Unit) {
    val r = item.reward
    val accent = r.category.accent()
    val isRaffle = r.kind == RewardKind.RAFFLE
    val soldOut = item.availability == Availability.SOLD_OUT

    // Fiecare categorie își păstrează mereu culoarea (verde / mov / auriu), nu doar când îți permiți recompensa.
    AppCard(
        modifier = Modifier.alpha(if (soldOut) 0.55f else 1f),
        background = accent.copy(alpha = if (item.canClaim) 0.10f else 0.06f).compositeOver(CARD),
        borderColor = accent.copy(alpha = if (item.canClaim) 0.6f else 0.3f),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = onOpen,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    r.title.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 18.sp, lineHeight = 22.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                val (status, statusColor) = when {
                    soldOut -> "Sold out" to Color(0xFFFF5A4D)
                    item.availability == Availability.OUTSIDE_WINDOW -> "Drop opens at ${r.dropWindowLabel()?.substringBefore(" ")}" to MUTED
                    item.ticketsOwned > 0 -> "You have ${item.ticketsOwned} ${if (item.ticketsOwned == 1) "ticket" else "tickets"}" to accent
                    !item.canAfford -> "${item.missingXp.fmt()} more points needed" to MUTED
                    r.stockRemaining != null && r.stockRemaining > 0 -> "Available · ${r.stockRemaining} left" to accent
                    else -> "Available" to accent
                }
                Text(status, color = statusColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(r.costXp.fmt(), color = accent, fontFamily = Anton, fontSize = 22.sp, lineHeight = 26.sp)
                Text(if (isRaffle) "pts / ticket" else "pts", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (!item.canAfford && !soldOut) {
            // Bară subțire în culoarea categoriei: cât de aproape ești de recompensă.
            val pct = (1f - item.missingXp.toFloat() / r.costXp).coerceIn(0f, 1f)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0xFF1B2028))) {
                Box(Modifier.fillMaxWidth(pct).fillMaxHeight().background(accent.copy(alpha = 0.8f)))
            }
        }
    }
}

/** Detaliile complete ale unei recompense, deschise la apăsarea pe card. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RewardDetailsDialog(item: RewardItemUi, onAction: () -> Unit, onDismiss: () -> Unit) {
    val r = item.reward
    val accent = r.category.accent()
    val isRaffle = r.kind == RewardKind.RAFFLE

    DarkDialog(onDismiss = onDismiss) {
        Text(r.category.label.uppercase(), color = accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Text(r.title.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 26.sp, lineHeight = 31.sp, modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(r.costXp.fmt(), color = accent, fontFamily = Anton, fontSize = 26.sp, lineHeight = 31.sp)
                Text(if (isRaffle) "points / ticket" else "points", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(r.description, color = Color(0xFFC7CCD6), fontSize = 14.sp, lineHeight = 20.sp)

        val owned = item.ticketsOwned
        val hasChips = owned > 0 || (r.stockRemaining ?: 0) > 0 || r.dropWindowLabel() != null
        if (hasChips) {
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (owned > 0) Chip("You have $owned ${if (owned == 1) "ticket" else "tickets"}", LineIcons.Check, accent)
                r.stockRemaining?.takeIf { it > 0 }?.let { Chip("$it left") }
                r.dropWindowLabel()?.let { Chip("Daily drop $it") }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("How to use: ${r.redeemMethod.label.lowercase()}.", color = MUTED, fontSize = 12.sp, lineHeight = 17.sp)
        r.disclaimer?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = MUTED, fontSize = 11.sp, lineHeight = 16.sp)
        }

        if (!item.canAfford && item.availability != Availability.SOLD_OUT) {
            val pct = 1f - item.missingXp.toFloat() / r.costXp
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color(0xFF1B2028))) {
                Box(Modifier.fillMaxWidth(pct.coerceIn(0f, 1f)).fillMaxHeight().background(accent.copy(alpha = 0.7f)))
            }
        }

        Spacer(Modifier.height(18.dp))
        val label = when {
            item.availability == Availability.SOLD_OUT -> "SOLD OUT"
            item.availability == Availability.OUTSIDE_WINDOW -> "DROP OPENS AT ${r.dropWindowLabel()?.substringBefore(" ")}"
            !item.canAfford -> "YOU NEED ${item.missingXp.fmt()} MORE POINTS"
            isRaffle -> "ENTER RAFFLE →"
            else -> "CLAIM →"
        }
        ActionButton(label, enabled = item.canClaim, color = accent, onClick = onAction)
        Spacer(Modifier.height(10.dp))
        GhostButton("CLOSE", onClick = onDismiss)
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
        Text(
            if (isRaffle) "ENTER THE RAFFLE?" else "CONFIRM YOUR CLAIM?",
            color = r.category.accent(), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(r.title.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 26.sp, lineHeight = 31.sp)
        Spacer(Modifier.height(14.dp))

        if (isRaffle) {
            Text("TICKETS", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StepperButton("−", enabled = dialog.tickets > 1 && !busy) { onTickets(dialog.tickets - 1) }
                Text("${dialog.tickets}", color = Color.White, fontFamily = Anton, fontSize = 30.sp, modifier = Modifier.width(44.dp), textAlign = TextAlign.Center)
                StepperButton("+", enabled = dialog.tickets < maxAffordable && !busy) { onTickets(dialog.tickets + 1) }
                Text("max $maxAffordable with your current balance", color = MUTED, fontSize = 11.sp)
            }
            Spacer(Modifier.height(14.dp))
        }

        SummaryLine("Cost", total.pts())
        SummaryLine("Current balance", balance.pts())
        SummaryLine("Balance after", after.pts(), highlight = true)
        Spacer(Modifier.height(10.dp))
        Text(
            if (isRaffle) "Points spent on tickets aren't refunded, whatever the result of the draw."
            else "You'll get a unique code, available offline in My Vouchers. Use it on site: ${r.redeemMethod.label.lowercase()}.",
            color = MUTED, fontSize = 12.sp, lineHeight = 17.sp,
        )
        r.disclaimer?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = MUTED, fontSize = 11.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.height(18.dp))
        ActionButton(
            if (busy) "PROCESSING…" else if (isRaffle) "BUY ${dialog.tickets} ${if (dialog.tickets == 1) "TICKET" else "TICKETS"}" else "CONFIRM CLAIM",
            enabled = !busy && after >= 0,
            color = r.category.accent(),
            onClick = onConfirm,
        )
        Spacer(Modifier.height(10.dp))
        GhostButton("CANCEL", onClick = onDismiss)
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
            .background(if (enabled) CARD_ELEVATED else CARD).grain(APP_GRAIN_ALPHA)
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineIcon(LineIcons.Check, GREEN, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(headline, color = GREEN, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
                .border(1.dp, GREEN_BORDER, RoundedCornerShape(14.dp))
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(code, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(detail, color = MUTED, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        ActionButton("VIEW IN MY VOUCHERS →", enabled = true, onClick = onOpenVouchers)
        Spacer(Modifier.height(10.dp))
        GhostButton("CLOSE", onClick = onDismiss)
    }
}

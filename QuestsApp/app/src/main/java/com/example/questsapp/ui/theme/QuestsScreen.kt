package com.example.questsapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.data.GOAL
import com.example.questsapp.data.QuestsViewModel
import com.example.questsapp.R
import kotlinx.coroutines.delay

/** Cât de vizibilă e poza de fundal (poza de la Quests e luminoasă, de zi, deci mai transparentă). */
private const val QUESTS_BACKDROP_ALPHA = 0.09f

/** Cât de jos coboară poza de fundal de sus (Quests și Rewards). */
val BACKDROP_HEIGHT = 620.dp

@Composable
fun QuestsScreen(vm: QuestsViewModel, onOpenRoute: (String) -> Unit, onBack: () -> Unit) {
    val quests by vm.quests.collectAsState()
    val balance by vm.pointsBalance.collectAsState()
    var showDone by rememberSaveable { mutableStateOf(false) }
    val shown = quests.filter { it.done == showDone }

    var left by remember { mutableStateOf(43195) }
    LaunchedEffect(Unit) {
        while (left > 0) {
            delay(1000)
            left--
        }
    }
    val timer = "%02dh : %02dm : %02ds".format(left / 3600, (left % 3600) / 60, left % 60)

    Box(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
    // Poza de fundal sus, alb-negru și palidă, care se stinge în fundal spre jos.
    PhotoBackdrop(
        R.drawable.bg_quests,
        alpha = QUESTS_BACKDROP_ALPHA,
        modifier = Modifier.fillMaxWidth().height(BACKDROP_HEIGHT),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 56.dp)
    ) {
        BrandHeader()

        // Banner resetare
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(GREEN_SOFT)
                .border(1.dp, GREEN_BORDER, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("QUESTS RESET IN", color = GREEN, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x73000000)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                Text(timer, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(16.dp))

        Text(
            "← BACK", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onBack).padding(vertical = 4.dp),
        )
        Spacer(Modifier.height(16.dp))

        // Hero
        Text("7–11 JULY · FESTIVAL QUESTS", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                append("DO QUESTS,\nEARN ")
                withStyle(SpanStyle(color = GREEN)) { append("REWARDS") }
            },
            color = Color.White, fontFamily = Anton, fontSize = 44.sp, lineHeight = 54.sp,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Scan codes around the festival, collect points on your wristband and unlock exclusive prizes.",
            color = MUTED, fontSize = 14.sp, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(24.dp))

        ProgressCard(balance, GOAL)

        // Recompense
        SectionTitle("PICK YOUR REWARD", Modifier.padding(top = 32.dp, bottom = 14.dp))
        AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, textured = true, onClick = { onOpenRoute("rewards") }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("BALANCE: ${"%,d".format(java.util.Locale.US, balance)} POINTS", color = Color.White, fontFamily = Anton, fontSize = 24.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Instant Perks, Nibiru vouchers and Legendary Drops & Raffles", color = MUTED, fontSize = 13.sp, lineHeight = 19.sp)
                }
                ChevronCircle(GREEN)
            }
        }

        // Quest-uri
        Row(
            Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle("LINE-UP QUESTS")
            Text("${shown.size} shown", color = MUTED, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TabPill("Available (${quests.count { !it.done }})", !showDone, Modifier.weight(1f)) { showDone = false }
            TabPill("Completed (${quests.count { it.done }})", showDone, Modifier.weight(1f)) { showDone = true }
        }
        Spacer(Modifier.height(18.dp))

        if (shown.isEmpty()) {
            AppCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No quests here yet", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (!showDone) "You've finished all the available quests."
                        else "Tap an available quest to mark it as completed.",
                        color = MUTED, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 19.sp,
                    )
                }
            }
        } else {
            shown.forEach { q ->
                QuestCard(q) {
                    val route = q.route
                    if (route != null) onOpenRoute(route) else vm.toggleQuest(q.id)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
    }
}

@Composable
private fun TabPill(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (selected) GREEN else CARD).grain(APP_GRAIN_ALPHA)
            .border(1.dp, if (selected) GREEN else BORDER, CircleShape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) DARK_ON_GREEN else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}
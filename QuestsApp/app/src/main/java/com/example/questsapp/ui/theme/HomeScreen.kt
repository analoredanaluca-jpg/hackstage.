package com.example.questsapp.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.questsapp.R
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.data.GOAL
import com.example.questsapp.data.QuestsViewModel
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDateTime

private val FESTIVAL_START: LocalDateTime = LocalDateTime.of(2027, 7, 7, 0, 0)

/** Cât de vizibilă e poza de fundal (0 = deloc, 1 = complet). Mai mare = se vede mai tare. */
private const val FIREWORKS_ALPHA = 0.16f

@Composable
private fun FireworksBackdrop(modifier: Modifier) {
    Box(modifier.clipToBounds()) {
        Image(
            painter = painterResource(R.drawable.bg_fireworks),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            // Poza e deja alb-negru; filtrul garantează asta și dacă e înlocuită cu una color.
            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
            modifier = Modifier.fillMaxSize().alpha(FIREWORKS_ALPHA),
        )
        // Sus se topește din fundal (unde se termină videoul), jos se stinge din nou în fundal.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to BG,
                    0.22f to BG.copy(alpha = 0f),
                    0.75f to BG.copy(alpha = 0f),
                    1f to BG,
                )
            )
        )
    }
}
private val CARD_PADDING = PaddingValues(horizontal = 24.dp, vertical = 22.dp)

private enum class HomeDestination { QUESTS, REWARDS, BRACELET }

private data class ActionCard(val title: String, val sub: String, val accent: Color, val tint: Color, val opens: HomeDestination)

private val actionCards = listOf(
    ActionCard("QUESTS", "Earn points and unlock levels", GREEN, Color(0xFF0C0D0C), HomeDestination.QUESTS),
    ActionCard("REWARDS", "Perks, Nibiru vouchers and Legendary drops for your points", PINK, Color(0xFF120C14), HomeDestination.REWARDS),
    ActionCard("MY WRISTBAND", "Scan the NFC chip and add the points from your wristband to your account", GREEN, Color(0xFF0A150E), HomeDestination.BRACELET),
)

@Composable
private fun TimeBox(value: Long, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(GREEN_SOFT)
            .border(1.dp, GREEN_BORDER, RoundedCornerShape(16.dp))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("%02d".format(value), color = Color.White, fontFamily = Anton, fontSize = 28.sp)
        Text(label, color = GREEN, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
    }
}

@Composable
fun HomeScreen(
    vm: QuestsViewModel,
    onOpenQuests: () -> Unit,
    onOpenBagCheck: () -> Unit,
    onOpenRewards: () -> Unit,
    onOpenBracelet: () -> Unit,
) {
    val quests by vm.quests.collectAsState()
    val balance by vm.pointsBalance.collectAsState()
    val next = quests.firstOrNull { !it.done }
    val pct = (balance.toFloat() / GOAL).coerceIn(0f, 1f)

    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = LocalDateTime.now()
        }
    }
    val total = Duration.between(now, FESTIVAL_START).seconds.coerceAtLeast(0L)

    // Videoul de fundal se termină la titlul "EXPLORE" (cu fade în partea de jos)
    var videoHeightPx by remember { mutableIntStateOf(0) }
    var containerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val density = LocalDensity.current

    Box(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .onGloballyPositioned { containerCoords = it }
    ) {
    if (videoHeightPx > 0) {
        // Poza cu artificii, alb-negru și foarte palidă, în spatele secțiunii de sub "EXPLORE" (ca pe site-ul BP)
        FireworksBackdrop(
            Modifier
                .matchParentSize()
                .padding(top = with(density) { videoHeightPx.toDp() })
        )
        HeroVideoBackground(
            Modifier
                .fillMaxWidth()
                .height(with(density) { videoHeightPx.toDp() })
        )
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 56.dp)
    ) {
        BrandHeader()

        // Hero
        Text("7–11 JULY 2027", color = GREEN, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                append("THE WORLD’S ")
                withStyle(SpanStyle(color = GREEN)) { append("LARGEST") }
                append("\nHIP-HOP FESTIVAL")
            },
            color = Color.White, fontFamily = Anton, fontSize = 44.sp, lineHeight = 52.sp,
        )
        Spacer(Modifier.height(20.dp))

        // Countdown
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TimeBox(total / 86400, "DAYS", Modifier.weight(1f))
            TimeBox((total % 86400) / 3600, "HRS", Modifier.weight(1f))
            TimeBox((total % 3600) / 60, "MIN", Modifier.weight(1f))
            TimeBox(total % 60, "SEC", Modifier.weight(1f))
        }
        Spacer(Modifier.height(22.dp))

        // Balanță brățară
        AppCard(textured = true, contentPadding = CARD_PADDING, onClick = onOpenQuests) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("WRISTBAND BALANCE", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("$balance", color = Color.White, fontFamily = Anton, fontSize = 40.sp)
                        Spacer(Modifier.width(6.dp))
                        Text("/ $GOAL PTS", color = MUTED, fontFamily = Anton, fontSize = 20.sp, modifier = Modifier.padding(bottom = 5.dp))
                    }
                }
                ChevronCircle(GREEN)
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(Color(0x14FFFFFF))) {
                Box(Modifier.fillMaxWidth(pct).fillMaxHeight().background(GREEN))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${quests.count { it.done }} of ${quests.size} quests completed",
                color = MUTED, fontSize = 13.sp, lineHeight = 19.sp,
            )
        }
        Spacer(Modifier.height(16.dp))

        // Daily Quest: Bag Check
        AppCard(
            background = Color(0xFF0A150E),
            borderColor = GREEN_BORDER,
            textured = true,
            contentPadding = CARD_PADDING,
                onClick = onOpenBagCheck,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(GREEN_SOFT)
                        .border(1.dp, GREEN_BORDER, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("DAILY QUEST · AI", color = GREEN, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.9.sp)
                }
                Text("CHECK →", color = GREEN, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
            }
            Spacer(Modifier.height(16.dp))
            Text("BAG CHECK", color = Color.White, fontFamily = Anton, fontSize = 30.sp, lineHeight = 35.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Scan your bag with AI before entry to quickly see which items are allowed at the festival.",
                color = MUTED, fontSize = 13.sp, lineHeight = 19.sp,
            )
        }

        // Explorează
        SectionTitle(
            "EXPLORE",
            Modifier
                .onGloballyPositioned { title ->
                    containerCoords?.takeIf { it.isAttached }?.let { parent ->
                        videoHeightPx = parent.localPositionOf(title, Offset.Zero).y.toInt()
                    }
                }
                .padding(top = 18.dp, bottom = 14.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            actionCards.forEach { item ->
                AppCard(
                    background = item.tint, textured = true, contentPadding = CARD_PADDING,
                    onClick = when (item.opens) {
                        HomeDestination.QUESTS -> onOpenQuests
                        HomeDestination.REWARDS -> onOpenRewards
                        HomeDestination.BRACELET -> onOpenBracelet
                    },
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(item.title, color = Color.White, fontFamily = Anton, fontSize = 28.sp, lineHeight = 33.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(item.sub, color = MUTED, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                        ChevronCircle(item.accent)
                    }
                }
            }
        }

        // Următorul quest
        SectionTitle("NEXT QUEST", Modifier.padding(top = 18.dp, bottom = 14.dp))
        if (next != null) {
            AppCard(background = CARD_FEATURED, borderColor = GREEN_BORDER, textured = true, contentPadding = CARD_PADDING, onClick = onOpenQuests) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(next.title.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 24.sp, lineHeight = 29.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(next.location, color = MUTED, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)
                    }
                    QuestReward(next)
                }
                Spacer(Modifier.height(10.dp))
                Text(next.scheduleLine(), color = Color(0xFFC7CCD6), fontSize = 13.sp, lineHeight = 19.sp)
            }
        } else {
            AppCard(contentPadding = CARD_PADDING) {
                Text("You've finished all the quests", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    }
}
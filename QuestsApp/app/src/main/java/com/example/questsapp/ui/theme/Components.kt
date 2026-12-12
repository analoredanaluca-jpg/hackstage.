package com.example.questsapp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.data.Quest
import kotlin.math.floor
import kotlin.math.sin

// ---------- Textura "film grain" ----------
private data class GrainDot(val x: Float, val y: Float, val light: Boolean, val alpha: Float, val size: Float)

private fun frac(v: Double) = v - floor(v)

private val GRAIN_DOTS = List(260) { i ->
    val x = frac(sin(i * 12.9898 + 78.233) * 43758.5453)
    val y = frac(sin(i * 93.9898 + 19.133) * 24634.6345)
    val v = frac(sin(i * 45.164 + 91.7) * 19283.123)
    val light = v > 0.45
    val base = 0.035 + (v % 0.045)
    GrainDot(
        x = x.toFloat(),
        y = y.toFloat(),
        light = light,
        alpha = (if (light) base else base * 2.4).toFloat().coerceIn(0f, 1f),
        size = if (v > 0.85) 2f else 1.5f,
    )
}

fun Modifier.grain(): Modifier = drawBehind {
    val px = 1.dp.toPx()
    GRAIN_DOTS.forEach { d ->
        drawRect(
            color = if (d.light) Color.White else Color.Black,
            topLeft = Offset(d.x * size.width, d.y * size.height),
            size = Size(d.size * px, d.size * px),
            alpha = d.alpha,
        )
    }
}

// ---------- Bucăți de bază ----------
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    background: Color = CARD,
    borderColor: Color = BORDER,
    textured: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    var m = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(background)
    if (textured) m = m.grain()
    m = m.border(BorderStroke(1.dp, borderColor), shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(modifier = m.padding(contentPadding), content = content)
}

@Composable
fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier, bordered: Boolean = false) {
    var m = modifier.clip(CircleShape).background(bg)
    if (bordered) m = m.border(1.dp, BORDER, CircleShape)
    Box(m.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp)
    }
}

@Composable
fun Chip(text: String) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(CARD_ELEVATED)
            .border(1.dp, BORDER, CircleShape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text, color = Color(0xFFC7CCD6), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ChevronCircle(color: Color) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color(0x0DFFFFFF))
            .border(1.dp, Color(0x17FFFFFF), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("›", color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, fontFamily = Anton, fontSize = 26.sp, lineHeight = 32.sp, modifier = modifier)
}

@Composable
fun BrandHeader() {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("BEACH, PLEASE!", color = Color.White, fontFamily = Anton, fontSize = 22.sp)
        Row(
            Modifier
                .clip(CircleShape)
                .background(CARD_ELEVATED)
                .border(1.dp, BORDER, CircleShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(GREEN))
            Spacer(Modifier.width(6.dp))
            Text("NIBIRU · COSTINEȘTI", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
    Spacer(Modifier.height(28.dp))
}

// ---------- Carduri pentru ecranul de quest-uri ----------
@Composable
fun ProgressCard(points: Int, goal: Int, onClick: (() -> Unit)? = null, trailing: String = "PASS PROGRESS") {
    val pct = (points.toFloat() / goal).coerceIn(0f, 1f)
    val remaining = (goal - points).coerceAtLeast(0)
    AppCard(background = CARD_ELEVATED, borderColor = Color(0x24FFFFFF), onClick = onClick) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("BALANȚĂ BRĂȚARĂ", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
            Pill(trailing, Color(0x0FFFFFFF), Color.White, bordered = true)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$points", color = Color.White, fontFamily = Anton, fontSize = 44.sp)
            Spacer(Modifier.width(6.dp))
            Text("/ $goal PTS", color = MUTED, fontFamily = Anton, fontSize = 22.sp, modifier = Modifier.padding(bottom = 6.dp))
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Color(0xFF1B2028))) {
            Box(Modifier.fillMaxWidth(pct).fillMaxHeight().background(GREEN))
        }
        Spacer(Modifier.height(12.dp))
        Text(
            buildAnnotatedString {
                append("Mai ai nevoie de ")
                withStyle(SpanStyle(color = GREEN, fontWeight = FontWeight.Bold)) { append("$remaining puncte") }
                append(" pentru Golden Circle Merch.")
            },
            color = MUTED, fontSize = 12.sp, lineHeight = 18.sp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestCard(q: Quest, onToggle: () -> Unit) {
    val featured = q.featured && !q.done
    AppCard(
        modifier = Modifier.alpha(if (q.done) 0.6f else 1f),
        background = if (featured) CARD_FEATURED else CARD,
        borderColor = if (featured) GREEN_BORDER else BORDER,
        onClick = onToggle,
    ) {
        if (featured) {
            Pill("BONUS MAINSTAGE", GREEN, DARK_ON_GREEN, modifier = Modifier.align(Alignment.Start))
            Spacer(Modifier.height(12.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Text(q.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp, modifier = Modifier.weight(1f))
            when {
                q.done -> Pill("COMPLETAT ✓", CARD_ELEVATED, MUTED, bordered = true)
                q.reward != null -> Pill("🎁 ${q.reward}", Color.White, BG)
                else -> Pill("+${q.points} PTS", GREEN, DARK_ON_GREEN)
            }
        }
        Spacer(Modifier.height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("📍 ${q.location}")
            Chip("🕒 ${q.start} – ${q.end}")
            if (q.frequencyLabel.isNotBlank()) Chip("🔁 ${q.frequencyLabel}")
        }
        Spacer(Modifier.height(12.dp))
        Text(
            if (q.comingSoon) "În curând" else if (q.route != null) "Apasă ca să deschizi →" else if (q.done) "Apasă pt. undo" else "Apasă pt. check-in →",
            color = GREEN.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}
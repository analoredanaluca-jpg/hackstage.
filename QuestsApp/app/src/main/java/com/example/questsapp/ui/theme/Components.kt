package com.example.questsapp.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.math.abs
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.annotation.DrawableRes
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.imageResource
import com.example.questsapp.R
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.data.Quest
import kotlin.math.floor
import kotlin.math.sin

// ---------- Textura "film grain" (ca fundalul cardurilor de pe site-ul BP) ----------
/**
 * O dală de zgomot: fiecare pixel are altă nuanță, deschisă sau închisă, foarte slabă.
 * Repetată pe tot cardul dă efectul de "nisip" fin de pe site, nu puncte izolate.
 */
/** Intensitatea nisipului: mai mare = mai vizibil (max. alpha pe 255 pentru granulele deschise / închise). */
private const val GRAIN_LIGHT = 16
private const val GRAIN_DARK = 24

/** Mărimea unui "fir de nisip", în dp. Mai mic = mai fin. */
private const val GRAIN_DP = 0.9f

private val NOISE_TILE: Bitmap by lazy {
    val size = 192
    val rnd = java.util.Random(20270707)
    val raw = FloatArray(size * size) { rnd.nextFloat() * 2f - 1f }

    // Blur ușor: jumătate zgomot original + jumătate blur 3×3. Înmoaie granulele fără să le lipească
    // în pete. Marginile se repetă, ca dala să se îmbine fără cusături.
    val blurred = FloatArray(size * size) { i ->
        val x = i % size
        val y = i / size
        var sum = 0f
        for (dy in -1..1) for (dx in -1..1) {
            sum += raw[((y + dy + size) % size) * size + (x + dx + size) % size]
        }
        sum / 9f
    }
    val soft = FloatArray(size * size) { i -> 0.5f * raw[i] + 0.5f * blurred[i] }

    // Blur-ul micșorează contrastul: îl readucem la scară, apoi îl transformăm în pixeli albi/negri transparenți.
    val std = kotlin.math.sqrt(soft.fold(0f) { acc, v -> acc + v * v } / soft.size)
    val pixels = IntArray(size * size) { i ->
        val v = (soft[i] / (2.5f * std)).coerceIn(-1f, 1f)
        if (v >= 0f) android.graphics.Color.argb((v * GRAIN_LIGHT).toInt(), 255, 255, 255)
        else android.graphics.Color.argb((-v * GRAIN_DARK).toInt(), 0, 0, 0)
    }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/**
 * true = textura originală de pe site-ul BP (res/drawable-nodpi/grain.webp).
 * false = textura generată de noi, de mai sus.
 */
private const val USE_ORIGINAL_GRAIN = true

/** Cât de vizibilă e textura pe carduri (0 = deloc, 1 = complet). Mai mare = se vede mai tare. */
const val CARD_GRAIN_ALPHA = 0.06f

/** Cât de vizibilă e textura pe restul aplicației (fundal, video, poze, butoane, dialoguri). */
const val APP_GRAIN_ALPHA = 0.035f

/** Mărimea unui pixel din textura originală, în dp (1 = ca pe site). */
private const val ORIGINAL_GRAIN_DP = 1f

/**
 * Textura de nisip, desenată în SPATELE conținutului (deci niciodată peste text).
 * Pune-o după `.background(...)` pe orice suprafață opacă.
 */
fun Modifier.grain(alpha: Float = CARD_GRAIN_ALPHA): Modifier = composed {
    val tile: Bitmap? =
        if (USE_ORIGINAL_GRAIN) ImageBitmap.imageResource(R.drawable.grain).asAndroidBitmap() else null
    drawWithCache {
        val bitmap = tile ?: NOISE_TILE
        val scale = (if (tile != null) ORIGINAL_GRAIN_DP else GRAIN_DP) * density
        val paint = Paint().apply {
            isFilterBitmap = true
            // Textura generată are deja intensitatea ei; o scalăm proporțional.
            this.alpha = if (tile != null) (alpha * 255).toInt()
            else ((alpha / CARD_GRAIN_ALPHA) * 255).toInt().coerceIn(0, 255)
            shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                setLocalMatrix(Matrix().apply { setScale(scale, scale) })
            }
        }
        onDrawBehind {
            drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
        }
    }
}

// ---------- Poză de fundal palidă (ca pe site-ul BP) ----------
/**
 * Poză alb-negru, foarte palidă, în spatele conținutului.
 * Se topește din fundal până la [fadeInUntil] (fracție din înălțime) și se stinge din nou de la [fadeOutFrom].
 */
@Composable
fun PhotoBackdrop(
    @DrawableRes res: Int,
    alpha: Float,
    modifier: Modifier = Modifier,
    fadeInUntil: Float = 0.15f,
    fadeOutFrom: Float = 0.45f,
    alignment: Alignment = Alignment.Center,
) {
    Box(modifier.clipToBounds()) {
        Image(
            painter = painterResource(res),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = alignment,
            // Pozele sunt deja alb-negru; filtrul garantează asta și dacă una e înlocuită cu una color.
            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
            modifier = Modifier.fillMaxSize().alpha(alpha),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to BG,
                    fadeInUntil to BG.copy(alpha = 0f),
                    fadeOutFrom to BG.copy(alpha = 0f),
                    1f to BG,
                )
            )
        )
        // Nisipul aplicației și peste poză (marginile ei opace ar acoperi nisipul din fundal).
        Box(Modifier.fillMaxSize().grain(APP_GRAIN_ALPHA))
    }
}

// ---------- Bucăți de bază ----------
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    background: Color = CARD,
    borderColor: Color = BORDER,
    textured: Boolean = true,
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
    m = m
        .background(CARD_LIGHTING)
        .border(BorderStroke(1.dp, cardBorderBrush(borderColor)), shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(modifier = m.padding(contentPadding), content = content)
}

/** Lumină sus, umbră jos, ca și cum cardul ar fi luminat de deasupra. */
private val CARD_LIGHTING = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.045f),
    0.35f to Color.Transparent,
    0.7f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.22f),
)

/**
 * Border-ul prinde și el lumina: mai deschis sus, se stinge jos.
 * La border-ele colorate (verde, roz) efectul e mult mai slab, ca să-și păstreze culoarea.
 */
private fun cardBorderBrush(color: Color): Brush {
    val neutral = abs(color.red - color.green) < 0.06f && abs(color.green - color.blue) < 0.06f
    return if (neutral) Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.16f),
        0.5f to color,
        1f to Color.White.copy(alpha = 0.025f),
    ) else Brush.verticalGradient(
        0f to color,
        1f to color.copy(alpha = color.alpha * 0.6f),
    )
}

@Composable
fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier, bordered: Boolean = false) {
    var m = modifier.clip(CircleShape).background(bg).grain(APP_GRAIN_ALPHA)
    if (bordered) m = m.border(1.dp, BORDER, CircleShape)
    Box(m.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp)
    }
}

/** Etichetă mică, ca pe site-ul BP: opțional cu o iconiță subțire în față (ex. ✓ verde). */
@Composable
fun Chip(text: String, icon: ImageVector? = null, iconTint: Color = MUTED) {
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
            .border(1.dp, BORDER, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            LineIcon(icon, iconTint, size = 14.dp)
            Spacer(Modifier.width(6.dp))
        }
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
                .background(CARD_ELEVATED).grain(APP_GRAIN_ALPHA)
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
            Text("WRISTBAND BALANCE", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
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
                append("You need ")
                withStyle(SpanStyle(color = GREEN, fontWeight = FontWeight.Bold)) { append("$remaining more points") }
                append(" for Golden Circle Merch.")
            },
            color = MUTED, fontSize = 12.sp, lineHeight = 18.sp,
        )
    }
}

/** "All day · 1 / day" or "18:00 – 20:00 · 1 / day" (like "873 km · 11 h 30" on the BP site). */
fun Quest.scheduleLine(): String {
    val time = if (start == "00:00" && end == "23:59") "All day" else "$start – $end"
    return listOf(time, frequencyLabel).filter { it.isNotBlank() }.joinToString(" · ")
}

/** Punctele în dreapta, mari, ca prețul de pe biletele BP. */
@Composable
fun QuestReward(q: Quest) {
    when {
        q.done -> Pill("COMPLETED", CARD_ELEVATED, MUTED, bordered = true)
        q.reward != null -> Pill(q.reward.uppercase(), GREEN, DARK_ON_GREEN)
        else -> Column(horizontalAlignment = Alignment.End) {
            Text("+${q.points}", color = GREEN, fontFamily = Anton, fontSize = 30.sp, lineHeight = 34.sp)
            Text("points", color = MUTED, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun QuestCard(q: Quest, onToggle: () -> Unit) {
    val featured = q.featured && !q.done
    AppCard(
        modifier = Modifier.alpha(if (q.done) 0.6f else 1f),
        background = if (featured) CARD_FEATURED else CARD,
        borderColor = if (featured) GREEN_BORDER else BORDER,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = onToggle,
    ) {
        // Compact: titlu + o singură linie gri, punctele în dreapta. Detaliile sunt în ecranul quest-ului.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    q.title.uppercase(), color = Color.White, fontFamily = Anton, fontSize = 18.sp, lineHeight = 22.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                val sub = when {
                    q.comingSoon -> "Coming soon"
                    else -> "${q.location} · ${q.scheduleLine()}"
                }
                Text(sub, color = MUTED, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when {
                q.done -> Text("DONE", color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                q.reward != null -> Pill(q.reward.uppercase(), GREEN, DARK_ON_GREEN)
                else -> Text("+${q.points}", color = GREEN, fontFamily = Anton, fontSize = 22.sp)
            }
        }
    }
}
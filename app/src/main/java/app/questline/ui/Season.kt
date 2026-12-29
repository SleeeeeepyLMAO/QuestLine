package app.questline.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.questline.R
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** What falls or floats through the picture. */
enum class Bits { None, Snow, Petals, Fireflies, Leaves }

/** How the app looks. The order is saved in the settings, so only add new ones at the end. */
enum class Look(val label: String, @DrawableRes val art: Int?, val bits: Bits, val stage: Long, val bg: Long, val solid: Long, val raised: Long, val muted: Long, val accent: Long, val second: Long) {
    Classic("Classic", null, Bits.None, 0xFF060912, 0xFF0B0F1C, 0xFF151B2E, 0xFF232C48, 0xFFABB5CF, 0xFF6F96FF, 0xFF63E6B1),
    Christmas("Christmas", R.drawable.scene_christmas, Bits.Snow, 0xFF050A18, 0xFF081027, 0xFF101B3A, 0xFF22315C, 0xFFB7C3E2, 0xFFFFD874, 0xFFFF6B78),
    Winter("Winter", R.drawable.scene_winter, Bits.Snow, 0xFF030A1A, 0xFF061329, 0xFF0C2040, 0xFF1B3A63, 0xFFAFC8E4, 0xFF7FE3FF, 0xFF9DB4FF),
    Spring("Spring", R.drawable.scene_spring, Bits.Petals, 0xFF0E0815, 0xFF150E20, 0xFF261A36, 0xFF402C56, 0xFFD0BFDB, 0xFFFFA6CF, 0xFFA9E88B),
    Summer("Summer", R.drawable.scene_summer, Bits.Fireflies, 0xFF040D1C, 0xFF07142B, 0xFF0E2443, 0xFF1C3F63, 0xFFB4CBE0, 0xFF6CF0D2, 0xFFFFB199),
    Fall("Fall", R.drawable.scene_fall, Bits.Leaves, 0xFF10060F, 0xFF190C19, 0xFF2C1629, 0xFF4A2740, 0xFFDCBECB, 0xFFFFC76B, 0xFFFF7D7D);

    companion object {
        /** Below the equator summer is in December. Told by the time zone, so nobody is asked where they are. */
        private val south = listOf("Australia/", "Antarctica/", "Pacific/Auckland", "Pacific/Chatham", "Pacific/Fiji", "Pacific/Tongatapu", "Pacific/Apia", "Pacific/Noumea", "America/Argentina", "America/Buenos_Aires", "America/Sao_Paulo", "America/Santiago", "America/Montevideo", "America/Asuncion", "America/La_Paz", "America/Lima", "America/Campo_Grande", "America/Cuiaba", "America/Punta_Arenas", "Africa/Johannesburg", "Africa/Harare", "Africa/Maputo", "Africa/Windhoek", "Africa/Gaborone", "Africa/Lusaka", "Africa/Maseru", "Africa/Mbabane", "Indian/Mauritius", "Indian/Reunion", "Indian/Antananarivo", "Brazil/", "Chile/Continental", "NZ")

        /** Christmas from December 1 to January 6, and the season the rest of the time. */
        fun of(day: LocalDate, zone: String): Look {
            if (day.monthValue == 12 || day.monthValue == 1 && day.dayOfMonth <= 6) return Christmas
            val m = if (south.any { zone.startsWith(it) }) (day.monthValue + 5) % 12 + 1 else day.monthValue
            return when (m) { 12, 1, 2 -> Winter; 3, 4, 5 -> Spring; 6, 7, 8 -> Summer; else -> Fall }
        }
        fun today() = of(LocalDate.now(), ZoneId.systemDefault().id)
        /** What the setting means today. -1 follows the calendar. */
        fun pick(saved: Int) = entries.getOrNull(saved) ?: today()
    }
}

/** Seconds since the picture came up, about 30 times a second. Stands still when moving pictures are off, and when nobody can see the window. */
@Composable
private fun ticking(on: Boolean): () -> Float {
    val t = remember { mutableFloatStateOf(40f) }; val c = LocalContext.current; val here = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val calm = remember { runCatching { android.provider.Settings.Global.getFloat(c.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    // Only while you're in this window, so it never takes anything from a game.
    LaunchedEffect(on, calm, here) { if (on && !calm && here) { var last = withFrameNanos { it }; while (true) { val now = withFrameNanos { it }; if (now - last >= 30_000_000L) { t.floatValue += ((now - last) / 1e9f).coerceAtMost(0.1f); last = now } } } }
    return { t.floatValue }
}

private class Bit(r: Random) { val x = r.nextFloat(); val y = r.nextFloat(); val z = 0.35f + 0.65f * r.nextFloat(); val a = r.nextFloat() * 6.28f; val b = 0.5f + r.nextFloat(); val hue = r.nextInt(4) }

/** The world behind the app: a painting, something drifting through it, and lights along the top at Christmas. */
@Composable
fun Scene(modifier: Modifier = Modifier, move: Boolean = true, dim: Float = 0f, many: Int = 64, lights: Boolean = false) {
    val look = C.look
    Box(modifier.fillMaxSize().background(C.Bg)) {
        look.art?.let { Image(painterResource(it), null, Modifier.fillMaxSize(), alignment = Alignment.BottomCenter, contentScale = ContentScale.Crop) }
        val t = ticking(move && look.bits != Bits.None); val all = remember(look, many) { val r = Random(7); List(if (look.bits == Bits.Fireflies) many / 2 else many) { Bit(r) } }; val shapes = remember { Shapes2() }
        Box(Modifier.fillMaxSize().drawBehind {
            if (look.art == null) { drawRect(Brush.radialGradient(listOf(C.Line.copy(alpha = 0.26f), Color.Transparent), Offset(size.width * 0.86f, -size.height * 0.10f), size.width * 0.62f)); drawRect(Brush.radialGradient(listOf(Color(0x333E5BFF), Color.Transparent), Offset(size.width * 0.10f, size.height * 1.08f), size.width * 0.55f)) }
            else drawRect(Brush.verticalGradient(0f to C.Bg.copy(alpha = 0.30f), 0.55f to C.Bg.copy(alpha = 0.12f), 1f to C.Bg.copy(alpha = 0.34f)))
            if (dim > 0f) drawRect(C.Stage.copy(alpha = dim))
        })
        if (look.bits != Bits.None) Box(Modifier.fillMaxSize().drawBehind { val s = t(); all.forEach { drift(it, look, s, shapes) } })
        if (lights && look == Look.Christmas) Box(Modifier.fillMaxSize().drawBehind { bulbs(t()) })
    }
}

private class Shapes2 {
    /** One petal, and one maple leaf, both about 1 wide around the middle. */
    val petal = Path().apply { moveTo(0f, 0.5f); cubicTo(-0.55f, 0.15f, -0.42f, -0.42f, -0.08f, -0.5f); lineTo(0f, -0.38f); lineTo(0.08f, -0.5f); cubicTo(0.42f, -0.42f, 0.55f, 0.15f, 0f, 0.5f); close() }
    val leaf = Path().apply { val p = listOf(0f to -0.5f, 0.10f to -0.28f, 0.22f to -0.34f, 0.19f to -0.08f, 0.36f to -0.20f, 0.40f to -0.08f, 0.50f to -0.06f, 0.38f to 0.10f, 0.42f to 0.18f, 0.12f to 0.24f, 0.03f to 0.24f, 0.03f to 0.5f); moveTo(0f, -0.5f); p.drop(1).forEach { (x, y) -> lineTo(x, y) }; p.reversed().dropLast(1).forEach { (x, y) -> lineTo(-x, y) }; close() }
}

private val blossom = listOf(Color(0xFFFFC4DF), Color(0xFFFFA6CF), Color(0xFFFFE1EE), Color(0xFFF58BBE))
private val maple = listOf(Color(0xFFE8434B), Color(0xFFF2A93B), Color(0xFFFFD166), Color(0xFFB5304A))

private fun DrawScope.drift(b: Bit, look: Look, t: Float, s: Shapes2) {
    val w = size.width; val h = size.height; val u = density
    fun wrap(v: Float) = ((v % 1f) + 1f) % 1f
    when (look.bits) {
        Bits.Snow -> { val y = wrap(b.y + t * 0.028f * (0.5f + b.z)) * 1.06f - 0.03f; val x = wrap(b.x + 0.018f * sin(t * 0.5f * b.b + b.a) + t * 0.004f * b.z); val r = (1.1f + 2.9f * b.z * b.z) * u
            drawCircle(Color.White.copy(alpha = 0.10f * b.z), r * 2.1f, Offset(x * w, y * h)); drawCircle(Color.White.copy(alpha = 0.25f + 0.6f * b.z * b.z), r, Offset(x * w, y * h)) }
        Bits.Petals, Bits.Leaves -> { val leaf = look.bits == Bits.Leaves; val y = wrap(b.y + t * (if (leaf) 0.030f else 0.022f) * (0.5f + b.z)) * 1.1f - 0.05f; val x = wrap(b.x + 0.05f * sin(t * 0.45f * b.b + b.a) + t * 0.010f * b.z); val r = (if (leaf) 9f + 13f * b.z else 6f + 9f * b.z) * u
            withTransform({ translate(x * w, y * h); rotate((b.a * 57f + t * 26f * (b.b - 0.95f) * 2f + 24f * sin(t * 0.8f + b.a)), Offset.Zero); scale(r * (0.35f + 0.65f * kotlin.math.abs(cos(t * 0.6f * b.b + b.a))), r, Offset.Zero) }) { drawPath(if (leaf) s.leaf else s.petal, (if (leaf) maple else blossom)[b.hue].copy(alpha = 0.35f + 0.5f * b.z)) } }
        Bits.Fireflies -> { val x = wrap(b.x + 0.03f * sin(t * 0.21f * b.b + b.a)) * w; val y = (0.30f + 0.68f * wrap(b.y + 0.04f * sin(t * 0.17f * b.b + b.a * 2))) * h; val k = (0.5f + 0.5f * sin(t * 1.1f * b.b + b.a)).let { it * it }; val c = Color(0xFFFFE27A); val r = (1.6f + 1.8f * b.z) * u
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.42f * k), Color.Transparent), Offset(x, y), r * 7f), r * 7f, Offset(x, y)); drawCircle(c.copy(alpha = 0.25f + 0.75f * k), r, Offset(x, y)) }
        Bits.None -> Unit
    }
}

private val colors = listOf(Color(0xFFFF5C6C), Color(0xFFFFD35C), Color(0xFF55E39A), Color(0xFF66B7FF), Color(0xFFFF8AD8))

/** A string of lights hanging along the top. Each one glows on its own beat, softly: flashing would be tiring in a headset. */
private fun DrawScope.bulbs(t: Float) {
    val u = density; val n = (size.width / (210f * u)).toInt().coerceAtLeast(2); val span = size.width / n; val sag = 15f * u; val per = 6; val wire = Path().apply { moveTo(0f, -2f * u) }
    for (i in 0 until n) wire.quadraticTo(span * (i + 0.5f), sag * 2 - 2f * u, span * (i + 1), -2f * u)
    drawPath(wire, Color(0xFF1C3B2E), style = Stroke(2.2f * u, cap = StrokeCap.Round))
    for (i in 0 until n) for (j in 0 until per) {
        val k = (j + 0.5f) / per; val x = span * (i + k); val y = 4f * k * (1 - k) * sag - 2f * u; val c = colors[(i * per + j) % colors.size]; val g = 0.62f + 0.38f * sin(t * 1.3f + (i * per + j) * 2.1f); val m = Offset(x, y + 8f * u)
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.50f * g), Color.Transparent), m, 21f * u), 21f * u, m)
        drawRoundRect(Color(0xFF274A3B), Offset(x - 2.6f * u, y - 1f * u), Size(5.2f * u, 5f * u), CornerRadius(1.5f * u)); drawOval(lerp(c, Color.White, 0.18f * g), Offset(x - 4f * u, y + 3f * u), Size(8f * u, 11.5f * u)); drawOval(Color.White.copy(alpha = 0.55f), Offset(x - 2f * u, y + 5f * u), Size(2.4f * u, 3.6f * u))
    }
}

/** A see-through card with light along its edge. */
fun Modifier.glass(radius: Dp, fill: Color = C.Surface): Modifier = drawWithCache {
    val r = CornerRadius(radius.toPx()); val line = 1.dp.toPx(); val inside = Brush.verticalGradient(listOf(lerp(fill, Color.White.copy(alpha = fill.alpha), 0.075f), fill)); val edge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f)))
    onDrawBehind { drawRoundRect(inside, cornerRadius = r); drawRoundRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), r, style = Stroke(line)) }
}

/** What the season leaves on top of things: snow on the edge, or a flower or leaf on the corner. Goes before any clip. */
@Composable
fun Modifier.trim(seed: Int = 0, radius: Dp = 18.dp, on: Boolean = true): Modifier {
    val look = C.look; if (!on || !C.deco || look == Look.Classic) return this
    return drawWithCache {
        val u = density; val w = size.width; val r = Random(seed * 31 + 5)
        val snow = if (look.bits == Bits.Snow) Path().apply {
            // From a bit down the left corner, over the top edge in soft heaps, and back with drips under it.
            val c = radius.toPx(); val x0 = c * 0.34f; val x1 = w - c * 0.34f; val n = ((x1 - x0) / (30f * u)).toInt().coerceIn(2, 14); val step = (x1 - x0) / n
            moveTo(x0, c * 0.30f); for (i in 0 until n) { val top = -(3.2f + 2.6f * r.nextFloat()) * u; quadraticTo(x0 + step * (i + 0.5f), top * 2, x0 + step * (i + 1), if (i == n - 1) c * 0.30f else -1.6f * u) }
            for (i in n downTo 1) { val deep = (if (r.nextInt(3) == 0) 9.5f else 4.8f) * u; cubicTo(x0 + step * (i - 0.12f), deep, x0 + step * (i - 0.62f), deep, x0 + step * (i - 1), if (i == 1) c * 0.30f else 1.8f * u) }; close() } else null
        val shapes = Shapes2(); val left = seed % 2 == 0
        onDrawWithContent {
            drawContent()
            if (snow != null) { withTransform({ translate(0f, 1.6f * u) }) { drawPath(snow, Color(0x40203A66)) }; drawPath(snow, Brush.verticalGradient(listOf(Color.White, Color(0xFFD5E6FF)), -5f * u, 9f * u)) }
            else { val x = if (left) 9f * u else w - 9f * u
                when (look.bits) {
                    Bits.Petals -> { flower(Offset(x, 3f * u), 8.5f * u, Color(0xFFFFB3D5), Color(0xFFFFE27A), shapes, 10f); flower(Offset(x + (if (left) 14f else -14f) * u, -1f * u), 5.6f * u, Color(0xFFFFD6E8), Color(0xFFFFE27A), shapes, 40f) }
                    Bits.Fireflies -> { flower(Offset(x, 3f * u), 9.5f * u, Color(0xFFFF8F7A), Color(0xFFFFE27A), shapes, 0f) }
                    Bits.Leaves -> listOf(Triple(0f, 3f, 20f), Triple(if (left) 13f else -13f, -1f, 14f)).forEachIndexed { i, (dx, dy, z) -> withTransform({ translate(x + dx * u, dy * u); rotate(if (left) -28f + i * 70f else 28f - i * 70f, Offset.Zero); scale(z * u, z * u, Offset.Zero) }) { drawPath(shapes.leaf, maple[(seed + i).mod(3)]) } }
                    else -> Unit
                } }
        }
    }
}

private fun DrawScope.flower(m: Offset, r: Float, petal: Color, heart: Color, s: Shapes2, turn: Float) {
    for (i in 0 until 5) { val a = (turn + i * 72f) / 180f * PI.toFloat(); withTransform({ translate(m.x + sin(a) * r * 0.62f, m.y - cos(a) * r * 0.62f); rotate(turn + i * 72f, Offset.Zero); scale(r * 1.15f, r * 1.15f, Offset.Zero) }) { drawPath(s.petal, lerp(petal, Color.White, 0.10f * (i % 2))) } }
    drawCircle(heart, r * 0.26f, m)
}

/** A Santa hat, tipped to the right, for the top of a round picture. */
fun Modifier.hat(on: Boolean): Modifier = if (!on || !C.deco || C.look != Look.Christmas) this else drawWithCache {
    val d = size.minDimension; val k = d * 0.60f
    val cap = Path().apply { moveTo(-0.46f, 0f); cubicTo(-0.40f, -0.42f, -0.06f, -0.70f, 0.26f, -0.62f); cubicTo(0.52f, -0.56f, 0.70f, -0.34f, 0.74f, -0.06f); cubicTo(0.62f, -0.24f, 0.50f, -0.30f, 0.38f, -0.28f); cubicTo(0.45f, -0.18f, 0.47f, -0.08f, 0.46f, 0f); close() }
    val fold = Path().apply { moveTo(0.38f, -0.28f); cubicTo(0.26f, -0.42f, 0.10f, -0.46f, -0.04f, -0.42f) }
    onDrawWithContent { drawContent()
        withTransform({ translate(size.width / 2 + d * 0.13f, size.height / 2 - d * 0.36f); rotate(16f, Offset.Zero); scale(k, k, Offset.Zero) }) {
            drawPath(cap, Brush.horizontalGradient(listOf(Color(0xFFFF4D5E), Color(0xFFC91F38)), -0.4f, 0.7f)); drawPath(fold, Color(0x557A0A1E), style = Stroke(0.035f, cap = StrokeCap.Round))
            drawRoundRect(Color(0xFFE3ECFA), Offset(-0.54f, -0.085f), Size(1.08f, 0.24f), CornerRadius(0.12f)); drawRoundRect(Color.White, Offset(-0.54f, -0.10f), Size(1.08f, 0.21f), CornerRadius(0.105f)); drawCircle(Color(0xFFE3ECFA), 0.125f, Offset(0.75f, 0.01f)); drawCircle(Color.White, 0.115f, Offset(0.745f, -0.005f)) } }
}

/** A button's own light: brighter at the top, a shine along the edge, and a soft glow around it in its color. */
fun Modifier.gloss(color: State<Color>, radius: Dp, glow: Float = 0f): Modifier = drawWithCache {
    val r = CornerRadius(radius.toPx()); val line = 1.2.dp.toPx(); val far = 12.dp.toPx()
    onDrawBehind { val c = color.value; if (c.alpha == 0f) return@onDrawBehind
        if (glow > 0f) for (i in 4 downTo 1) { val o = far * i / 4; drawRoundRect(c.copy(alpha = 0.060f * glow * c.alpha), Offset(-o, -o + far * 0.25f), Size(size.width + 2 * o, size.height + 2 * o), CornerRadius(r.x + o)) }
        drawRoundRect(Brush.verticalGradient(listOf(lerp(c, Color.White.copy(alpha = c.alpha), 0.22f), c, lerp(c, Color.Black.copy(alpha = c.alpha), 0.14f))), cornerRadius = r)
        drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f * c.alpha), Color.White.copy(alpha = 0.04f))), Offset(line / 2, line / 2), Size(size.width - line, size.height - line), r, style = Stroke(line)) }
}

/** Only the light along a card's edge, for cards that change color by themselves. */
fun Modifier.edge(radius: Dp, color: Color = Color.White): Modifier = drawWithCache { val r = CornerRadius(radius.toPx()); val line = 1.2.dp.toPx(); val b = Brush.verticalGradient(listOf(color.copy(alpha = 0.34f), color.copy(alpha = 0.05f)))
    onDrawWithContent { drawContent(); drawRoundRect(b, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), r, style = Stroke(line)) } }

/** The season's little sign next to a page's name. It turns slowly. */
@Composable
fun Emblem(size: Dp) { val look = C.look; val shapes = remember { Shapes2() }; val s by app.questline.bt.Prefs.now.collectAsState(); val t = ticking(s.moving && look != Look.Classic)
    if (look != Look.Classic) Box(Modifier.size(size).drawBehind { val m = center; val r = this.size.minDimension / 2; val a = t()
        when (look.bits) {
            Bits.Snow -> withTransform({ rotate(a * 9f, m) }) { val st = r * 0.13f; val c = lerp(C.Line, Color.White, 0.55f); for (i in 0 until 6) withTransform({ rotate(i * 60f, m) }) { drawLine(c, m, Offset(m.x, m.y - r * 0.94f), st, StrokeCap.Round); for (k in listOf(0.46f, 0.70f)) { val w = r * (0.42f - 0.28f * k); drawLine(c, Offset(m.x, m.y - r * k), Offset(m.x - w, m.y - r * k - w), st * 0.85f, StrokeCap.Round); drawLine(c, Offset(m.x, m.y - r * k), Offset(m.x + w, m.y - r * k - w), st * 0.85f, StrokeCap.Round) } } }
            Bits.Petals -> flower(m, r * 0.86f, Color(0xFFFFB3D5), Color(0xFFFFE27A), shapes, a * 8f)
            Bits.Fireflies -> { drawCircle(Brush.radialGradient(listOf(Color(0x66FFD35C), Color.Transparent), m, r * 1.7f), r * 1.7f, m); withTransform({ rotate(a * 8f, m) }) { for (i in 0 until 8) withTransform({ rotate(i * 45f, m) }) { drawLine(Color(0xFFFFD35C), Offset(m.x, m.y - r * 0.70f), Offset(m.x, m.y - r * 0.94f), r * 0.15f, StrokeCap.Round) } }; drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFE99A), Color(0xFFFFB84D))), r * 0.50f, m) }
            Bits.Leaves -> withTransform({ translate(m.x, m.y); rotate(12f * sin(a * 0.9f), Offset.Zero); scale(r * 1.9f, r * 1.9f, Offset.Zero) }) { drawPath(shapes.leaf, Brush.verticalGradient(listOf(Color(0xFFFFC45C), Color(0xFFE5484D)), -0.5f, 0.5f)) }
            Bits.None -> Unit
        } }) }

/** A page's name. */
@Composable
fun Title(text: String, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val a = C.Line; val top = C.Text; val brush = remember(a) { Brush.verticalGradient(0.25f to top, 1f to lerp(top, a, 0.62f)) }
    androidx.compose.material3.Text(text, style = ty.headlineLarge.copy(brush = brush, shadow = Shadow(a.copy(alpha = 0.45f), Offset(0f, 0f), 26f)), maxLines = 1)
    if (C.look != Look.Classic) { Spacer(Modifier.width(12.dp)); Emblem(28.dp) }
}

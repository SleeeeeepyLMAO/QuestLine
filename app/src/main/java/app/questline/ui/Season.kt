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
enum class Bits { None, Snow, Petals, Fireflies, Leaves, Stars, Rain, Bubbles, Embers, Hearts, Confetti, Bats, Fireworks }

/** What stands behind the app when there's no painting. All of it is drawn, so it costs no space. */
enum class Back { None, Hills, City, Waves, Grid, Aurora, Planet, Moon, Clouds }

/** The colors of a theme. [sky] runs from the top left to the bottom right. */
data class Skin(val stage: Long, val bg: Long, val solid: Long, val raised: Long, val muted: Long, val accent: Long, val second: Long, val sky: List<Long> = emptyList())

private fun blend(a: Long, b: Long, k: Float): Long {
    fun ch(s: Int): Long { val x = (a shr s) and 255L; val y = (b shr s) and 255L; return (x * (1 - k) + y * k).toLong().coerceIn(0L, 255L) }
    return 0xFF000000L or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}
/** Everything a theme needs, out of its sky, a color for buttons and one to go with it. */
fun skin(accent: Long, second: Long, vararg sky: Long): Skin { val mid = blend(sky.first(), sky.last(), 0.5f); return Skin(blend(mid, 0xFF000000, 0.80f), blend(mid, 0xFF000000, 0.68f), blend(mid, 0xFF05060C, 0.52f), blend(mid, 0xFFFFFFFF, 0.10f), blend(mid, 0xFFFFFFFF, 0.72f), accent, second, sky.toList()) }

/** How the app looks. The order is saved in the settings, so only add new ones at the end. */
enum class Look(val label: String, @DrawableRes val art: Int?, val bits: Bits, val skin: Skin, val back: Back = Back.None, val plus: Boolean = false) {
    Classic("Classic", null, Bits.None, Skin(0xFF060912, 0xFF0B0F1C, 0xFF151B2E, 0xFF232C48, 0xFFABB5CF, 0xFF6F96FF, 0xFF63E6B1)),
    Christmas("Christmas", R.drawable.scene_christmas, Bits.Snow, Skin(0xFF050A18, 0xFF081027, 0xFF101B3A, 0xFF22315C, 0xFFB7C3E2, 0xFFFFD874, 0xFFFF6B78)),
    Winter("Winter", R.drawable.scene_winter, Bits.Snow, Skin(0xFF030A1A, 0xFF061329, 0xFF0C2040, 0xFF1B3A63, 0xFFAFC8E4, 0xFF7FE3FF, 0xFF9DB4FF)),
    Spring("Spring", R.drawable.scene_spring, Bits.Petals, Skin(0xFF0E0815, 0xFF150E20, 0xFF261A36, 0xFF402C56, 0xFFD0BFDB, 0xFFFFA6CF, 0xFFA9E88B)),
    Summer("Summer", R.drawable.scene_summer, Bits.Fireflies, Skin(0xFF040D1C, 0xFF07142B, 0xFF0E2443, 0xFF1C3F63, 0xFFB4CBE0, 0xFF6CF0D2, 0xFFFFB199)),
    Fall("Fall", R.drawable.scene_fall, Bits.Leaves, Skin(0xFF10060F, 0xFF190C19, 0xFF2C1629, 0xFF4A2740, 0xFFDCBECB, 0xFFFFC76B, 0xFFFF7D7D)),
    // Special days
    NewYear("New Year", null, Bits.Fireworks, skin(0xFFFFD76A, 0xFF8FD3FF, 0xFF0C1036, 0xFF1C1E5C, 0xFF3A2466), Back.City),
    Valentine("Valentine's", null, Bits.Hearts, skin(0xFFFF9EBB, 0xFFFFD0A8, 0xFF5C1638, 0xFF7A2450, 0xFF35164A), Back.Clouds),
    Halloween("Halloween", null, Bits.Bats, skin(0xFFFF9A3D, 0xFFA3F07A, 0xFF1E0D33, 0xFF43205E, 0xFF5E2B3E), Back.Moon),
    // For everyone
    Twilight("Twilight", null, Bits.Stars, skin(0xFF9FB0FF, 0xFFE3A6FF, 0xFF1A1E52, 0xFF343A86, 0xFF5A4596), Back.Hills),
    Mint("Mint", null, Bits.None, skin(0xFF7CF0C2, 0xFFB9F6FF, 0xFF0B4A44, 0xFF127062, 0xFF0C3A4C), Back.Waves),
    Sunset("Sunset", null, Bits.None, skin(0xFFFFB79A, 0xFFFF8FC0, 0xFF341C5C, 0xFF8A3566, 0xFFC25A4A), Back.Hills),
    Ocean("Ocean", null, Bits.Bubbles, skin(0xFF74D8FF, 0xFF86F2D8, 0xFF0A5488, 0xFF0A3C6C, 0xFF062444), Back.Waves),
    Forest("Forest", null, Bits.Fireflies, skin(0xFFAEEB8F, 0xFFF3E08A, 0xFF123A2C, 0xFF24573A, 0xFF14402F), Back.Hills),
    Candy("Candy", null, Bits.None, skin(0xFFFFA3DF, 0xFF8FE5FF, 0xFF7C2F80, 0xFF5A3A9C, 0xFF2E4C9E), Back.Clouds),
    Slate("Slate", null, Bits.None, skin(0xFFC9D6EE, 0xFF9FB4D8, 0xFF2C3444, 0xFF222836, 0xFF181D28)),
    Mocha("Mocha", null, Bits.None, skin(0xFFEBC8A2, 0xFFD9A07A, 0xFF4C362A, 0xFF35261F, 0xFF241A17)),
    // QuestLine Plus
    NeonCity("Neon City", null, Bits.Rain, skin(0xFFFF72D8, 0xFF55E6FF, 0xFF16093A, 0xFF4A1378, 0xFF7A1C7E), Back.City, true),
    Synthwave("Synthwave", null, Bits.Stars, skin(0xFFFFD257, 0xFFFF62B0, 0xFF1D0A46, 0xFF6A1A78, 0xFFC43A72), Back.Grid, true),
    Aurora("Aurora", null, Bits.Stars, skin(0xFF74F7CB, 0xFFB99BFF, 0xFF051A30, 0xFF0A2C48, 0xFF123A50), Back.Aurora, true),
    Galaxy("Galaxy", null, Bits.Stars, skin(0xFFCFAEFF, 0xFF7ACDFF, 0xFF0B0820, 0xFF241150, 0xFF3C1C62), Back.Planet, true),
    Lava("Lava", null, Bits.Embers, skin(0xFFFF9357, 0xFFFFD66E, 0xFF1C0707, 0xFF4C120E, 0xFF842414), Back.Hills, true),
    DeepSea("Deep Sea", null, Bits.Bubbles, skin(0xFF4DE6EC, 0xFFA6F8BC, 0xFF06506A, 0xFF053048, 0xFF021726), Back.Waves, true),
    Storm("Storm", null, Bits.Rain, skin(0xFFA6CFFA, 0xFFFFE58A, 0xFF33465E, 0xFF22303F, 0xFF141C28), Back.Clouds, true),
    Strawberry("Strawberry Milk", null, Bits.Hearts, skin(0xFFFFC6D8, 0xFFFFF1C9, 0xFF8A3B58, 0xFF7A3462, 0xFF4C2858), Back.Clouds, true),
    GoldenHour("Golden Hour", null, Bits.Fireflies, skin(0xFFFFD988, 0xFFFFA98A, 0xFF4A2348, 0xFF8C4440, 0xFFB8702E), Back.Hills, true),
    Matcha("Matcha", null, Bits.Petals, skin(0xFFD8F294, 0xFFFFCFE0, 0xFF3C5A34, 0xFF2D4630, 0xFF1A2E24), Back.Hills, true),
    CyberLime("Cyber Lime", null, Bits.None, skin(0xFFCBFF57, 0xFF57FFC4, 0xFF0A1206, 0xFF16280E, 0xFF25401A), Back.Grid, true),
    Royal("Royal", null, Bits.Confetti, skin(0xFFFFDC78, 0xFFD0A8FF, 0xFF1B0F40, 0xFF3A1E7C, 0xFF56288E), Back.None, true),
    CottonCandy("Cotton Candy", null, Bits.None, skin(0xFFFFCDF4, 0xFFB2ECFF, 0xFF33629C, 0xFF5B4FA0, 0xFF844682), Back.Clouds, true),
    BloodMoon("Blood Moon", null, Bits.Embers, skin(0xFFFF8694, 0xFFFFC08A, 0xFF0C0408, 0xFF330A18, 0xFF641426), Back.Moon, true),
    Carbon("Carbon", null, Bits.None, skin(0xFFFFFFFF, 0xFFA9ACB8, 0xFF232326, 0xFF141416, 0xFF060607), Back.None, true),
    Prism("Prism", null, Bits.Stars, skin(0xFFFFE889, 0xFFFF9AC6, 0xFF7A2A4C, 0xFF7C5226, 0xFF2E6A48, 0xFF20588A, 0xFF5A3492), Back.None, true),
    /** Two colors you picked yourself. */
    Custom("Your own", null, Bits.None, skin(0xFFFFFFFF, 0xFFFFFFFF, 0xFF333A66, 0xFF662E55), Back.None, true);

    companion object {
        val seasons = listOf(Christmas, Winter, Spring, Summer, Fall); val days = listOf(NewYear, Valentine, Halloween)
        /** Below the equator summer is in December. Told by the time zone, so nobody is asked where they are. */
        private val south = listOf("Australia/", "Antarctica/", "Pacific/Auckland", "Pacific/Chatham", "Pacific/Fiji", "Pacific/Tongatapu", "Pacific/Apia", "Pacific/Noumea", "America/Argentina", "America/Buenos_Aires", "America/Sao_Paulo", "America/Santiago", "America/Montevideo", "America/Asuncion", "America/La_Paz", "America/Lima", "America/Campo_Grande", "America/Cuiaba", "America/Punta_Arenas", "Africa/Johannesburg", "Africa/Harare", "Africa/Maputo", "Africa/Windhoek", "Africa/Gaborone", "Africa/Lusaka", "Africa/Maseru", "Africa/Mbabane", "Indian/Mauritius", "Indian/Reunion", "Indian/Antananarivo", "Brazil/", "Chile/Continental", "NZ")

        /** Special days first, Christmas from December 1 to January 6, and the season the rest of the time. */
        fun of(day: LocalDate, zone: String): Look {
            val d = day.monthValue * 100 + day.dayOfMonth
            when { d == 1231 || d == 101 -> return NewYear; d in 210..214 -> return Valentine; d in 1018..1031 -> return Halloween; d >= 1201 || d <= 106 -> return Christmas }
            val m = if (south.any { zone.startsWith(it) }) (day.monthValue + 5) % 12 + 1 else day.monthValue
            return when (m) { 12, 1, 2 -> Winter; 3, 4, 5 -> Spring; 6, 7, 8 -> Summer; else -> Fall }
        }
        fun today() = of(LocalDate.now(), ZoneId.systemDefault().id)
        /** What the setting means today. -1 follows the calendar. Without Plus, a Plus theme waits and the calendar takes over. */
        fun pick(saved: Int, plus: Boolean = true) = entries.getOrNull(saved)?.takeIf { plus || !it.plus } ?: today()
        /** Colors to mix your own theme from, dark enough that words stay easy to read. */
        val inks = listOf(0xFF7A1F3A, 0xFF8A3A1E, 0xFF7C5A1A, 0xFF46661E, 0xFF1C6444, 0xFF126A70, 0xFF16588C, 0xFF2A3E96, 0xFF4E2F96, 0xFF7A2A86, 0xFF8A2A62, 0xFF30343F)
        private val glow = listOf(0xFFFF9DB2, 0xFFFFB08A, 0xFFFFD983, 0xFFD0F08A, 0xFF8FF0BE, 0xFF84EFF2, 0xFF8CD0FF, 0xFFA9B8FF, 0xFFCBB0FF, 0xFFF0A8FF, 0xFFFFA6DC, 0xFFE4E9F5)
        fun mix(a: Int, b: Int): Skin { val i = a.coerceIn(inks.indices); val j = b.coerceIn(inks.indices); return skin(glow[i], glow[j], inks[i], blend(inks[i], inks[j], 0.5f), inks[j]) }
    }
}

/** Seconds since the picture came up, about 30 times a second. Stands still when moving pictures are off, and when nobody can see the window. */
@Composable
internal fun ticking(on: Boolean): () -> Float {
    val t = remember { mutableFloatStateOf(40f) }; val c = LocalContext.current; val here = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val calm = remember { runCatching { android.provider.Settings.Global.getFloat(c.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    // Only while you're in this window, so it never takes anything from a game.
    LaunchedEffect(on, calm, here) { if (on && !calm && here) { var last = withFrameNanos { it }; while (true) { val now = withFrameNanos { it }; if (now - last >= 30_000_000L) { t.floatValue += ((now - last) / 1e9f).coerceAtMost(0.1f); last = now } } } }
    return { t.floatValue }
}

private class Bit(r: Random) { val x = r.nextFloat(); val y = r.nextFloat(); val z = 0.35f + 0.65f * r.nextFloat(); val a = r.nextFloat() * 6.28f; val b = 0.5f + r.nextFloat(); val hue = r.nextInt(5) }

/** The world behind the app: a painting, something drifting through it, and lights along the top at Christmas. */
@Composable
fun Scene(modifier: Modifier = Modifier, move: Boolean = true, dim: Float = 0f, many: Int = 64, lights: Boolean = false) {
    val look = C.look
    Box(modifier.fillMaxSize().background(C.Bg)) {
        look.art?.let { Image(painterResource(it), null, Modifier.fillMaxSize(), alignment = Alignment.BottomCenter, contentScale = ContentScale.Crop) }
        val bits = C.bits; val t = ticking(move && (bits != Bits.None || look.back == Back.Aurora || look.back == Back.Waves)); val all = remember(bits, many) { val r = Random(7); List(when (bits) { Bits.Fireflies, Bits.Hearts, Bits.Bubbles -> many / 2; Bits.Bats -> many / 5; Bits.Fireworks -> 5; else -> many }) { Bit(r) } }; val shapes = remember { Shapes2() }
        Box(Modifier.fillMaxSize().drawBehind {
            if (look.skin.sky.isNotEmpty()) drawSky(C.skin.sky) else if (look.art == null) { drawRect(Brush.radialGradient(listOf(C.Line.copy(alpha = 0.26f), Color.Transparent), Offset(size.width * 0.86f, -size.height * 0.10f), size.width * 0.62f)); drawRect(Brush.radialGradient(listOf(Color(0x333E5BFF), Color.Transparent), Offset(size.width * 0.10f, size.height * 1.08f), size.width * 0.55f)) }
            else drawRect(Brush.verticalGradient(0f to C.Bg.copy(alpha = 0.30f), 0.55f to C.Bg.copy(alpha = 0.12f), 1f to C.Bg.copy(alpha = 0.34f)))
            if (look.back != Back.Aurora && look.back != Back.Waves) backdrop(look.back, 0f)
        })
        if (look.back == Back.Aurora || look.back == Back.Waves) Box(Modifier.fillMaxSize().drawBehind { backdrop(look.back, t()) })
        if (bits != Bits.None) Box(Modifier.fillMaxSize().drawBehind { val s = t(); all.forEach { drift(it, bits, s, shapes) } })
        if (dim > 0f) Box(Modifier.fillMaxSize().drawBehind { drawRect(C.Stage.copy(alpha = dim)) })
        if (lights && look == Look.Christmas) Box(Modifier.fillMaxSize().drawBehind { bulbs(t()) })
    }
}

private class Shapes2 {
    /** One petal, and one maple leaf, both about 1 wide around the middle. */
    val petal = Path().apply { moveTo(0f, 0.5f); cubicTo(-0.55f, 0.15f, -0.42f, -0.42f, -0.08f, -0.5f); lineTo(0f, -0.38f); lineTo(0.08f, -0.5f); cubicTo(0.42f, -0.42f, 0.55f, 0.15f, 0f, 0.5f); close() }
    val heart = Path().apply { moveTo(0f, 0.42f); cubicTo(-0.75f, -0.05f, -0.45f, -0.55f, 0f, -0.22f); cubicTo(0.45f, -0.55f, 0.75f, -0.05f, 0f, 0.42f); close() }
    val bat = Path().apply { moveTo(0f, 0.26f); cubicTo(-0.10f, 0.02f, -0.30f, 0.06f, -0.36f, 0.20f); cubicTo(-0.52f, 0.02f, -0.74f, 0.06f, -1f, 0.26f); cubicTo(-0.86f, -0.20f, -0.50f, -0.36f, -0.20f, -0.16f); lineTo(-0.13f, -0.36f); lineTo(-0.05f, -0.22f); lineTo(0.05f, -0.22f); lineTo(0.13f, -0.36f); lineTo(0.20f, -0.16f); cubicTo(0.50f, -0.36f, 0.86f, -0.20f, 1f, 0.26f); cubicTo(0.74f, 0.06f, 0.52f, 0.02f, 0.36f, 0.20f); cubicTo(0.30f, 0.06f, 0.10f, 0.02f, 0f, 0.26f); close() }
    val leaf = Path().apply { val p = listOf(0f to -0.5f, 0.10f to -0.28f, 0.22f to -0.34f, 0.19f to -0.08f, 0.36f to -0.20f, 0.40f to -0.08f, 0.50f to -0.06f, 0.38f to 0.10f, 0.42f to 0.18f, 0.12f to 0.24f, 0.03f to 0.24f, 0.03f to 0.5f); moveTo(0f, -0.5f); p.drop(1).forEach { (x, y) -> lineTo(x, y) }; p.reversed().dropLast(1).forEach { (x, y) -> lineTo(-x, y) }; close() }
}

private val blossom = listOf(Color(0xFFFFC4DF), Color(0xFFFFA6CF), Color(0xFFFFE1EE), Color(0xFFF58BBE))
private val maple = listOf(Color(0xFFE8434B), Color(0xFFF2A93B), Color(0xFFFFD166), Color(0xFFB5304A))

private fun DrawScope.drift(b: Bit, bits: Bits, t: Float, s: Shapes2) {
    val w = size.width; val h = size.height; val u = density
    fun wrap(v: Float) = ((v % 1f) + 1f) % 1f
    when (bits) {
        Bits.Snow -> { val y = wrap(b.y + t * 0.028f * (0.5f + b.z)) * 1.06f - 0.03f; val x = wrap(b.x + 0.018f * sin(t * 0.5f * b.b + b.a) + t * 0.004f * b.z); val r = (1.1f + 2.9f * b.z * b.z) * u
            drawCircle(Color.White.copy(alpha = 0.10f * b.z), r * 2.1f, Offset(x * w, y * h)); drawCircle(Color.White.copy(alpha = 0.25f + 0.6f * b.z * b.z), r, Offset(x * w, y * h)) }
        Bits.Petals, Bits.Leaves -> { val leaf = bits == Bits.Leaves; val y = wrap(b.y + t * (if (leaf) 0.030f else 0.022f) * (0.5f + b.z)) * 1.1f - 0.05f; val x = wrap(b.x + 0.05f * sin(t * 0.45f * b.b + b.a) + t * 0.010f * b.z); val r = (if (leaf) 9f + 13f * b.z else 6f + 9f * b.z) * u
            withTransform({ translate(x * w, y * h); rotate((b.a * 57f + t * 26f * (b.b - 0.95f) * 2f + 24f * sin(t * 0.8f + b.a)), Offset.Zero); scale(r * (0.35f + 0.65f * kotlin.math.abs(cos(t * 0.6f * b.b + b.a))), r, Offset.Zero) }) { drawPath(if (leaf) s.leaf else s.petal, (if (leaf) maple else blossom)[b.hue % 4].copy(alpha = 0.35f + 0.5f * b.z)) } }
        Bits.Fireflies -> { val x = wrap(b.x + 0.03f * sin(t * 0.21f * b.b + b.a)) * w; val y = (0.30f + 0.68f * wrap(b.y + 0.04f * sin(t * 0.17f * b.b + b.a * 2))) * h; val k = (0.5f + 0.5f * sin(t * 1.1f * b.b + b.a)).let { it * it }; val c = Color(0xFFFFE27A); val r = (1.6f + 1.8f * b.z) * u
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.42f * k), Color.Transparent), Offset(x, y), r * 7f), r * 7f, Offset(x, y)); drawCircle(c.copy(alpha = 0.25f + 0.75f * k), r, Offset(x, y)) }
        Bits.Stars -> { val k = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * 0.7f * b.b + b.a)); val m = Offset(b.x * w, b.y * b.y * h * 0.86f); val r = (0.7f + 1.5f * b.z * b.z) * u; drawCircle(Color.White.copy(alpha = 0.85f * k * b.z), r, m)
            if (b.z > 0.9f) { drawLine(Color.White.copy(alpha = 0.45f * k), Offset(m.x - r * 3.6f, m.y), Offset(m.x + r * 3.6f, m.y), 0.8f * u); drawLine(Color.White.copy(alpha = 0.45f * k), Offset(m.x, m.y - r * 3.6f), Offset(m.x, m.y + r * 3.6f), 0.8f * u) } }
        Bits.Rain -> { val y = wrap(b.y + t * 0.42f * (0.6f + b.z)) * 1.1f - 0.05f; val x = wrap(b.x - 0.05f * y); val l = (9f + 14f * b.z) * u; drawLine(Color(0xFFCFE4FF).copy(alpha = 0.10f + 0.20f * b.z), Offset(x * w, y * h), Offset(x * w - l * 0.12f, y * h + l), 1.3f * u, StrokeCap.Round) }
        Bits.Bubbles -> { val y = 1.04f - wrap(b.y + t * 0.024f * (0.5f + b.z)) * 1.1f; val m = Offset((b.x + 0.014f * sin(t * 0.8f * b.b + b.a)) * w, y * h); val r = (2.5f + 9f * b.z * b.z) * u; drawCircle(Color.White.copy(alpha = 0.07f), r, m); drawCircle(Color.White.copy(alpha = 0.32f), r, m, style = Stroke(1.1f * u)); drawCircle(Color.White.copy(alpha = 0.55f), r * 0.17f, Offset(m.x - r * 0.38f, m.y - r * 0.38f)) }
        Bits.Embers -> { val k = wrap(b.y + t * 0.036f * (0.5f + b.z)); val m = Offset((b.x + 0.03f * sin(t * 0.7f * b.b + b.a)) * w, (1.03f - k * 0.95f) * h); val c = lerp(Color(0xFFFFC45C), Color(0xFFFF5A2E), k); val f = (1f - k) * (0.6f + 0.4f * sin(t * 3f * b.b + b.a)); val r = (1f + 1.9f * b.z) * u; drawCircle(c.copy(alpha = 0.18f * f), r * 3.4f, m); drawCircle(c.copy(alpha = 0.95f * f), r, m) }
        Bits.Hearts -> { val y = 1.05f - wrap(b.y + t * 0.020f * (0.5f + b.z)) * 1.12f; val r = (7f + 12f * b.z) * u; withTransform({ translate((b.x + 0.02f * sin(t * 0.6f * b.b + b.a)) * w, y * h); rotate(14f * sin(t * 0.7f * b.b + b.a), Offset.Zero); scale(r, r, Offset.Zero) }) { drawPath(s.heart, blossom[b.hue % 4].copy(alpha = 0.16f + 0.40f * b.z)) } }
        Bits.Confetti -> { val y = wrap(b.y + t * 0.034f * (0.5f + b.z)) * 1.08f - 0.04f; val x = wrap(b.x + 0.02f * sin(t * 0.8f * b.b + b.a)); withTransform({ translate(x * w, y * h); rotate(b.a * 57f + t * 60f * (b.b - 1f), Offset.Zero) }) { val a = (4f + 4f * b.z) * u; val q = a * kotlin.math.abs(cos(t * 1.4f * b.b + b.a)).coerceAtLeast(0.15f); drawRect(colors[b.hue].copy(alpha = 0.30f + 0.5f * b.z), Offset(-a / 2, -q / 2), Size(a, q * 0.62f)) } }
        Bits.Bats -> { val x = wrap(b.x + t * 0.022f * (0.5f + b.z)) * 1.2f - 0.1f; val y = 0.06f + 0.5f * b.y + 0.035f * sin(t * 0.7f * b.b + b.a); val r = (11f + 15f * b.z) * u; val f = 0.55f + 0.45f * sin(t * 6f * b.b + b.a); withTransform({ translate(x * w, y * h); scale(r, r * (0.35f + 0.65f * f), Offset.Zero) }) { drawPath(s.bat, Color(0xFF0B0612).copy(alpha = 0.88f)) } }
        Bits.Fireworks -> { val span = 5.2f + b.b; val n = kotlin.math.floor(t / span + b.y); val k = wrap(t / span + b.y); val r0 = Random((n * 31 + b.hue * 7 + b.a * 100).toInt()); val m = Offset((0.12f + 0.76f * r0.nextFloat()) * w, (0.12f + 0.32f * r0.nextFloat()) * h); val c = colors[r0.nextInt(5)]
            // Slow and soft, and never the whole view at once, because flashes are hard on the eyes in a headset.
            if (k < 0.62f) { val g = k / 0.62f; val out = 1f - (1f - g) * (1f - g) * (1f - g); val far = (46f + 52f * b.z) * u * out; val fade = (1f - g) * 0.85f; for (i in 0 until 20) { val a = i / 20f * 6.2832f + b.a; val far2 = if (i % 2 == 0) far else far * 0.68f; val e = Offset(m.x + cos(a) * far2, m.y + sin(a) * far2 + g * g * 26f * u); drawLine(c.copy(alpha = fade * 0.45f), Offset(m.x + cos(a) * far2 * 0.72f, m.y + sin(a) * far2 * 0.72f + g * g * 18f * u), e, 1.5f * u, StrokeCap.Round); drawCircle(lerp(c, Color.White, 0.5f).copy(alpha = fade), 1.8f * u, e) } } }
        Bits.None -> Unit
    }
}

private val colors = listOf(Color(0xFFFF5C6C), Color(0xFFFFD35C), Color(0xFF55E39A), Color(0xFF66B7FF), Color(0xFFFF8AD8))

private fun DrawScope.drawSky(sky: List<Long>) {
    drawRect(Brush.linearGradient(sky.map { Color(it) }, Offset(size.width * 0.12f, 0f), Offset(size.width * 0.88f, size.height)))
    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.09f), Color.Transparent), Offset(size.width * 0.80f, 0f), size.width * 0.55f)); drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.20f), Color.Transparent, Color.Black.copy(alpha = 0.20f))))
}

/** Shapes along the bottom, or in the sky. Drawn from the theme's own colors. */
private fun DrawScope.backdrop(b: Back, t: Float, k0: Skin = C.skin) {
    val w = size.width; val h = size.height; val u = density; val deep = Color(k0.stage); val sky = Color(k0.sky.lastOrNull() ?: k0.bg); val a = Color(k0.accent); val second = Color(k0.second); val r = Random(11)
    fun ridge(base: Float, high: Float, waves: Float, off: Float, c: Color) { val p = Path().apply { moveTo(0f, h); var x = 0f; while (x <= w + 12f) { val k = x / w; lineTo(x, h * (base - high * (0.5f + 0.32f * sin(k * waves + off) + 0.18f * sin(k * waves * 2.7f + off * 2)))); x += 8f }; lineTo(w, h); close() }; drawPath(p, c) }
    fun cloud(x: Float, y: Float, s: Float, c: Color) { for ((dx, dy, q) in listOf(Triple(-1.1f, 0.12f, 0.62f), Triple(-0.45f, -0.18f, 0.80f), Triple(0.35f, -0.10f, 0.92f), Triple(1.1f, 0.14f, 0.60f))) drawCircle(c, q * s, Offset(x + dx * s, y + dy * s)); drawRoundRect(c, Offset(x - 1.7f * s, y), Size(3.4f * s, 0.74f * s), CornerRadius(0.37f * s)) }
    when (b) {
        Back.Hills -> { ridge(0.90f, 0.22f, 7f, 0.6f, lerp(sky, deep, 0.42f)); ridge(0.96f, 0.19f, 9f, 2.4f, lerp(sky, deep, 0.66f)); ridge(1.02f, 0.17f, 6f, 4.4f, lerp(sky, deep, 0.88f)) }
        Back.City -> for (layer in 0..1) { var x = -10f * u; while (x < w) { val bw = (26f + r.nextInt(34)) * u; val bh = h * ((if (layer == 0) 0.20f else 0.10f) + (if (layer == 0) 0.20f else 0.17f) * r.nextFloat()); drawRect(lerp(sky, deep, if (layer == 0) 0.60f else 0.90f), Offset(x, h - bh), Size(bw - 2f * u, bh)); if (layer == 1 || r.nextInt(3) > 0) { var wy = h - bh + 8f * u; while (wy < h - 6f * u) { var wx = x + 6f * u; while (wx < x + bw - 9f * u) { if (r.nextInt(100) < 26) drawRect(lerp(a, Color.White, 0.25f * r.nextFloat()).copy(alpha = if (layer == 0) 0.22f else 0.55f), Offset(wx, wy), Size(3.4f * u, 4.6f * u)); wx += 8f * u }; wy += 11f * u } }; x += bw } }
        Back.Waves -> for (i in 0..3) { val base = 0.80f + 0.055f * i; val p = Path().apply { moveTo(0f, h); var x = 0f; while (x <= w + 14f) { val k = x / w; lineTo(x, h * (base + 0.020f * sin(k * (7f + i) + t * (0.32f + 0.08f * i) + i * 1.7f) + 0.008f * sin(k * 19f - t * 0.4f + i))); x += 12f }; lineTo(w, h); close() }; drawPath(p, lerp(lerp(sky, a, 0.30f - 0.06f * i), deep, 0.20f + 0.16f * i).copy(alpha = 0.62f)) }
        Back.Grid -> { val top = h * 0.70f; val m = Offset(w * 0.70f, top); val rad = h * 0.27f
            withTransform({ clipRect(0f, 0f, w, top) }) { drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.34f), Color.Transparent), m, rad * 1.9f), rad * 1.9f, m); drawCircle(Brush.verticalGradient(listOf(lerp(a, Color.White, 0.2f), second), m.y - rad, m.y), rad, m); for (i in 0..5) drawRect(lerp(sky, deep, 0.55f), Offset(m.x - rad, m.y - rad * 0.62f + i * rad * 0.115f), Size(rad * 2, rad * (0.018f + 0.010f * i))) }
            drawRect(Brush.verticalGradient(listOf(lerp(sky, deep, 0.70f), deep), top, h), Offset(0f, top), Size(w, h - top)); val line = second.copy(alpha = 0.42f); for (i in 0..9) { val k = i / 9f; val y = top + (h - top) * k * k; drawLine(line.copy(alpha = 0.18f + 0.36f * k), Offset(0f, y), Offset(w, y), 1.2f * u) }; for (i in -16..16) drawLine(line, Offset(w / 2 + i * w * 0.045f, top), Offset(w / 2 + i * w * 0.24f, h), 1f * u) }
        Back.Aurora -> { for (i in 0..2) { val c = if (i == 1) second else a; val p = Path(); var first = true; var x = -20f; val pts = ArrayList<Offset>(); while (x <= w + 20f) { val k = x / w; pts += Offset(x, h * (0.20f + 0.10f * i + 0.07f * sin(k * (4.2f + i) + t * 0.16f + i * 2f) + 0.03f * sin(k * 11f - t * 0.22f))); x += 24f }; pts.forEach { if (first) { p.moveTo(it.x, it.y); first = false } else p.lineTo(it.x, it.y) }; pts.reversed().forEach { p.lineTo(it.x, it.y - h * 0.34f) }; p.close(); drawPath(p, Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = 0.24f - 0.05f * i)), h * (-0.10f + 0.10f * i), h * (0.24f + 0.10f * i))) }; ridge(1.0f, 0.20f, 8f, 1.2f, lerp(sky, deep, 0.80f)) }
        Back.Planet -> { val m = Offset(w * 0.80f, h * 0.62f); val q = h * 0.20f; drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.26f), Color.Transparent), m, q * 2.1f), q * 2.1f, m); fun ring(front: Boolean) = withTransform({ rotate(-18f, m); if (front) clipRect(m.x - q * 2.4f, m.y, m.x + q * 2.4f, m.y + q) else clipRect(m.x - q * 2.4f, m.y - q, m.x + q * 2.4f, m.y) }) { drawOval(second.copy(alpha = 0.60f), Offset(m.x - q * 1.95f, m.y - q * 0.38f), Size(q * 3.9f, q * 0.76f), style = Stroke(q * 0.13f)) }
            ring(false); drawCircle(Brush.linearGradient(listOf(lerp(a, Color.White, 0.25f), lerp(a, deep, 0.75f)), Offset(m.x - q, m.y - q), Offset(m.x + q, m.y + q)), q, m); ring(true) }
        Back.Moon -> { val m = Offset(w * 0.78f, h * 0.24f); val q = h * 0.15f; val c = lerp(a, Color.White, 0.45f); drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.36f), Color.Transparent), m, q * 2.8f), q * 2.8f, m); drawCircle(c, q, m); for ((dx, dy, z) in listOf(Triple(-0.3f, -0.25f, 0.20f), Triple(0.34f, 0.10f, 0.26f), Triple(-0.12f, 0.42f, 0.15f))) drawCircle(lerp(c, a, 0.35f).copy(alpha = 0.55f), q * z, Offset(m.x + dx * q, m.y + dy * q)); ridge(0.97f, 0.22f, 8f, 0.9f, lerp(sky, deep, 0.60f)); ridge(1.02f, 0.18f, 10f, 3.1f, lerp(sky, deep, 0.88f)) }
        Back.Clouds -> { val c = lerp(sky, Color.White, 0.30f); cloud(w * 0.12f, h * 0.90f, h * 0.10f, c.copy(alpha = 0.16f)); cloud(w * 0.46f, h * 0.97f, h * 0.14f, c.copy(alpha = 0.18f)); cloud(w * 0.86f, h * 0.88f, h * 0.12f, c.copy(alpha = 0.18f)); cloud(w * 0.70f, h * 0.16f, h * 0.055f, c.copy(alpha = 0.12f)); cloud(w * 0.24f, h * 0.20f, h * 0.040f, c.copy(alpha = 0.10f)) }
        Back.None -> Unit
    }
}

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
    val look = C.look; if (!on || !C.deco || C.bits !in setOf(Bits.Snow, Bits.Petals, Bits.Fireflies, Bits.Leaves)) return this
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
            Bits.Hearts -> withTransform({ translate(m.x, m.y); scale(r * 1.9f, r * 1.9f, Offset.Zero) }) { drawPath(shapes.heart, C.Line) }
            // A little star, turning slowly.
            else -> withTransform({ rotate(a * 7f, m) }) { val p = Path().apply { for (i in 0 until 8) { val q = i * 0.7854f; val d = if (i % 2 == 0) r else r * 0.34f; if (i == 0) moveTo(m.x, m.y - d) else lineTo(m.x + sin(q) * d, m.y - cos(q) * d) }; close() }; drawPath(p, Brush.verticalGradient(listOf(lerp(C.Line, Color.White, 0.5f), C.Line), m.y - r, m.y + r)) }
        } }) }

/** A page's name. */
@Composable
fun Title(text: String, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val a = C.Line; val top = C.Text; val brush = remember(a) { Brush.verticalGradient(0.25f to top, 1f to lerp(top, a, 0.62f)) }
    androidx.compose.material3.Text(text, style = ty.headlineLarge.copy(brush = brush, shadow = Shadow(a.copy(alpha = 0.45f), Offset(0f, 0f), 26f)), maxLines = 1)
    if (C.look != Look.Classic) { Spacer(Modifier.width(12.dp)); Emblem(28.dp) }
}

/** A theme as a small picture of itself. */
@Composable
fun Preview(look: Look, skin: Skin, modifier: Modifier = Modifier) = Box(modifier.background(Color(skin.solid)).drawBehind { if (skin.sky.isNotEmpty()) { drawSky(skin.sky); backdrop(look.back, 3f, skin) } }) { look.art?.let { Image(painterResource(it), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.BottomCenter) } }

/** Rings, names and banners that come with Plus. The names are saved on the server. */
val Glows: Map<String, List<Long>> = linkedMapOf("gold" to listOf(0xFFFFF0B0, 0xFFFFC94A, 0xFFE8963A), "fire" to listOf(0xFFFFE27A, 0xFFFF8A3D, 0xFFFF4B4B), "rose" to listOf(0xFFFFD3E2, 0xFFFF86B4, 0xFFD86BFF), "ice" to listOf(0xFFFFFFFF, 0xFF9BE4FF, 0xFF6E9BFF), "neon" to listOf(0xFF5BF7FF, 0xFFB96BFF, 0xFFFF5FD2), "mint" to listOf(0xFFE6FFB8, 0xFF7CF0A8, 0xFF3FD6D0), "galaxy" to listOf(0xFFE4C8FF, 0xFF9C7BFF, 0xFF5BB8FF), "prism" to listOf(0xFFFF8FA0, 0xFFFFD36E, 0xFF8CF0A0, 0xFF7CC8FF, 0xFFD39BFF))
fun glow(name: String?): List<Color>? = Glows[name]?.map { Color(it) }

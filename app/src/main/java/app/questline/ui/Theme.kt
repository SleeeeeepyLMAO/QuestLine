package app.questline.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.questline.R

/** Everyone has a color: the circle, and the letter on it. */
val Hues = listOf(0xFF6F96FF to 0xFF071642, 0xFF63E6B1 to 0xFF04331F, 0xFF5CD9F5 to 0xFF04303B, 0xFFB59AFF to 0xFF24114F, 0xFFFF7F9C to 0xFF4A0719, 0xFFFF92DA to 0xFF490B38, 0xFFCBEB66 to 0xFF293400, 0xFFD3DCEB to 0xFF1B2638)
val HueNames = listOf("Blue", "Mint", "Cyan", "Violet", "Rose", "Pink", "Lime", "Silver")

object C {
    /** The theme. Everything below follows it, so changing it repaints the whole app. */
    var look by mutableStateOf(Look.today())
    var skin by mutableStateOf(Look.today().skin)
    /** What drifts through it. Your own theme can borrow any. */
    var bits by mutableStateOf(Look.today().bits)
    /** Snow on the buttons, hats and flowers. */
    var deco by mutableStateOf(true)
    /** Behind a call, darker than everything else so the people stand out. */
    val Stage get() = Color(skin.stage)
    val Bg get() = Color(skin.bg)
    /** Cards. The painting shines through a little, but never enough to make words hard to read. */
    val Surface get() = Color(skin.solid).copy(alpha = if (look == Look.Classic) 1f else 0.80f)
    /** The same without the painting, for windows on top. */
    val Solid get() = Color(skin.solid)
    val Raised get() = Color(skin.raised)
    val Text = Color(0xFFF6F8FF)
    val Muted get() = Color(skin.muted)
    /** Your own color, the one friends see. */
    var Mine by mutableStateOf(Color(Hues[0].first))
    /** Buttons and highlights: the season's color, or your own in Classic. */
    val Line get() = if (look == Look.Classic) Mine else Color(skin.accent)
    val Second get() = Color(skin.second)
    val Answer = Color(0xFF4BD693)
    val End = Color(0xFFFF6F85)
}

@OptIn(ExperimentalTextApi::class)
private fun lexend(w: Int) = Font(R.font.lexend, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
private val Lexend = FontFamily(lexend(400), lexend(500), lexend(600), lexend(750))
private fun st(size: Int, line: Int, w: Int = 400) = TextStyle(fontFamily = Lexend, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(w))

@Composable
fun QuestLineTheme(content: @Composable () -> Unit) {
    val world by app.questline.social.Social.world.collectAsState(); val plus = world.me?.plus == true
    // Looks at the calendar now and then, so the theme also changes while the app stays open.
    val s by app.questline.bt.Prefs.now.collectAsState(); val day by produceState(java.time.LocalDate.now()) { while (true) { kotlinx.coroutines.delay(300_000); value = java.time.LocalDate.now() } }
    remember(s.look, s.deco, s.mixA, s.mixB, s.mixBits, plus, day) { val l = Look.pick(s.look, plus); C.look = l; C.skin = if (l == Look.Custom) Look.mix(s.mixA, s.mixB) else l.skin; C.bits = if (l == Look.Custom) Bits.entries.getOrElse(s.mixBits) { Bits.None } else l.bits; C.deco = s.deco; 0 }
    MaterialTheme(
    colorScheme = darkColorScheme(primary = C.Line, onPrimary = C.Bg, background = C.Bg, onBackground = C.Text, surface = C.Bg, onSurface = C.Text,
        surfaceVariant = C.Raised, onSurfaceVariant = C.Muted, outline = C.Raised, error = C.End),
    typography = Typography(headlineLarge = st(36, 44, 750), headlineMedium = st(26, 32, 600), titleMedium = st(18, 24, 600),
        bodyLarge = st(17, 25), bodyMedium = st(15, 22), bodySmall = st(14, 20), labelLarge = st(17, 22, 600)),
    shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp)),
    content = content,
)
}

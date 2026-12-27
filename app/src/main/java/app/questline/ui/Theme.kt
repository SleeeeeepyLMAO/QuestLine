package app.questline.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

val Accents = listOf(
    "Signal" to Color(0xFFFFD166), "Mint" to Color(0xFF7FE0B2), "Sky" to Color(0xFF8CC8FF),
    "Lilac" to Color(0xFFC9B6FF), "Coral" to Color(0xFFFFA48E), "Paper" to Color(0xFFE9E4DA),
)

/** Everyone has a color: the circle, and the letter on it. */
val Hues = listOf(0xFFFFD166 to 0xFF3A2A00, 0xFF7FE0B2 to 0xFF06351F, 0xFF8CC8FF to 0xFF07294A, 0xFFC0A8FF to 0xFF26134F, 0xFFFF9F8A to 0xFF4A140A, 0xFFFF9CCB to 0xFF4A0C2B, 0xFFCDE870 to 0xFF2B3500, 0xFFE9DCC3 to 0xFF3A2F1B)

object C {
    /** Behind a call, darker than everything else so the people stand out. */
    val Stage = Color(0xFF0B0F15)
    val Bg = Color(0xFF121821)
    val Surface = Color(0xFF1B2430)
    val Raised = Color(0xFF293444)
    val Text = Color(0xFFF2F4F7)
    val Muted = Color(0xFFB0BAC7)
    /** The accent, picked in Settings. */
    var Line by mutableStateOf(Accents[0].second)
    val Answer = Color(0xFF58C98B)
    val End = Color(0xFFFF7D74)
}

@OptIn(ExperimentalTextApi::class)
private fun lexend(w: Int) = Font(R.font.lexend, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
private val Lexend = FontFamily(lexend(400), lexend(500), lexend(600))
private fun st(size: Int, line: Int, w: Int = 400) = TextStyle(fontFamily = Lexend, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(w))

@Composable
fun QuestLineTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(primary = C.Line, onPrimary = C.Bg, background = C.Bg, onBackground = C.Text, surface = C.Bg, onSurface = C.Text,
        surfaceVariant = C.Raised, onSurfaceVariant = C.Muted, outline = C.Raised, error = C.End),
    typography = Typography(headlineLarge = st(34, 42, 600), headlineMedium = st(26, 32, 600), titleMedium = st(18, 24, 600),
        bodyLarge = st(17, 25), bodyMedium = st(15, 22), bodySmall = st(14, 20), labelLarge = st(17, 22, 600)),
    shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp)),
    content = content,
)

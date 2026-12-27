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

/** Everyone has a color: the circle, and the letter on it. */
val Hues = listOf(0xFF6F96FF to 0xFF071642, 0xFF63E6B1 to 0xFF04331F, 0xFF5CD9F5 to 0xFF04303B, 0xFFB59AFF to 0xFF24114F, 0xFFFF7F9C to 0xFF4A0719, 0xFFFF92DA to 0xFF490B38, 0xFFCBEB66 to 0xFF293400, 0xFFD3DCEB to 0xFF1B2638)
val HueNames = listOf("Blue", "Mint", "Cyan", "Violet", "Rose", "Pink", "Lime", "Silver")

object C {
    /** Behind a call, darker than everything else so the people stand out. */
    val Stage = Color(0xFF060912)
    val Bg = Color(0xFF0B0F1C)
    val Surface = Color(0xFF151B2E)
    val Raised = Color(0xFF232C48)
    val Text = Color(0xFFF3F5FB)
    val Muted = Color(0xFFABB5CF)
    /** Your own color. */
    var Line by mutableStateOf(Color(Hues[0].first))
    val Answer = Color(0xFF4BD693)
    val End = Color(0xFFFF6F85)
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

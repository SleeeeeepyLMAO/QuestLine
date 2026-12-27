package app.questline.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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

object C {
    val Bg = Color(0xFF141A22)
    val Surface = Color(0xFF1E2631)
    val Raised = Color(0xFF2B3543)
    val Text = Color(0xFFF2F4F7)
    val Muted = Color(0xFFB0BAC7)
    val Line = Color(0xFFFFD166)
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

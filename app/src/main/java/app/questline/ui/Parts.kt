package app.questline.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val ty @Composable get() = MaterialTheme.typography
fun <T> spring() = spring<T>(dampingRatio = 0.78f, stiffness = 520f)

/** Lifts a little under the pointer and dips when pressed, so aiming with a controller feels solid. */
@Composable
fun Modifier.touch(source: MutableInteractionSource): Modifier {
    val hover by source.collectIsHoveredAsState(); val press by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (press) 0.96f else if (hover) 1.025f else 1f, spring(), label = "touch")
    return this.hoverable(source).graphicsLayer { scaleX = s; scaleY = s }
}

@Composable
fun hovered(base: Color, source: MutableInteractionSource): Color {
    val hover by source.collectIsHoveredAsState()
    return animateColorAsState(if (hover) lerp(base, Color.White, 0.10f) else base, tween(120), label = "hover").value
}

@Composable
fun Big(text: String, color: Color = C.Line, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    Button(onClick, Modifier.heightIn(min = 60.dp).touch(i), enabled, RoundedCornerShape(18.dp), ButtonDefaults.buttonColors(hovered(color, i), C.Bg, C.Raised, C.Muted), contentPadding = PaddingValues(horizontal = 28.dp), interactionSource = i) {
        icon?.let { Icon(it, null, Modifier.size(24.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, style = ty.labelLarge, maxLines = 1)
    }
}

@Composable
fun Soft(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, color: Color = C.Raised, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    Button(onClick, modifier.heightIn(min = 52.dp).touch(i), enabled, RoundedCornerShape(16.dp), ButtonDefaults.buttonColors(hovered(color, i), C.Text, C.Surface, C.Muted), contentPadding = PaddingValues(horizontal = 20.dp), interactionSource = i) {
        icon?.let { Icon(it, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = ty.labelLarge, maxLines = 1)
    }
}

/** A round call button with its name underneath. */
@Composable
fun Round(label: String, icon: ImageVector, color: Color = C.Raised, tint: Color = C.Text, size: Dp = 72.dp, enabled: Boolean = true, onClick: () -> Unit) =
    Column(Modifier.width(size + 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val i = remember { MutableInteractionSource() }
        Button(onClick, Modifier.size(size).touch(i), enabled, CircleShape, ButtonDefaults.buttonColors(hovered(color, i), tint, C.Surface, C.Muted), contentPadding = PaddingValues(0.dp), interactionSource = i) { Icon(icon, label, Modifier.size(size * 0.42f)) }
        Spacer(Modifier.height(8.dp)); Text(label, style = ty.bodyMedium, color = C.Muted, maxLines = 1)
    }

@Composable
fun Face(name: String, size: Dp = 46.dp, modifier: Modifier = Modifier, address: String = "") = Box(modifier.size(size).clip(CircleShape).background(lerp(C.Raised, C.Line, 0.14f)), contentAlignment = Alignment.Center) {
    val v by app.questline.bt.Faces.version.collectAsState()
    val photo = remember(address, v) { app.questline.bt.Faces.of(address)?.asImageBitmap() }
    if (photo != null) { androidx.compose.foundation.Image(photo, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop); return@Box }
    val first = name.firstOrNull { it.isLetter() }?.uppercase() ?: "#"
    Text(first, style = ty.titleMedium.copy(fontSize = (size.value * 0.4f).sp, lineHeight = (size.value * 0.5f).sp), color = C.Line)
}

/** One face for a person, two overlapping ones for a group. */
@Composable
fun ChatFace(c: app.questline.bt.Chat, size: Dp = 46.dp) = if (!c.group) Face(c.name, size, address = c.address) else Box(Modifier.size(size)) {
    val a = c.members.getOrNull(0); val b = c.members.getOrNull(1)
    Face(a?.name ?: c.name, size * 0.62f, Modifier.align(Alignment.TopEnd), a?.address.orEmpty())
    if (b != null) Box(Modifier.align(Alignment.BottomStart).size(size * 0.64f).clip(CircleShape).background(C.Bg), contentAlignment = Alignment.Center) { Face(b.name, size * 0.58f, address = b.address) }
}

/** Rings spreading from a caller, only while something is really happening. */
@Composable
fun Pulse(color: Color, size: Dp, content: @Composable () -> Unit) = Box(Modifier.size(size * 1.9f), contentAlignment = Alignment.Center) {
    val t = rememberInfiniteTransition(label = "pulse")
    repeat(2) { n ->
        val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = LinearOutSlowInEasing), initialStartOffset = StartOffset(n * 1000)), label = "ring")
        Box(Modifier.size(size).graphicsLayer { scaleX = 1f + p * 0.85f; scaleY = scaleX; alpha = (1f - p) * 0.35f }.clip(CircleShape).background(color))
    }
    content()
}

@Composable
fun Count(n: Int) = Box(Modifier.heightIn(min = 24.dp).widthIn(min = 24.dp).clip(CircleShape).background(C.Line).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) { Text(if (n > 99) "99+" else "$n", style = ty.bodySmall, color = C.Bg) }

@Composable
fun Toggle(title: String, help: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).toggleable(on, enabled, Role.Switch, onChange).heightIn(min = 60.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(title, style = ty.titleMedium, color = if (enabled) C.Text else C.Muted); help?.let { Text(it, style = ty.bodyMedium, color = C.Muted) } }
    Spacer(Modifier.width(20.dp))
    Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(checkedThumbColor = C.Bg, checkedTrackColor = C.Line, uncheckedTrackColor = C.Raised, uncheckedBorderColor = C.Muted, uncheckedThumbColor = C.Muted))
}

@Composable
fun Empty(title: String, text: String, modifier: Modifier = Modifier) = Column(modifier.padding(32.dp).widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(title, style = ty.headlineMedium); Spacer(Modifier.height(8.dp)); Text(text, style = ty.bodyLarge, color = C.Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

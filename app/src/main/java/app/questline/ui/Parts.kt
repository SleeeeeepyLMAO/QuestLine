package app.questline.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val ty @Composable get() = MaterialTheme.typography
fun <T> spring() = spring<T>(dampingRatio = 0.78f, stiffness = 520f)

/**
 * How everything in QuestLine moves: quick, calm, a few dp at most, because big movement feels bad in a headset.
 * Compose already scales these by the system's animation setting, so "remove animations" turns them all off.
 */
object Motion {
    const val Fast = 120
    const val Normal = 180
    const val Calm = 240
    val Ease: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    fun <T> quick(): FiniteAnimationSpec<T> = tween(Fast, easing = Ease)
    fun <T> base(): FiniteAnimationSpec<T> = tween(Normal, easing = Ease)
    fun <T> slow(): FiniteAnimationSpec<T> = tween(Calm, easing = Ease)

    /** Something that pushes the rest of a column down, like a banner. */
    val open: EnterTransition = fadeIn(base()) + expandVertically(base())
    val close: ExitTransition = fadeOut(quick()) + shrinkVertically(base())

    /** Something that lies on top of the rest. */
    val show: EnterTransition = fadeIn(base()) + scaleIn(base(), 0.97f)
    val hide: ExitTransition = fadeOut(quick()) + scaleOut(quick(), 0.98f)

    /** From one page to the next. [from] is where the new one starts, in pixels. */
    fun page(from: Int): ContentTransform = (fadeIn(base()) + slideInVertically(slow()) { from }) togetherWith fadeOut(quick())
}

/** A short distance in pixels, for page changes. */
@Composable
fun travel(d: Dp = 14.dp): Int = with(LocalDensity.current) { d.roundToPx() }

/** Shows and hides something. A plain function, so it works inside any mix of rows, columns and boxes. */
@Composable
fun Reveal(visible: Boolean, modifier: Modifier = Modifier, enter: EnterTransition = Motion.open, exit: ExitTransition = Motion.close, content: @Composable () -> Unit) =
    AnimatedVisibility(visible = visible, modifier = modifier, enter = enter, exit = exit, label = "reveal") { content() }

/** The last thing that was there, so it can still be drawn while it fades away. */
@Composable
fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { mutableListOf<T>() }
    if (value != null) { last.clear(); last.add(value) }
    return value ?: last.firstOrNull()
}

/** Fades in whenever [key] changes. Only touches the layer, so nothing is laid out again. */
@Composable
fun Modifier.arrive(key: Any?, rise: Dp = 0.dp): Modifier {
    val a = remember(key) { Animatable(0f) }
    LaunchedEffect(a) { a.animateTo(1f, Motion.base()) }
    return this.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * rise.toPx() }
}

/** For pictures: 1 when it was there from the start, and a short fade when it came in later. */
@Composable
fun lateFade(ready: Boolean): () -> Float {
    val a = remember { Animatable(if (ready) 1f else 0f) }
    LaunchedEffect(ready) { if (ready) a.animateTo(1f, Motion.slow()) else a.snapTo(0f) }
    return { a.value }
}

/** A color that glides to its new value. Give it to [paint], which reads it while drawing. */
@Composable
fun shade(color: Color): State<Color> = animateColorAsState(color, Motion.base(), label = "shade")

/** Like [shade], and a bit lighter under the pointer. */
@Composable
fun lit(base: Color, source: MutableInteractionSource, on: Boolean = true): State<Color> {
    val hover by source.collectIsHoveredAsState()
    return animateColorAsState(if (hover && on) lerp(base, Color.White, 0.10f) else base, Motion.quick(), label = "lit")
}

/** A background that changes color without recomposing anything. */
fun Modifier.paint(color: State<Color>): Modifier = drawBehind { drawRect(color.value) }
fun Modifier.paint(color: State<Color>, shape: Shape): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawBehind { drawOutline(outline, color.value) }
}

/** The buttons draw their own background with [paint], so Material's is see-through. */
@Composable
internal fun clearButton(ink: Color) = ButtonDefaults.buttonColors(Color.Transparent, ink, Color.Transparent, ink)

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
    return animateColorAsState(if (hover) lerp(base, Color.White, 0.10f) else base, Motion.quick(), label = "hover").value
}

@Composable
fun Big(text: String, color: Color = C.Line, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    val shape = remember { RoundedCornerShape(18.dp) }; val fill = lit(if (enabled) color else C.Raised, i, enabled); val ink by shade(if (enabled) C.Bg else C.Muted)
    Button(onClick, Modifier.heightIn(min = 60.dp).touch(i).trim(text.length, 18.dp, enabled).gloss(fill, 18.dp, if (enabled) 1f else 0f), enabled, shape, clearButton(ink), elevation = null, contentPadding = PaddingValues(horizontal = 28.dp), interactionSource = i) {
        icon?.let { Icon(it, null, Modifier.size(24.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, style = ty.labelLarge, maxLines = 1)
    }
}

@Composable
fun Soft(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, color: Color = C.Raised, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    val shape = remember { RoundedCornerShape(16.dp) }; val fill = lit(if (enabled) color else C.Surface, i, enabled); val ink by shade(if (enabled) C.Text else C.Muted)
    Button(onClick, modifier.heightIn(min = 52.dp).touch(i).paint(fill, shape).edge(16.dp), enabled, shape, clearButton(ink), elevation = null, contentPadding = PaddingValues(horizontal = 20.dp), interactionSource = i) {
        icon?.let { Icon(it, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = ty.labelLarge, maxLines = 1)
    }
}

/** A round call button with its name underneath. */
@Composable
fun Round(label: String, icon: ImageVector, color: Color = C.Raised, tint: Color = C.Text, size: Dp = 72.dp, enabled: Boolean = true, onClick: () -> Unit) =
    Column(Modifier.width(size + 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val i = remember { MutableInteractionSource() }
        val fill = lit(if (enabled) color else C.Surface, i, enabled); val ink by shade(if (enabled) tint else C.Muted)
        Button(onClick, Modifier.size(size).touch(i).gloss(fill, size / 2, if (color == C.Answer || color == C.End) 1f else 0f), enabled, CircleShape, clearButton(ink), elevation = null, contentPadding = PaddingValues(0.dp), interactionSource = i) { Icon(icon, label, Modifier.size(size * 0.42f)) }
        Spacer(Modifier.height(8.dp)); Text(label, style = ty.bodyMedium, color = C.Muted, maxLines = 1)
    }

@Composable
fun Face(name: String, size: Dp = 46.dp, modifier: Modifier = Modifier, address: String = "") = Box(modifier.size(size).clip(CircleShape).background(lerp(C.Raised, C.Line, 0.14f)), contentAlignment = Alignment.Center) {
    val v by app.questline.bt.Faces.version.collectAsState()
    val photo = remember(address, v) { app.questline.bt.Faces.of(address)?.asImageBitmap() }; val seen = lateFade(photo != null)
    if (photo != null) { androidx.compose.foundation.Image(photo, null, Modifier.fillMaxSize().graphicsLayer { alpha = seen() }, contentScale = androidx.compose.ui.layout.ContentScale.Crop); return@Box }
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

/** How many are new. Grows a little into place when it shows up or changes. */
@Composable
fun Count(n: Int) { val s = remember { Animatable(0.8f) }; LaunchedEffect(n) { if (s.value == 1f) s.snapTo(0.88f); s.animateTo(1f, Motion.base()) }
    Box(Modifier.graphicsLayer { scaleX = s.value; scaleY = s.value }.heightIn(min = 24.dp).widthIn(min = 24.dp).clip(CircleShape).background(C.End).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) { Text(if (n > 99) "99+" else "$n", style = ty.bodySmall, color = C.Bg) } }

@Composable
fun Toggle(title: String, help: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).toggleable(on, enabled, Role.Switch, onChange).heightIn(min = 60.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(title, style = ty.titleMedium, color = if (enabled) C.Text else C.Muted); help?.let { Text(it, style = ty.bodyMedium, color = C.Muted) } }
    Spacer(Modifier.width(20.dp))
    Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(checkedThumbColor = C.Bg, checkedTrackColor = C.End, uncheckedTrackColor = C.Raised, uncheckedBorderColor = C.Muted, uncheckedThumbColor = C.Muted))
}

@Composable
fun Empty(title: String, text: String, modifier: Modifier = Modifier) = Column(modifier.padding(32.dp).widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(title, style = ty.headlineMedium); Spacer(Modifier.height(8.dp)); Text(text, style = ty.bodyLarge, color = C.Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

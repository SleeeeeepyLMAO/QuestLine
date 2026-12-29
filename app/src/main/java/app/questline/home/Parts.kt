package app.questline.home

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.questline.social.Person
import app.questline.social.Talk
import app.questline.ui.*
import kotlinx.coroutines.flow.collectLatest

fun hue(i: Int) = Color(Hues[i.coerceIn(0, Hues.lastIndex)].first)
fun ink(i: Int) = Color(Hues[i.coerceIn(0, Hues.lastIndex)].second)

/** A person: their color, their letter. The ring outside follows their voice. */
@Composable
fun Disc(p: Person, size: Dp, modifier: Modifier = Modifier, loud: () -> Float = { 0f }, dot: Color? = null, dim: Boolean = false, smooth: Boolean = false) = Box(modifier.size(size).semantics { contentDescription = p.name }, contentAlignment = Alignment.Center) {
    val c = hue(p.color); val voice = if (smooth) eased(loud) else loud
    // The ring from Plus. It turns on big pictures, and stands still on small ones.
    val ring = if (p.plus && size >= 34.dp) glow(p.style?.ring) else null
    if (ring != null) { val t = if (size >= 80.dp) ticking(true) else ({ 0f }); Box(Modifier.fillMaxSize().drawBehind { val r = this.size.minDimension / 2; val w = r * 0.085f; rotate(t() * 24f) { drawCircle(Brush.sweepGradient(ring + ring.first()), r + w * 1.15f, style = Stroke(w)) } }) }
    Box(Modifier.fillMaxSize().drawBehind {
        val v = voice(); val r = this.size.minDimension / 2
        if (v > 0.02f) {
            drawCircle(c.copy(alpha = 0.10f + 0.12f * v), r * (1.12f + 0.34f * v))
            drawCircle(c.copy(alpha = 0.45f + 0.5f * v), r * (1.09f + 0.13f * v), style = Stroke(r * (0.035f + 0.035f * v)))
        }
    }.clip(CircleShape).background(if (dim) c.copy(alpha = 0.55f) else c), contentAlignment = Alignment.Center) {
        val v by app.questline.net.Pics.version.collectAsState(); val pic = remember(p.photo, v) { app.questline.net.Pics.of(p.photo)?.also { it.setHasMipMap(true) }?.asImageBitmap() }; val seen = lateFade(pic != null)
        if (pic != null) Image(pic, null, Modifier.fillMaxSize().graphicsLayer { alpha = (if (dim) 0.6f else 1f) * seen() }, contentScale = androidx.compose.ui.layout.ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium)
        else Text(p.letter, style = ty.titleMedium.copy(fontSize = (size.value * 0.42f).sp, lineHeight = (size.value * 0.5f).sp), color = ink(p.color))
    }
    if (dot != null) Box(Modifier.align(Alignment.BottomEnd).offset(-size * 0.03f, -size * 0.03f).size(maxOf(size * 0.24f, 14.dp)).clip(CircleShape).background(C.Bg), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxSize(0.68f).clip(CircleShape).background(dot)) }
}

/** Someone's name, in the colors they chose with Plus. */
@Composable
fun Name(p: Person, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, color: Color = C.Text, text: String = p.name) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val g = if (p.plus) glow(p.style?.name) else null
    Text(text, Modifier.weight(1f, false), style = if (g != null) style.copy(brush = Brush.horizontalGradient(g)) else style, color = if (g != null) Color.Unspecified else color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (p.plus) { Spacer(Modifier.width(6.dp)); PlusMark((style.fontSize.value * 0.9f).dp) }
}

/** The little sign that somebody has Plus. */
@Composable
fun PlusMark(size: Dp) = Box(Modifier.size(size).semantics { contentDescription = "QuestLine Plus" }.drawBehind { val r = this.size.minDimension / 2; val b = Brush.linearGradient(glow("galaxy")!!); val w = r * 0.62f
    drawRoundRect(b, Offset(center.x - w / 2, center.y - r), androidx.compose.ui.geometry.Size(w, r * 2), androidx.compose.ui.geometry.CornerRadius(w / 2)); drawRoundRect(b, Offset(center.x - r, center.y - w / 2), androidx.compose.ui.geometry.Size(r * 2, w), androidx.compose.ui.geometry.CornerRadius(w / 2)) })

/** Voices are measured a few times a second. This glides between those, and only the ring is drawn again. */
@Composable
private fun eased(loud: () -> Float): () -> Float {
    val raw by rememberUpdatedState(loud); val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { snapshotFlow { raw() }.collectLatest { a.animateTo(it, Motion.quick()) } }
    return { a.value }
}

@Composable
fun TalkDisc(t: Talk, me: String?, size: Dp, now: Long = 0) {
    val others = t.people.filter { it.id != me }
    if (!t.group) { val o = others.firstOrNull() ?: Person("", name = "?", color = 7); Disc(o, size, dot = if (now > 0 && o.online(now)) C.Answer else null) }
    else Box(Modifier.size(size)) {
        val show = others.ifEmpty { t.people }
        show.getOrNull(1)?.let { Disc(it, size * 0.62f, Modifier.align(Alignment.TopEnd)) }
        show.getOrNull(0)?.let { Box(Modifier.align(Alignment.BottomStart).size(size * 0.68f).clip(CircleShape).background(C.Bg), contentAlignment = Alignment.Center) { Disc(it, size * 0.6f) } }
    }
}

/** A round button without a label, for rows and tiles. */
@Composable
fun Dot(icon: ImageVector, label: String, size: Dp = 52.dp, color: Color = C.Raised, tint: Color = C.Text, enabled: Boolean = true, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    Box(Modifier.size(size).touch(i).gloss(lit(color, i), size / 2, if (color == C.Answer && enabled) 0.8f else 0f).clip(CircleShape).clickable(i, ripple(), enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(size * 0.44f), tint = if (enabled) tint else C.Muted) }
}

@Composable
fun Card(modifier: Modifier = Modifier, color: Color = C.Surface, content: @Composable ColumnScope.() -> Unit) = Column(modifier.clip(RoundedCornerShape(26.dp)).glass(26.dp, color).padding(24.dp), content = content)

/** Something on top of the screen that you finish or close. */
@Composable
fun Sheet(title: String, onClose: () -> Unit, width: Dp = 540.dp, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().arrive(Unit).background(Color(0xCC0B0F15)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose).padding(28.dp).imePadding(), contentAlignment = Alignment.Center) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    val s = remember { Animatable(0.96f) }; LaunchedEffect(Unit) { s.animateTo(1f, Motion.slow()) }
    Column(Modifier.graphicsLayer { scaleX = s.value; scaleY = s.value }.widthIn(max = width).fillMaxWidth().clip(RoundedCornerShape(30.dp)).glass(30.dp, C.Solid).clickable(remember { MutableInteractionSource() }, null) {}.padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { if (C.look != Look.Classic) { Emblem(24.dp); Spacer(Modifier.width(12.dp)) }; Text(title, style = ty.headlineMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Dot(Icons.Rounded.Close, "Close", 48.dp, onClick = onClose) }
        Spacer(Modifier.height(16.dp)); content()
    }
}

@Composable
fun Field(value: String, label: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, secret: Boolean = false, max: Int = 64, lead: String? = null, done: ImeAction = ImeAction.Done, onDone: () -> Unit = {}) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(value, { onChange(it.take(max).replace("\n", "")) }, modifier.fillMaxWidth(), singleLine = true, label = { Text(label) }, textStyle = ty.titleMedium, shape = RoundedCornerShape(18.dp), prefix = lead?.let { { Text(it, style = ty.titleMedium, color = C.Muted) } },
        visualTransformation = if (secret && !show) PasswordVisualTransformation() else VisualTransformation.None, trailingIcon = if (secret) { { IconButton({ show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Hide password" else "Show password", tint = C.Muted) } } } else null,
        keyboardOptions = KeyboardOptions(imeAction = done, autoCorrectEnabled = !secret && lead == null, keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text), keyboardActions = if (done == ImeAction.Next) KeyboardActions.Default else KeyboardActions { onDone() },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Line, unfocusedBorderColor = C.Muted.copy(alpha = 0.38f), focusedLabelColor = C.Line, cursorColor = C.Line))
}

fun ago(at: Long, now: Long): String { val m = (now - at) / 60_000; return when { at == 0L -> ""; m < 3 -> "Online"; m < 60 -> "$m min ago"; m < 1440 -> "${m / 60} h ago"; m < 2880 -> "Yesterday"; else -> "${m / 1440} days ago" } }
fun clock(s: Long) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

/** Ticks so "5 min ago" stays true while you look at it. */
@Composable
fun rememberNow(every: Long = 20_000): Long { var now by remember { mutableLongStateOf(System.currentTimeMillis()) }; LaunchedEffect(every) { while (true) { kotlinx.coroutines.delay(every); now = System.currentTimeMillis() } }; return now }

/** How long a call has been going. On its own, so only these few letters change each second. */
@Composable
fun CallTime(since: Long?, waiting: String, before: String = "", modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = ty.bodyMedium, color: Color = C.Muted) {
    val now = if (since != null) rememberNow(1000) else 0L
    Text(before + if (since != null) clock((now - since).coerceAtLeast(0) / 1000) else waiting, style = style, color = color, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Soft light in your color behind the page. Drawn once, so it costs nothing while you play. */
fun Modifier.glow(a: Color, b: Color = Color(0xFF3E5BFF)): Modifier = drawBehind {
    drawRect(Brush.radialGradient(listOf(a.copy(alpha = 0.26f), Color.Transparent), Offset(size.width * 0.86f, -size.height * 0.10f), size.width * 0.62f))
    drawRect(Brush.radialGradient(listOf(b.copy(alpha = 0.20f), Color.Transparent), Offset(size.width * 0.10f, size.height * 1.08f), size.width * 0.55f))
}

/** The picture a game has in Meta's store. Until that's here, the icon it brings itself, or a gamepad. */
@Composable
fun GameIcon(pkg: String, name: String, size: Dp, modifier: Modifier = Modifier) {
    val all by app.questline.social.Games.mine.collectAsState(); val n by app.questline.net.StoreArt.version.collectAsState(); val shop = remember(n, pkg) { app.questline.net.StoreArt.of(pkg, name)?.asImageBitmap() }
    val pic = shop ?: remember(all, pkg) { all.firstOrNull { it.pkg == pkg }?.icon?.asImageBitmap() }; val seen = lateFade(pic != null)
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.22f)).background(C.Raised), contentAlignment = Alignment.Center) { if (pic != null) Image(pic, null, Modifier.fillMaxSize().graphicsLayer { alpha = seen() }, contentScale = androidx.compose.ui.layout.ContentScale.Crop) else Icon(Icons.Rounded.SportsEsports, null, Modifier.size(size * 0.56f), tint = C.Muted) }
}

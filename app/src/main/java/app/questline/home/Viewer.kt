package app.questline.home

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.net.Uri
import android.util.LruCache
import android.widget.ImageView
import android.widget.VideoView
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.questline.net.Files
import app.questline.social.*
import app.questline.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private object Pictures { val near = object : LruCache<String, Bitmap>(96_000) { override fun sizeOf(k: String, b: Bitmap) = b.byteCount / 1024 } }

private suspend fun decode(f: File, most: Int): Bitmap? = withContext(Dispatchers.IO) { runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, i, _ -> val k = most / max(i.size.width, i.size.height).toFloat(); if (k < 1) d.setTargetSize((i.size.width * k).roundToInt().coerceAtLeast(1), (i.size.height * k).roundToInt().coerceAtLeast(1)) } }.getOrNull() }

/** A moving picture. It stops as soon as it's off the screen. */
@Composable
fun Moving(f: File, modifier: Modifier = Modifier, crop: Boolean = true, most: Int = 480) {
    var d by remember(f) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(f) { d = withContext(Dispatchers.IO) { runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) { x, i, _ -> val k = most / max(i.size.width, i.size.height).toFloat(); if (k < 1) x.setTargetSize((i.size.width * k).roundToInt().coerceAtLeast(1), (i.size.height * k).roundToInt().coerceAtLeast(1)) } }.getOrNull() } }
    AndroidView({ ImageView(it) }, modifier.clipToBounds(), onRelease = { v -> (v.drawable as? AnimatedImageDrawable)?.stop(); v.setImageDrawable(null) }) { v ->
        v.scaleType = if (crop) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        if (v.drawable !== d) { v.setImageDrawable(d); (d as? AnimatedImageDrawable)?.start() } }
}

/** The file of a message on this headset. Null while it's being fetched. */
@Composable
private fun rememberFile(n: Note, path: String?): State<Pair<File?, Boolean>> = produceState(Pair(n.local?.takeIf { path == n.media?.path } ?: path?.let(Files::here), false), n.id, path) { if (value.first == null && !path.isNullOrEmpty()) while (true) { val f = Files.get(path); value = f to (f == null); if (f != null) break
    // Try again once the connection has been away and come back.
    app.questline.net.Line.up.first { !it }; app.questline.net.Line.up.first { it } } }

/** A photo, GIF or video inside a chat. */
@Composable
fun Picture(n: Note, shape: androidx.compose.ui.graphics.Shape, onOpen: () -> Unit) {
    val m = n.media ?: return; val still = if (m.kind == "video") m.thumb else m.path; val got by rememberFile(n, still); val f = got.first; val i = remember { MutableInteractionSource() }
    val ratio = if (m.w > 0 && m.h > 0) (m.w / m.h.toFloat()).coerceIn(0.6f, 2f) else if (m.kind == "gif") 1f else 1.4f; val wide = if (m.kind == "gif") 240f else 340f; val tall = minOf(wide / ratio, 340f)
    var pic by remember(n.id) { mutableStateOf(f?.let { Pictures.near.get(it.path) }) }
    LaunchedEffect(f) { if (f != null && m.kind != "gif" && Pictures.near.get(f.path) == null) decode(f, 900)?.let { Pictures.near.put(f.path, it); pic = it } }
    val c = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(n.source) { n.source?.let { u -> if (pic == null) { val b = withContext(Dispatchers.IO) { runCatching { c.contentResolver.loadThumbnail(u, android.util.Size(700, 700), null) }.getOrNull() }; if (pic == null) pic = b } } }
    val clear by animateFloatAsState(if (pic != null) 1f else 0f, tween(180), label = "picture")
    Box(Modifier.size((tall * ratio).dp, tall.dp).touch(i).clip(shape).background(C.Raised).clickable(i, ripple(), enabled = n.sent == Sent.Yes && !got.second, role = Role.Button, onClick = onOpen).semantics { contentDescription = words("", m.kind) }, contentAlignment = Alignment.Center) {
        if (m.kind == "gif" && f != null) Moving(f, Modifier.fillMaxSize()) else pic?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize().graphicsLayer { alpha = clear }, contentScale = ContentScale.Crop) }
        if (n.sent == Sent.Going) Box(Modifier.size(60.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) { val p by animateFloatAsState(n.part.coerceIn(0.03f, 1f), label = "part"); CircularProgressIndicator({ p }, Modifier.size(40.dp), color = Color.White, trackColor = Color(0x40FFFFFF)) }
        else if (got.second) Text("Not available anymore", style = ty.bodyMedium, color = C.Muted)
        else if (f == null && pic == null && !(m.kind == "video")) CircularProgressIndicator(Modifier.size(30.dp), color = C.Muted, strokeWidth = 3.dp)
        else if (m.kind == "video") { Box(Modifier.size(60.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(36.dp), Color.White) }
            if (m.seconds > 0) Text(clock(m.seconds.toLong()), style = ty.bodySmall, color = Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xAA000000)).padding(horizontal = 7.dp, vertical = 2.dp)) }
    }
}

/** The whole window for one picture or video. */
@Composable
fun Viewer(n: Note, who: String, onClose: () -> Unit) {
    val m = n.media ?: return onClose(); val scope = rememberCoroutineScope(); var saved by remember { mutableStateOf<String?>(null) }; val got by rememberFile(n, m.path); val f = got.first
    androidx.activity.compose.BackHandler(onBack = onClose); val s = remember { Animatable(0f) }; LaunchedEffect(Unit) { s.animateTo(1f, tween(200)) }
    Column(Modifier.fillMaxSize().graphicsLayer { alpha = s.value; scaleX = 0.96f + 0.04f * s.value; scaleY = scaleX }.background(Color(0xF205070B)).clickable(remember { MutableInteractionSource() }, null) {}.padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(who, style = ty.titleLarge, color = Color.White); Text(day(n.at) + ", " + short(n.at), style = ty.bodyMedium, color = C.Muted) }
            if (f != null) Soft(saved ?: "Save", icon = if (saved == null) Icons.Rounded.Download else Icons.Rounded.Check, enabled = saved == null) { scope.launch { saved = if (Files.save(m, f)) "Saved to gallery" else "Couldn't save" } }; Spacer(Modifier.width(12.dp)); Dot(Icons.Rounded.Close, "Close", onClick = onClose) }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (got.second) Text("This isn't available anymore.", style = ty.titleMedium, color = C.Muted) else if (f == null) CircularProgressIndicator(color = C.Line)
            else when (m.kind) { "gif" -> Moving(f, Modifier.fillMaxSize(), false, 1000); "video" -> Film(f); else -> Zoom(f) }
        }
        if (n.body.isNotEmpty()) Text(n.body, style = ty.bodyLarge, color = Color.White, maxLines = 3, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun Zoom(f: File) {
    var pic by remember(f) { mutableStateOf<Bitmap?>(Pictures.near.get(f.path)) }; LaunchedEffect(f) { decode(f, 2048)?.let { pic = it } }
    var zoom by remember { mutableFloatStateOf(1f) }; var at by remember { mutableStateOf(Offset.Zero) }
    pic?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize().clipToBounds()
        .pointerInput(f) { detectTapGestures(onDoubleTap = { if (zoom > 1f) { zoom = 1f; at = Offset.Zero } else zoom = 2.5f }) }
        .pointerInput(f) { detectTransformGestures { _, pan, z, _ -> zoom = (zoom * z).coerceIn(1f, 6f); val x = size.width * (zoom - 1) / 2; val y = size.height * (zoom - 1) / 2; at = Offset((at.x + pan.x).coerceIn(-x, x), (at.y + pan.y).coerceIn(-y, y)) } }
        .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = at.x; translationY = at.y }, contentScale = ContentScale.Fit) }
}

@Composable
private fun Film(f: File) {
    var view by remember { mutableStateOf<VideoView?>(null) }; var on by remember { mutableStateOf(true) }; var at by remember { mutableIntStateOf(0) }; var long by remember { mutableIntStateOf(1) }; var bad by remember { mutableStateOf(false) }
    LaunchedEffect(view) { while (true) { view?.let { runCatching { at = it.currentPosition; on = it.isPlaying } }; delay(200) } }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { if (bad) Text("This headset can't play that video.", style = ty.titleMedium, color = C.Muted) else AndroidView({ x -> VideoView(x).apply { setVideoURI(Uri.fromFile(f)); setOnPreparedListener { long = it.duration.coerceAtLeast(1); start() }; setOnErrorListener { _, _, _ -> bad = true; true }; view = this } }, onRelease = { runCatching { it.stopPlayback() } }) }
        Spacer(Modifier.height(12.dp)); Row(Modifier.fillMaxWidth(0.8f), verticalAlignment = Alignment.CenterVertically) {
            Dot(if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (on) "Pause" else "Play") { view?.let { if (it.isPlaying) it.pause() else it.start() } }; Spacer(Modifier.width(14.dp))
            Slider(at / long.toFloat(), { view?.seekTo((it * long).toInt()); at = (it * long).toInt() }, Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = C.Line, activeTrackColor = C.Line, inactiveTrackColor = C.Raised)); Spacer(Modifier.width(14.dp)); Text(clock(at / 1000L) + " / " + clock(long / 1000L), style = ty.bodyMedium, color = C.Muted) }
    }
}

/** Only one voice message talks at a time. */
private object Speaker { var stop: (() -> Unit)? = null }

@Composable
fun VoiceNote(n: Note, ink: Color) {
    val m = n.media ?: return; val scope = rememberCoroutineScope(); val got by rememberFile(n, m.path); var player by remember { mutableStateOf<MediaPlayer?>(null) }; var on by remember { mutableStateOf(false) }; var at by remember { mutableFloatStateOf(0f) }
    fun end() { runCatching { player?.release() }; player = null; on = false; at = 0f }
    DisposableEffect(n.id) { onDispose { end() } }
    LaunchedEffect(on) { while (on) { player?.let { p -> runCatching { at = p.currentPosition / p.duration.coerceAtLeast(1).toFloat() } }; delay(60) } }
    // The bars come from the message's own id, so every message keeps its look.
    val bars = remember(n.id) { val r = kotlin.random.Random(n.id.hashCode()); List(28) { 0.25f + 0.75f * r.nextFloat() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(ink.copy(alpha = 0.16f)).clickable(enabled = got.first != null, role = Role.Button) {
            val f = got.first ?: return@clickable; val p = player
            if (p != null) { if (p.isPlaying) { p.pause(); on = false } else { p.start(); on = true } }
            else { Speaker.stop?.invoke(); Speaker.stop = ::end; runCatching { player = MediaPlayer().apply { setDataSource(f.path); setOnCompletionListener { scope.launch { end() } }; prepare(); start() }; on = true }.onFailure { end() } }
        }.semantics { contentDescription = if (on) "Pause" else "Play voice message" }, contentAlignment = Alignment.Center) { if (got.first == null && !got.second) CircularProgressIndicator(Modifier.size(22.dp), color = ink, strokeWidth = 2.dp) else Icon(if (got.second) Icons.Rounded.Block else if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = ink) }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(150.dp, 30.dp).drawBehind { val w = size.width / bars.size; bars.forEachIndexed { i, b -> val h = size.height * b; drawRoundRect(ink.copy(alpha = if (i / bars.size.toFloat() < at) 1f else 0.38f), Offset(i * w, (size.height - h) / 2), androidx.compose.ui.geometry.Size(w * 0.55f, h), CornerRadius(w)) } })
        Spacer(Modifier.width(12.dp)); Text(clock(m.seconds.toLong()), style = ty.bodyMedium, color = ink)
    }
}

package app.questline.home

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.questline.net.Api
import app.questline.net.Draft
import app.questline.net.Gif
import app.questline.net.Files
import app.questline.ui.*
import kotlinx.coroutines.*

/** One picture or video on this headset. */
data class Shot(val uri: Uri, val video: Boolean, val gif: Boolean, val seconds: Int, val place: String, val w: Int, val h: Int)

private enum class Kind(val label: String) { All("Everything"), Screens("Screenshots"), Clips("Videos"), Find("Search GIFs"), Pack("QuestLine GIFs"), Gifs("My GIFs") }

internal val galleryRights: Array<String> = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

private object Thumbs { val near = object : LruCache<Uri, Bitmap>(48_000) { override fun sizeOf(k: Uri, b: Bitmap) = b.byteCount / 1024 }; val line = Dispatchers.IO.limitedParallelism(3) }

private suspend fun shots(c: Context): List<Shot> = withContext(Dispatchers.IO) { runCatching {
    val f = MediaStore.Files.getContentUri("external"); val out = ArrayList<Shot>(); val m = MediaStore.Files.FileColumns.MEDIA_TYPE
    val want = arrayOf(MediaStore.MediaColumns._ID, m, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT)
    c.contentResolver.query(f, want, "$m IN (${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})", null, MediaStore.MediaColumns.DATE_ADDED + " DESC, " + MediaStore.MediaColumns._ID + " DESC")?.use { q ->
        while (q.moveToNext() && out.size < 1500) { val video = q.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO; val type = q.getString(2).orEmpty()
            out += Shot(ContentUris.withAppendedId(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, q.getLong(0)), video, type == "image/gif", (q.getLong(3) / 1000).toInt(), q.getString(4).orEmpty(), q.getInt(5), q.getInt(6)) } }
    out.toList() }.getOrDefault(emptyList()) }

/** What to send: everything in the headset's gallery, QuestLine's own GIFs, or any other file. */
@Composable
fun Gallery(onClose: () -> Unit, onSend: (List<Draft>, String) -> Unit) = Sheet("Send photos and videos", onClose, 860.dp) {
    val c = LocalContext.current; val scope = rememberCoroutineScope()
    fun may() = galleryRights.any { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    var allowed by remember { mutableStateOf(may()) }; var refused by remember { mutableStateOf(false) }; var all by remember { mutableStateOf<List<Shot>?>(null) }; var kind by remember { mutableStateOf(Kind.All) }
    var picked by remember { mutableStateOf<List<Shot>>(emptyList()) }; var text by remember { mutableStateOf("") }; var wrong by remember { mutableStateOf<String?>(null) }; val pack by produceState(emptyList<java.io.File>()) { value = withContext(Dispatchers.IO) { Pack.all(c) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = may(); refused = !allowed }
    fun draft(s: Shot) = Draft(if (s.video) "video" else if (s.gif) "gif" else "photo", s.uri, s.w, s.h, s.seconds)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { l -> if (l.isNotEmpty()) scope.launch {
        val got = withContext(Dispatchers.IO) { l.take(10).mapNotNull { u -> val t = c.contentResolver.getType(u).orEmpty(); when { t.startsWith("video/") -> { val (w, h, s) = Files.about(u); Draft("video", u, w, h, s) }; t.startsWith("image/") -> Draft(if (Files.moves(u)) "gif" else "photo", u); else -> null } } }
        if (got.isEmpty()) wrong = "Pick photos or videos." else { onSend(got, text); onClose() } } }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(galleryRights) }
    if (allowed) DisposableEffect(Unit) {
        var job: Job? = null; val look = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { job?.cancel(); job = scope.launch { delay(300); all = shots(c) } } }
        scope.launch { all = shots(c) }
        // A screenshot you take while this is open shows up by itself.
        runCatching { c.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, look) }
        runCatching { android.media.MediaScannerConnection.scanFile(c, arrayOf("/sdcard/Oculus/Screenshots", "/sdcard/Oculus/VideoShots"), null, null) }
        onDispose { runCatching { c.contentResolver.unregisterContentObserver(look) } }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Kind.entries.forEach { k -> if (k != Kind.Pack || pack.isNotEmpty()) Soft(k.label, color = if (k == kind) C.Line.copy(alpha = 0.35f) else C.Raised) { kind = k } }
        Soft("Other files", icon = Icons.Rounded.Folder) { wrong = null; runCatching { files.launch("*/*") }.onFailure { wrong = "This headset has no file picker." } }
    }
    Spacer(Modifier.height(14.dp))
    val box = Modifier.fillMaxWidth().weight(1f, false).height(400.dp)
    if (kind == Kind.Find) Online(box) { d -> onSend(listOf(d), text); onClose() }
    else if (kind == Kind.Pack) LazyVerticalGrid(GridCells.Adaptive(132.dp), box, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { items(pack, { it.path }) { f ->
        val i = remember { MutableInteractionSource() }
        Box(Modifier.aspectRatio(1f).touch(i).clip(RoundedCornerShape(16.dp)).glass(16.dp, C.Raised).clickable(i, ripple(), role = Role.Button) { onSend(listOf(Draft("gif", Uri.fromFile(f), 320, 320, 0, f)), text); onClose() }.semantics { contentDescription = "Send " + f.nameWithoutExtension }) { Moving(f, Modifier.fillMaxSize()) } } }
    else if (!allowed) Column(box, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Let QuestLine see your photos and videos", style = ty.titleLarge); Spacer(Modifier.height(8.dp)); Text(if (refused) "You can also turn it on in the headset's Settings, Apps, QuestLine, Permissions." else "Only what you pick is sent.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(18.dp))
        Big("Allow") { ask.launch(galleryRights) } }
    else { val show = remember(all, kind) { all?.filter { when (kind) { Kind.Screens -> !it.video && "screenshot" in it.place.lowercase(); Kind.Clips -> it.video; Kind.Gifs -> it.gif; else -> true } } }
        if (show == null) Box(box, contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Line) }
        else if (show.isEmpty()) Column(box, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) { Text("Nothing here yet", style = ty.titleLarge); Spacer(Modifier.height(6.dp)); Text(if (kind == Kind.Gifs) "GIFs you download in the headset's browser show up here." else "Hold the Meta button and pull the trigger to take a screenshot.", style = ty.bodyLarge, color = C.Muted) }
        else LazyVerticalGrid(GridCells.Adaptive(150.dp), box, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { items(show, { it.uri.toString() }) { s ->
            Tile(s, picked.indexOf(s), Modifier.animateItem()) { wrong = null; if (s in picked) picked = picked - s else if (picked.size < 10) picked = picked + s else wrong = "You can send 10 at a time." } } } }
    wrong?.let { Text(it, style = ty.bodyLarge, color = C.End, modifier = Modifier.padding(top = 10.dp)) }
    AnimatedVisibility(picked.isNotEmpty() && kind != Kind.Pack && kind != Kind.Find) { Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(text, "Add a message", { text = it }, Modifier.weight(1f), max = 1000); Spacer(Modifier.width(12.dp))
        Big(if (picked.size > 1) "Send ${picked.size}" else "Send", icon = Icons.AutoMirrored.Rounded.Send) { onSend(picked.map(::draft), text); onClose() } } }
}

/** GIFs from the internet, by KLIPY. What's popular shows until you type. */
@Composable
private fun Online(box: Modifier, onPick: (Draft) -> Unit) = Column(box) {
    val scope = rememberCoroutineScope(); var words by remember { mutableStateOf("") }; var got by remember { mutableStateOf<List<Gif>?>(null) }; var more by remember { mutableStateOf(false) }; var page by remember { mutableIntStateOf(1) }; var wrong by remember { mutableStateOf<String?>(null) }; var taking by remember { mutableStateOf<String?>(null) }
    suspend fun load(p: Int) { try { val f = Api.gifs(words.trim(), p); page = p; more = f.more; got = (if (p == 1) f.gifs else got.orEmpty() + f.gifs).distinctBy { it.url }; wrong = null } catch (e: CancellationException) { throw e } catch (e: Exception) { wrong = Api.words(e); if (got == null) got = emptyList() } }
    LaunchedEffect(words) { if (words.isNotEmpty()) delay(450); got = null; load(1) }
    Field(words, "Search KLIPY", { words = it }, max = 60); Spacer(Modifier.height(10.dp))
    val l = got; val state = rememberLazyGridState()
    LaunchedEffect(state, l?.size) { snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (l != null && more && it >= l.size - 4) { more = false; load(page + 1) } } }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (l == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = C.Line)
        else if (l.isEmpty()) Text(wrong ?: "No GIFs for that. Try other words.", style = ty.bodyLarge, color = C.Muted, modifier = Modifier.align(Alignment.Center))
        else LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), state, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { items(l, { it.url }) { g ->
            val i = remember { MutableInteractionSource() }; val f by produceState<java.io.File?>(null, g.small) { value = Files.web(g.small) }
            Box(Modifier.aspectRatio(1f).touch(i).clip(RoundedCornerShape(14.dp)).glass(14.dp, C.Raised).clickable(i, ripple(), enabled = taking == null, role = Role.Button) { taking = g.url; scope.launch { val full = Files.web(g.url); taking = null; if (full != null) onPick(Draft("gif", Uri.fromFile(full), g.w, g.h, 0, full)) else wrong = "That GIF didn't load. Try another one." } }.semantics { contentDescription = g.title.ifEmpty { "GIF" } }, contentAlignment = Alignment.Center) {
                f?.let { Moving(it, Modifier.fillMaxSize(), most = 260) }; if (taking == g.url) CircularProgressIndicator(Modifier.size(34.dp), color = C.Line) } } }
    }
    Text(if (l.isNullOrEmpty() || wrong == null) "Powered by KLIPY" else wrong!!, style = ty.bodySmall, color = if (wrong != null && !l.isNullOrEmpty()) C.End else C.Muted, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Tile(s: Shot, at: Int, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalContext.current; var pic by remember(s.uri) { mutableStateOf(Thumbs.near.get(s.uri)) }; val i = remember { MutableInteractionSource() }; val on = at >= 0
    LaunchedEffect(s.uri) { if (pic == null) pic = withContext(Thumbs.line) { runCatching { c.contentResolver.loadThumbnail(s.uri, Size(360, 360), null) }.getOrNull()?.also { Thumbs.near.put(s.uri, it) } } }
    val clear by animateFloatAsState(if (pic != null) 1f else 0f, label = "thumb"); val small by animateFloatAsState(if (on) 0.9f else 1f, label = "picked")
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(if (on) C.Line else C.Raised).clickable(i, ripple(), role = Role.Checkbox, onClick = onClick).semantics { contentDescription = if (s.video) "Video" else "Photo" }) {
        pic?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize().graphicsLayer { alpha = clear; scaleX = small; scaleY = small }.clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop) }
        if (s.video || s.gif) Text(if (s.gif) "GIF" else clock(s.seconds.toLong()), style = ty.bodySmall, color = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xAA000000)).padding(horizontal = 7.dp, vertical = 2.dp))
        if (on) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(C.Line), contentAlignment = Alignment.Center) { Text("${at + 1}", style = ty.titleSmall, color = C.Bg) }
    }
}

/** QuestLine's own GIFs. They come with the app, so they're always there. */
object Pack {
    private var got: List<java.io.File>? = null
    fun all(c: Context): List<java.io.File> = got ?: runCatching {
        val to = java.io.File(c.filesDir, "gifs").apply { mkdirs() }; val order = listOf("hi", "lol", "gg", "letsplay", "yes", "no", "love", "fire", "party", "brb", "onmyway", "thanks", "dance", "shocked", "sad", "mad", "sleepy", "facepalm")
        c.assets.list("gifs").orEmpty().filter { it.endsWith(".gif") }.sortedBy { n -> order.indexOf(n.removeSuffix(".gif")).let { if (it < 0) 99 else it } }.map { n -> java.io.File(to, n).also { f -> c.assets.openFd("gifs/$n").use { a -> if (f.length() != a.length) a.createInputStream().use { i -> f.outputStream().use { i.copyTo(it) } } } } }
    }.getOrDefault(emptyList()).also { got = it }
}

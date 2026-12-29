package app.questline.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.camera2.*
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.questline.bt.Phone
import app.questline.net.Api
import app.questline.net.Pics
import app.questline.social.Social
import app.questline.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

private const val HEADSET = "horizonos.permission.HEADSET_CAMERA"

/** Choose, frame and save a profile picture. */
@Composable
fun PhotoSheet(has: String?, onClose: () -> Unit, onSave: suspend (String?) -> Unit = { path -> Api.rpc("set_photo") { put("path", path) } }) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); var pic by remember { mutableStateOf<Bitmap?>(null) }; var shoot by remember { mutableStateOf<Boolean?>(null) }; var wrong by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }; var after by remember { mutableStateOf(false) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) scope.launch { pic = withContext(Dispatchers.IO) { read(c, u) }; if (pic == null) wrong = "That file isn't a picture QuestLine can open." } }
    fun may() = c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED || c.checkSelfPermission(HEADSET) == PackageManager.PERMISSION_GRANTED
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (may()) shoot = after else wrong = "QuestLine needs the camera for this. You can allow it in the headset's app settings." }
    fun camera(avatar: Boolean) { wrong = null; if (may()) shoot = avatar else { after = avatar; ask.launch(arrayOf(Manifest.permission.CAMERA, HEADSET)) } }
    fun save(b: Bitmap) { busy = true; scope.launch {
        wrong = Social.attempt { val bytes = withContext(Dispatchers.Default) { ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray() }
            val path = Api.upload(bytes); Pics.keep(path, b); onSave(path); has?.let { Api.removeFile(it) } }; busy = false; if (wrong == null) onClose() } }
    Sheet(if (pic != null) "Move and zoom" else if (shoot != null) "Take a photo" else "Profile picture", onClose, 560.dp) {
        val p = pic; val s = shoot
        if (p != null) Crop(p, busy, { pic = null }) { save(it) }
        else if (s != null) Camera(s, { shoot = null; wrong = it }, { shoot = null }) { shoot = null; pic = it }
        else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Choice(Icons.Rounded.Folder, "Choose from your files", "Screenshots, downloads and anything else on this Quest") { wrong = null; runCatching { files.launch("image/*") }.onFailure { wrong = "This headset has no file picker." } }
                Choice(Icons.Rounded.PhotoCamera, "Take a photo", "Uses the headset's front cameras. Look in a mirror for a selfie.") { camera(false) }
                Choice(Icons.Rounded.Face, "Use your Meta avatar", "A photo of your avatar, the way video calls see you") { camera(true) }
                if (has != null) Choice(Icons.Rounded.Delete, "Remove picture", "Go back to your letter") { busy = true; scope.launch { wrong = Social.attempt { onSave(null); Api.removeFile(has) }; busy = false; if (wrong == null) onClose() } }
            }
        }
        wrong?.let { Text(it, style = ty.bodyLarge, color = C.End, modifier = Modifier.padding(top = 14.dp)) }
    }
}

@Composable
private fun Choice(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, help: String, onClick: () -> Unit) {
    val i = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(onClick, Modifier.fillMaxWidth().touch(i), shape = RoundedCornerShape(22.dp), color = hovered(C.Raised, i), contentColor = C.Text, interactionSource = i) { Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(30.dp), tint = C.Line); Spacer(Modifier.width(18.dp)); Column { Text(title, style = ty.titleMedium); Text(help, style = ty.bodyMedium, color = C.Muted) } } }
}

private fun read(c: Context, u: Uri): Bitmap? = runCatching {
    val r = c.contentResolver; val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; r.openInputStream(u).use { BitmapFactory.decodeStream(it, null, o) }
    var n = 1; while (max(o.outWidth, o.outHeight) / (n * 2) >= 1400) n *= 2
    val b = r.openInputStream(u).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = n }) } ?: return null
    val turn = when (runCatching { r.openInputStream(u)!!.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
    if (turn == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn) }, true)
}.getOrNull()

@Composable
private fun Crop(b: Bitmap, busy: Boolean, onBack: () -> Unit, onDone: (Bitmap) -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    var zoom by remember { mutableFloatStateOf(1f) }; var x by remember { mutableFloatStateOf(0f) }; var y by remember { mutableFloatStateOf(0f) }; var side by remember { mutableFloatStateOf(1f) }; val image = remember(b) { b.asImageBitmap() }
    fun scale() = side / minOf(b.width, b.height) * zoom
    fun hold() { val mx = (b.width * scale() - side) / 2; val my = (b.height * scale() - side) / 2; x = x.coerceIn(-mx, mx); y = y.coerceIn(-my, my) }
    Canvas(Modifier.size(340.dp).clip(RoundedCornerShape(26.dp)).background(C.Stage).pointerInput(b) { detectTransformGestures { _, pan, z, _ -> zoom = (zoom * z).coerceIn(1f, 5f); x += pan.x; y += pan.y; hold() } }) {
        side = size.width; val k = scale(); val w = b.width * k; val h = b.height * k; val at = IntOffset(((side - w) / 2 + x).roundToInt(), ((side - h) / 2 + y).roundToInt())
        drawImage(image, dstOffset = at, dstSize = IntSize(w.roundToInt(), h.roundToInt()))
        clipPath(androidx.compose.ui.graphics.Path().apply { addOval(Rect(Offset(side / 2, side / 2), side / 2 - 6)) }, ClipOp.Difference) { drawRect(C.Stage.copy(alpha = 0.72f)) }
    }
    Spacer(Modifier.height(10.dp)); Row(Modifier.width(340.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.ZoomIn, "Zoom", tint = C.Muted); Spacer(Modifier.width(14.dp)); Slider(zoom, { zoom = it; hold() }, valueRange = 1f..5f, colors = SliderDefaults.colors(thumbColor = C.Line, activeTrackColor = C.Line, inactiveTrackColor = C.Raised)) }
    Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Big(if (busy) "Saving" else "Save picture", enabled = !busy) { val k = scale(); val s = side / k; val left = (b.width - s) / 2 - x / k; val top = (b.height - s) / 2 - y / k
            onDone(Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888).also { o -> android.graphics.Canvas(o).run { drawColor(Color.BLACK); drawBitmap(b, android.graphics.Rect(left.roundToInt(), top.roundToInt(), (left + s).roundToInt(), (top + s).roundToInt()), android.graphics.Rect(0, 0, 384, 384), Paint(Paint.FILTER_BITMAP_FLAG)) } }) }
        Soft("Back", enabled = !busy, onClick = onBack) }
}

/** The headset's own cameras, through Android's normal camera door. Quest marks which is which with its own tags. */
@SuppressLint("MissingPermission")
@Composable
private fun Camera(avatar: Boolean, onWrong: (String) -> Unit, onBack: () -> Unit, onShot: (Bitmap) -> Unit) {
    val c = LocalContext.current; var view by remember { mutableStateOf<TextureView?>(null) }; var ready by remember { mutableStateOf(false) }; val box = remember { object { var device: CameraDevice? = null; var closed = false; var size = Size(1280, 960) } }; val thread = remember { HandlerThread("camera").apply { start() } }
    val help = if (avatar) "Your avatar camera didn't start. Check that you have a Meta avatar." else "The camera didn't start. Turn on passthrough in Quick Settings and try again."
    DisposableEffect(Unit) { onDispose { box.closed = true; runCatching { box.device?.close() }; thread.quitSafely() } }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView({ x -> TextureView(x).apply { view = this; surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) { val main = Handler(android.os.Looper.getMainLooper()); fun fail(why: String) { Phone.log("Camera: $why"); main.post { if (!box.closed) onWrong(help) } }
                runCatching { val m = c.getSystemService(CameraManager::class.java); val id = pick(m, avatar) ?: return fail("none found among ${m.cameraIdList.size}")
                    val sizes = m.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java).orEmpty(); val s = sizes.filter { it.width <= 1280 }.maxByOrNull { it.width * it.height } ?: sizes.firstOrNull() ?: Size(1280, 960)
                    t.setDefaultBufferSize(s.width, s.height); box.size = s; main.post { fit(this@apply, s) }; val hand = Handler(thread.looper)
                    m.openCamera(id, object : CameraDevice.StateCallback() {
                        override fun onOpened(d: CameraDevice) { box.device = d; if (box.closed) { d.close(); return }; val out = Surface(t)
                            runCatching { d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(out)), { hand.post(it) }, object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(q: CameraCaptureSession) { runCatching { q.setRepeatingRequest(d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(out) }.build(), null, hand); main.postDelayed({ ready = true }, 500) }.onFailure { fail(it.message.orEmpty()) } }
                                override fun onConfigureFailed(q: CameraCaptureSession) = fail("setup refused") })) }.onFailure { fail(it.message.orEmpty()) } }
                        override fun onDisconnected(d: CameraDevice) { d.close() }
                        override fun onError(d: CameraDevice, e: Int) { d.close(); fail("error $e") }
                    }, hand) }.onFailure { fail(it.message.orEmpty()) } }
            override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(t: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
        } } }, Modifier.size(340.dp).clip(RoundedCornerShape(26.dp)).background(C.Stage))
        Spacer(Modifier.height(18.dp)); var left by remember { mutableIntStateOf(0) }; val scope = rememberCoroutineScope()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Big(if (left > 0) "$left" else "Take photo", icon = Icons.Rounded.PhotoCamera, enabled = ready && left == 0) { scope.launch { for (i in 3 downTo 1) { left = i; kotlinx.coroutines.delay(900) }; left = 0; view?.getBitmap(box.size.width, box.size.height)?.let(onShot) } }
            Soft("Back", onClick = onBack) }
    }
}

private fun pick(m: CameraManager, avatar: Boolean): String? = m.cameraIdList.filter { id -> val k = m.getCameraCharacteristics(id); val source = runCatching { k.get(CameraCharacteristics.Key("com.meta.extra_metadata.camera_source", Int::class.java)) }.getOrNull()
    val front = k.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT; if (avatar) front && source != 0 else source == 0 || (source == null && !front) }.let { it.firstOrNull() }

/** Fills the square without stretching. */
private fun fit(v: TextureView, s: Size) { val r = s.width / s.height.toFloat(); v.setTransform(Matrix().apply { if (r > 1) setScale(r, 1f, v.width / 2f, v.height / 2f) else setScale(1f, 1 / r, v.width / 2f, v.height / 2f) }) }

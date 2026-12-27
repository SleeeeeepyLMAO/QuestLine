package app.questline

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.questline.bt.CallAudio
import app.questline.bt.Phone
import app.questline.bt.Ui
import app.questline.proto.Phase
import app.questline.ui.C
import app.questline.ui.QuestLineTheme
import org.lsposed.hiddenapibypass.HiddenApiBypass

class MainActivity : ComponentActivity() {
    private var allowed by mutableStateOf(false)
    private val need = buildList {
        add(Manifest.permission.BLUETOOTH_CONNECT); add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add("android.permission.POST_NOTIFICATIONS")
    }
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { check() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        runCatching { HiddenApiBypass.addHiddenApiExemptions("") }.onFailure { Phone.log("System access: ${it.message}") }
        check()
        setContent { QuestLineTheme { if (allowed) Screen() else Permission { ask.launch(need.toTypedArray()) } } }
    }

    override fun onResume() { super.onResume(); check() }

    private fun check() {
        allowed = checkSelfPermission(need[0]) == PackageManager.PERMISSION_GRANTED && checkSelfPermission(need[1]) == PackageManager.PERMISSION_GRANTED
        if (allowed) Phone.start(this)
    }

    @Composable
    private fun Permission(onAsk: () -> Unit) = Surface(Modifier.fillMaxSize(), color = C.Bg) {
        Column(Modifier.padding(48.dp).widthIn(max = 620.dp), verticalArrangement = Arrangement.Center) {
            Text("Let QuestLine reach your iPhone", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(12.dp))
            Text("It needs nearby devices for Bluetooth, the microphone so you can talk, and notifications so a call can show up in a game.", style = MaterialTheme.typography.bodyLarge, color = C.Muted)
            Spacer(Modifier.height(28.dp))
            Big("Allow access", C.Line) { onAsk() }
            Spacer(Modifier.height(12.dp))
            Soft("Open app settings") { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) } }
        }
    }

    @Composable
    private fun Screen() {
        val real by Phone.ui.collectAsStateWithLifecycle()
        val u = if (BuildConfig.BUILD_TYPE == "emulator") demo(real) else real
        Surface(Modifier.fillMaxSize(), color = C.Bg) {
            BoxWithConstraints {
                val wide = maxWidth > 860.dp
                if (wide) Row(Modifier.fillMaxSize().padding(32.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Column(Modifier.weight(1.25f).fillMaxHeight().verticalScroll(rememberScrollState())) { Main(u) }
                    Report(u, Modifier.weight(1f).fillMaxHeight())
                } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                    Main(u); Spacer(Modifier.height(24.dp)); Report(u, Modifier.height(360.dp))
                }
            }
        }
    }

    /** Emulators have no Bluetooth, so screens are previewed from the command line. Not in the headset build. */
    private fun demo(u: Ui): Ui {
        val base = u.copy(bluetoothOn = true, voiceReady = true, log = List(30) { "20:01:0${it % 10}  < +CIEV: 2,1" })
        val on = base.copy(connected = "Martin's iPhone", call = app.questline.proto.CallState(ready = true, carrier = "T-Mobile", battery = 4))
        val f = listOf(app.questline.bt.Found("1", "Martin's iPhone", false, true), app.questline.bt.Found("2", "Living room TV", false, false))
        return when (intent.getStringExtra("demo")) {
            "find" -> base.copy(devices = f, problem = "Pairing didn't finish. Accept the pairing request on both the iPhone and the headset.")
            "idle" -> on
            "ring" -> on.copy(call = on.call.copy(phase = Phase.Incoming, number = "+1 555 123 4567"))
            "call" -> on.copy(voiceOpen = true, call = on.call.copy(phase = Phase.Active, number = "+1 555 123 4567"))
            else -> u
        }
    }

    @Composable
    private fun ColumnScope.Main(u: Ui) {
        val ty = MaterialTheme.typography
        when {
            !u.bluetoothOn -> {
                Text("Bluetooth is off", style = ty.headlineLarge); Spacer(Modifier.height(8.dp))
                Text("Turn it on in the headset's settings, then come back.", style = ty.bodyLarge, color = C.Muted)
            }
            u.connected != null -> Connected(u)
            else -> Connect(u)
        }
        u.problem?.let { Spacer(Modifier.height(20.dp)); Text(it, style = ty.bodyLarge, color = C.End) }
    }

    @Composable
    private fun Connect(u: Ui) {
        val ty = MaterialTheme.typography
        Text("Connect your iPhone", style = ty.headlineLarge)
        Spacer(Modifier.height(10.dp))
        Text("On the iPhone, open Settings, then Bluetooth, and leave that screen open. Then find it here.", style = ty.bodyLarge, color = C.Muted)
        Spacer(Modifier.height(22.dp))
        if (u.connecting != null) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(26.dp), color = C.Line, strokeWidth = 3.dp); Spacer(Modifier.width(14.dp))
            Column { Text("Connecting to ${u.connecting}", style = ty.titleMedium); Text("If either screen asks to pair, accept it.", style = ty.bodyMedium, color = C.Muted) }
        } else Big(if (u.searching) "Searching…" else "Find my iPhone", C.Line, !u.searching) { Phone.search() }
        Spacer(Modifier.height(22.dp))
        val phones = u.devices.filter { it.phone }; val others = u.devices.filter { !it.phone }
        var all by remember { mutableStateOf(false) }
        (if (all) u.devices else phones).forEach { d ->
            Row(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Surface)
                .clickable(u.connecting == null, role = Role.Button) { Phone.connect(d.address) }.heightIn(min = 64.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, style = ty.titleMedium, modifier = Modifier.weight(1f))
                Text(if (d.paired) "Paired" else "Not paired yet", style = ty.bodyMedium, color = C.Muted)
            }
        }
        if (others.isNotEmpty() && !all) Soft("My iPhone isn't here, show everything (${others.size})") { all = true }
    }

    @Composable
    private fun Connected(u: Ui) {
        val ty = MaterialTheme.typography; val c = u.call
        val who = c.name.ifEmpty { c.number }.ifEmpty { "Unknown number" }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(C.Answer)); Spacer(Modifier.width(10.dp))
            Text(listOfNotNull(u.connected, c.carrier.ifEmpty { null }, c.battery?.let { "battery $it of 5" }).joinToString(", "), style = ty.bodyLarge, color = C.Muted)
        }
        Spacer(Modifier.height(18.dp))
        when (c.phase) {
            Phase.Idle -> {
                Text("Now call your iPhone", style = ty.headlineLarge); Spacer(Modifier.height(10.dp))
                Text("Use another phone, or have someone call you. When it rings here, press Answer in the headset and start talking.", style = ty.bodyLarge, color = C.Muted)
                Spacer(Modifier.height(24.dp))
                Text("No one around? Call a number from here, like your voicemail.", style = ty.bodyLarge, color = C.Muted)
                Spacer(Modifier.height(10.dp))
                var n by remember { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(n, { n = it }, Modifier.widthIn(max = 300.dp), singleLine = true, label = { Text("Phone number") }, textStyle = ty.titleMedium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                    Soft("Call", n.isNotBlank()) { Phone.dial(n) }
                }
                Spacer(Modifier.height(24.dp)); Soft("Disconnect") { Phone.disconnect() }
            }
            Phase.Incoming -> {
                Text(who, style = ty.headlineLarge); Text("is calling your iPhone", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Big("Answer here", C.Answer) { Phone.answer() }; Big("Decline", C.End) { Phone.hangUp() } }
            }
            else -> {
                Text(who, style = ty.headlineLarge)
                Text(if (c.phase == Phase.Dialing) "Calling…" else if (u.voiceOpen) "Sound is in the headset" else "Sound is on the iPhone", style = ty.bodyLarge, color = if (u.voiceOpen) C.Answer else C.Muted)
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Big("End call", C.End) { Phone.hangUp() }
                    Soft(if (u.voiceOpen) "Move sound to iPhone" else "Move sound to headset") { Phone.moveSound() }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Soft(if (u.muted) "Unmute mic" else "Mute mic", u.voiceOpen) { Phone.mute() }
                    Soft("Quieter", u.voiceOpen && u.volume > 0) { Phone.volume(-1) }
                    Soft("Louder", u.voiceOpen && u.volume < CallAudio.LEVELS.lastIndex) { Phone.volume(1) }
                    Text("${u.volume} of ${CallAudio.LEVELS.lastIndex}", style = ty.bodyLarge, color = C.Muted)
                }
                Spacer(Modifier.height(18.dp))
                Text("Can't hear anyone? Press Louder one step at a time.", style = ty.bodyLarge, color = C.Muted)
            }
        }
    }

    @Composable
    private fun Report(u: Ui, modifier: Modifier) = Column(modifier.clip(RoundedCornerShape(20.dp)).background(C.Surface).padding(20.dp)) {
        val ty = MaterialTheme.typography
        Text("Test report", style = ty.titleMedium)
        Text("Send Claude a screenshot of this after your call.", style = ty.bodyMedium, color = C.Muted)
        Spacer(Modifier.height(12.dp))
        Check("Voice channel", u.voiceReady?.let { if (it) "ready" else "refused" } ?: "checking", u.voiceReady)
        Check("iPhone call controls", if (u.call.ready) "connected" else "not connected", if (u.call.ready) true else null)
        Check("Call sound", if (u.voiceOpen) "in the headset" else "not open", if (u.voiceOpen) true else null)
        Text("Version ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}", style = ty.bodySmall, color = C.Muted)
        Spacer(Modifier.height(12.dp))
        val list = rememberLazyListState()
        LaunchedEffect(u.log.size) { if (u.log.isNotEmpty()) list.scrollToItem(u.log.lastIndex) }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), list) { items(u.log) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, color = C.Muted) } }
    }

    @Composable
    private fun Check(label: String, value: String, good: Boolean?) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = when (good) { true -> C.Answer; false -> C.End; null -> C.Muted })
    }

    @Composable
    private fun Big(text: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) =
        Button(onClick, Modifier.heightIn(min = 60.dp), enabled, RoundedCornerShape(16.dp), ButtonDefaults.buttonColors(color, C.Bg, C.Raised, C.Muted), contentPadding = PaddingValues(horizontal = 28.dp)) { Text(text, style = MaterialTheme.typography.labelLarge) }

    @Composable
    private fun Soft(text: String, enabled: Boolean = true, onClick: () -> Unit) =
        Button(onClick, Modifier.heightIn(min = 52.dp), enabled, RoundedCornerShape(14.dp), ButtonDefaults.buttonColors(C.Raised, C.Text, C.Surface, C.Muted), contentPadding = PaddingValues(horizontal = 20.dp)) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

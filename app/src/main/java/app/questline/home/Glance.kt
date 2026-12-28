package app.questline.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.bt.Prefs
import app.questline.social.Social
import app.questline.talk.Guest
import app.questline.talk.Room
import app.questline.ui.*

/** The call at a glance, over a game. Only to look at. */
@Composable
fun Glance() {
    val r by Room.ui.collectAsState(); val w by Social.world.collectAsState(); val loud by Room.loud.collectAsState(); val s by Prefs.now.collectAsState(); val me = w.me?.person
    LaunchedEffect(w.me?.color) { w.me?.let { C.Line = hue(it.color) } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Row(Modifier.padding(10.dp).clip(RoundedCornerShape(36.dp)).background(C.Bg).padding(horizontal = 26.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (r.on) r.guests.take(4).forEach { g -> Face(g, g.who.name) { loud[g.who.id] ?: 0f } }
            if (me != null) Face(Guest(me, true, r.muted, r.sharing), "You") { loud[me.id] ?: 0f }
            Column(Modifier.widthIn(max = 250.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Icon(if (r.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, null, Modifier.size(28.dp), tint = if (r.muted) C.End else C.Answer); Spacer(Modifier.width(8.dp)); Text(if (!r.on) "No call" else if (r.muted) "Muted" else "Mic on", style = ty.headlineMedium, maxLines = 1) }
                Text(if (!r.on) "Your call shows up here" else if (s.knob) "Volume down, then up: " + (if (r.muted) "unmute" else "mute") else r.title, style = ty.bodyLarge, color = C.Muted, maxLines = 2)
            }
        }
    }
}

@Composable private fun Face(g: Guest, name: String, loud: () -> Float) = Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Disc(g.who, 78.dp, loud = loud, dim = !g.live); Spacer(Modifier.height(14.dp))
    Row(verticalAlignment = Alignment.CenterVertically) { if (g.muted) Icon(Icons.Rounded.MicOff, "Muted", Modifier.size(18.dp), tint = C.End) else if (g.sharing) Icon(Icons.AutoMirrored.Rounded.ScreenShare, "Sharing", Modifier.size(18.dp), tint = C.Line); Text(name, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

package app.questline.home

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.BuildConfig
import app.questline.bt.Prefs
import app.questline.social.*
import app.questline.ui.*

/** Your games. The ones friends are in right now come first. */
@Composable
fun Play(w: World) = Column(Modifier.fillMaxSize()) {
    val c = LocalContext.current; val all by Games.mine.collectAsState(); val open by Games.now.collectAsState(); val now = rememberNow(); val s by Prefs.now.collectAsState()
    val who = w.friends.filter { it.online(now) && it.game != null }.groupBy { it.game!!.pkg }; var allowed by remember { mutableStateOf(Games.allowed(c)) }; LaunchedEffect(now) { allowed = Games.allowed(c) }
    LaunchedEffect(Unit) { Games.load(c) }
    Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Games", style = ty.headlineLarge); Text(when { !s.showGame -> "Friends can't see what you play"; open != null -> "Friends see you in ${open!!.name}"; else -> "Friends see the game you open" }, style = ty.bodyLarge, color = if (open != null && s.showGame) C.Answer else C.Muted) }
        if (open != null && !allowed) Soft("Stop showing") { Games.now.value = null; Games.changed() } }
    Spacer(Modifier.height(18.dp))
    if (!BuildConfig.STORE && !allowed && s.showGame) Access { allowed = Games.allowed(c) }
    if (all.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Empty("No games found yet", "VR games you install on this Quest show up here.") }
    else LazyVerticalGrid(GridCells.Adaptive(186.dp), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
        items(all.sortedByDescending { who[it.pkg]?.size ?: 0 }, { it.pkg }) { g -> val i = remember { MutableInteractionSource() }; val here = who[g.pkg].orEmpty()
            Column(Modifier.animateItem(Motion.base(), Motion.slow(), Motion.quick()).touch(i).clip(RoundedCornerShape(26.dp)).paint(lit(if (here.isNotEmpty()) C.Raised else C.Surface, i)).clickable(i, ripple(), role = Role.Button, onClickLabel = "Play ${g.name}") { Games.open(c, g.pkg) }.padding(14.dp).fillMaxWidth()) {
                Box { GameIcon(g.pkg, 158.dp, Modifier.fillMaxWidth()); if (here.isNotEmpty()) Row(Modifier.align(Alignment.BottomStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy((-10).dp)) { here.take(4).forEach { Disc(it, 38.dp) } } }
                Spacer(Modifier.height(12.dp)); Text(g.name, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (here.isEmpty()) if (open?.pkg == g.pkg) "Open now" else "Play" else if (here.size == 1) "${here[0].name} is here" else "${here.size} friends here", style = ty.bodyMedium, color = if (here.isNotEmpty()) C.Answer else C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } }
    }
}

/** Android keeps "which app is open" behind its own page, and only you can switch it on. */
@Composable
private fun Access(onBack: () -> Unit) { val c = LocalContext.current; var tried by remember { mutableStateOf(false) }
    Column(Modifier.padding(bottom = 16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.Raised).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.SportsEsports, null, Modifier.size(30.dp), tint = C.Line); Spacer(Modifier.width(16.dp)); Column(Modifier.weight(1f)) { Text("Show every game by itself", style = ty.titleMedium); Text("Turn on Usage access for QuestLine. Until then, only games you start from this page show.", style = ty.bodyMedium, color = C.Muted) }; Spacer(Modifier.width(14.dp)); Big(if (tried) "Open again" else "Turn on") { tried = true; Games.askAccess(c); onBack() } }
        if (tried) { Spacer(Modifier.height(12.dp)); Text("No such page on your headset? Run this from a computer or Loadout:", style = ty.bodyMedium, color = C.Muted); androidx.compose.foundation.text.selection.SelectionContainer { Text(Games.COMMAND, style = ty.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), color = C.Line, modifier = Modifier.padding(top = 4.dp)) } }
    }
}

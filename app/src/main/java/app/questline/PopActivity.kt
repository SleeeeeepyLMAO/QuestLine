package app.questline

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.ui.*

/** A small window for a new text or call, for headsets that keep normal pop-ups hidden. */
class PopActivity : ComponentActivity() {
    private var now by mutableStateOf<Intent?>(null)
    private val main = Handler(Looper.getMainLooper())
    private val leave = Runnable { finishAndRemoveTask() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); current = this; take(intent)
        setContent { QuestLineTheme { now?.let { i ->
            val title = i.getStringExtra("title").orEmpty(); val call = i.getBooleanExtra("call", false)
            Column(Modifier.fillMaxSize().background(C.Bg).padding(24.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Face(title, 64.dp); Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = ty.headlineMedium, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(i.getStringExtra("text").orEmpty(), style = ty.bodyLarge, color = C.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (call) { Big("Decline", C.End, Icons.Rounded.CallEnd) { Phone.hangUp(); leave.run() }; Big("Answer", C.Answer, Icons.Rounded.Call) { if (Prefs.now.value.inVr && Phone.canVr()) startActivity(Intent(this@PopActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("accept", true)) else Phone.answer(); leave.run() } }
                    else { Big(if (i.hasExtra("chat")) "Reply" else "Open") { startActivity(Intent(this@PopActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("tab", i.getStringExtra("tab")).apply { i.getStringExtra("chat")?.let { putExtra("chat", it) } }); leave.run() }; Soft("Close") { leave.run() } }
                }
            }
        } } }
    }

    private fun take(i: Intent) { now = i; main.removeCallbacks(leave); main.postDelayed(leave, if (i.getBooleanExtra("call", false)) 45_000 else 8_000) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); take(i) }
    override fun onDestroy() { main.removeCallbacks(leave); if (current === this) current = null; super.onDestroy() }

    companion object {
        private var current: PopActivity? = null
        fun intent(c: Context, title: String, text: String, tab: String, chat: String?, call: Boolean) = Intent(c, PopActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra("title", title).putExtra("text", text).putExtra("tab", tab).putExtra("call", call).apply { chat?.let { putExtra("chat", it) } }
        fun close() { Handler(Looper.getMainLooper()).post { current?.takeIf { it.now?.getBooleanExtra("call", false) == true }?.finishAndRemoveTask() } }
    }
}

package app.questline

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import app.questline.bt.Prefs
import app.questline.social.Social
import app.questline.talk.Room

/** Does one thing without showing a page: asks to share the screen, or mutes you from a pop-up. */
class DoActivity : ComponentActivity() {
    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.takeIf { r.resultCode == RESULT_OK }?.let(Room::share); finish() }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Prefs.load(this); Room.load(this); Social.load(this)
        if (b != null) return
        when (intent.data?.lastPathSegment ?: intent.action) { "share" -> if (Room.ui.value.call != null) { capture.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()); return }; "mute" -> if (Room.ui.value.on) Room.mute() }
        finish()
    }
}
object Do { fun run(c: Context, what: String) { runCatching { c.startActivity(Intent(c, DoActivity::class.java).setAction(what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Social.problem.value = "Open the full app to do that." } } }

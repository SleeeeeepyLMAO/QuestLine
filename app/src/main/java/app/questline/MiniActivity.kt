package app.questline

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import app.questline.bt.Prefs
import app.questline.home.Mini
import app.questline.home.hue
import app.questline.net.Server
import app.questline.social.Keep
import app.questline.social.Social
import app.questline.talk.Room
import app.questline.ui.C
import app.questline.ui.QuestLineTheme

/** A second, small window. Quest lets one normal window stay open and usable while a game runs. */
class MiniActivity : ComponentActivity() {
    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.takeIf { r.resultCode == RESULT_OK }?.let(Room::share) }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Prefs.load(this); Server.load(this); Room.load(this); Social.load(this); C.Line = hue(Prefs.now.value.tint)
        setContent { QuestLineTheme { Mini({ capture.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) }, null) { chat ->
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { chat?.let { action = Intent.ACTION_VIEW; data = Uri.parse("questline://chat/$it") } }) } } }
    }
    private var there = false
    override fun onStart() { super.onStart(); there = true; Keep.load(this); Keep.seen() }
    override fun onStop() { super.onStop(); if (there && !isChangingConfigurations) { there = false; Keep.gone(isFinishing) } }
    companion object { fun open(c: Context) { runCatching { c.startActivity(Intent(c, MiniActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or if (c is Activity) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0)) }.onFailure { Social.problem.value = "The small window didn't open." } } }
}

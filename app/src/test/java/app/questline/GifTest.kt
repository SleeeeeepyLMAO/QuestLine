package app.questline

import app.questline.net.Found
import app.questline.net.json
import org.junit.Assert.*
import org.junit.Test

class GifTest {
    /** Exactly what the live server answered on 2026-12-27, cut to one GIF. */
    @Test fun readsTheAnswer() {
        val f = json.decodeFromString<Found>("""{"gifs":[{"url":"https://static.klipy.com/ii/9/b4/62/XbgwqJNi.gif","w":498,"h":371,"small":"https://static.klipy.com/ii/9/b4/62/jo84uEKH.webp","title":"Happy Kid Dancing in a Club"}],"more":true}""")
        assertEquals(1, f.gifs.size); assertEquals(498, f.gifs[0].w); assertTrue(f.more); assertTrue(json.decodeFromString<Found>("""{"gifs":[],"more":false}""").gifs.isEmpty())
    }
}

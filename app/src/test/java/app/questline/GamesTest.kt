package app.questline

import app.questline.social.Games
import app.questline.social.Step
import org.junit.Assert.*
import org.junit.Test

class GamesTest {
    private val games = setOf("tag", "golf")
    private fun at(open: String?, vararg s: Step) = Games.follow(open, s.toList(), games)
    @Test fun opens() = assertEquals("tag", at(null, Step("tag", true)))
    @Test fun switches() = assertEquals("golf", at("tag", Step("golf", true), Step("tag", false)))
    @Test fun windowsOnTopDontEndIt() = assertEquals("tag", at("tag", Step("browser", true), Step("browser", false)))
    @Test fun closes() = assertNull(at("tag", Step("tag", false)))
    @Test fun turnsOff() = assertNull(at("tag", Step(null, false)))
    @Test fun nothingNew() = assertEquals("tag", at("tag"))
    @Test fun ignoresOtherApps() = assertNull(at(null, Step("browser", true)))
}

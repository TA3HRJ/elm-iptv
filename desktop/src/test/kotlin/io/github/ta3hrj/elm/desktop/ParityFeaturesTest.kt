package io.github.ta3hrj.elm.desktop

import io.github.ta3hrj.elm.core.Channel
import io.github.ta3hrj.elm.core.EpgProgramme
import io.github.ta3hrj.elm.desktop.data.DesktopSettings
import io.github.ta3hrj.elm.desktop.data.Guide
import io.github.ta3hrj.elm.desktop.data.Storage
import io.github.ta3hrj.elm.desktop.player.IdleWatch
import io.github.ta3hrj.elm.desktop.player.PictureMode
import io.github.ta3hrj.elm.desktop.player.audioDelayLabel
import io.github.ta3hrj.elm.desktop.ui.shiftLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ParityFeaturesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val live = listOf(
        Channel("Show TV", "Ulusal", "http://show", number = 3),
        Channel("ATV", "Ulusal", "http://atv", number = 1),
        Channel("Çocuk", "Çocuk", "http://cocuk"),
        Channel("Belgesel", "Belgesel", "http://belgesel", number = 2),
        Channel("Gece", "XXX Adult", "http://gece"),
    )

    @Test
    fun `hidden channels and categories are left out, adult ones only when the setting says so`() {
        val shown = AppState.visible(live, setOf("http://atv"), setOf("Belgesel"), hideAdult = true).map { it.name }
        assertEquals(listOf("Show TV", "Çocuk"), shown)
        assertTrue(AppState.visible(live, emptySet(), emptySet(), hideAdult = false).any { it.name == "Gece" })
    }

    @Test
    fun `channels sort by list, number or name, and categories by list or name`() {
        val tv = live.take(4)
        assertEquals(tv, AppState.sortChannels(tv, DesktopSettings.SORT_LIST))
        // Without a number: after the numbered ones.
        assertEquals(listOf("ATV", "Belgesel", "Show TV", "Çocuk"), AppState.sortChannels(tv, DesktopSettings.SORT_NUMBER).map { it.name })
        // Turkish alphabet: Ç comes after C, before D.
        assertEquals(listOf("ATV", "Belgesel", "Çocuk", "Show TV"), AppState.sortChannels(tv, DesktopSettings.SORT_NAME).map { it.name })
        assertEquals(listOf("Ulusal", "Çocuk", "Belgesel"), AppState.sortGroups(listOf("Ulusal", "Çocuk", "Belgesel"), DesktopSettings.SORT_LIST))
        assertEquals(listOf("Belgesel", "Çocuk", "Ulusal"), AppState.sortGroups(listOf("Ulusal", "Çocuk", "Belgesel"), DesktopSettings.SORT_NAME))
    }

    @Test
    fun `a guide in another time zone can be moved, and programmes are found by title`() {
        val hour = 3_600_000L
        val guide = Guide.of(
            mapOf("http://a" to "a", "http://b" to "b"),
            listOf(
                EpgProgramme("a", 0, hour, "Sabah Haberleri", null),
                EpgProgramme("a", hour, 2 * hour, "Film: Gölge", null),
                EpgProgramme("b", 2 * hour, 3 * hour, "Akşam HABERLERİ", null),
            ),
        )
        val moved = guide.shifted(-hour)
        assertEquals("Film: Gölge", moved.now("http://a", 30 * 60_000L)?.title)
        assertEquals(guide, guide.shifted(0))

        // Case and Turkish letters ignored; finished programmes left out; soonest first.
        val found = guide.search(listOf("http://a", "http://b"), "haberleri", from = 30 * 60_000L)
        assertEquals(listOf("Sabah Haberleri", "Akşam HABERLERİ"), found.map { it.second.title })
        assertEquals(listOf("Akşam HABERLERİ"), guide.search(listOf("http://a", "http://b"), "haberleri", from = 90 * 60_000L).map { it.second.title })
        assertEquals("http://b", guide.search(listOf("http://b"), "aksam", from = 0).single().first)
        assertTrue(guide.search(listOf("http://a"), "  ", from = 0).isEmpty())
    }

    @Test
    fun `labels for the guide shift and the sound delay`() {
        assertEquals("0", shiftLabel(0))
        assertEquals("+1:30", shiftLabel(90))
        assertEquals("−2:00", shiftLabel(-120))
        assertEquals("+150 ms", audioDelayLabel(150))
        assertEquals("−50 ms", audioDelayLabel(-50))
        assertEquals("0 ms", audioDelayLabel(0))
        assertEquals(PictureMode.FILL, PictureMode.of("fill"))
        assertEquals(PictureMode.FIT, PictureMode.of("unknown"))
    }

    @Test
    fun `are you still there is asked only while playing, after the set time, and counts down`() {
        val hour = 3_600_000L
        val watch = IdleWatch(4 * hour)
        assertFalse(watch.shouldAsk(lastInputAt = 0, now = 3 * hour, playing = true))
        assertTrue(watch.shouldAsk(lastInputAt = 0, now = 4 * hour, playing = true))
        assertFalse(watch.shouldAsk(lastInputAt = 0, now = 4 * hour, playing = false))
        assertFalse("0 = never", IdleWatch(0).shouldAsk(lastInputAt = 0, now = 100 * hour, playing = true))
        assertEquals(120, watch.secondsLeft(askedAt = 1_000, now = 1_000))
        assertEquals(60, watch.secondsLeft(askedAt = 1_000, now = 61_000))
        assertEquals(0, watch.secondsLeft(askedAt = 1_000, now = 500_000))
    }

    @Test
    fun `the error log keeps the newest errors and stays small`() {
        val storage = Storage(tmp.newFolder("elm"))
        storage.logError("first problem", now = 0)
        storage.logError("second problem\n\tat somewhere", now = 1_000)
        val text = storage.errorLog.readText()
        assertTrue(text.contains("first problem") && text.contains("second problem\n\tat somewhere\n"))
        assertTrue(text.indexOf("first") < text.indexOf("second"))
        repeat(200) { storage.logError("x".repeat(1_000), now = 2_000L + it) }
        assertTrue(storage.errorLog.length() <= Storage.ERROR_LOG_MAX + 16)
        assertFalse(storage.errorLog.readText().contains("first problem"))
    }
}

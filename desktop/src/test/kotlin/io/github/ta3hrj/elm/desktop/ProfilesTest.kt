package io.github.ta3hrj.elm.desktop

import io.github.ta3hrj.elm.core.Channel
import io.github.ta3hrj.elm.desktop.data.AppData
import io.github.ta3hrj.elm.desktop.data.Catalog
import io.github.ta3hrj.elm.desktop.data.DesktopSettings
import io.github.ta3hrj.elm.desktop.data.Pin
import io.github.ta3hrj.elm.desktop.data.PlaylistContent
import io.github.ta3hrj.elm.desktop.data.Profile
import io.github.ta3hrj.elm.desktop.data.SavedPlaylist
import io.github.ta3hrj.elm.desktop.data.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val news = Channel("Haber", "Haber", "http://news")
    private val cartoon = Channel("Çizgi", "Çocuk", "http://kids")
    private val film = Channel("Film", "Sinema", "http://film")
    private val adult = Channel("Gece", "XXX Adult", "http://adult")

    private fun state(settings: DesktopSettings = DesktopSettings(activePlaylistId = 1)): AppState {
        val storage = Storage(tmp.newFolder())
        storage.save(AppData(playlists = listOf(SavedPlaylist(1, "A", SavedPlaylist.TYPE_M3U, url = "http://a.m3u")), settings = settings))
        return AppState(storage, Catalog(OkHttpClient(), storage), CoroutineScope(Dispatchers.Unconfined)).also {
            it.content = PlaylistContent(listOf(news, cartoon, film, adult), null, emptyList())
        }
    }

    private fun AppState.categories() = groups().filterIsInstance<ChannelGroup.Category>().map { it.name }

    @Test
    fun `the PIN is checked against its salted hash and waits after five wrong tries`() {
        val s = Pin.set(DesktopSettings(), "1234")
        assertTrue(Pin.isSet(s))
        assertFalse(s.pinHash.contains("1234"))
        assertTrue(Pin.check(s, "1234", 0).ok)
        var cur = s
        repeat(4) { cur = Pin.check(cur, "0000", 0).settings }
        assertEquals(0L, Pin.waitMs(cur, 0))
        cur = Pin.check(cur, "0000", 0).settings
        assertEquals(30_000L, Pin.waitMs(cur, 0))
        // While waiting even the right PIN does not open.
        assertFalse(Pin.check(cur, "1234", 1_000).ok)
        cur = Pin.check(cur, "0000", 30_000).settings
        assertEquals(60_000L, Pin.waitMs(cur, 30_000))
        val ok = Pin.check(cur, "1234", 90_000)
        assertTrue(ok.ok)
        assertEquals(0, ok.settings.pinFails)
        // The TV's hash: SHA-256 of "salt:pin" in lower-case hex.
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest("ab:1234".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(expected, Pin.hash("ab", "1234"))
    }

    @Test
    fun `locked categories stay closed until the PIN, and lock again on request`() {
        val s = state()
        assertTrue("no PIN: nothing is locked", s.categories().contains("XXX Adult").not() || !s.isGroupLocked("XXX Adult"))
        s.setPin("1234")
        s.lockGroup("Sinema")
        s.lockNow()
        assertTrue(s.isGroupLocked("Sinema"))
        assertTrue(s.isGroupLocked("XXX Adult") || !s.categories().contains("XXX Adult"))
        assertTrue(s.channels(ChannelGroup.Category("Sinema")).isEmpty())
        assertFalse(film in s.visibleChannels())
        assertEquals("PIN yanlış.", s.enterPin("9999").let { if (it == "Wrong PIN.") "PIN yanlış." else it })
        assertNull(s.enterPin("1234"))
        assertEquals(listOf(film), s.channels(ChannelGroup.Category("Sinema")))
        s.lockNow()
        assertTrue(s.channels(ChannelGroup.Category("Sinema")).isEmpty())
        var ran = false
        s.askPin { ran = true }
        assertFalse(ran)
        assertNotNull(s.pinRequest)
        s.unlockGroup("Sinema")
        assertFalse(s.isGroupLocked("Sinema"))
    }

    @Test
    fun `each profile keeps its own favorites, and deleting one forgets them`() {
        val s = state()
        s.toggleFavorite(news)
        s.saveProfile(Profile(0, "Ayşe"))
        val ayse = s.profiles().single { it.name == "Ayşe" }
        assertTrue(ayse.id > Profile.MAIN_ID)
        s.switchProfile(ayse)
        assertFalse(s.isFavorite(news))
        s.toggleFavorite(film)
        assertTrue(s.isFavorite(film))
        s.switchProfile(Profile.MAIN)
        assertTrue(s.isFavorite(news))
        assertFalse(s.isFavorite(film))
        s.deleteProfile(ayse)
        assertEquals(listOf(Profile.MAIN), s.profiles())
        assertTrue(s.data.profileData.isEmpty())
    }

    @Test
    fun `a kids profile sees only the chosen categories and needs the PIN to leave`() {
        val s = state()
        s.setPin("1234")
        s.lockGroup("Haber")
        s.saveProfile(Profile(0, "Ali", kids = true, allowedLive = listOf("Çocuk", "Haber")))
        val ali = s.profiles().single { it.kids }
        s.switchProfile(ali)
        assertFalse(s.unlocked)
        // Haber is allowed but locked, so a kids profile never sees it; adult never.
        assertEquals(listOf("Çocuk"), s.categories())
        assertEquals(listOf(cartoon), s.visibleChannels())
        assertTrue(s.needsPinToSwitch(Profile.MAIN))
        assertTrue(s.screenNeedsPin(Screen.Settings))
        s.navigate(Screen.Settings)
        assertTrue(s.screen != Screen.Settings)
        assertNull(s.enterPin("1234"))
        s.pinRequest?.invoke()
        assertEquals(Screen.Settings, s.screen)
        assertFalse(s.needsPinToSwitch(Profile.MAIN))
        s.switchProfile(Profile.MAIN)
        assertEquals(Screen.Live, s.screen)
        assertTrue(film in s.visibleChannels())
    }
}

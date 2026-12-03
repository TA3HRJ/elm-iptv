package io.github.ta3hrj.elm.desktop

import io.github.ta3hrj.elm.core.Channel
import io.github.ta3hrj.elm.core.EpgProgramme
import io.github.ta3hrj.elm.core.VodItem
import io.github.ta3hrj.elm.core.VodKind
import io.github.ta3hrj.elm.desktop.data.AppData
import io.github.ta3hrj.elm.desktop.data.Catalog
import io.github.ta3hrj.elm.desktop.data.DesktopSettings
import io.github.ta3hrj.elm.desktop.data.Guide
import io.github.ta3hrj.elm.desktop.data.OwnList
import io.github.ta3hrj.elm.desktop.data.SavedPlaylist
import io.github.ta3hrj.elm.desktop.data.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ListsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun state(): AppState {
        val storage = Storage(tmp.newFolder("elm"))
        storage.save(AppData(playlists = listOf(SavedPlaylist(1, "A", SavedPlaylist.TYPE_M3U, url = "http://a.m3u")), settings = DesktopSettings(activePlaylistId = 1)))
        return AppState(storage, Catalog(OkHttpClient(), storage), CoroutineScope(Dispatchers.Unconfined))
    }

    private val a = Channel("A", "G", "http://a")
    private val b = Channel("B", "G", "http://b")

    @Test
    fun `own lists are made, filled, ordered, renamed and deleted`() {
        val s = state()
        s.addToList("Spor", a)
        s.addToList(" Spor ", b)
        s.addToList("Spor", a)
        assertEquals(listOf(OwnList("Spor", listOf("http://a", "http://b"))), s.ownLists())
        s.moveInList("Spor", b, -1)
        assertEquals(listOf("http://b", "http://a"), s.ownLists().single().channels)
        s.moveInList("Spor", b, -1) // already first
        assertEquals(listOf("http://b", "http://a"), s.ownLists().single().channels)
        s.addToList("Haber", a)
        s.renameList("Spor", "Haber") // taken: nothing changes
        s.renameList("Spor", "Futbol")
        assertEquals(listOf("Futbol", "Haber"), s.ownLists().map { it.name })
        s.removeFromList("Futbol", a)
        assertEquals(listOf("http://b"), s.ownLists().first().channels)
        s.deleteList("Futbol")
        assertEquals(listOf("Haber"), s.ownLists().map { it.name })
        assertTrue(s.groups().any { it is ChannelGroup.Own && it.name == "Haber" })
    }

    @Test
    fun `favorites can be put in order`() {
        val s = state()
        s.toggleFavorite(a)
        s.toggleFavorite(b)
        s.moveInList(null, b, -1)
        assertEquals(listOf("http://b", "http://a"), s.data.favoritesOf(1))
    }

    @Test
    fun `films and series go on the watch-later list, newest first`() {
        val s = state()
        val film = VodItem(VodKind.MOVIE, "7", "Film", "C", null, null, null, "mp4", null)
        val show = VodItem(VodKind.SERIES, "7", "Dizi", "C", null, null, null, null, null)
        s.toggleWatchLater(film)
        s.toggleWatchLater(show)
        assertTrue(s.isWatchLater(film))
        assertEquals(listOf(show), s.watchLater(listOf(film, show)).filter { it.kind == VodKind.SERIES })
        assertEquals(listOf(film), s.watchLater(listOf(film)))
        s.toggleWatchLater(film)
        assertFalse(s.isWatchLater(film))
        assertTrue(s.isWatchLater(show))
    }

    @Test
    fun `a channel can be matched to a guide channel by hand, or to none`() {
        val s = state()
        s.setGuideLink(a, "trt1")
        assertEquals("trt1", s.guideLinkOf(a))
        s.setGuideLink(a, "")
        assertEquals("", s.guideLinkOf(a))
        s.setGuideLink(a, null)
        assertNull(s.guideLinkOf(a))

        val guide = Guide.of(mapOf("http://a" to "x"), listOf(EpgProgramme("x", 0, 10, "X", null), EpgProgramme("y", 0, 10, "Y", null)))
        assertEquals("Y", guide.withLinks(mapOf("http://a" to "y", "http://b" to "y")).now("http://b", 5)?.title)
        assertNull(guide.withLinks(mapOf("http://a" to "")).now("http://a", 5))
        assertEquals("X", guide.now("http://a", 5)?.title)
        assertEquals(mapOf("x" to 1, "y" to 1), guide.keys())
        assertEquals("Y", guide.nowByKey("y", 5)?.title)
    }
}

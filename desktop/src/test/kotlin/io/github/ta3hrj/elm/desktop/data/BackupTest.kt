package io.github.ta3hrj.elm.desktop.data

import io.github.ta3hrj.elm.core.PlaylistException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    /** A backup as the TV app writes it (version 2, main profile at the top level). */
    private val tvBackup = """
        {
          "format": "elm-iptv-backup", "version": 2, "createdAt": 1,
          "profiles": [{"id": 1, "name": "", "kids": false}, {"id": 2, "name": "Çocuk", "kids": true}],
          "playlists": [
            {
              "name": "Ev", "type": "xtream", "url": "http://server:8080", "username": "u", "password": "p",
              "userAgent": null, "liveFormat": "m3u8", "epgUrl": null,
              "favorites": ["http://s/1", "http://s/2"],
              "favoriteLists": [{"name": "Spor", "channels": ["http://s/3"]}],
              "watchlist": [{"kind": "movie", "providerId": "77"}],
              "groupFlags": [
                {"scope": "live", "name": "Haber", "locked": false, "hidden": true},
                {"scope": "live", "name": "Gece", "locked": true, "hidden": false},
                {"scope": "movie", "name": "Korku", "locked": false, "hidden": true}
              ],
              "hiddenChannels": [{"streamUrl": "http://s/9", "name": "Dokuz"}],
              "epgOverrides": [{"streamUrl": "http://s/1", "epgKey": "bir.tr"}],
              "profileData": [{"profile": 2, "favorites": ["http://s/5"]}]
            },
            {"name": "", "type": "m3u", "url": "http://list.m3u", "favorites": []}
          ],
          "settings": {"pin_salt": "aa", "pin_hash": "bb", "language": "ENGLISH", "channel_order": "NAME", "group_order": "NAME", "idle_hours": 6, "adult_lock": false, "resize_mode": 3}
        }
    """.trimIndent()

    @Test
    fun `a TV backup restores playlists, favorites, lists, hidden and locked items, guide matches and settings`() {
        val (d, added) = Backup.restore(tvBackup, AppData())
        assertEquals(2, added)
        val ev = d.playlists.first { it.name == "Ev" }
        assertEquals(SavedPlaylist.TYPE_XTREAM, ev.type)
        assertEquals("http://server:8080", ev.server)
        assertEquals("u", ev.username)
        assertEquals("m3u8", ev.liveFormat)
        assertEquals(null, ev.userAgent)
        assertEquals("http://list.m3u", d.playlists.first { it.type == SavedPlaylist.TYPE_M3U }.let { it.url })
        assertEquals("http://list.m3u", d.playlists.first { it.type == SavedPlaylist.TYPE_M3U }.name)
        assertEquals(listOf("http://s/1", "http://s/2"), d.favoritesOf(ev.id))
        assertEquals(listOf(OwnList("Spor", listOf("http://s/3"))), d.listsOf(ev.id))
        assertEquals(listOf(WatchItem("movie", "77")), d.watchlistOf(ev.id))
        assertEquals(listOf("Haber"), d.hiddenGroupsOf(ev.id))
        assertEquals(listOf("Gece"), d.lockedGroupsOf(ev.id))
        assertEquals(listOf("http://s/9"), d.hiddenChannelsOf(ev.id))
        assertEquals(mapOf("http://s/1" to "bir.tr"), d.guideLinksOf(ev.id))
        assertEquals("bb", d.settings.pinHash)
        assertEquals("en", d.settings.language)
        assertEquals(DesktopSettings.SORT_NAME, d.settings.channelSort)
        assertEquals(6, d.settings.idleHours)
        assertFalse(d.settings.adultLock)
        assertEquals(ev.id, d.settings.activePlaylistId)
    }

    @Test
    fun `restoring twice adds nothing twice, and what is here stays`() {
        val here = AppData(
            playlists = listOf(SavedPlaylist(5, "Benim", SavedPlaylist.TYPE_XTREAM, server = "http://server:8080", username = "u", password = "p")),
            favorites = mapOf(5L to listOf("http://s/0")),
        )
        val once = Backup.restore(tvBackup, here)
        assertEquals(1, once.added)
        assertEquals("Benim", once.data.playlists.first { it.id == 5L }.name)
        assertEquals(listOf("http://s/0", "http://s/1", "http://s/2"), once.data.favoritesOf(5))
        val twice = Backup.restore(tvBackup, once.data)
        assertEquals(0, twice.added)
        assertEquals(once.data, twice.data)
    }

    @Test
    fun `a desktop backup restores into an empty app as it was`() {
        val data = AppData(
            playlists = listOf(
                SavedPlaylist(1, "A", SavedPlaylist.TYPE_M3U, url = "http://a.m3u", guideUrl = "http://g.xml", guideShiftMinutes = -60),
                SavedPlaylist(2, "B", SavedPlaylist.TYPE_XTREAM, server = "http://b", username = "x", password = "y", userAgent = "UA"),
            ),
            settings = DesktopSettings(activePlaylistId = 1, language = "tr", pinSalt = "s", pinHash = "h", idleHours = 2, groupSort = DesktopSettings.SORT_NAME),
            favorites = mapOf(1L to listOf("http://1")),
            hiddenGroups = mapOf(1L to listOf("H")),
            lockedGroups = mapOf(1L to listOf("H", "L")),
            hiddenChannels = mapOf(2L to listOf("http://h")),
            lists = mapOf(2L to listOf(OwnList("Mine", listOf("http://2")))),
            watchlist = mapOf(2L to listOf(WatchItem("series", "9"))),
            guideLinks = mapOf(1L to mapOf("http://1" to "")),
        )
        val back = Backup.restore(Backup.build(data), AppData()).data
        assertEquals(data.playlists, back.playlists)
        for (id in listOf(1L, 2L)) {
            assertEquals(data.favoritesOf(id), back.favoritesOf(id))
            assertEquals(data.hiddenGroupsOf(id), back.hiddenGroupsOf(id))
            assertEquals(data.lockedGroupsOf(id).toSet(), back.lockedGroupsOf(id).toSet())
            assertEquals(data.hiddenChannelsOf(id), back.hiddenChannelsOf(id))
            assertEquals(data.listsOf(id), back.listsOf(id))
            assertEquals(data.watchlistOf(id), back.watchlistOf(id))
            assertEquals(data.guideLinksOf(id), back.guideLinksOf(id))
        }
        assertEquals("h", back.settings.pinHash)
        assertEquals("tr", back.settings.language)
        assertEquals(2, back.settings.idleHours)
        assertEquals(DesktopSettings.SORT_NAME, back.settings.groupSort)
    }

    @Test
    fun `a password protects the file, and a wrong one or none is told`() {
        val plain = Backup.build(AppData(playlists = listOf(SavedPlaylist(1, "A", SavedPlaylist.TYPE_M3U, url = "http://secret.m3u"))))
        val locked = BackupCrypto.encrypt(plain, "parola", iterations = 1_000)
        assertTrue(BackupCrypto.isEncrypted(locked))
        assertFalse(locked.contains("secret"))
        assertEquals(plain, BackupCrypto.decrypt(locked, "parola"))
        try {
            Backup.restore(locked, AppData())
            throw AssertionError("restored without a password")
        } catch (_: BackupPasswordNeeded) {
        }
        try {
            Backup.restore(locked, AppData(), "yanlış")
            throw AssertionError("restored with a wrong password")
        } catch (e: PlaylistException) {
            assertTrue(e.message!!.isNotEmpty())
        }
        assertEquals(1, Backup.restore(locked, AppData(), "parola").added)
    }

    @Test(expected = PlaylistException::class)
    fun `a file that is not a backup is refused`() {
        Backup.restore("""{"format": "something else"}""", AppData())
    }
}

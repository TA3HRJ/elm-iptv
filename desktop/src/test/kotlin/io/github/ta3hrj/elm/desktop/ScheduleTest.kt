package io.github.ta3hrj.elm.desktop

import io.github.ta3hrj.elm.core.Channel
import io.github.ta3hrj.elm.core.EpgProgramme
import io.github.ta3hrj.elm.desktop.data.AppData
import io.github.ta3hrj.elm.desktop.data.Catalog
import io.github.ta3hrj.elm.desktop.data.DesktopSettings
import io.github.ta3hrj.elm.desktop.data.Recording
import io.github.ta3hrj.elm.desktop.data.Reminder
import io.github.ta3hrj.elm.desktop.data.SavedPlaylist
import io.github.ta3hrj.elm.desktop.data.SchedulePlan
import io.github.ta3hrj.elm.desktop.data.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ScheduleTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val min = 60_000L

    @After
    fun stop() = server.shutdown()

    private fun rec(id: Long, start: Long, stop: Long, state: String = Recording.SCHEDULED, url: String = "http://c", file: String = "") =
        Recording(id, 1, url, "C", "P", start, stop, state = state, file = file)

    @Test
    fun `reminders show a minute before and are dropped when long past`() {
        val r = Reminder(1, "http://c", "C", "P", start = 10 * min, stop = 20 * min)
        assertTrue(SchedulePlan.dueReminders(listOf(r), 8 * min).isEmpty())
        assertEquals(listOf(r), SchedulePlan.dueReminders(listOf(r), 9 * min))
        assertTrue(SchedulePlan.dueReminders(listOf(r), 16 * min).isEmpty())
        assertTrue(SchedulePlan.freshReminders(listOf(r), 16 * min).isEmpty())
        assertEquals(listOf(r), SchedulePlan.freshReminders(listOf(r), 12 * min))
    }

    @Test
    fun `recordings start a minute early, and a restart sorts out what was cut or missed`() {
        val planned = rec(1, 10 * min, 20 * min)
        assertTrue(SchedulePlan.dueRecordings(listOf(planned), 8 * min).isEmpty())
        assertEquals(listOf(planned), SchedulePlan.dueRecordings(listOf(planned), 9 * min))
        val after = SchedulePlan.afterRestart(
            listOf(rec(1, 0, 10 * min), rec(2, 0, 30 * min, Recording.RECORDING, file = "a.ts"), rec(3, 0, 30 * min, Recording.RECORDING, file = "b.ts"), rec(4, 0, 60 * min)),
            now = 40 * min,
        ) { if (it == "a.ts") 1000L else 0L }
        assertEquals(listOf(Recording.FAILED, Recording.DONE, Recording.FAILED, Recording.SCHEDULED), after.map { it.state })
        assertEquals(1000L, after[1].bytes)
        assertTrue(SchedulePlan.overlaps(listOf(planned), "http://c", 15 * min, 25 * min))
        assertFalse(SchedulePlan.overlaps(listOf(planned), "http://c", 20 * min, 25 * min))
        assertFalse(SchedulePlan.overlaps(listOf(planned), "http://other", 15 * min, 25 * min))
        assertEquals(180 * min, SchedulePlan.cappedStop(0, 500 * min))
        val name = SchedulePlan.fileName(rec(1, 0, 1).copy(channelName = "Kanal: 1", title = "Haber/2?"), 0)
        assertTrue(name, name.startsWith("Kanal 1_Haber2_") && name.endsWith(".ts"))
    }

    private fun state(dir: File): AppState {
        val storage = Storage(tmp.newFolder("elm"))
        storage.save(
            AppData(
                playlists = listOf(SavedPlaylist(1, "A", SavedPlaylist.TYPE_M3U, url = "http://a.m3u")),
                settings = DesktopSettings(activePlaylistId = 1, recordingsDir = dir.path),
            ),
        )
        return AppState(storage, Catalog(OkHttpClient(), storage), CoroutineScope(Dispatchers.Unconfined))
    }

    @Test
    fun `reminders are set and removed per programme`() {
        val s = state(tmp.newFolder("rec"))
        val channel = Channel("C", "G", "http://c")
        val p = EpgProgramme("k", System.currentTimeMillis() + 60 * min, System.currentTimeMillis() + 90 * min, "Film", null)
        s.toggleReminder(channel, p)
        assertTrue(s.hasReminder(channel, p))
        assertEquals("Film", s.data.reminders.single().title)
        s.toggleReminder(channel, p)
        assertFalse(s.hasReminder(channel, p))
    }

    @Test
    fun `record now saves the stream to a file until stopped`() {
        // An endless MPEG-TS stream, a chunk at a time.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = Buffer().write(ByteArray(188 * 400) { 0x47 })
                return MockResponse().setBody(body).throttleBody(188L * 100, 100, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        }
        server.start()
        val dir = tmp.newFolder("rec")
        val s = state(dir)
        val channel = Channel("Kanal", "G", server.url("/live/1.ts").toString())
        s.recordNow(channel)
        val r = s.data.recordings.single()
        assertEquals(Recording.RECORDING, r.state)
        assertNotNull(s.recordingOf(channel, EpgProgramme("k", r.start, r.stop, "x", null)))
        val file = File(r.file)
        val deadline = System.currentTimeMillis() + 10_000
        while (file.length() < 188 * 200 && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertTrue("bytes were written", file.length() > 0)
        assertEquals(1, s.runningRecordings())
        s.stopRecording(s.data.recordings.single())
        while (s.data.recordings.single().state == Recording.RECORDING && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val done = s.data.recordings.single()
        assertEquals(Recording.DONE, done.state)
        assertEquals(file.length(), done.bytes)
        assertEquals(0, s.runningRecordings())
        assertTrue(file.parentFile == dir && file.name.endsWith(".ts"))
        s.deleteRecording(done, withFile = true)
        assertFalse(file.exists())
        assertNull(s.data.recordings.firstOrNull())
    }
}

package io.github.ta3hrj.elm.desktop.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()

    @After
    fun tearDown() = server.shutdown()

    private fun latest(version: String) = MockResponse().setBody(
        """{"version":"$version","apk":"ELM-IPTV-$version.apk","size":1,"sha256":"${"a".repeat(64)}","notes":""}""",
    )

    private fun updates(current: String) = Updates(http, server.url("/latest.json").toString(), current)

    @Test
    fun newerVersionIsReported() = runBlocking {
        server.enqueue(latest("1.0.2"))
        assertEquals(Updates.Check.Newer("1.0.2"), updates("1.0.1").check())
    }

    @Test
    fun sameOrOlderVersionIsUpToDate() = runBlocking {
        server.enqueue(latest("1.0.1"))
        server.enqueue(latest("1.0.0"))
        assertEquals(Updates.Check.UpToDate, updates("1.0.1").check())
        assertEquals(Updates.Check.UpToDate, updates("1.0.1").check())
    }

    @Test
    fun serverErrorIsUnreachable() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(Updates.Check.Unreachable, updates("1.0.1").check())
    }

    @Test
    fun buildsWithoutAddressOrVersionNeverAsk() = runBlocking {
        assertFalse(Updates(http, "", "1.0.1").enabled)
        assertFalse(updates("dev").enabled)
        assertEquals(Updates.Check.Unreachable, updates("dev").check())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun checksAtMostOnceADayAndOnlyWhenOn() {
        val now = 10L * 24 * 60 * 60 * 1000
        assertTrue(Updates.due(DesktopSettings(), now))
        assertFalse(Updates.due(DesktopSettings(updateCheckedAt = now - 60_000), now))
        assertTrue(Updates.due(DesktopSettings(updateCheckedAt = now - Updates.CHECK_EVERY_MS - 1), now))
        assertFalse(Updates.due(DesktopSettings(checkUpdates = false), now))
    }

    @Test
    fun laterHidesOnlyThatVersionForAFewDays() {
        val now = 10L * 24 * 60 * 60 * 1000
        val later = DesktopSettings(updatePostponedVersion = "1.0.2", updatePostponedAt = now - 60_000)
        assertFalse(Updates.show(later, "1.0.2", now))
        assertTrue(Updates.show(later, "1.0.3", now))
        assertTrue(Updates.show(later, "1.0.2", now + Updates.POSTPONE_MS))
    }
}

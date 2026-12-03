package io.github.ta3hrj.elm.player

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.ta3hrj.elm.core.Lang
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The live player's on-screen buttons on a phone do what the remote's keys do. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h360dp-land")
class TouchControlsTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = LiveTouchActions(
        back = { calls += "back" },
        previousChannel = { calls += "previous" },
        channelList = { calls += "list" },
        options = { calls += "options" },
        zap = { calls += "zap $it" },
        seek = { calls += "seek $it" },
        playPause = { calls += "playPause" },
    )

    @Before
    fun english() = Lang.apply(Lang.Choice.ENGLISH)

    @Test
    fun everyButtonCallsItsAction() {
        compose.setContent { LiveTouchControls("1  One", "20:00 – 21:00   News", paused = false, actions = actions) }
        for (label in listOf(
            "Back", "Previous channel", "Channel list", "Options", "Channel above", "Channel below",
            "Back 10 seconds", "Forward 10 seconds", "Pause",
        )) {
            compose.onNodeWithContentDescription(label).performClick()
        }
        compose.onNodeWithText("1  One").assertIsDisplayed()
        compose.onNodeWithText("News", substring = true).assertIsDisplayed()
        assertEquals(
            listOf("back", "previous", "list", "options", "zap -1", "zap 1", "seek -1", "seek 1", "playPause"),
            calls,
        )
    }

    @Test
    fun pausedShowsPlay() {
        compose.setContent { LiveTouchControls("1  One", "", paused = true, actions = actions) }
        compose.onNodeWithContentDescription("Play").assertIsDisplayed()
    }

    @Test
    fun filmsGetBackAndOptions() {
        compose.setContent { MediaTouchControls(back = { calls += "back" }, options = { calls += "options" }) }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Options").performClick()
        assertEquals(listOf("back", "options"), calls)
    }
}

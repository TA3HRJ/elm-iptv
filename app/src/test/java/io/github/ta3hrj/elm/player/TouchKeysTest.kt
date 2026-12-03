package io.github.ta3hrj.elm.player

import android.view.KeyEvent
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Swipes on a phone or tablet stand for the remote keys the player already understands. */
class TouchKeysTest {
    private fun key(dx: Float, dy: Float, vx: Float = dx * 10, vy: Float = dy * 10) =
        TouchKeys.swipeKey(dx, dy, vx, vy, minDistance = 100f, minVelocity = 500f)

    @Test
    fun `up and down change the channel, sideways moves in the buffer`() {
        assertEquals(KeyEvent.KEYCODE_DPAD_DOWN, key(10f, -300f)) // finger up: next channel
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, key(-20f, 300f))
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, key(300f, 40f))
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, key(-300f, -40f))
    }

    @Test
    fun `short or slow movements are not swipes`() {
        assertNull(key(0f, -60f))
        assertNull(key(0f, -300f, vy = -100f))
    }

    @Test
    fun `the left edge is brightness, the right edge volume, the middle stays a swipe`() {
        assertEquals(EdgeSlide.Side.BRIGHTNESS, EdgeSlide.zone(100f, 1000))
        assertEquals(EdgeSlide.Side.VOLUME, EdgeSlide.zone(900f, 1000))
        assertNull(EdgeSlide.zone(500f, 1000))
        assertEquals(0.5f + 350f / 700f, EdgeSlide.level(0.5f, up = 350f, height = 1000), 0.001f)
        assertEquals(0f, EdgeSlide.level(0.2f, up = -900f, height = 1000), 0f)
        assertEquals(1f, EdgeSlide.level(0.9f, up = 900f, height = 1000), 0f)
    }

    @Test
    fun `an edge slide starts only after a clear vertical movement and takes the rest of the touch`() {
        val levels = ArrayList<Float>()
        var ended = false
        val slide = EdgeSlide(slop = 20f, levelOf = { 0.5f }, onLevel = { _, l -> levels += l }, onEnd = { ended = true })
        assertFalse(slide.onTouch(MotionEvent.ACTION_DOWN, 950f, 500f, 1000, 1000))
        assertFalse("too short", slide.onTouch(MotionEvent.ACTION_MOVE, 950f, 490f, 1000, 1000))
        assertFalse("sideways", slide.onTouch(MotionEvent.ACTION_MOVE, 900f, 470f, 1000, 1000))
        assertTrue(slide.onTouch(MotionEvent.ACTION_MOVE, 950f, 400f, 1000, 1000))
        assertTrue(slide.onTouch(MotionEvent.ACTION_MOVE, 950f, 330f, 1000, 1000))
        assertEquals(listOf(0.5f, 0.6f), levels.map { Math.round(it * 10) / 10f })
        assertTrue(slide.onTouch(MotionEvent.ACTION_UP, 950f, 330f, 1000, 1000))
        assertTrue(ended)
        // In the middle nothing happens.
        assertFalse(slide.onTouch(MotionEvent.ACTION_DOWN, 500f, 500f, 1000, 1000))
        assertFalse(slide.onTouch(MotionEvent.ACTION_MOVE, 500f, 100f, 1000, 1000))
    }
}

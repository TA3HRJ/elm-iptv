package io.github.ta3hrj.elm.player

import android.app.Activity
import android.content.Context
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Touch for the players on phones and tablets. The players were built for the remote, so a gesture is turned
 * into the key it stands for and goes the same way a key press goes (sleep timer, "Are you still there?",
 * channel list): nothing is handled twice and the remote keeps working as before.
 *
 * - tap: shows or hides the on-screen buttons ([LiveTouchControls]), which do what the remote's keys do
 * - swipe up / down: next / previous channel (Down / Up on the remote)
 * - swipe right / left: forward / back in the live buffer (Right / Left)
 * - long press or double tap: the options (Menu)
 * - up / down along the left or right edge: brightness / volume ([EdgeSlide]), also in films
 */
internal object TouchKeys {
    /** The key a swipe stands for, or null for a movement too short or too slow to be a swipe. */
    fun swipeKey(dx: Float, dy: Float, velocityX: Float, velocityY: Float, minDistance: Float, minVelocity: Float): Int? {
        val vertical = abs(dy) > abs(dx)
        val distance = if (vertical) abs(dy) else abs(dx)
        val velocity = if (vertical) abs(velocityY) else abs(velocityX)
        if (distance < minDistance || velocity < minVelocity) return null
        return when {
            // The finger moves up: the list moves on to the next channel, as Down does on the remote.
            vertical && dy < 0 -> KeyEvent.KEYCODE_DPAD_DOWN
            vertical -> KeyEvent.KEYCODE_DPAD_UP
            dx > 0 -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> KeyEvent.KEYCODE_DPAD_LEFT
        }
    }

    /** Presses and releases [keyCode] through the activity, exactly as the remote would. */
    fun press(activity: Activity, keyCode: Int) {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    /**
     * A detector that presses keys on [activity]; a single tap calls [onTap]. With [swipesAndTaps] false (films,
     * which have the player's own controls) only the long press is taken, for the options.
     */
    fun detector(context: Context, activity: Activity, onTap: () -> Unit, swipesAndTaps: () -> Boolean): GestureDetector {
        val density = context.resources.displayMetrics.density
        return GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (!swipesAndTaps()) return false
                    onTap()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (!swipesAndTaps()) return false
                    press(activity, KeyEvent.KEYCODE_MENU)
                    return true
                }

                override fun onLongPress(e: MotionEvent) = press(activity, KeyEvent.KEYCODE_MENU)

                override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                    if (!swipesAndTaps() || e1 == null) return false
                    val key = swipeKey(e2.x - e1.x, e2.y - e1.y, velocityX, velocityY, 48 * density, 300 * density) ?: return false
                    press(activity, key)
                    return true
                }
            },
        )
    }
}

/**
 * Brightness (left edge) and volume (right edge): a finger moving up or down in the outer [EDGE] of the screen
 * changes the level; the whole height of the screen is a bit more than the full range. Elsewhere, and for
 * sideways movements, the touch stays a normal gesture.
 */
internal class EdgeSlide(
    private val slop: Float,
    /** The level when the slide starts, 0..1. */
    private val levelOf: (Side) -> Float,
    private val onLevel: (Side, Float) -> Unit,
    private val onEnd: () -> Unit,
) {
    enum class Side { BRIGHTNESS, VOLUME }

    private var side: Side? = null
    private var active = false
    private var startX = 0f
    private var startY = 0f
    private var startLevel = 0f

    /** True while (and when) the touch is an edge slide: the rest of the touch belongs to it. */
    fun onTouch(action: Int, x: Float, y: Float, width: Int, height: Int): Boolean {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                side = zone(x, width)
                active = false
                startX = x
                startY = y
            }
            MotionEvent.ACTION_MOVE -> {
                val s = side ?: return false
                if (!active) {
                    val dy = abs(y - startY)
                    if (dy < slop || dy < 2 * abs(x - startX)) return false
                    active = true
                    startY = y
                    startLevel = levelOf(s)
                }
                onLevel(s, level(startLevel, startY - y, height))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = active
                side = null
                active = false
                if (was) onEnd()
                return was
            }
        }
        return active
    }

    companion object {
        const val EDGE = 0.22f

        fun zone(x: Float, width: Int): Side? = when {
            width <= 0 -> null
            x < width * EDGE -> Side.BRIGHTNESS
            x > width * (1 - EDGE) -> Side.VOLUME
            else -> null
        }

        /** [up] pixels upwards from [start]: the full range takes 70 % of the screen height. */
        fun level(start: Float, up: Float, height: Int): Float =
            if (height <= 0) start else (start + up / (height * 0.7f)).coerceIn(0f, 1f)
    }
}

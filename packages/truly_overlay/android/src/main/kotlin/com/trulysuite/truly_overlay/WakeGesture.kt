package com.trulysuite.truly_overlay

import android.os.SystemClock
import android.view.MotionEvent
import kotlin.math.hypot

/**
 * The way back from a screen that covers the phone, shared by Truly Awake's
 * black screen (the user asked, 2026-11-17: "swipe from bottom or tap the
 * screen twice") and Truly Pocket Dial Protector's guard (the user,
 * 2026-11-17: "swiping does nothing and you must tap 4 times quickly").
 *
 * [taps] quick taps in a row (each within 400 ms of the last, and close to
 * it), or, when [swipeUp], a swipe up from the bottom edge. Every other
 * touch does nothing. Feed it the covering view's touches with [onTouch];
 * [onWake] hears the way back.
 */
class WakeGesture(
    private val density: Float,
    /** Taps needed; may change between uses (a user setting). */
    var taps: Int = 2,
    private val swipeUp: Boolean = true,
    private val onWake: () -> Unit,
) {
    private var count = 0
    private var lastTapAt = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var swipeFrom = -1f

    /** Where a swipe must start: this far from the bottom. */
    private val bottomEdge: Float get() = 96f * density

    /** How far up it must go. */
    private val swipeNeeded: Float get() = 140f * density

    /** Forgets a half-made gesture (the screen shown again). */
    fun reset() {
        count = 0
        lastTapAt = 0L
        swipeFrom = -1f
    }

    /** A touch on the covering view, [height] tall. Always true (taken). */
    fun onTouch(event: MotionEvent, height: Int): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeFrom = if (swipeUp && event.y >= height - bottomEdge) event.y else -1f
            }
            MotionEvent.ACTION_MOVE -> {
                if (swipeFrom >= 0f && swipeFrom - event.y >= swipeNeeded) {
                    swipeFrom = -1f
                    reset()
                    onWake()
                }
            }
            MotionEvent.ACTION_UP -> {
                val now = SystemClock.elapsedRealtime()
                // A tap: a short press. A long press or a drag starts the
                // count again.
                val tap = event.eventTime - event.downTime < 300L
                val near = hypot(event.x - lastTapX, event.y - lastTapY) <= 80f * density
                if (!tap) {
                    count = 0
                    lastTapAt = 0L
                } else {
                    count = if (count > 0 && now - lastTapAt <= 400L && near) count + 1 else 1
                    lastTapAt = now
                    lastTapX = event.x
                    lastTapY = event.y
                    if (count >= taps) {
                        reset()
                        onWake()
                    }
                }
                swipeFrom = -1f
            }
            else -> {}
        }
        return true
    }
}

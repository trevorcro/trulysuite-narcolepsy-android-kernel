package com.trulysuite.truly_overlay

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * Taps anywhere on the screen, counted, never seen (the user asked,
 * 2026-11-17, for Truly Awake's idle time: "Start out detecting taps, ten
 * taps in under 10 seconds means not idle"; moved here the same day to be
 * shared with Truly Pocket Dial Protector).
 *
 * A window of 1 pixel, see-through, drawn over other apps with
 * FLAG_WATCH_OUTSIDE_TOUCH: Android tells it each time the screen is
 * touched outside it. For another app's screen Android gives no place (x
 * and y are 0) and nothing else, so all this learns is that a touch
 * happened, and when. Nothing is kept but the times of the last few taps,
 * in memory.
 *
 * [onActive] hears each time the user counts as active: [taps] taps within
 * [windowMs]. Main thread only.
 */
class TapWatch(
    private val context: Context,
    /**
     * What counts as active: any rule met, each a number of touches within
     * a time (the user, 2026-11-18: "2 swipes in 4 seconds or 5 taps in five
     * seconds"). Android tells only that a touch began, never where or how
     * it moved, so a swipe and a tap count alike.
     */
    private val rules: List<Rule> = DEFAULT_RULES,
    private val onActive: () -> Unit,
) {
    /** [touches] within [withinMs]. */
    data class Rule(val touches: Int, val withinMs: Long)

    private val keepMs: Long = rules.maxOf { it.withinMs }
    private var view: View? = null
    private val times = ArrayDeque<Long>()

    /** Touches noticed since [start] (shows the watching works). */
    var seen = 0L
        private set

    val running: Boolean get() = view != null

    /** On; false when it could not be (no "Display over other apps"). */
    @SuppressLint("ClickableViewAccessibility")
    fun start(): Boolean {
        if (view != null) return true
        if (!OverlayWindows.allowed(context)) return false
        val params = OverlayWindows.pixel(
            "Truly taps",
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        )
        val v = OverlayWindows.pixelView(context).apply {
            setOnTouchListener { _, event ->
                // ACTION_OUTSIDE: a touch anywhere else; a touch on the pixel
                // itself counts too.
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE ||
                    event.actionMasked == MotionEvent.ACTION_DOWN
                ) {
                    tapped()
                }
                false
            }
        }
        return try {
            OverlayWindows.manager(context).addView(v, params)
            view = v
            Log.i(TAG, "tap watch on")
            true
        } catch (e: Exception) {
            Log.w(TAG, "tap watch: $e")
            false
        }
    }

    fun stop() {
        val v = view ?: return
        view = null
        times.clear()
        try {
            OverlayWindows.manager(context).removeView(v)
        } catch (e: Exception) {
            Log.w(TAG, "tap watch stop: $e")
        }
    }

    private fun tapped() {
        seen++
        val now = SystemClock.elapsedRealtime()
        times.addLast(now)
        while (times.isNotEmpty() && now - times.first() > keepMs) times.removeFirst()
        val met = rules.any { rule -> times.count { now - it <= rule.withinMs } >= rule.touches }
        if (met) {
            // Active: counted from scratch, so the next one needs as many.
            times.clear()
            onActive()
        }
    }

    companion object {
        private const val TAG = "TrulyOverlay"

        /**
         * What "active" is, in both apps (the user, 2026-11-17: "ten taps in
         * under 10 seconds means not idle"; changed 2026-11-18: "2 swipes in
         * 4 seconds or 5 taps in five seconds").
         */
        val DEFAULT_RULES = listOf(Rule(2, 4_000L), Rule(5, 5_000L))

        // Its words for the apps' screens: lib/truly_overlay.dart's
        // TrulyActiveTouches (keep the two in step).
    }
}

package com.trulysuite.truly_overlay

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager

/**
 * Whether something is full screen: a game or a video that hides both the
 * status bar and the navigation bar (the user asked, 2026-12-28, for Truly
 * Pocket Dial Protector: "can we detect if a game is being played in full
 * screen?", with no Usage access). Not which app, nor that it is a game.
 *
 * A window of 1 pixel over other apps ([OverlayWindows.pixel]) that no touch
 * lands on: Android tells every window on the screen whether the bars show.
 * A swipe that brings the bars back for a moment is not the end of it. An
 * app that hides only the status bar does not count.
 *
 * [onChange] hears each change. Main thread only.
 */
class FullScreenWatch(
    private val context: Context,
    private val onChange: (Boolean) -> Unit,
) {
    private var view: View? = null

    /** Full screen now; false while not watching. */
    var fullScreen = false
        private set

    /** On; false when it could not be (no "Display over other apps"). */
    fun start(): Boolean {
        if (view != null) return true
        if (!OverlayWindows.allowed(context)) return false
        val v = OverlayWindows.pixelView(context)
        if (Build.VERSION.SDK_INT >= 30) {
            v.setOnApplyWindowInsetsListener { _, insets ->
                changed(
                    !insets.isVisible(WindowInsets.Type.statusBars()) &&
                        !insets.isVisible(WindowInsets.Type.navigationBars())
                )
                insets
            }
        } else {
            @Suppress("DEPRECATION")
            v.setOnSystemUiVisibilityChangeListener { bars ->
                val hidden = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                changed(bars and hidden == hidden)
            }
        }
        return try {
            OverlayWindows.manager(context).addView(
                v,
                OverlayWindows.pixel(
                    "Truly full screen",
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                ),
            )
            view = v
            Log.i(TAG, "full screen watch on")
            true
        } catch (e: Exception) {
            Log.w(TAG, "full screen watch: $e")
            false
        }
    }

    fun stop() {
        val v = view ?: return
        view = null
        fullScreen = false
        try {
            OverlayWindows.manager(context).removeView(v)
        } catch (e: Exception) {
            Log.w(TAG, "full screen watch stop: $e")
        }
    }

    private fun changed(now: Boolean) {
        if (now == fullScreen) return
        fullScreen = now
        Log.i(TAG, "full screen: $now")
        onChange(now)
    }

    private companion object {
        const val TAG = "TrulyOverlay"
    }
}

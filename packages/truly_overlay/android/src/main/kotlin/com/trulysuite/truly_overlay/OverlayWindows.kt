package com.trulysuite.truly_overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.WindowManager

/**
 * The windows the Truly apps draw over other apps (2026-11-17, shared by
 * Truly Awake's check and Truly Pocket Dial Protector's guard): the window
 * type for this Android, and a whole-screen window's settings.
 */
object OverlayWindows {
    /** TYPE_APPLICATION_OVERLAY, or TYPE_PHONE before Android 8. */
    val type: Int
        get() = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    /** Whether "Display over other apps" is on for this app. */
    fun allowed(context: Context): Boolean = Settings.canDrawOverlays(context)

    /**
     * A call ringing or going on (AudioManager's mode: no permission), when
     * a covering screen should step aside so it can be answered.
     */
    fun callGoingOn(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            ?: return false
        val mode = am.mode
        return mode == android.media.AudioManager.MODE_RINGTONE ||
            mode == android.media.AudioManager.MODE_IN_CALL ||
            mode == android.media.AudioManager.MODE_IN_COMMUNICATION
    }

    // No hiding the status bar from here: Android ignores a window over
    // other apps that asks (tried 2026-11-17); Truly Pocket Dial Protector
    // uses a full-screen page for that instead (PocketGuardActivity).

    fun manager(context: Context): WindowManager =
        context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    /**
     * A window over the whole screen that takes every touch. [keepOn]: the
     * screen kept on while it shows; [title] names it for Android's tools.
     */
    fun fullScreen(title: String, keepOn: Boolean): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            (if (keepOn) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0) or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { this.title = title }
}

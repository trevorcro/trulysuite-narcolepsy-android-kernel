package com.trulysuite.truly_narcolepsy

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.media.AudioManager
import com.trulysuite.truly_overlay.OverlayWindows
import com.trulysuite.truly_overlay.WakeGesture
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The check (the user asked, 2026-11-16: "a modal window pops up with a
 * slowly moving dot that they must click; if they fail to click it five
 * times in 30 seconds then their phone gets locked"): a full-screen window
 * drawn over every app (TYPE_APPLICATION_OVERLAY, "Display over other
 * apps"), so it needs no activity started from the background.
 *
 * A big dot drifts round the screen at the speed the user set
 * ([NarcolepsySettings.speed]), bouncing off its edges; each tap on it
 * counts. [NarcolepsySettings.taps] taps (5 to begin with) within [NarcolepsySettings.checkSeconds]
 * seconds: passed, the window goes. Time up first: **the black screen**
 * (the user asked, 2026-11-17: "Remove locking the phone, use black screen";
 * it was a device-admin lock until then): the window turns black at the
 * lowest brightness and swallows every touch, so someone asleep pressing
 * their phone does nothing; the screen is no longer kept on, so the phone's
 * own timeout turns it off, and it is still black when the phone comes on
 * again. To bring it back (the user: "swipe from bottom or tap the screen
 * twice, then they have to complete tapping the circle the specified number
 * of times"): a swipe up from the bottom, or two taps, shows the dot again;
 * passed, the phone is as it was; missed, black again. While a call rings
 * or goes on (AudioManager's mode, no permission) the black is lifted, so a
 * call can be answered. The screen going off while the first dot is up ends
 * the check (they turned the phone off themselves).
 *
 * Above the dot, one checkbox, "Open Truly Awake settings when I pass",
 * unticked each time (the user, 2026-11-17: "Change this to a check box to
 * open settings when challenge is complete"; it replaced the loud-alarm
 * box and the time slider of 2026-11-16, which are set in the app).
 *
 * One at a time; main thread only.
 */
object NarcolepsyCheck {
    // 2 minutes to tap (the user asked, 2026-11-16: "extend the check from
    // 30 seconds to 2 minutes"); the user's own length since 2026-11-17
    // (NarcolepsySettings.checkSeconds), read as each check shows.
    private var seconds = NarcolepsySettings.DEFAULT_CHECK_SECONDS

    // Outcomes, as the plugin and the Dart side say them.
    const val PASSED = "passed"
    const val BLACK_SCREEN = "blackScreen"
    const val MISSED_TEST = "missedTest"
    const val SCREEN_OFF = "screenOff"
    const val STOPPED = "stopped"
    const val NO_OVERLAY = "noOverlay"

    private val main = Handler(Looper.getMainLooper())
    private var view: CheckView? = null
    private var window: WindowManager? = null
    private var params: WindowManager.LayoutParams? = null
    private var onDone: ((String) -> Unit)? = null
    private var test = false
    private var blackOnMiss = true
    private var appContext: Context? = null
    private var taps = NarcolepsySettings.DEFAULT_TAPS

    private val timeUp = Runnable { missed() }

    /** The black screen is up (or the dot to wake from it). */
    private var black = false

    /** A call ringing or going on lifted the black screen. */
    private var callLifted = false

    /** Each second while black: is a call ringing or going on? */
    private val callWatch = object : Runnable {
        override fun run() {
            val context = appContext ?: return
            if (!black) return
            // truly_overlay's, shared with Truly Pocket Dial Protector.
            val call = OverlayWindows.callGoingOn(context)
            if (call != callLifted) {
                callLifted = call
                view?.visibility = if (call) View.GONE else View.VISIBLE
                params?.let { p ->
                    p.flags = if (call) {
                        p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    } else {
                        p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() and
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                    }
                    if (call) p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    else if (view?.isBlack == true) p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
                    relayout()
                }
                // The call over and the dot was up: black again.
                if (!call && view?.isBlack == false) goBlack()
            }
            main.postDelayed(this, 1000L)
        }
    }

    /** The check's rising ding ([NarcolepsyDing]); stopped as it ends. */
    private var ding: NarcolepsyDing? = null

    private fun quiet() {
        ding?.stop()
        ding = null
    }

    val showing: Boolean get() = view != null

    /**
     * Puts the dot up. [test]: Try the check now, which says so and which
     * Back stops; [blackOnMiss]: time up turns the screen black (always for
     * a real check; a test as the user chose). [done] hears the outcome once
     * (for a black screen, as it goes black). False when it could not show
     * (one already up, or "Display over other apps" off).
     */
    fun show(context: Context, test: Boolean, blackOnMiss: Boolean, done: (String) -> Unit): Boolean {
        if (view != null) return false
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        val wm = OverlayWindows.manager(app)
        // The screen kept on while the check is up, so it is not cut short
        // by the phone's own screen timeout (truly_overlay's window).
        val params = OverlayWindows.fullScreen("Truly Awake check", keepOn = true)
        // The challenge chosen (2026-11-17): the moving dot's taps, or the
        // shapes' drags.
        val shapes = NarcolepsySettings.style(app) == NarcolepsySettings.STYLE_SHAPES
        val needed = if (shapes) NarcolepsySettings.drags(app) else NarcolepsySettings.taps(app)
        // No loud alarm and no black screen: nothing happens on a miss, so
        // the challenge has no time limit and stays until it is passed (the
        // user, 2026-11-18: "the challenge never ends until the user
        // succeeds"); 0 seconds means that.
        val endless = !blackOnMiss && !NarcolepsySettings.alarmOnFail(app)
        seconds = if (endless) 0 else NarcolepsySettings.checkSeconds(app)
        val v = CheckView(
            app,
            test = test,
            shapes = shapes,
            seconds = seconds,
            taps = needed,
            speedDp = NarcolepsySettings.speed(app).toFloat(),
            onHit = ::hit,
            onBack = ::backPressed,
            onWake = ::wake,
        )
        try {
            wm.addView(v, params)
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "show check: $e")
            return false
        }
        view = v
        window = wm
        this.params = params
        appContext = app
        onDone = done
        taps = needed
        this.test = test
        this.blackOnMiss = blackOnMiss
        black = false
        callLifted = false
        v.requestFocus()
        if (seconds > 0) main.postDelayed(timeUp, seconds * 1000L)
        // Vibrating and dinging from the times the user set (2026-11-17).
        ding = NarcolepsyDing(app).also { it.start() }
        return true
    }

    /** The screen went off while the dot (or the black screen) was up. */
    fun screenWentOff() {
        val v = view ?: return
        // Off during "Success": it was passed all the same.
        if (v.passed) {
            if (black) woke() else finish(PASSED)
            return
        }
        // Black stays black while the screen is off; the dot to wake from
        // it goes back to black.
        if (black) {
            if (!v.isBlack) goBlack()
            return
        }
        finish(SCREEN_OFF)
    }

    private fun hit(count: Int) {
        if (count < taps) return
        // Passed: the app opened after it closes if the box was ticked.
        openAfter = view?.openSettings == true
        // "Success, closing in 1 second" for a second, then closed (the
        // user asked, 2026-11-16). The time-up is off at once, so the
        // second shown is never taken for a miss.
        main.removeCallbacks(timeUp)
        quiet()
        view?.succeeded()
        main.postDelayed(closeAfterSuccess, 1000L)
    }

    private val closeAfterSuccess = Runnable {
        if (view == null) return@Runnable
        val context = appContext
        if (black) woke() else finish(PASSED)
        if (openAfter && context != null) openApp(context)
        openAfter = false
    }

    /** "Open Truly Awake settings when I pass" was ticked on this check. */
    private var openAfter = false

    /**
     * The app opened at its settings (allowed from the background: it may
     * draw over other apps).
     */
    private fun openApp(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            context.startActivity(launch)
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "open app: $e")
        }
    }

    private fun backPressed() {
        // Back stops a test, black screen and all; a real check cannot be
        // backed out of.
        if (!test) return
        if (black) close() else finish(STOPPED)
    }

    private fun missed() {
        // Missed the dot shown to wake from the black screen: black again,
        // no alarm (it sounded, if chosen, the first time).
        if (black) {
            goBlack()
            return
        }
        val context = appContext ?: return
        // The loud alarm when chosen (2026-11-16; off by default): a test
        // sounds it too, so it can be heard before it is needed. The saved
        // setting: a box ticked on this check is not saved, as it was missed.
        if (NarcolepsySettings.alarmOnFail(context)) NarcolepsyAlarm.start(context)
        if (!blackOnMiss) {
            finish(MISSED_TEST)
            return
        }
        goBlack()
        report(if (test) MISSED_TEST else BLACK_SCREEN)
    }

    /**
     * The black screen: the dot gone, every touch swallowed but the two
     * ways to wake, the lowest brightness, and the screen no longer kept
     * on, so the phone's own timeout turns it off.
     */
    private fun goBlack() {
        main.removeCallbacks(timeUp)
        quiet()
        val v = view ?: return
        val first = !black
        black = true
        v.blackOut()
        params?.let { p ->
            p.flags = p.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
            if (!callLifted) p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
            relayout()
        }
        if (first) main.post(callWatch)
    }

    /** Swiped up or tapped twice on the black screen: the dot again. */
    private fun wake() {
        val v = view ?: return
        if (!black || !v.isBlack) return
        params?.let { p ->
            p.flags = p.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            relayout()
        }
        v.newRound()
        main.removeCallbacks(timeUp)
        if (seconds > 0) main.postDelayed(timeUp, seconds * 1000L)
    }

    /** The dot passed after the black screen: back as it was. */
    private fun woke() {
        close()
        onDone = null
        appContext = null
        NarcolepsyAlarm.stop()
        // Awake: the unlocked clock from now.
        if (!test) NarcolepsyService.instance?.restartClock()
    }

    private fun relayout() {
        val v = view ?: return
        val p = params ?: return
        try {
            window?.updateViewLayout(v, p)
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "relayout check: $e")
        }
    }

    private fun finish(outcome: String) {
        close()
        report(outcome)
    }

    private fun close() {
        main.removeCallbacks(timeUp)
        main.removeCallbacks(closeAfterSuccess)
        main.removeCallbacks(callWatch)
        quiet()
        black = false
        callLifted = false
        val v = view ?: return
        v.stop()
        try {
            window?.removeView(v)
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "close check: $e")
        }
        view = null
        window = null
        params = null
        appContext = null
    }

    private fun report(outcome: String) {
        // appContext stays while the black screen does (its call watch).
        val done = onDone
        onDone = null
        if (view == null) appContext = null
        done?.invoke(outcome)
    }

    /**
     * The check drawn by hand, a dark, almost solid cover; from the top:
     * the words (what to do, taps so far, seconds left, the test's note);
     * the alarm checkbox row; the time slider row; "Your changes apply
     * when you pass the check." while something is changed; then the dot's
     * area, the rest of the screen, where it moves.
     */
    @SuppressLint("ViewConstructor")
    private class CheckView(
        context: Context,
        private val test: Boolean,
        private val shapes: Boolean,
        private val seconds: Int,
        private val taps: Int,
        speedDp: Float,
        private val onHit: (Int) -> Unit,
        private val onBack: () -> Unit,
        private val onWake: () -> Unit,
    ) : View(context) {
        private val dp = context.resources.displayMetrics.density

        private fun sp(v: Float) = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, v, context.resources.displayMetrics
        )

        // A big target: 88 dp across, and a touch counts a little outside.
        private val radius = 44f * dp
        private val slop = 16f * dp

        // As set on the page: 80 dp a second (Medium) to begin with.
        private val speed = speedDp * dp

        private var started = SystemClock.elapsedRealtime()
        private var count = 0

        /** Black: nothing drawn but the faint way back. */
        private var blackNow = false
        val isBlack: Boolean get() = blackNow

        /** Shown after a black screen: "Wake up" words above the dot. */
        private var waking = false

        fun blackOut() {
            blackNow = true
            success = false
            count = 0
            x = -1f
            shapeRound = 0
            shapeHomeX = -1f
            draggingShape = false
            wake.reset()
            invalidate()
        }

        /** The dot again, from the start, to wake from the black screen. */
        fun newRound() {
            blackNow = false
            waking = true
            success = false
            count = 0
            x = -1f
            shapeRound = 0
            shapeHomeX = -1f
            draggingShape = false
            started = SystemClock.elapsedRealtime()
            running = true
            invalidate()
        }

        // The two ways to wake from black (the user asked, 2026-11-17):
        // two taps close together, or a swipe up from the bottom; shared
        // with Truly Pocket Dial Protector (truly_overlay's WakeGesture).
        private val wake = WakeGesture(dp) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onWake()
        }

        private val blackPaint = Paint().apply { color = 0xFF000000.toInt() }
        // Barely there at the lowest brightness: enough to find the way back
        // when awake, nothing to catch a sleeping eye.
        private val blackHint = text(16f, 0xFF2E2E2E.toInt())


        // ------------------------------------------------- the shapes
        //
        // The shapes challenge (the user asked, 2026-11-17: "the circle does
        // not move ... the solid circle can be a square a triangle or a
        // circle, and there are outlines of a square a triangle and a circle
        // on the top of the screen, and you drag it into the correct shape,
        // then ... the outlines are on the bottom"): one solid shape, still,
        // near one end of the play area; the three outlines in a random
        // order across the other end; dragged into its own outline it
        // counts, and the next round swaps the ends. Dropped anywhere else
        // it goes back where it was.

        private var shapeRound = 0
        private var shapeKind = 0 // 0 circle, 1 square, 2 triangle
        private var outlineOrder = intArrayOf(0, 1, 2)
        private var shapeHomeX = -1f
        private var shapeHomeY = -1f
        private var shapeX = -1f
        private var shapeY = -1f
        private var draggingShape = false
        private var grabDX = 0f
        private var grabDY = 0f

        private val shapeR: Float get() = 44f * dp
        private val outlineR: Float get() = 52f * dp

        /** The play area's two ends: the outlines' row and the shape's. */
        private val nearTopY: Float get() = dotTop + 72f * dp
        private val nearBottomY: Float get() = dotBottom - 72f * dp

        /** Even rounds: the shape near the bottom, the outlines on top. */
        private val outlinesOnTop: Boolean get() = shapeRound % 2 == 0
        private val outlineY: Float get() = if (outlinesOnTop) nearTopY else nearBottomY

        private fun outlineX(column: Int): Float = width * (column + 0.5f) / 3f

        private val shapeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF02C39A.toInt() }
        private val shapeEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4f * dp
            strokeJoin = Paint.Join.ROUND
        }
        private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4f * dp
            strokeJoin = Paint.Join.ROUND
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f * dp, 8f * dp), 0f)
        }
        private val outlineLit = Paint(outlinePaint).apply { color = 0xFF02C39A.toInt() }

        /** A new round: a shape at random, the outlines in a random order. */
        private fun layoutShapes() {
            if (width == 0 || height == 0) return
            val previous = shapeKind
            shapeKind = (0..2).random()
            // Not the same shape twice running, so each drag is a fresh look.
            if (shapeHomeX >= 0f && shapeKind == previous) shapeKind = (shapeKind + 1 + (0..1).random()) % 3
            outlineOrder = intArrayOf(0, 1, 2).also { it.shuffle() }
            val margin = shapeR + 20f * dp
            shapeHomeX = margin + Math.random().toFloat() * max(0f, width - 2 * margin)
            shapeHomeY = if (outlinesOnTop) nearBottomY else nearTopY
            shapeX = shapeHomeX
            shapeY = shapeHomeY
        }

        /** [kind] drawn round (cx, cy), [r] its size. */
        private fun drawShape(canvas: Canvas, kind: Int, cx: Float, cy: Float, r: Float, paint: Paint) {
            when (kind) {
                0 -> canvas.drawCircle(cx, cy, r, paint)
                1 -> {
                    val h = r * 0.9f
                    canvas.drawRect(cx - h, cy - h, cx + h, cy + h, paint)
                }
                else -> {
                    // Pointing up, its middle on (cx, cy).
                    val h = r * 1.15f
                    val path = Path().apply {
                        moveTo(cx, cy - h)
                        lineTo(cx + h * 0.94f, cy + h * 0.62f)
                        lineTo(cx - h * 0.94f, cy + h * 0.62f)
                        close()
                    }
                    canvas.drawPath(path, paint)
                }
            }
        }

        private fun drawShapes(canvas: Canvas, now: Long) {
            if (shapeHomeX < 0f) layoutShapes()
            if (shapeHomeX < 0f) return
            val oy = outlineY
            for (column in 0..2) {
                val kind = outlineOrder[column]
                // Its outline lit while the shape is held over it.
                val over = draggingShape && kind == shapeKind &&
                    hypot(shapeX - outlineX(column), shapeY - oy) <= outlineR
                drawShape(canvas, kind, outlineX(column), oy, outlineR, if (over) outlineLit else outlinePaint)
            }
            val fill = if (now < flashUntil) dotHit else shapeFill
            drawShape(canvas, shapeKind, shapeX, shapeY, shapeR, fill)
            drawShape(canvas, shapeKind, shapeX, shapeY, shapeR, shapeEdge)
        }

        /** The finger on the shape: picked up. */
        private fun grabShape(event: MotionEvent): Boolean {
            if (shapeHomeX < 0f || count >= taps) return false
            if (hypot(event.x - shapeX, event.y - shapeY) > shapeR + slop) return false
            draggingShape = true
            grabDX = shapeX - event.x
            grabDY = shapeY - event.y
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            invalidate()
            return true
        }

        /** Let go: in its own outline it counts; anywhere else it goes back. */
        private fun dropShape() {
            draggingShape = false
            val oy = outlineY
            var into = -1
            for (column in 0..2) {
                if (hypot(shapeX - outlineX(column), shapeY - oy) <= outlineR) into = outlineOrder[column]
            }
            val now = SystemClock.elapsedRealtime()
            if (into == shapeKind) {
                count++
                flashUntil = now + 180
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                shapeRound++
                layoutShapes()
                invalidate()
                onHit(count)
                return
            }
            // A wrong outline, or short of one: back home, and a word.
            if (into >= 0 || hypot(shapeX - shapeHomeX, shapeY - shapeHomeY) > slop) missUntil = now + 1500
            shapeX = shapeHomeX
            shapeY = shapeHomeY
            invalidate()
        }

        private var flashUntil = 0L
        private var missUntil = 0L

        private var x = -1f
        private var y = -1f
        private var vx = 0f
        private var vy = 0f
        private var lastFrame = 0L
        private var running = true

        private val cover = Paint().apply { color = 0xF2101A20.toInt() }
        private val title = text(24f, 0xFFFFFFFF.toInt(), bold = true)
        private val line = text(16f, 0xFFE6F4EF.toInt())
        private val big = text(19f, 0xFFFFFFFF.toInt(), bold = true)
        private val small = text(14f, 0xFFB8D8CF.toInt())
        private val testLine = text(14f, 0xFFFFD54F.toInt(), bold = true)
        private val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF02C39A.toInt() }
        private val dotHit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        private val dotRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4f * dp
        }

        private fun text(size: Float, colour: Int, bold: Boolean = false) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colour
                textSize = sp(size)
                textAlign = Paint.Align.CENTER
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }

        init {
            isFocusable = true
            isFocusableInTouchMode = true
            contentDescription = if (shapes) {
                "Truly Awake check. Drag the shape into the outline of the same shape, $taps time${if (taps == 1) "" else "s"}."
            } else {
                "Truly Awake check. Tap the moving dot $taps time${if (taps == 1) "" else "s"}."
            }
            // A direction at random, never too flat.
            val angle = Math.toRadians((30 + (Math.random() * 30)).toDouble() + 90 * (Math.random() * 4).toInt())
            vx = (cos(angle) * speed).toFloat()
            vy = (sin(angle) * speed).toFloat()
        }

        fun stop() {
            running = false
        }

        // ------------------------------------------------------- the layout

        /** The rows' middles, and the top and bottom of the dot's area. */
        // Compact (the user asked, 2026-11-17: "A lot of wasted screen real
        // estate, improve this"): the words, the checkbox and the slider in
        // the top 236 dp (it was 364), the rest for the dot or the shapes.
        // The one checkbox since 2026-11-17 (the loud-alarm box and the time
        // slider gone, the user: "Change this to a check box to open settings
        // when challenge is complete"), so the dot has the rest from 166 dp.
        private val boxRowY: Float get() = 136f * dp
        private val boxRowHalf: Float get() = 18f * dp
        private val dotTop: Float get() = 166f * dp
        private val dotBottom: Float get() = height - 48f * dp

        // ------------------------------------- open the settings when passed

        /**
         * "Open Truly Awake settings when I pass": unticked every time the
         * check comes up; ticked, the app opens once the check is passed.
         */
        var openSettings = false
            private set

        private val boxSize: Float get() = 22f * dp

        private val boxLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f * dp
        }
        private val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF02C39A.toInt() }
        private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0B2A24.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4f * dp
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val boxLabel = text(15f, 0xFFFFFFFF.toInt()).apply {
            textAlign = Paint.Align.LEFT
        }
        private val boxWords = "Open Truly Awake settings when I pass"

        private fun drawBox(canvas: Canvas) {
            val labelWidth = boxLabel.measureText(boxWords)
            val gap = 12f * dp
            val rowWidth = boxSize + gap + labelWidth
            val left = (width - rowWidth) / 2f
            val boxTop = boxRowY - boxSize / 2f
            val right = left + boxSize
            val boxBottom = boxTop + boxSize
            if (openSettings) {
                canvas.drawRoundRect(left, boxTop, right, boxBottom, 5f * dp, 5f * dp, boxFill)
                val path = Path().apply {
                    moveTo(left + boxSize * 0.22f, boxTop + boxSize * 0.52f)
                    lineTo(left + boxSize * 0.42f, boxTop + boxSize * 0.72f)
                    lineTo(left + boxSize * 0.78f, boxTop + boxSize * 0.30f)
                }
                canvas.drawPath(path, tick)
            }
            canvas.drawRoundRect(left, boxTop, right, boxBottom, 5f * dp, 5f * dp, boxLine)
            val baseline = boxRowY - (boxLabel.descent() + boxLabel.ascent()) / 2f
            canvas.drawText(boxWords, right + gap, baseline, boxLabel)
        }

        // ------------------------------------------------------- the frame

        /** Passed: "Success, closing in 1 second" until the window goes. */
        private var success = false
        val passed: Boolean get() = success

        fun succeeded() {
            success = true
            invalidate()
        }

        private val successTitle = text(30f, 0xFF02C39A.toInt(), bold = true)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (blackNow) {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), blackPaint)
                val cx = width / 2f
                val base = height - 40f * dp
                // The user, 2026-11-18: "Tap screen twice to activate the
                // sleep challenge" (a swipe up still works too).
                val hint = "Tap the screen twice to activate the sleep challenge"
                val room = width - 32f * dp
                val wide = blackHint.measureText(hint)
                val paint = if (wide <= room) blackHint else Paint(blackHint).apply {
                    textSize = blackHint.textSize * room / wide
                }
                canvas.drawText(hint, cx, base, paint)
                if (test) canvas.drawText("A test: Back ends it", cx, base - 26f * dp, blackHint)
                // Nothing moves: no frames while black.
                return
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), cover)
            if (success) {
                val mid = height / 2f
                canvas.drawText("Success", width / 2f, mid - 8f * dp, successTitle)
                canvas.drawText("Closing in 1 second", width / 2f, mid + 32f * dp, line)
                return
            }
            val now = SystemClock.elapsedRealtime()
            if (!shapes) move(now)

            val cx = width / 2f
            var at = 42f * dp
            canvas.drawText(if (waking) "Wake up the screen" else "Are you awake?", cx, at, title)
            at += 24f * dp
            canvas.drawText(
                if (shapes) "Drag each shape into its outline"
                else "Tap the moving dot $taps time${if (taps == 1) "" else "s"}",
                cx, at, line
            )
            at += 27f * dp
            val left = max(0, seconds - ((now - started) / 1000L).toInt())
            canvas.drawText(
                // Minutes and seconds now that it is 2 minutes: "1:45 left";
                // no time at all when there is no limit (2026-11-18).
                if (seconds <= 0) "$count of $taps"
                else "$count of $taps  ·  ${left / 60}:${(left % 60).toString().padStart(2, '0')} left",
                cx, at, big
            )
            at += 21f * dp
            // One line under the count: a word after a miss, else the test's.
            if (now < missUntil) {
                canvas.drawText(
                    if (shapes) "Into the outline of the same shape" else "Tap the dot itself",
                    cx, at, small,
                )
            } else if (test) {
                canvas.drawText("A test  ·  Back stops it", cx, at, testLine)
            }
            drawBox(canvas)

            if (shapes) {
                drawShapes(canvas, now)
            } else if (x >= 0f) {
                val fill = if (now < flashUntil) dotHit else dotFill
                canvas.drawCircle(x, y, radius, fill)
                canvas.drawCircle(x, y, radius, dotRing)
            }
            if (running) postInvalidateOnAnimation()
        }

        /** The dot on by the time since the last frame, bouncing. */
        private fun move(now: Long) {
            if (width == 0 || height == 0) return
            val minX = radius
            val maxX = max(minX, width - radius)
            val minY = dotTop + radius
            val maxY = max(minY, dotBottom - radius)
            if (x < 0f) {
                x = (minX + maxX) / 2f
                y = (minY + maxY) / 2f
                lastFrame = now
                return
            }
            val dt = min(0.05f, (now - lastFrame) / 1000f)
            lastFrame = now
            x += vx * dt
            y += vy * dt
            if (x < minX) { x = minX; vx = -vx }
            if (x > maxX) { x = maxX; vx = -vx }
            if (y < minY) { y = minY; vy = -vy }
            if (y > maxY) { y = maxY; vy = -vy }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            // Black: every touch swallowed but the two ways to wake.
            if (blackNow) return wake.onTouch(event, height)
            // Passed: nothing more to tap while "Success" shows.
            if (success) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {}
                MotionEvent.ACTION_MOVE -> {
                    if (draggingShape) {
                        shapeX = event.x + grabDX
                        shapeY = event.y + grabDY
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (draggingShape) dropShape()
                    return true
                }
                else -> return true
            }
            // The checkbox's row: switched (never a miss).
            if (abs(event.y - boxRowY) <= boxRowHalf) {
                openSettings = !openSettings
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                invalidate()
                return true
            }
            // The shapes: only the solid shape can be picked up.
            if (shapes) {
                grabShape(event)
                return true
            }
            if (x < 0f || count >= taps) return true
            val now = SystemClock.elapsedRealtime()
            if (hypot(event.x - x, event.y - y) <= radius + slop) {
                count++
                flashUntil = now + 180
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                // A small turn after each hit, so it does not get too easy
                // to follow.
                val turn = (Math.random() - 0.5) * 1.2
                val c = cos(turn).toFloat()
                val s = sin(turn).toFloat()
                val nx = vx * c - vy * s
                vy = vx * s + vy * c
                vx = nx
                invalidate()
                onHit(count)
            } else {
                missUntil = now + 1200
            }
            return true
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) onBack()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }
}

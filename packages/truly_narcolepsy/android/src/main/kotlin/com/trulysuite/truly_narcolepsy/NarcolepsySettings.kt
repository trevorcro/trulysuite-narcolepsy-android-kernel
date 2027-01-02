package com.trulysuite.truly_narcolepsy

import android.content.Context
import android.content.SharedPreferences

/**
 * What the user set in Truly Awake (the user asked, 2026-11-16), kept
 * in the package's own preferences so the service reads it with no Dart
 * running (after a restart, say): whether the watch is on, the minutes
 * unlocked before a check (a decimal, 0.5 to 60; default 5), the taps needed and the dot's speed,
 * the loud alarm, and how the last check went. (The device-admin lock was
 * removed on 2026-11-17: a missed check turns the screen black instead.)
 */
object NarcolepsySettings {
    private const val PREFS = "truly_narcolepsy"
    private const val WATCHING = "watching"
    private const val MINUTES = "minutes"
    private const val LAST_AT = "last_check_at"
    private const val LAST_OUTCOME = "last_check_outcome"

    /**
     * The time before a check, in minutes, a decimal (the user, 2026-11-16:
     * 30 seconds is 0.5): 5 to begin with (it was 15), 0.5 to 60. Kept as
     * a Float under "minutes"; a whole number saved there before is read
     * as it is.
     */
    const val DEFAULT_MINUTES = 5f
    const val MIN_MINUTES = 0.5f
    const val MAX_MINUTES = 60f

    /**
     * The steps of the "Time before a check" sliders, page and check screen
     * (the user asked, 2026-11-16): 30 seconds, every minute from 1 to 30,
     * then every 5 to 60. The same list as Dart's TrulyNarcolepsy.minuteSteps.
     */
    val MINUTE_STEPS: FloatArray = (
        listOf(0.5f) + (1..30).map { it.toFloat() } + (35..60 step 5).map { it.toFloat() }
        ).toFloatArray()

    /** The step nearest [minutes] (a typed value, or one saved before). */
    fun minuteStep(minutes: Float): Int {
        var best = 0
        for (i in MINUTE_STEPS.indices) {
            if (kotlin.math.abs(MINUTE_STEPS[i] - minutes) <
                kotlin.math.abs(MINUTE_STEPS[best] - minutes)
            ) best = i
        }
        return best
    }

    /** "30 seconds", "1 minute", "12 minutes 30 seconds", "1 hour". */
    fun minuteWords(minutes: Float): String {
        fun plural(n: Int, one: String) = "$n $one${if (n == 1) "" else "s"}"
        val total = kotlin.math.round(minutes * 60f).toInt()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts.add(plural(h, "hour"))
        if (m > 0) parts.add(plural(m, "minute"))
        if (s > 0 || parts.isEmpty()) parts.add(plural(s, "second"))
        return parts.joinToString(" ")
    }

    /** The settings' store, for NarcolepsyProfiles. */
    internal fun store(context: Context): SharedPreferences = prefs(context)

    /** Kept out of a profile: the watch's running state and the last check. */
    internal val NOT_IN_PROFILE: Set<String> get() = setOf(WATCHING, LAST_AT, LAST_OUTCOME)

    /**
     * The Relaxing profile (named Driving until 2026-12-13, the user asked
     * to rename it), made the first time (the user asked, 2026-11-18:
     * "By default creating a Driving profile. Use these settings for the
     * driving profile", from their screen): no timed challenge, an idle
     * challenge after 30 seconds, no loud alarm, the black screen, the
     * moving dot, 3 taps at Medium, 5 seconds to pass, not bound, no
     * vibrating or dinging.
     */
    // Changed the same night (the user, 2026-11-18: "Use these settings for
    // driving", from their screen): idle after 2 minutes, 1 minute 30
    // seconds to pass, bound, vibrating and dinging from 15 s (stored as
    // 75 s before the end, as bound ones are).
    internal val RELAXING: Map<String, Any>
        get() = mapOf(
            TIME_ON to false,
            IDLE_ON to true,
            IDLE_MINUTES to 2f,
            ALARM to false,
            BLACK_ON_MISS to true,
            STYLE to STYLE_DOT,
            TAPS to 3,
            SPEED to 80,
            CHECK_SECONDS to 90,
            TIMES_BOUND to true,
            BUZZ_ON to true,
            BUZZ_AFTER to 15,
            BUZZ_FROM_END to -75,
            DING_ON to true,
            DING_AFTER to 15,
            DING_FROM_END to -75,
        )

    /**
     * The Desk Job profile (the user asked, 2026-11-18: "Add a profile for
     * Desk Job", then "Use these settings for Desk Job", from their
     * screen): no timed challenge, an idle challenge after 15 minutes, the
     * loud alarm, no black screen, the moving dot, 3 taps at Medium, 1
     * minute 30 seconds to pass, not bound, vibrating and dinging from 30 s.
     */
    internal val DESK_JOB: Map<String, Any>
        get() = mapOf(
            TIME_ON to false,
            IDLE_ON to true,
            IDLE_MINUTES to 15f,
            ALARM to true,
            BLACK_ON_MISS to false,
            STYLE to STYLE_DOT,
            TAPS to 3,
            SPEED to 80,
            CHECK_SECONDS to 90,
            TIMES_BOUND to false,
            BUZZ_ON to true,
            BUZZ_AFTER to 30,
            DING_ON to true,
            DING_AFTER to 30,
        )

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun watching(context: Context): Boolean = prefs(context).getBoolean(WATCHING, false)

    fun setWatching(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(WATCHING, on).apply()
    }

    /**
     * The timed challenge on or off, its own switch (the user asked,
     * 2026-11-18: "Challenge every ..." beside "Challenge when idle"): on to
     * begin with. The watch runs while this or the idle one is on (the page
     * keeps [watching] so).
     */
    private const val TIME_ON = "time_on"

    /**
     * A missed challenge turns the screen black, real or a test (the user,
     * 2026-11-18: the switch was a test's only; now one setting); on to
     * begin with. With it and the loud alarm both off, a challenge has no
     * time limit: it stays until it is passed.
     */
    private const val BLACK_ON_MISS = "black_on_miss"

    fun blackOnMiss(context: Context): Boolean = prefs(context).getBoolean(BLACK_ON_MISS, true)

    fun setBlackOnMiss(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(BLACK_ON_MISS, on).apply()
    }

    fun timeOn(context: Context): Boolean = prefs(context).getBoolean(TIME_ON, true)

    fun setTimeOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(TIME_ON, on).apply()
    }

    /**
     * Minutes unlocked before a check (0.5 is 30 seconds). Read as any
     * number, since a whole number (an Int) was saved there before it could
     * be a decimal; getFloat on an Int would throw.
     */
    fun minutes(context: Context): Float {
        val saved = prefs(context).all[MINUTES] as? Number ?: return DEFAULT_MINUTES
        return saved.toFloat().coerceIn(MIN_MINUTES, MAX_MINUTES)
    }

    fun setMinutes(context: Context, minutes: Float) {
        prefs(context).edit().putFloat(MINUTES, minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)).apply()
    }

    /** [minutes] in milliseconds, for the service's timing. */
    fun waitMillis(context: Context): Long = (minutes(context) * 60_000f).toLong()

    private const val ALARM = "alarm_on_fail"

    /**
     * Whether a missed check also sounds a loud alarm (the user asked,
     * 2026-11-16: "sound a loud alert if they fail the check; off by
     * default"), set in the app or with the check's own checkbox.
     */
    fun alarmOnFail(context: Context): Boolean = prefs(context).getBoolean(ALARM, false)

    fun setAlarmOnFail(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ALARM, on).apply()
    }

    private const val TAPS = "taps"
    private const val SPEED = "speed"

    const val DEFAULT_TAPS = 5
    const val MIN_TAPS = 1
    const val MAX_TAPS = 10

    /** The dot's speed in dp a second; Medium to begin with. */
    const val DEFAULT_SPEED = 80
    const val MIN_SPEED = 20
    const val MAX_SPEED = 200

    /**
     * Taps on the dot needed to pass (the user asked, 2026-11-16: "a
     * setting for the number of clicks needed"); the window stays
     * [checkSeconds].
     */
    fun taps(context: Context): Int =
        prefs(context).getInt(TAPS, DEFAULT_TAPS).coerceIn(MIN_TAPS, MAX_TAPS)

    fun setTaps(context: Context, taps: Int) {
        prefs(context).edit().putInt(TAPS, taps.coerceIn(MIN_TAPS, MAX_TAPS)).apply()
    }

    /**
     * How fast the dot moves, dp a second (the user asked, 2026-11-16: "a
     * setting for the speed of the moving circle"); the page offers 40, 60,
     * 80, 110 and 150.
     */
    fun speed(context: Context): Int =
        prefs(context).getInt(SPEED, DEFAULT_SPEED).coerceIn(MIN_SPEED, MAX_SPEED)

    fun setSpeed(context: Context, speed: Int) {
        prefs(context).edit().putInt(SPEED, speed.coerceIn(MIN_SPEED, MAX_SPEED)).apply()
    }

    private const val IDLE_MINUTES = "idle_minutes"

    /**
     * Idle time before a check, minutes; 0: off (the user asked,
     * 2026-11-17: "an additional setting for idle time before challenge -
     * The challenge is invoked whichever comes first"). Off to begin with;
     * 0.5 to 60 when on.
     */
    const val IDLE_OFF = 0f

    /** The minutes the idle slider starts at the first time it is turned on. */
    const val DEFAULT_IDLE_MINUTES = 5f

    /** The idle time in use: [idleMinutesChosen], or [IDLE_OFF] when [idleOn] is off. */
    fun idleMinutes(context: Context): Float =
        if (idleOn(context)) idleMinutesChosen(context) else IDLE_OFF

    /**
     * The minutes chosen, kept while the switch is off (the user asked,
     * 2026-11-17: "add an on off for idle time"; 0 was the slider's Off).
     */
    fun idleMinutesChosen(context: Context): Float {
        val m = (prefs(context).all[IDLE_MINUTES] as? Number)?.toFloat() ?: return DEFAULT_IDLE_MINUTES
        return if (m <= 0f) DEFAULT_IDLE_MINUTES else m.coerceIn(MIN_MINUTES, MAX_MINUTES)
    }

    fun setIdleMinutes(context: Context, minutes: Float) {
        prefs(context).edit()
            .putFloat(IDLE_MINUTES, minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)).apply()
    }

    private const val IDLE_ON = "idle_on"

    /** The idle check's own switch: off to begin with (on if minutes were set before it). */
    fun idleOn(context: Context): Boolean {
        val p = prefs(context)
        if (p.contains(IDLE_ON)) return p.getBoolean(IDLE_ON, false)
        val old = (p.all[IDLE_MINUTES] as? Number)?.toFloat()
        return old != null && old > 0f
    }

    fun setIdleOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(IDLE_ON, on).apply()
    }

    // What "active" is lives in truly_overlay's TapWatch.DEFAULT_RULES,
    // shared with Truly Pocket Dial Protector (2026-11-18).

    private const val CHECK_SECONDS = "check_seconds"
    private const val BUZZ_AFTER = "buzz_after"
    private const val DING_AFTER = "ding_after"

    /**
     * How long the challenge lasts, in seconds (the user asked, 2026-11-17:
     * "Add a setting for how long to complete the challenge"): 2 minutes
     * to begin with; the page offers [CHECK_STEPS].
     */
    const val DEFAULT_CHECK_SECONDS = 120
    // From 5 seconds (the user asked, 2026-11-17: "Minimum should be 5
    // seconds").
    const val MIN_CHECK_SECONDS = 5
    const val MAX_CHECK_SECONDS = 900
    val CHECK_STEPS = intArrayOf(5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240, 300, 420, 600)

    fun checkSeconds(context: Context): Int =
        prefs(context).getInt(CHECK_SECONDS, DEFAULT_CHECK_SECONDS)
            .coerceIn(MIN_CHECK_SECONDS, MAX_CHECK_SECONDS)

    fun setCheckSeconds(context: Context, seconds: Int) {
        prefs(context).edit()
            .putInt(CHECK_SECONDS, seconds.coerceIn(MIN_CHECK_SECONDS, MAX_CHECK_SECONDS)).apply()
    }

    /**
     * Seconds into the challenge before it vibrates, and before it dings
     * (the user asked, 2026-11-17: "It should vibrate after 10 seconds. Add
     * a user setting for how long into the challenge vibrate and sounds
     * should start"): 10 and 15 to begin with; [NEVER] for not at all. The
     * dinging rises from quiet to full over [NarcolepsyDing.RISE_MS].
     */
    const val NEVER = -1
    const val DEFAULT_BUZZ_AFTER = 10
    const val DEFAULT_DING_AFTER = 15

    /**
     * Vibrate and Ding bound to the challenge's time (the user asked,
     * 2026-11-17: "Add ability to bind these three settings", then "Keep
     * the times of vibrate and dinging relative to the END of the
     * challenge", "Show the user absolute value of vibrate and ding when
     * bound, but store the actual value which could be negative"): off to
     * begin with. While bound each is stored as seconds from the end
     * ([BUZZ_FROM_END], [DING_FROM_END]: -30 is 30 s before it), so a new
     * time carries them along; what they are, and what the user sees, is
     * the time plus that, never below the start. Shortening the time past
     * one keeps its stored value, so lengthening it again brings it back.
     * Never is kept in [BUZZ_AFTER] / [DING_AFTER] either way.
     */
    private const val TIMES_BOUND = "times_bound"
    private const val BUZZ_FROM_END = "buzz_from_end"
    private const val DING_FROM_END = "ding_from_end"

    fun timesBound(context: Context): Boolean = prefs(context).getBoolean(TIMES_BOUND, false)

    /**
     * Vibrate and Ding each on or off, their own switches (the user asked,
     * 2026-11-18: "Add on/off sliders"), in place of the slider's Never;
     * the time is kept while off. On to begin with (off where Never was
     * chosen before the switches).
     */
    private const val BUZZ_ON = "buzz_on"
    private const val DING_ON = "ding_on"

    fun buzzOn(context: Context): Boolean = isOn(context, BUZZ_ON, BUZZ_AFTER, DEFAULT_BUZZ_AFTER)

    fun dingOn(context: Context): Boolean = isOn(context, DING_ON, DING_AFTER, DEFAULT_DING_AFTER)

    fun setBuzzOn(context: Context, on: Boolean) = setOn(context, BUZZ_ON, BUZZ_AFTER, BUZZ_FROM_END, DEFAULT_BUZZ_AFTER, on)

    fun setDingOn(context: Context, on: Boolean) = setOn(context, DING_ON, DING_AFTER, DING_FROM_END, DEFAULT_DING_AFTER, on)

    private fun isOn(context: Context, onKey: String, key: String, default: Int): Boolean {
        val p = prefs(context)
        return if (p.contains(onKey)) p.getBoolean(onKey, true) else absolute(context, key, default) != NEVER
    }

    private fun setOn(context: Context, onKey: String, key: String, endKey: String, default: Int, on: Boolean) {
        // Turned on with no time kept (it was Never): the time to begin with.
        if (on && absolute(context, key, default) == NEVER) setAfter(context, key, endKey, default)
        prefs(context).edit().putBoolean(onKey, on).apply()
    }

    /** Seconds into the challenge before it vibrates, or [NEVER] while off. */
    fun buzzAfter(context: Context): Int =
        if (!buzzOn(context)) NEVER else chosen(context, BUZZ_AFTER, BUZZ_FROM_END, DEFAULT_BUZZ_AFTER)

    fun setBuzzAfter(context: Context, seconds: Int) = setAfter(context, BUZZ_AFTER, BUZZ_FROM_END, seconds)

    /** Seconds into the challenge before it dings, or [NEVER] while off. */
    fun dingAfter(context: Context): Int =
        if (!dingOn(context)) NEVER else chosen(context, DING_AFTER, DING_FROM_END, DEFAULT_DING_AFTER)

    fun setDingAfter(context: Context, seconds: Int) = setAfter(context, DING_AFTER, DING_FROM_END, seconds)

    /** The time kept, on or off ([NEVER] only as an old saved value: the default then). */
    private fun chosen(context: Context, key: String, endKey: String, default: Int): Int =
        after(context, key, endKey, default).let { if (it == NEVER) default else it }

    /** The stored seconds from the end while bound (negative: before it); null when off or unbound. */
    fun buzzFromEnd(context: Context): Int? =
        if (!buzzOn(context)) null else fromEnd(context, BUZZ_AFTER, BUZZ_FROM_END, DEFAULT_BUZZ_AFTER)

    fun dingFromEnd(context: Context): Int? =
        if (!dingOn(context)) null else fromEnd(context, DING_AFTER, DING_FROM_END, DEFAULT_DING_AFTER)

    private fun absolute(context: Context, key: String, default: Int): Int =
        prefs(context).getInt(key, default).coerceIn(NEVER, 900)

    private fun fromEnd(context: Context, key: String, endKey: String, default: Int): Int? {
        if (!timesBound(context)) return null
        val abs = absolute(context, key, default)
        if (abs == NEVER) return null
        return prefs(context).getInt(endKey, abs - checkSeconds(context))
    }

    private fun after(context: Context, key: String, endKey: String, default: Int): Int {
        val end = fromEnd(context, key, endKey, default) ?: return absolute(context, key, default)
        return (checkSeconds(context) + end).coerceIn(0, 900)
    }

    private fun setAfter(context: Context, key: String, endKey: String, seconds: Int) {
        val s = seconds.coerceIn(NEVER, 900)
        val edit = prefs(context).edit().putInt(key, s)
        if (s != NEVER && timesBound(context)) edit.putInt(endKey, s - checkSeconds(context))
        edit.apply()
    }

    /**
     * Bound or free. Binding stores each as seconds from the end of the
     * time as it is now; freeing keeps what they are now as plain seconds.
     */
    fun setTimesBound(context: Context, bound: Boolean) {
        if (bound == timesBound(context)) return
        // The times kept, on or off (so an off one keeps its place too).
        val buzz = chosen(context, BUZZ_AFTER, BUZZ_FROM_END, DEFAULT_BUZZ_AFTER)
        val ding = chosen(context, DING_AFTER, DING_FROM_END, DEFAULT_DING_AFTER)
        val check = checkSeconds(context)
        val edit = prefs(context).edit().putBoolean(TIMES_BOUND, bound)
            .putInt(BUZZ_AFTER, buzz).putInt(DING_AFTER, ding)
        if (bound) {
            if (buzz != NEVER) edit.putInt(BUZZ_FROM_END, buzz - check)
            if (ding != NEVER) edit.putInt(DING_FROM_END, ding - check)
        }
        edit.apply()
    }

    private const val STYLE = "style"
    private const val DRAGS = "drags"

    /**
     * The challenge (the user asked, 2026-11-17: "Create a new style of
     * challenge"): [STYLE_DOT], the moving dot to tap, as at first; or
     * [STYLE_SHAPES], a still shape dragged into its outline. Every other
     * setting is the same for both.
     */
    const val STYLE_DOT = "dot"
    const val STYLE_SHAPES = "shapes"

    fun style(context: Context): String =
        if (prefs(context).getString(STYLE, STYLE_DOT) == STYLE_SHAPES) STYLE_SHAPES else STYLE_DOT

    fun setStyle(context: Context, style: String) {
        prefs(context).edit().putString(STYLE, if (style == STYLE_SHAPES) STYLE_SHAPES else STYLE_DOT).apply()
    }

    /** Correct drags needed to pass the shapes ("Start out requiring 3"). */
    const val DEFAULT_DRAGS = 3

    fun drags(context: Context): Int =
        prefs(context).getInt(DRAGS, DEFAULT_DRAGS).coerceIn(MIN_TAPS, MAX_TAPS)

    fun setDrags(context: Context, drags: Int) {
        prefs(context).edit().putInt(DRAGS, drags.coerceIn(MIN_TAPS, MAX_TAPS)).apply()
    }

    /** A real check's outcome ([NarcolepsyCheck]'s words), and when. */
    fun recordCheck(context: Context, outcome: String) {
        prefs(context).edit()
            .putLong(LAST_AT, System.currentTimeMillis())
            .putString(LAST_OUTCOME, outcome)
            .apply()
    }

    fun lastCheckAt(context: Context): Long = prefs(context).getLong(LAST_AT, 0L)

    fun lastCheckOutcome(context: Context): String? = prefs(context).getString(LAST_OUTCOME, null)

    const val TAG = "TrulyNarcolepsy"
}

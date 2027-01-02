package com.trulysuite.truly_narcolepsy

import android.app.Activity
import android.content.Context
import android.provider.Settings
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.MethodChannel

/**
 * Truly Awake's native side (the user asked, 2026-11-16):
 *
 *   trulysuite/narcolepsy  `status` -> {watching, running, minutes, taps,
 *                          speed, unlockedSince, checkDue, overlay,
 *                          checking, alarmOnFail, alarmRinging,
 *                          lastCheckAt, lastCheckOutcome}
 *                          (times in wall-clock ms, 0 for none; speed in
 *                          dp a second);
 *                          `setWatching` {on} -> the watch started or
 *                          stopped, true when it is running as asked;
 *                          `setMinutes` {minutes} -> kept (a decimal, 0.5
 *                          to 60; minutes in status is a double too), the
 *                          next check timed again;
 *                          `setTaps` {taps}, `setSpeed` {speed} -> kept,
 *                          the next check uses them;
 *                          `setStyle` {style: dot | shapes}, `setDrags`
 *                          {drags} -> the challenge (2026-11-17) and the
 *                          shapes' drags needed (3 to begin with);
 *                          `setIdleMinutes` {minutes, 0 off} -> the idle
 *                          time before a check (2026-11-17); status has
 *                          idleMinutes, activeSince, idleDue, touchesSeen;
 *                          `setCheckSeconds`, `setBuzzAfter`,
 *                          `setDingAfter` {seconds} -> the challenge's
 *                          length, and when it vibrates and dings (-1:
 *                          never);
 *                          `setAlarmOnFail` {on}, `stopAlarm`;
 *                          `tryCheck` {black} -> a test check shown now
 *                          (black: a miss turns the screen black), its
 *                          outcome when it ends or goes black
 *                          (NarcolepsyCheck's words).
 *                          No lock since 2026-11-17 (the device admin is
 *                          gone; the black screen took its place).
 *
 * "Display over other apps" and Notifications are truly_permissions'.
 */
class TrulyNarcolepsyPlugin : FlutterPlugin, ActivityAware {
    private var channel: MethodChannel? = null
    private var app: Context? = null
    private var activity: Activity? = null

    override fun onAttachedToEngine(engine: FlutterPlugin.FlutterPluginBinding) {
        app = engine.applicationContext
        channel = MethodChannel(engine.binaryMessenger, CHANNEL).apply {
            setMethodCallHandler { call, result ->
                val context = app
                if (context == null) {
                    result.success(null)
                    return@setMethodCallHandler
                }
                when (call.method) {
                    "status" -> result.success(status(context))
                    "setWatching" -> {
                        val on = call.argument<Boolean>("on") == true
                        NarcolepsySettings.setWatching(context, on)
                        if (on) {
                            result.success(NarcolepsyService.start(context))
                        } else {
                            NarcolepsyService.stop(context)
                            result.success(true)
                        }
                    }
                    // Profiles (the user asked, 2026-11-18).
                    "profiles" -> result.success(NarcolepsyProfiles.names(context))
                    "saveProfile" -> result.success(
                        NarcolepsyProfiles.save(context, call.argument<String>("name") ?: "")
                    )
                    "deleteProfile" -> {
                        NarcolepsyProfiles.delete(context, call.argument<String>("name") ?: "")
                        result.success(true)
                    }
                    "loadProfile" -> {
                        if (!NarcolepsyProfiles.load(context, call.argument<String>("name") ?: "")) {
                            result.success(false)
                        } else {
                            // The watch as its two challenges now say: on
                            // while either is, the clock timed again.
                            val any = NarcolepsySettings.timeOn(context) ||
                                NarcolepsySettings.idleOn(context)
                            NarcolepsySettings.setWatching(context, any)
                            if (any) {
                                NarcolepsyService.start(context)
                                NarcolepsyService.instance?.schedule()
                            } else {
                                NarcolepsyService.stop(context)
                            }
                            result.success(true)
                        }
                    }
                    "setBlackOnMiss" -> {
                        NarcolepsySettings.setBlackOnMiss(context, call.argument<Boolean>("on") == true)
                        result.success(NarcolepsySettings.blackOnMiss(context))
                    }
                    "setBuzzOn" -> {
                        NarcolepsySettings.setBuzzOn(context, call.argument<Boolean>("on") == true)
                        result.success(NarcolepsySettings.buzzOn(context))
                    }
                    "setDingOn" -> {
                        NarcolepsySettings.setDingOn(context, call.argument<Boolean>("on") == true)
                        result.success(NarcolepsySettings.dingOn(context))
                    }
                    "setTimeOn" -> {
                        NarcolepsySettings.setTimeOn(context, call.argument<Boolean>("on") == true)
                        NarcolepsyService.instance?.schedule()
                        result.success(NarcolepsySettings.timeOn(context))
                    }
                    "setMinutes" -> {
                        // A decimal (0.5 is 30 seconds); Dart sends a double,
                        // an older caller an int.
                        val minutes = call.argument<Number>("minutes")?.toFloat()
                            ?: NarcolepsySettings.DEFAULT_MINUTES
                        NarcolepsySettings.setMinutes(context, minutes)
                        NarcolepsyService.instance?.schedule()
                        result.success(NarcolepsySettings.minutes(context).toDouble())
                    }
                    "setTaps" -> {
                        val taps = call.argument<Int>("taps") ?: NarcolepsySettings.DEFAULT_TAPS
                        NarcolepsySettings.setTaps(context, taps)
                        result.success(NarcolepsySettings.taps(context))
                    }
                    "setSpeed" -> {
                        val speed = call.argument<Int>("speed") ?: NarcolepsySettings.DEFAULT_SPEED
                        NarcolepsySettings.setSpeed(context, speed)
                        result.success(NarcolepsySettings.speed(context))
                    }
                    "setIdleMinutes" -> {
                        val minutes = call.argument<Number>("minutes")?.toFloat()
                            ?: NarcolepsySettings.DEFAULT_IDLE_MINUTES
                        // 0 (an old caller's Off) turns the switch off.
                        if (minutes <= 0f) {
                            NarcolepsySettings.setIdleOn(context, false)
                        } else {
                            NarcolepsySettings.setIdleMinutes(context, minutes)
                        }
                        NarcolepsyService.instance?.schedule()
                        result.success(NarcolepsySettings.idleMinutesChosen(context).toDouble())
                    }
                    "setIdleOn" -> {
                        NarcolepsySettings.setIdleOn(context, call.argument<Boolean>("on") == true)
                        NarcolepsyService.instance?.schedule()
                        result.success(NarcolepsySettings.idleOn(context))
                    }
                    "setCheckSeconds" -> {
                        val s = call.argument<Int>("seconds") ?: NarcolepsySettings.DEFAULT_CHECK_SECONDS
                        // Vibrate and Ding follow when bound (2026-11-17):
                        // they are stored from the end, so nothing else to do.
                        NarcolepsySettings.setCheckSeconds(context, s)
                        result.success(NarcolepsySettings.checkSeconds(context))
                    }
                    "setTimesBound" -> {
                        NarcolepsySettings.setTimesBound(context, call.argument<Boolean>("bound") == true)
                        result.success(NarcolepsySettings.timesBound(context))
                    }
                    "setBuzzAfter" -> {
                        val s = call.argument<Int>("seconds") ?: NarcolepsySettings.DEFAULT_BUZZ_AFTER
                        NarcolepsySettings.setBuzzAfter(context, s)
                        result.success(NarcolepsySettings.buzzAfter(context))
                    }
                    "setDingAfter" -> {
                        val s = call.argument<Int>("seconds") ?: NarcolepsySettings.DEFAULT_DING_AFTER
                        NarcolepsySettings.setDingAfter(context, s)
                        result.success(NarcolepsySettings.dingAfter(context))
                    }
                    "setStyle" -> {
                        NarcolepsySettings.setStyle(context, call.argument<String>("style") ?: NarcolepsySettings.STYLE_DOT)
                        result.success(NarcolepsySettings.style(context))
                    }
                    "setDrags" -> {
                        val drags = call.argument<Int>("drags") ?: NarcolepsySettings.DEFAULT_DRAGS
                        NarcolepsySettings.setDrags(context, drags)
                        result.success(NarcolepsySettings.drags(context))
                    }
                    "setAlarmOnFail" -> {
                        NarcolepsySettings.setAlarmOnFail(context, call.argument<Boolean>("on") == true)
                        result.success(NarcolepsySettings.alarmOnFail(context))
                    }
                    "stopAlarm" -> {
                        NarcolepsyAlarm.stop()
                        result.success(true)
                    }
                    "tryCheck" -> tryCheck(context, call.argument<Boolean>("black") == true, result)
                    else -> result.notImplemented()
                }
            }
        }
    }

    override fun onDetachedFromEngine(engine: FlutterPlugin.FlutterPluginBinding) {
        channel?.setMethodCallHandler(null)
        channel = null
        app = null
    }

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        activity = binding.activity
    }

    override fun onDetachedFromActivityForConfigChanges() {
        activity = null
    }

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) {
        activity = binding.activity
    }

    override fun onDetachedFromActivity() {
        activity = null
    }

    private fun status(context: Context): Map<String, Any?> = mapOf(
        "watching" to NarcolepsySettings.watching(context),
        "running" to (NarcolepsyService.instance != null),
        "minutes" to NarcolepsySettings.minutes(context).toDouble(),
        "taps" to NarcolepsySettings.taps(context),
        "speed" to NarcolepsySettings.speed(context),
        "style" to NarcolepsySettings.style(context),
        "drags" to NarcolepsySettings.drags(context),
        "checkSeconds" to NarcolepsySettings.checkSeconds(context),
        "idleMinutes" to NarcolepsySettings.idleMinutesChosen(context).toDouble(),
        "idleOn" to NarcolepsySettings.idleOn(context),
        "timeOn" to NarcolepsySettings.timeOn(context),
        "buzzOn" to NarcolepsySettings.buzzOn(context),
        "blackOnMiss" to NarcolepsySettings.blackOnMiss(context),
        "dingOn" to NarcolepsySettings.dingOn(context),
        "activeSince" to NarcolepsyService.activeSinceWall,
        "idleDue" to NarcolepsyService.idleDueWall,
        "touchesSeen" to NarcolepsyService.touchesSeen,
        "buzzAfter" to NarcolepsySettings.buzzAfter(context),
        "dingAfter" to NarcolepsySettings.dingAfter(context),
        "timesBound" to NarcolepsySettings.timesBound(context),
        "buzzFromEnd" to NarcolepsySettings.buzzFromEnd(context),
        "dingFromEnd" to NarcolepsySettings.dingFromEnd(context),
        "unlockedSince" to NarcolepsyService.unlockedSinceWall,
        "checkDue" to NarcolepsyService.checkDueWall,
        "overlay" to Settings.canDrawOverlays(context),
        "checking" to NarcolepsyCheck.showing,
        "alarmOnFail" to NarcolepsySettings.alarmOnFail(context),
        "alarmRinging" to NarcolepsyAlarm.ringing,
        "lastCheckAt" to NarcolepsySettings.lastCheckAt(context),
        "lastCheckOutcome" to NarcolepsySettings.lastCheckOutcome(context),
    )

    /** A test; [black]: a miss turns the screen black, as a real one does. */
    private fun tryCheck(context: Context, black: Boolean, result: MethodChannel.Result) {
        if (!Settings.canDrawOverlays(context)) {
            result.success(NarcolepsyCheck.NO_OVERLAY)
            return
        }
        val shown = NarcolepsyCheck.show(context, test = true, blackOnMiss = black) { outcome ->
            // Passed: awake, so the unlocked clock starts again too.
            if (outcome == NarcolepsyCheck.PASSED) NarcolepsyService.instance?.restartClock()
            try {
                result.success(outcome)
            } catch (_: Exception) {
            }
        }
        if (!shown) result.success("busy")
    }

    companion object {
        private const val CHANNEL = "trulysuite/narcolepsy"
    }
}

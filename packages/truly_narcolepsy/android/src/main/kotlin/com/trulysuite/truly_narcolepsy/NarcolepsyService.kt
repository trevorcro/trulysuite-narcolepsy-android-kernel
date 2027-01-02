package com.trulysuite.truly_narcolepsy

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * The watch (the user asked, 2026-11-16): a foreground service, so Android
 * does not stop it, that times how long the phone has stayed unlocked.
 *
 * The clock starts when the phone is unlocked (USER_PRESENT, or the screen
 * coming on with no lock screen to pass) and is cleared when the screen
 * goes off (the phone locked, by hand or by its own timeout). Once it has
 * run for the time the user set (30 seconds to 1 hour), [NarcolepsyCheck] shows the moving dot
 * over whatever app is open; passed, the clock starts again; missed, the
 * screen goes black until it is woken and the dot passed (2026-11-17; it
 * locked the phone until then).
 *
 * Its ongoing notification is quiet (low importance) and opens the app.
 */
class NarcolepsyService : Service() {

    companion object {
        /** The running watch, for the plugin (same process, main thread). */
        @Volatile
        var instance: NarcolepsyService? = null
            private set

        /** When the phone was unlocked, wall clock ms; 0 while locked. */
        @Volatile
        var unlockedSinceWall: Long = 0L
            private set

        /** When the next check is due, wall clock ms; 0 when none is. */
        @Volatile
        var checkDueWall: Long = 0L
            private set

        /**
         * The idle clock (2026-11-17): when the user last counted as active
         * (or unlocked), wall clock ms, and when the idle time runs out;
         * 0 while idle checks are off or the phone is locked.
         */
        @Volatile
        var activeSinceWall: Long = 0L
            private set

        @Volatile
        var idleDueWall: Long = 0L
            private set

        /** Touches noticed since the phone was unlocked (does it work?). */
        val touchesSeen: Long get() = instance?.touches?.seen ?: 0L

        private const val WATCH_CHANNEL = "truly_narcolepsy_watch"
        private const val ALERT_CHANNEL = "truly_narcolepsy_alerts"
        private const val WATCH_NOTE = 7301
        private const val ALERT_NOTE = 7302

        /** Starts (or refreshes) the watch; false when Android refused. */
        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(
                context, Intent(context, NarcolepsyService::class.java)
            )
            true
        } catch (e: Exception) {
            // Android 12+ refuses a foreground service started from the
            // background outside its exemptions.
            Log.w(NarcolepsySettings.TAG, "start watch: $e")
            false
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NarcolepsyService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())

    /** When the clock started, SystemClock.elapsedRealtime; 0 while locked. */
    private var unlockedAt = 0L

    /** When the user last counted as active (taps), elapsedRealtime. */
    private var activeAt = 0L

    /**
     * The taps watched, while idle checks are on and the phone unlocked
     * (truly_overlay's TapWatch, shared with Truly Pocket Dial Protector).
     */
    private var touches: com.trulysuite.truly_overlay.TapWatch? = null

    private fun idleOn(): Boolean = NarcolepsySettings.idleMinutes(this) > 0f

    /** Taps: active now, so the idle time starts again. */
    private fun active() {
        if (unlockedAt == 0L) return
        activeAt = SystemClock.elapsedRealtime()
        activeSinceWall = System.currentTimeMillis()
        schedule()
    }

    /** The taps watched while they are needed, and only then. */
    private fun watchTouches(on: Boolean) {
        if (on) {
            if (touches == null) {
                // The shared rules (2026-11-18): 2 touches in 4 s, or 5 in 5 s.
                touches = com.trulysuite.truly_overlay.TapWatch(this) { active() }
            }
            touches?.start()
        } else {
            touches?.stop()
            touches = null
        }
    }

    private val due = Runnable { checkNow() }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> locked()
                // On with no lock screen to pass (no lock, or Smart Lock
                // keeping it open): in use from now.
                Intent.ACTION_SCREEN_ON -> if (!keyguardLocked()) unlocked()
                Intent.ACTION_USER_PRESENT -> {
                    // Up and unlocking: the alarm (if one rings) has done its job.
                    NarcolepsyAlarm.stop()
                    unlocked()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        channels()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        // Protected system broadcasts: no app can send them, so exported
        // lets no one else in (and not-exported's permission fallback
        // before Android 13 is not needed).
        ContextCompat.registerReceiver(this, screen, filter, ContextCompat.RECEIVER_EXPORTED)
        // Started while the phone is in use: the clock starts now (when it
        // was unlocked before that is not known).
        if (screenOn() && !keyguardLocked()) unlocked()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Each startForegroundService wants startForeground in 5 seconds.
        if (!foreground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!NarcolepsySettings.watching(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(screen)
        } catch (_: Exception) {
        }
        main.removeCallbacks(due)
        watchTouches(false)
        unlockedAt = 0L
        unlockedSinceWall = 0L
        checkDueWall = 0L
        activeSinceWall = 0L
        idleDueWall = 0L
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ the clock

    private fun unlocked() {
        // SCREEN_ON then USER_PRESENT: one unlock, the clock already going.
        if (unlockedAt != 0L) return
        restartClock()
    }

    private fun locked() {
        main.removeCallbacks(due)
        watchTouches(false)
        unlockedAt = 0L
        unlockedSinceWall = 0L
        checkDueWall = 0L
        activeSinceWall = 0L
        idleDueWall = 0L
        // The screen off while the dot was up: that is the answer too (a
        // black screen stays black).
        NarcolepsyCheck.screenWentOff()
    }

    /** The clock from now: just unlocked, or the check just passed. */
    fun restartClock() {
        unlockedAt = SystemClock.elapsedRealtime()
        unlockedSinceWall = System.currentTimeMillis()
        // Unlocked, or the check passed: active now too.
        activeAt = unlockedAt
        activeSinceWall = unlockedSinceWall
        schedule()
    }

    /**
     * The next check timed again (a time before one may have changed):
     * whichever comes first (the user, 2026-11-17), the time unlocked or,
     * when on, the idle time since the user was last active.
     */
    fun schedule() {
        main.removeCallbacks(due)
        if (unlockedAt == 0L) {
            checkDueWall = 0L
            idleDueWall = 0L
            watchTouches(false)
            return
        }
        val now = SystemClock.elapsedRealtime()
        // The timed challenge only while its switch is on (2026-11-18).
        var wait = if (NarcolepsySettings.timeOn(this)) {
            (NarcolepsySettings.waitMillis(this) - (now - unlockedAt)).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val idle = NarcolepsySettings.idleMinutes(this)
        if (idle > 0f) {
            watchTouches(true)
            val idleWait = ((idle * 60_000f).toLong() - (now - activeAt)).coerceAtLeast(0L)
            idleDueWall = System.currentTimeMillis() + idleWait
            wait = minOf(wait, idleWait)
        } else {
            watchTouches(false)
            idleDueWall = 0L
            activeSinceWall = 0L
        }
        // Neither on: nothing to time.
        if (wait == Long.MAX_VALUE) {
            checkDueWall = 0L
            foreground()
            return
        }
        checkDueWall = System.currentTimeMillis() + wait
        main.postDelayed(due, wait)
        // The notification says the time.
        foreground()
    }

    private fun checkNow() {
        checkDueWall = 0L
        // A test check up now: this one comes once it is over.
        if (NarcolepsyCheck.showing) {
            val wait = (NarcolepsySettings.checkSeconds(this) + 5) * 1000L
            checkDueWall = System.currentTimeMillis() + wait
            main.postDelayed(due, wait)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            NarcolepsySettings.recordCheck(this, NarcolepsyCheck.NO_OVERLAY)
            alert(
                "The check could not appear",
                "Truly Awake needs \"Display over other apps\" to show the dot. Tap to fix it.",
            )
            restartClock()
            return
        }
        // The black screen as the user chose (2026-11-18: one setting for
        // real checks and tests, on to begin with).
        val shown = NarcolepsyCheck.show(
            this, test = false, blackOnMiss = NarcolepsySettings.blackOnMiss(this),
        ) { outcome ->
            checked(outcome)
        }
        if (!shown) restartClock()
    }

    private fun checked(outcome: String) {
        NarcolepsySettings.recordCheck(this, outcome)
        when (outcome) {
            NarcolepsyCheck.PASSED -> restartClock()
            // Black screen: the clock starts again once they wake it (the
            // dot passed, NarcolepsyCheck.woke); until then a check due
            // waits behind it. Screen off: the clock is already cleared.
            else -> {}
        }
    }

    // ---------------------------------------------------------- the screen

    private fun screenOn(): Boolean =
        (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == true

    private fun keyguardLocked(): Boolean =
        (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true

    // ------------------------------------------------------- notifications

    private fun channels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(WATCH_CHANNEL, "Waiting", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Truly Awake is waiting to check you are awake."
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL, "Checks", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a check could not appear."
            }
        )
    }

    private fun openApp(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            this, 0, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** The ongoing notification, put up or refreshed; false when refused. */
    private fun foreground(): Boolean {
        // Plainer words (the user, 2026-11-17: "This wording could be
        // improved significantly. Change watching to waiting").
        val after = NarcolepsySettings.minuteWords(NarcolepsySettings.minutes(this))
        val idle = NarcolepsySettings.idleMinutes(this)
        val timed = NarcolepsySettings.timeOn(this)
        val idleWords = "${NarcolepsySettings.minuteWords(idle)} without a tap"
        val words = when {
            timed && idle > 0f ->
                "You'll be asked if you're awake after $after of using your phone, " +
                    "or $idleWords. Tap to change."
            timed -> "You'll be asked if you're awake after $after of using your phone. Tap to change."
            idle > 0f -> "You'll be asked if you're awake after $idleWords. Tap to change."
            else -> "Tap to choose when you'll be asked if you're awake."
        }
        val note = NotificationCompat.Builder(this, WATCH_CHANNEL)
            .setSmallIcon(R.drawable.truly_narcolepsy_note)
            .setContentTitle("Truly Awake is waiting")
            .setContentText(words)
            .setStyle(NotificationCompat.BigTextStyle().bigText(words))
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        return try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(WATCH_NOTE, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(WATCH_NOTE, note)
            }
            true
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "startForeground: $e")
            false
        }
    }

    private fun alert(title: String, words: String) {
        val note = NotificationCompat.Builder(this, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.truly_narcolepsy_note)
            .setContentTitle(title)
            .setContentText(words)
            .setStyle(NotificationCompat.BigTextStyle().bigText(words))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(ALERT_NOTE, note)
        } catch (e: SecurityException) {
            // Notifications not allowed: the app's screen says so.
        }
    }
}

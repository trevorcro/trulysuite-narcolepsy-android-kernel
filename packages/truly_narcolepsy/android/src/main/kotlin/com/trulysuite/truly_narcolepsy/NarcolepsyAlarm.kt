package com.trulysuite.truly_narcolepsy

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.trulysuite.truly_ringtones.LoudRing

/**
 * The loud alarm when a check is missed (the user asked, 2026-11-16: "sound
 * a loud alert if they fail the check; off by default"), only when
 * [NarcolepsySettings.alarmOnFail] is on: the phone's alarm sound through
 * truly_ringtones' [LoudRing] (the alarm stream at its top, which silent
 * mode does not mute, put back after), with a notification whose Stop ends
 * it.
 *
 * It stops on its own after [RING_MILLIS], when the phone is unlocked (the
 * person is up: [NarcolepsyService] calls [stop] on USER_PRESENT), or with
 * Stop. Main thread only.
 */
object NarcolepsyAlarm {
    private const val RING_MILLIS = 2 * 60_000L
    private const val CHANNEL = "truly_narcolepsy_alarm"
    private const val NOTE = 7304

    private val main = Handler(Looper.getMainLooper())
    private var ring: LoudRing? = null
    private var appContext: Context? = null
    private val timeUp = Runnable { stop() }

    val ringing: Boolean get() = ring != null

    fun start(context: Context) {
        if (ring != null) return
        val app = context.applicationContext
        appContext = app
        try {
            ring = LoudRing(app).also { it.start(null, RING_MILLIS) }
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "alarm: $e")
            ring = null
            return
        }
        main.postDelayed(timeUp, RING_MILLIS)
        note(app)
    }

    fun stop() {
        main.removeCallbacks(timeUp)
        val r = ring ?: return
        ring = null
        try {
            r.stop()
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "alarm stop: $e")
        }
        appContext?.let { NotificationManagerCompat.from(it).cancel(NOTE) }
        appContext = null
    }

    private fun note(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Alarm", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "The loud alarm when a check is missed, with Stop."
                    // The alarm's own sound is LoudRing's; the notice is quiet.
                    setSound(null, null)
                }
            )
        }
        val stop = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, NarcolepsyAlarmStopReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val note = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.truly_narcolepsy_note)
            .setContentTitle("The dot was not tapped in time")
            .setContentText("Tap Stop to end the alarm.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(stop)
            .addAction(0, "Stop", stop)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTE, note)
        } catch (e: SecurityException) {
            // Notifications not allowed: it still stops on unlock or by itself.
        }
    }
}

/** The alarm notification's Stop. */
class NarcolepsyAlarmStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NarcolepsyAlarm.stop()
    }
}

package com.trulysuite.truly_narcolepsy

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * The check's dinging (the user asked, 2026-11-16: "after 5 seconds start
 * to make a dinging noise, and slowly make the noise louder to a maximum
 * sound level at 20 seconds and keep making maximum noise until the check
 * either fails or succeeds"): a short bright ding once a second from the
 * time the user set into the check, quiet at first and rising evenly to
 * full over [RISE_MS], then full until [stop]; and a buzz once a second
 * from its own set time.
 *
 * On the alarm stream (silent mode does not mute it), raised to its top
 * while it dings and put back as it was after. Main thread only.
 */
class NarcolepsyDing(context: Context) {
    companion object {
        // When it vibrates and when it dings are the user's since
        // 2026-11-17 (NarcolepsySettings.buzzAfter / dingAfter: 10 s and
        // 15 s to begin with); the dinging rises to full over RISE_MS.
        const val RISE_MS = 15_000L
        private const val EVERY_MS = 1_000L
        private const val RATE = 44_100

        /** The quietest ding, the first, as a share of full. */
        private const val FIRST = 0.12f
    }

    /** When the dinging starts, ms into the check; -1: never. */
    private var startMs = -1L

    private val app = context.applicationContext
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var started = 0L
    private var track: AudioTrack? = null
    private var savedVolume = -1
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            ding()
            main.postDelayed(this, EVERY_MS)
        }
    }

    /** A short buzz once a second from the set time, until [stop]. */
    private val buzzTick = object : Runnable {
        override fun run() {
            if (!running) return
            buzz()
            main.postDelayed(this, EVERY_MS)
        }
    }

    /**
     * The check just appeared: the buzzing and the dinging begin when the
     * user set (NarcolepsySettings.buzzAfter / dingAfter), or never.
     */
    fun start() {
        if (running) return
        running = true
        started = SystemClock.elapsedRealtime()
        val buzz = NarcolepsySettings.buzzAfter(app)
        val ding = NarcolepsySettings.dingAfter(app)
        if (buzz >= 0) main.postDelayed(buzzTick, buzz * 1000L)
        startMs = if (ding >= 0) ding * 1000L else -1L
        if (ding >= 0) main.postDelayed(tick, startMs)
    }

    /** The check is over (passed, missed, closed): quiet, volume back. */
    fun stop() {
        running = false
        main.removeCallbacks(tick)
        main.removeCallbacks(buzzTick)
        try {
            vibrator()?.cancel()
        } catch (_: Exception) {
        }
        try {
            track?.stop()
        } catch (_: Exception) {
        }
        try {
            track?.release()
        } catch (_: Exception) {
        }
        track = null
        if (savedVolume >= 0) {
            try {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
            } catch (_: Exception) {
            }
            savedVolume = -1
        }
    }

    private fun vibrator(): android.os.Vibrator? =
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)
                ?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
        }

    /**
     * One firm 500 ms buzz at full strength, as an alarm's (so silent mode
     * lets it through). The user found it did not vibrate (2026-11-17):
     * on Android 13+ it goes with VibrationAttributes (the AudioAttributes
     * form is deprecated there), and should the phone refuse it as an
     * alarm's, a plain one is tried.
     */
    private fun buzz() {
        val v = vibrator() ?: return
        if (!v.hasVibrator()) return
        val amplitude = if (v.hasAmplitudeControl()) 255 else android.os.VibrationEffect.DEFAULT_AMPLITUDE
        val effect = android.os.VibrationEffect.createOneShot(500, amplitude)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                v.vibrate(
                    effect,
                    android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM),
                )
            } else {
                val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                @Suppress("DEPRECATION")
                v.vibrate(effect, attrs)
            }
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "buzz as alarm: $e")
            try {
                v.vibrate(effect)
            } catch (e2: Exception) {
                Log.w(NarcolepsySettings.TAG, "buzz: $e2")
            }
        }
    }

    /** How loud now: [FIRST] at the first ding, rising evenly to 1 over [RISE_MS]. */
    private fun gain(): Float {
        if (startMs < 0) return 1f
        val t = SystemClock.elapsedRealtime() - started - startMs
        val share = (t.toFloat() / RISE_MS).coerceIn(0f, 1f)
        return FIRST + (1f - FIRST) * share
    }

    private fun ding() {
        try {
            if (savedVolume < 0) {
                // The stream at its top for the whole dinging; how loud each
                // ding is comes from the track's own volume (gain).
                savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                audio.setStreamVolume(
                    AudioManager.STREAM_ALARM,
                    audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0,
                )
            }
            val t = track ?: build().also { track = it }
            t.stop()
            t.reloadStaticData()
            t.setVolume(gain())
            t.play()
        } catch (e: Exception) {
            Log.w(NarcolepsySettings.TAG, "ding: $e")
        }
    }

    /** One ding: a bright bell-like tone (E6 with an octave), 0.45 s, dying away. */
    private fun build(): AudioTrack {
        val n = (RATE * 0.45).toInt()
        val pcm = ShortArray(n)
        for (i in 0 until n) {
            val s = i.toDouble() / RATE
            val attack = min(1.0, s / 0.004)
            val tone = 0.7 * sin(2 * PI * 1318.5 * s) * exp(-s * 7.0) +
                0.3 * sin(2 * PI * 2637.0 * s) * exp(-s * 11.0)
            pcm[i] = (tone * attack * Short.MAX_VALUE * 0.95).toInt().toShort()
        }
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(n * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(pcm, 0, n)
        return t
    }
}

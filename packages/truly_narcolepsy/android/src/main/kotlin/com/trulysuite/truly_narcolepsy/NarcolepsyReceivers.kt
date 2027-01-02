package com.trulysuite.truly_narcolepsy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The phone restarted (or the app was updated): the watch starts again if
 * the user had it on. BOOT_COMPLETED and MY_PACKAGE_REPLACED may start a
 * foreground service from the background, and specialUse is not one of
 * the types Android 15 keeps from starting at boot.
 */
class NarcolepsyBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (NarcolepsySettings.watching(context)) NarcolepsyService.start(context)
            }
        }
    }
}

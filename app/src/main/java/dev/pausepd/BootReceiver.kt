package dev.pausepd

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Defensive reset: a `1` surviving a reboot would auto-engage on the next PPS plug. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Prefs.setArmed(context, false)
        val pending = goAsync()
        Thread {
            try {
                PassThrough.set(false)
            } catch (_: Throwable) {
            } finally {
                ResetJobService.schedule(context)
                if (Prefs.gameWatch(context)) {
                    runCatching {
                        context.startForegroundService(Intent(context, GameWatchService::class.java))
                    }
                }
                pending.finish()
            }
        }.start()
    }
}

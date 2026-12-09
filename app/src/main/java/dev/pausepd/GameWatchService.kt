package dev.pausepd

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.Executors

/** Optional game watcher: arms pass-through while a listed game is foreground and charging. */
class GameWatchService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var watch: GameWatch
    private lateinit var tick: Runnable
    private var stopped = false
    private var powerRegistered = false
    private var activeGamePkg: String? = null
    @Volatile private var lastNotif: Pair<String, String>? = null

    private val powerOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (Prefs.resetOnUnplug(c)) {
                Prefs.setArmed(c, false)
                activeGamePkg = null
                updateNotification(armed = false, engaged = false, gameLabel = null, manualEngaged = false)
                io.execute { PassThrough.set(false) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        watch = GameWatch(this)
        tick = Runnable {
            if (stopped) return@Runnable
            io.execute {
                try {
                    check()
                } catch (_: Throwable) {
                }
                main.postDelayed(tick, POLL_MS)
            }
        }
        createChannel()
        val f = IntentFilter(Intent.ACTION_POWER_DISCONNECTED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerOff, f, RECEIVER_NOT_EXPORTED)
        else registerReceiver(powerOff, f)
        powerRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = getString(R.string.notif_title)
        val text = getString(R.string.notif_text)
        lastNotif = title to text
        startForeground(NOTIF_ID, buildNotification(title, text))
        if (!Prefs.gameWatch(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        main.removeCallbacks(tick)
        main.post(tick)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopped = true
        if (powerRegistered) runCatching { unregisterReceiver(powerOff) }
        main.removeCallbacks(tick)
        if (Prefs.armed(this)) {
            Prefs.setArmed(this, false)
            activeGamePkg = null
            io.execute { PassThrough.set(false) }
        }
        io.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun check() {
        if (!Prefs.gameWatch(this)) {
            main.post { stopSelf() }
            return
        }
        val st = PassThrough.read()
        val fg = if (st.chargerPresent) watch.refresh() else null
        val inGame = fg != null && Prefs.games(this).contains(fg)
        val armedBefore = Prefs.armed(this)
        when (GameWatchLatch.decide(st.chargerPresent, inGame, st.requested, armedBefore)) {
            GameWatchLatch.Action.ARM -> {
                if (stopped) return
                val res = PassThrough.set(true)
                if (res.isSuccess) {
                    Prefs.setArmed(this, true)
                    activeGamePkg = fg
                    val after = res.getOrNull()
                    updateNotification(
                        armed = true,
                        engaged = after?.engaged == true,
                        gameLabel = fg?.let { appLabel(it) },
                        manualEngaged = false,
                    )
                } else {
                    updateNotification(
                        armed = armedBefore,
                        engaged = st.engaged,
                        gameLabel = activeGamePkg?.let { appLabel(it) },
                        manualEngaged = !armedBefore && st.engaged,
                    )
                }
            }
            GameWatchLatch.Action.DISARM -> {
                Prefs.setArmed(this, false)
                activeGamePkg = null
                PassThrough.set(false)
                updateNotification(armed = false, engaged = false, gameLabel = null, manualEngaged = false)
            }
            GameWatchLatch.Action.NONE -> {
                if (armedBefore && inGame) activeGamePkg = fg
                else if (!armedBefore) activeGamePkg = null
                updateNotification(
                    armed = armedBefore,
                    engaged = st.engaged,
                    gameLabel = activeGamePkg?.let { appLabel(it) },
                    manualEngaged = !armedBefore && st.engaged,
                )
            }
        }
    }

    private fun appLabel(pkg: String): String = runCatching {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString().takeIf { it.isNotBlank() } ?: pkg
    }.getOrDefault(pkg)

    private fun updateNotification(
        armed: Boolean,
        engaged: Boolean,
        gameLabel: String?,
        manualEngaged: Boolean,
    ) {
        if (stopped) return
        val (title, text) = when {
            armed && engaged -> {
                val t = if (gameLabel != null) {
                    getString(R.string.notif_title_armed_active, gameLabel)
                } else {
                    getString(R.string.status_active)
                }
                t to getString(R.string.notif_text_armed_active)
            }
            armed -> {
                val t = if (gameLabel != null) {
                    getString(R.string.notif_title_armed_enabling, gameLabel)
                } else {
                    getString(R.string.status_requested)
                }
                t to getString(R.string.notif_text_armed_enabling)
            }
            manualEngaged -> {
                getString(R.string.notif_title) to getString(R.string.notif_text_manual_active)
            }
            else -> {
                getString(R.string.notif_title) to getString(R.string.notif_text)
            }
        }
        val key = title to text
        if (key == lastNotif) return
        lastNotif = key
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.notify(NOTIF_ID, buildNotification(title, text)) }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW
        )
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, SettingsActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_pause_pd)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private companion object {
        const val CHANNEL = "game_watch"
        const val NOTIF_ID = 42
        const val POLL_MS = 15_000L
    }
}

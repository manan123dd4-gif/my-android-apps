package app.strictlock

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserManager
import app.strictlock.core.AppBlocker
import app.strictlock.core.BlockAction
import app.strictlock.core.LockRules
import app.strictlock.core.LockView
import app.strictlock.core.ScreenBlocker
import app.strictlock.core.Status
import java.io.FileDescriptor
import java.io.PrintWriter

/**
 * Runs while a lock is on. It checks the time and the screen several times a second, rests while
 * the screen is off, and leaves two alarms behind: one for the end of the lock and one that
 * restarts this service if it dies.
 */
class LockService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var surface: WindowSurface
    private lateinit var sensor: UsageScreenSensor
    private lateinit var blocker: AppBlocker
    private var blocking = false
    private var running = false
    private var lastUpkeepMs = 0L
    private var lastAction: BlockAction? = null
    private val history = ArrayDeque<String>()

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            check()
            if (running && isScreenOn()) handler.postDelayed(this, CHECK_EVERY_MS)
        }
    }

    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    hub.saveNow()
                    if (blocking) blocker.pause()
                    handler.removeCallbacks(loop)
                }
                Intent.ACTION_SHUTDOWN -> hub.saveNow()
                // Also the first unlock after a restart, when apps become readable.
                else -> wake()
            }
        }
    }

    /** A call starting or ringing takes the cover away without waiting for the next check. */
    private val callEvents = AudioManager.OnModeChangedListener { mode ->
        if (mode != AudioManager.MODE_NORMAL) surface.hideCover()
        if (running) check()
    }

    override fun onCreate() {
        super.onCreate()
        LockNotification.createChannels(this)
        surface = WindowSurface(this, onPeek = { blocker.peek() }, onTestEnd = { hub.toggleTestEnd() })
        sensor = UsageScreenSensor(this)
        blocker = ScreenBlocker(sensor, surface, SystemClock::elapsedRealtime)
        registerReceiver(
            screenEvents,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_USER_UNLOCKED)
                addAction(Intent.ACTION_SHUTDOWN)
            },
            RECEIVER_NOT_EXPORTED,
        )
        getSystemService(AudioManager::class.java).addOnModeChangedListener(mainExecutor, callEvents)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android stops the app if this does not come first, even when there is nothing to do.
        startForeground(
            LockNotification.ID_RUNNING,
            LockNotification.running(this, hub.view.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        when (val status = hub.restore()) {
            is Status.Running -> {
                running = true
                upkeep(status.view)
                wake()
            }
            is Status.Ended -> finish(status)
            Status.NoLock -> finish(null)
        }
        return START_STICKY
    }

    private fun wake() {
        if (!running) return
        handler.removeCallbacks(loop)
        loop.run()
    }

    private fun check() {
        val unlocked = getSystemService(UserManager::class.java).isUserUnlocked
        when (val status = hub.tick(unlocked)) {
            is Status.Running -> {
                if (unlocked && !blocking) {
                    blocker.begin(hub.policy(status.view.allowed))
                    blocking = true
                }
                if (blocking) note(blocker.check())
                surface.update(status.view)
                if (SystemClock.elapsedRealtime() - lastUpkeepMs >= LockRules.SAVE_EVERY_MS) upkeep(status.view)
            }
            is Status.Ended -> finish(status)
            Status.NoLock -> finish(null)
        }
    }

    /** Puts the notification back if it was swiped away, and moves both alarms on. */
    private fun upkeep(view: LockView) {
        lastUpkeepMs = SystemClock.elapsedRealtime()
        LockNotification.showRunning(this, view)
        val alarms = getSystemService(AlarmManager::class.java)
        val endAt = lastUpkeepMs + view.remainingMs
        // Apps set to Unrestricted may use exact alarms without a further permission.
        if (alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endAt, alarm(LockReceiver.ACTION_END))
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endAt, alarm(LockReceiver.ACTION_END))
        }
        alarms.set(AlarmManager.ELAPSED_REALTIME, lastUpkeepMs + RESTART_AFTER_MS, alarm(LockReceiver.ACTION_RESTART))
    }

    private fun alarm(action: String): PendingIntent = PendingIntent.getBroadcast(
        this,
        0,
        Intent(this, LockReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun finish(ended: Status.Ended?) {
        running = false
        stopWork()
        val alarms = getSystemService(AlarmManager::class.java)
        alarms.cancel(alarm(LockReceiver.ACTION_END))
        alarms.cancel(alarm(LockReceiver.ACTION_RESTART))
        if (ended != null) LockNotification.showEnded(this, ended.reason)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopWork() {
        handler.removeCallbacks(loop)
        blocker.end()
        blocking = false
    }

    override fun onDestroy() {
        running = false
        stopWork()
        unregisterReceiver(screenEvents)
        getSystemService(AudioManager::class.java).removeOnModeChangedListener(callEvents)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun isScreenOn() = getSystemService(PowerManager::class.java).isInteractive

    private fun note(action: BlockAction) {
        if (action == lastAction) return
        lastAction = action
        if (history.size >= 40) history.removeFirst()
        history.addLast("${SystemClock.elapsedRealtime()} $action")
    }

    /** For `adb shell dumpsys activity service app.strictlock`. Nothing here leaves the phone. */
    override fun dump(fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        val view = hub.view.value
        writer.println("running=$running remainingMs=${view?.remainingMs} totalMs=${view?.totalMs}")
        writer.println("covering=${surface.isCovering} coversShown=${surface.coversShown}")
        writer.println("screen=${sensor.last}")
        writer.println("roles=${hub.deviceRoles()}")
        history.forEach(writer::println)
    }

    private companion object {
        const val CHECK_EVERY_MS = 250L
        const val RESTART_AFTER_MS = 90_000L
    }
}

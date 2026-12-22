package app.strictlock

import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import app.strictlock.core.ActivityTracker
import app.strictlock.core.CallState
import app.strictlock.core.ScreenEvent
import app.strictlock.core.ScreenEventType
import app.strictlock.core.ScreenRef
import app.strictlock.core.ScreenSensor
import app.strictlock.core.ScreenState
import kotlin.math.abs

/** Reads what is on screen from Usage Access, and whether a call is on from the audio mode. */
class UsageScreenSensor(context: Context) : ScreenSensor {
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val tracker = ActivityTracker()

    /** Usage events carry wall-clock times, so the reading position restarts if the clock moves. */
    private var clockGap = 0L
    private var from = 0L
    private var seenAtFrom = mutableSetOf<ScreenEvent>()

    /** For the service's debug dump. */
    var last: ScreenState? = null
        private set

    init {
        reset()
    }

    override fun reset() {
        tracker.reset()
        clockGap = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        from = System.currentTimeMillis() - LOOK_BACK_MS
        seenAtFrom.clear()
    }

    override fun read(): ScreenState {
        val elapsed = SystemClock.elapsedRealtime()
        if (abs(System.currentTimeMillis() - elapsed - clockGap) > CLOCK_MOVED_MS) reset()
        tracker.feed(newEvents(), elapsed)
        return ScreenState(
            interactive = power.isInteractive,
            keyguardLocked = keyguard.isKeyguardLocked,
            call = callState(),
            resumed = tracker.resumed(),
            floating = tracker.floating(elapsed, FLOATING_AFTER_MS),
            emptyForMs = tracker.emptyForMs(elapsed),
        ).also { last = it }
    }

    private fun callState(): CallState = when (audio.mode) {
        AudioManager.MODE_RINGTONE, AudioManager.MODE_CALL_SCREENING -> CallState.RINGING
        AudioManager.MODE_IN_CALL, AudioManager.MODE_CALL_REDIRECT -> CallState.PHONE
        AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_COMMUNICATION_REDIRECT -> CallState.INTERNET
        else -> CallState.NONE
    }

    private fun newEvents(): List<ScreenEvent> {
        // Null while the phone has not been unlocked since a restart.
        val events: UsageEvents = usage.queryEvents(from, System.currentTimeMillis() + 1_000) ?: return emptyList()
        val fresh = mutableListOf<ScreenEvent>()
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            val type = when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> ScreenEventType.RESUMED
                UsageEvents.Event.ACTIVITY_PAUSED -> ScreenEventType.PAUSED
                UsageEvents.Event.ACTIVITY_STOPPED -> ScreenEventType.STOPPED
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.DEVICE_SHUTDOWN,
                UsageEvents.Event.DEVICE_STARTUP,
                -> ScreenEventType.RESET
                else -> continue
            }
            val item = ScreenEvent(event.timeStamp, type, ScreenRef(event.packageName.orEmpty(), event.className.orEmpty()))
            if (item.atMs < from || item in seenAtFrom) continue
            if (item.atMs > from) {
                from = item.atMs
                seenAtFrom = mutableSetOf()
            }
            seenAtFrom += item
            fresh += item
        }
        return fresh
    }

    private companion object {
        const val LOOK_BACK_MS = 6 * 60 * 60 * 1_000L
        const val CLOCK_MOVED_MS = 2_000L
        const val FLOATING_AFTER_MS = 3_000L
    }
}

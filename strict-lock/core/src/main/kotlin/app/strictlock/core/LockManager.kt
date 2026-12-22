package app.strictlock.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What the screens and the notification show. */
data class LockView(
    val remainingMs: Long,
    val totalMs: Long,
    val endWallMs: Long,
    val canExtendMs: Long,
    /** Null when the test button has not been pressed. */
    val testEndInMs: Long?,
    val allowed: Set<String>,
)

sealed interface StartResult {
    data class Started(val view: LockView) : StartResult
    data object AlreadyRunning : StartResult
    data object BadDuration : StartResult
    data object NotReady : StartResult
    data object CouldNotSave : StartResult
}

sealed interface Status {
    data object NoLock : Status
    data class Running(val view: LockView) : Status
    data class Ended(val reason: EndReason) : Status
}

/**
 * The timer and its safety rules, with no Android code in it.
 *
 * The remaining time only ever comes from [LockClock.elapsedMs]. The wall clock is read for the
 * end time on screen and, after a restart, for the "whichever is smaller" rule.
 */
class LockManager(private val clock: LockClock, private val store: LockStore) {

    private class Active(
        var totalMs: Long,
        var anchorRemainingMs: Long,
        var anchorElapsedMs: Long,
        var plannedEndWallMs: Long,
        var clockChanged: Boolean,
        val clockGapMs: Long,
        val bootCount: Int,
        val allowed: Set<String>,
    ) {
        var lastSavedElapsedMs: Long = Long.MIN_VALUE
        var testEndAtElapsedMs: Long? = null
    }

    private var active: Active? = null

    val isRunning: Boolean get() = active != null

    fun view(): LockView? = active?.let(::viewOf)

    /** [ready] is the first-run checklist. Nothing starts until all of it is done. */
    fun start(durationMs: Long, allowed: Set<String>, ready: Boolean): StartResult {
        if (active != null) return StartResult.AlreadyRunning
        // A saved lock that has not been picked up yet must not be replaced by a shorter one.
        if (store.load() is Loaded.Found) return StartResult.AlreadyRunning
        if (!LockRules.isValidDuration(durationMs)) return StartResult.BadDuration
        if (!ready) return StartResult.NotReady
        val elapsed = clock.elapsedMs()
        val wall = clock.wallMs()
        val lock = Active(
            totalMs = durationMs,
            anchorRemainingMs = durationMs,
            anchorElapsedMs = elapsed,
            plannedEndWallMs = wall + durationMs,
            clockChanged = false,
            clockGapMs = wall - elapsed,
            bootCount = clock.bootCount(),
            allowed = allowed,
        )
        active = lock
        if (!save(lock)) {
            active = null
            store.clear()
            return StartResult.CouldNotSave
        }
        return StartResult.Started(viewOf(lock))
    }

    /** Picks up a saved lock after the app process or the whole phone restarted. */
    fun restore(): Status {
        active?.let { return Status.Running(viewOf(it)) }
        val saved = when (val loaded = store.load()) {
            Loaded.Missing -> return Status.NoLock
            is Loaded.Damaged -> return finish(EndReason.DATA_DAMAGED)
            is Loaded.Found -> loaded.value
        }
        val elapsed = clock.elapsedMs()
        val wall = clock.wallMs()
        val sameBoot = saved.bootCount == clock.bootCount() && elapsed >= saved.savedElapsedMs

        val changed: Boolean
        val remaining: Long
        if (sameBoot) {
            val gapBefore = saved.savedWallMs - saved.savedElapsedMs
            changed = saved.clockChanged || abs((wall - elapsed) - gapBefore) > LockRules.CLOCK_JUMP_MS
            remaining = saved.remainingMs - (elapsed - saved.savedElapsedMs)
        } else {
            // A clock that now reads earlier than the last save was moved back.
            changed = saved.clockChanged || wall < saved.savedWallMs - LockRules.CLOCK_JUMP_MS
            // With a changed clock only the saved time can be trusted. The time the phone has been on
            // since the restart still counts, which also makes up for the moments after the last save.
            remaining = if (changed) saved.remainingMs - elapsed else min(saved.remainingMs, saved.plannedEndWallMs - wall)
        }
        if (remaining <= 0) return finish(EndReason.TIME_UP)

        val lock = Active(
            totalMs = saved.totalMs,
            anchorRemainingMs = min(remaining, saved.remainingMs),
            anchorElapsedMs = elapsed,
            plannedEndWallMs = if (changed) wall + remaining else saved.plannedEndWallMs,
            clockChanged = changed,
            clockGapMs = wall - elapsed,
            bootCount = clock.bootCount(),
            allowed = saved.allowed,
        )
        active = lock
        save(lock)
        return Status.Running(viewOf(lock))
    }

    /** Called several times a second while the screen is on, and at least when it turns on. */
    fun tick(requiredPermissionsHeld: Boolean): Status {
        val lock = active ?: return Status.NoLock
        val elapsed = clock.elapsedMs()
        if (remainingOf(lock, elapsed) <= 0) return finish(EndReason.TIME_UP)
        if (!requiredPermissionsHeld) return finish(EndReason.PERMISSION_LOST)
        lock.testEndAtElapsedMs?.let { if (elapsed >= it) return finish(EndReason.TEST_BUTTON) }

        if (!lock.clockChanged && abs((clock.wallMs() - elapsed) - lock.clockGapMs) > LockRules.CLOCK_JUMP_MS) {
            lock.clockChanged = true
            if (!checkAndSave(lock)) return finish(EndReason.DATA_DAMAGED)
        } else if (elapsed - lock.lastSavedElapsedMs >= saveEvery(lock)) {
            if (!checkAndSave(lock)) return finish(EndReason.DATA_DAMAGED)
        }
        return Status.Running(viewOf(lock))
    }

    /** Longer only. The total, counting what has already passed, stays within three hours. */
    fun extend(addMs: Long): Boolean {
        val lock = active ?: return false
        if (addMs <= 0 || addMs > LockRules.MAX_TOTAL_MS - lock.totalMs) return false
        val elapsed = clock.elapsedMs()
        val remaining = remainingOf(lock, elapsed)
        if (remaining <= 0) return false
        lock.anchorRemainingMs = remaining + addMs
        lock.anchorElapsedMs = elapsed
        lock.totalMs += addMs
        lock.plannedEndWallMs += addMs
        save(lock)
        return true
    }

    /** Stage 1 only. The lock ends by itself once the wait is over. */
    fun requestTestEnd(): Boolean {
        val lock = active ?: return false
        if (lock.testEndAtElapsedMs == null) {
            lock.testEndAtElapsedMs = clock.elapsedMs() + LockRules.TEST_END_WAIT_MS
        }
        return true
    }

    fun cancelTestEnd() {
        active?.testEndAtElapsedMs = null
    }

    /** Extra save for moments such as the screen turning off or the phone shutting down. */
    fun saveNow() {
        active?.let(::save)
    }

    fun finish(reason: EndReason): Status {
        active = null
        store.clear()
        return Status.Ended(reason)
    }

    /** After a clock change the saved time is all a restart can go by, so it is kept fresher. */
    private fun saveEvery(lock: Active) =
        if (lock.clockChanged) LockRules.SAVE_EVERY_AFTER_CLOCK_CHANGE_MS else LockRules.SAVE_EVERY_MS

    private fun remainingOf(lock: Active, elapsed: Long): Long {
        val passed = max(0L, elapsed - lock.anchorElapsedMs)
        return lock.anchorRemainingMs - passed
    }

    private fun viewOf(lock: Active): LockView {
        val elapsed = clock.elapsedMs()
        val remaining = max(0L, remainingOf(lock, elapsed))
        return LockView(
            remainingMs = remaining,
            totalMs = lock.totalMs,
            // Worked out fresh, so the screen stays right even if the clock is moved.
            endWallMs = clock.wallMs() + remaining,
            canExtendMs = LockRules.MAX_TOTAL_MS - lock.totalMs,
            testEndInMs = lock.testEndAtElapsedMs?.let { max(0L, it - elapsed) },
            allowed = lock.allowed,
        )
    }

    /** The stored copy is read before it is replaced, so damage is noticed within 30 seconds. */
    private fun checkAndSave(lock: Active): Boolean {
        if (store.load() !is Loaded.Found) return false
        save(lock)
        return true
    }

    private fun save(lock: Active): Boolean {
        val elapsed = clock.elapsedMs()
        lock.lastSavedElapsedMs = elapsed
        return store.save(
            LockRecord(
                totalMs = lock.totalMs,
                remainingMs = remainingOf(lock, elapsed).coerceIn(0, lock.totalMs),
                plannedEndWallMs = lock.plannedEndWallMs,
                savedElapsedMs = elapsed,
                savedWallMs = clock.wallMs(),
                bootCount = lock.bootCount,
                clockChanged = lock.clockChanged,
                allowed = lock.allowed,
            ),
        )
    }
}

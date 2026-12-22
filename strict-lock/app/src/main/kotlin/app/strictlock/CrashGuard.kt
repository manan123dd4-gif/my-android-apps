package app.strictlock

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import app.strictlock.core.CrashMark
import app.strictlock.core.CrashPolicy
import app.strictlock.core.EndReason
import app.strictlock.core.Loaded

/**
 * Three crashes within five minutes end the lock. The third crash clears it while the app is
 * going down, so nothing depends on the app being able to start again. Android removes the cover
 * together with the process.
 */
object CrashGuard {
    fun install(context: Context, files: LockFiles) {
        val clock = PhoneClock(context)
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val now = CrashMark(clock.bootCount(), clock.elapsedMs())
                val marks = CrashPolicy.recent(saved(files), now.bootCount, now.elapsedMs) + now
                files.crashes.write(CrashPolicy.encode(marks))
                endIfTooMany(files, marks, clock)
            } catch (_: Throwable) {
                // Nothing here may stop the normal crash handling.
            }
            next?.uncaughtException(thread, error)
        }
        try {
            endIfTooMany(files, saved(files) + hangsAndNativeCrashes(context, clock), clock)
        } catch (_: RuntimeException) {
            // The history is extra information. Starting up matters more.
        }
    }

    private fun saved(files: LockFiles) = CrashPolicy.decode(files.crashes.read().orEmpty())

    private fun endIfTooMany(files: LockFiles, marks: List<CrashMark>, clock: PhoneClock) {
        if (!CrashPolicy.tooMany(marks, clock.bootCount(), clock.elapsedMs())) return
        if (files.lock.load() !is Loaded.Missing) {
            files.lock.clear()
            files.writeLastEnd(EndReason.REPEATED_CRASHES)
        }
    }

    /** Ends the handler above cannot see. */
    private fun hangsAndNativeCrashes(context: Context, clock: PhoneClock): List<CrashMark> {
        val history = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, 5)
        return history
            .filter { it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || it.reason == ApplicationExitInfo.REASON_ANR }
            .map { CrashMark(clock.bootCount(), clock.elapsedMs() - (clock.wallMs() - it.timestamp)) }
            .filter { it.elapsedMs > 0 }
    }
}

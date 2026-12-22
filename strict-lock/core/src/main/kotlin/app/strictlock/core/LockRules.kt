package app.strictlock.core

/** Every number the lock depends on, in one place. */
object LockRules {
    const val MINUTE_MS = 60_000L
    const val MIN_TOTAL_MS = 5 * MINUTE_MS
    const val MAX_TOTAL_MS = 180 * MINUTE_MS

    /** How often a running lock is written to storage. */
    const val SAVE_EVERY_MS = 30_000L
    const val SAVE_EVERY_AFTER_CLOCK_CHANGE_MS = 5_000L

    /**
     * The gap between the wall clock and time-since-boot is constant unless someone moves the
     * clock. Small automatic corrections stay under this limit; anything larger is a change.
     */
    const val CLOCK_JUMP_MS = 5_000L

    const val TEST_END_WAIT_MS = 60_000L

    const val CRASH_LIMIT = 3
    const val CRASH_WINDOW_MS = 5 * MINUTE_MS

    fun isValidDuration(ms: Long) = ms in MIN_TOTAL_MS..MAX_TOTAL_MS
}

/** The three readings the timer needs. The Android version is backed by SystemClock. */
interface LockClock {
    /** Milliseconds since boot, including sleep. Never goes backwards while the phone is on. */
    fun elapsedMs(): Long

    /** Wall clock. Only used for display and for the after-restart rule. */
    fun wallMs(): Long

    /** Goes up by one on every restart. */
    fun bootCount(): Int
}

enum class EndReason {
    TIME_UP,
    TEST_BUTTON,
    DATA_DAMAGED,
    PERMISSION_LOST,
    REPEATED_CRASHES,
}

package app.strictlock.core

enum class ScreenEventType { RESUMED, PAUSED, STOPPED, RESET }

data class ScreenEvent(val atMs: Long, val type: ScreenEventType, val ref: ScreenRef)

/**
 * Turns the usage event stream into "what is on screen now".
 *
 * Several screens can be resumed at once (split screen, pop-up view). A screen that is paused but
 * not stopped is still partly visible, which is what picture-in-picture looks like.
 */
class ActivityTracker {
    private class Entry(var resumed: Boolean, var pausedCount: Int, var sinceElapsedMs: Long) {
        /** A stop up to this event time belongs to an older copy of the same screen. */
        var ignoreStopUntilMs: Long = Long.MIN_VALUE
    }

    private val entries = LinkedHashMap<ScreenRef, Entry>()
    private var emptySinceMs: Long? = null

    fun feed(events: List<ScreenEvent>, nowElapsedMs: Long) {
        for (e in events) apply(e, nowElapsedMs)
        if (entries.values.none { it.resumed }) {
            if (emptySinceMs == null) emptySinceMs = nowElapsedMs
        } else {
            emptySinceMs = null
        }
    }

    fun reset() {
        entries.clear()
        emptySinceMs = null
    }

    fun resumed(): List<ScreenRef> = entries.filterValues { it.resumed }.keys.toList()

    /** Paused for a while without being stopped, so probably a floating window. */
    fun floating(nowElapsedMs: Long, atLeastMs: Long): List<ScreenRef> =
        entries.filterValues { !it.resumed && it.pausedCount > 0 && nowElapsedMs - it.sinceElapsedMs >= atLeastMs }
            .keys.toList()

    /** How long nothing at all has been resumed, or 0. */
    fun emptyForMs(nowElapsedMs: Long): Long = emptySinceMs?.let { nowElapsedMs - it } ?: 0L

    private fun apply(e: ScreenEvent, now: Long) {
        if (e.type == ScreenEventType.RESET) {
            entries.clear()
            return
        }
        val entry = entries[e.ref]
        when (e.type) {
            ScreenEventType.RESUMED -> {
                entries.remove(e.ref)
                entries[e.ref] = Entry(true, 0, now).also {
                    if (entry != null && entry.pausedCount > 0) it.ignoreStopUntilMs = e.atMs + OLD_COPY_STOP_MS
                }
            }
            ScreenEventType.PAUSED -> {
                if (entry == null) {
                    entries[e.ref] = Entry(false, 1, now)
                } else {
                    entry.resumed = false
                    entry.pausedCount++
                    entry.sinceElapsedMs = now
                }
            }
            ScreenEventType.STOPPED -> if (entry != null) {
                when {
                    entry.pausedCount > 0 -> entry.pausedCount--
                    entry.resumed && e.atMs <= entry.ignoreStopUntilMs -> entry.ignoreStopUntilMs = Long.MIN_VALUE
                    else -> entry.resumed = false
                }
                if (!entry.resumed && entry.pausedCount == 0) entries.remove(e.ref)
            }
            ScreenEventType.RESET -> Unit
        }
    }

    private companion object {
        const val OLD_COPY_STOP_MS = 5_000L
    }
}

package app.strictlock.core

/** One crash, stamped with time since boot so that moving the clock cannot hide it. */
data class CrashMark(val bootCount: Int, val elapsedMs: Long)

object CrashPolicy {
    fun tooMany(marks: List<CrashMark>, bootCount: Int, nowElapsedMs: Long): Boolean =
        recent(marks, bootCount, nowElapsedMs).size >= LockRules.CRASH_LIMIT

    fun recent(marks: List<CrashMark>, bootCount: Int, nowElapsedMs: Long): List<CrashMark> =
        marks.filter { it.bootCount == bootCount && nowElapsedMs - it.elapsedMs in 0..LockRules.CRASH_WINDOW_MS }

    fun encode(marks: List<CrashMark>): String = marks.joinToString("\n") { "${it.bootCount},${it.elapsedMs}" }

    /** Lines that cannot be read are skipped. A damaged crash log must never cause a crash. */
    fun decode(text: String): List<CrashMark> = text.lines().mapNotNull { line ->
        val parts = line.split(',')
        val boot = parts.getOrNull(0)?.toIntOrNull()
        val at = parts.getOrNull(1)?.toLongOrNull()
        if (boot != null && at != null && parts.size == 2) CrashMark(boot, at) else null
    }
}

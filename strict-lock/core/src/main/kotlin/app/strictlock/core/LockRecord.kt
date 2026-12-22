package app.strictlock.core

import java.util.zip.CRC32

/** What is written to storage while a lock runs. */
data class LockRecord(
    /** Length chosen at the start plus every extension. Never above three hours. */
    val totalMs: Long,
    val remainingMs: Long,
    val plannedEndWallMs: Long,
    val savedElapsedMs: Long,
    val savedWallMs: Long,
    val bootCount: Int,
    /** True once a clock change was seen; it stays true for the rest of the lock. */
    val clockChanged: Boolean,
    /** The allowed list as it was when the lock started. */
    val allowed: Set<String>,
) {
    fun isSane(): Boolean =
        LockRules.isValidDuration(totalMs) &&
            remainingMs in 0..totalMs &&
            savedElapsedMs >= 0 &&
            allowed.all(::isPackageName)

    companion object {
        private val PACKAGE = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")
        fun isPackageName(value: String) = PACKAGE.matches(value)
    }
}

sealed interface Loaded<out T> {
    data object Missing : Loaded<Nothing>
    data class Damaged(val why: String) : Loaded<Nothing>
    data class Found<T>(val value: T) : Loaded<T>
}

/** Plain text with a checksum, so a half-written or edited file is noticed. */
object LockCodec {
    private const val HEADER = "strictlock-lock-1"

    fun encode(r: LockRecord): String = seal(
        HEADER,
        listOf(
            "total" to r.totalMs.toString(),
            "remaining" to r.remainingMs.toString(),
            "plannedEnd" to r.plannedEndWallMs.toString(),
            "savedElapsed" to r.savedElapsedMs.toString(),
            "savedWall" to r.savedWallMs.toString(),
            "boot" to r.bootCount.toString(),
            "clockChanged" to r.clockChanged.toString(),
            "allowed" to r.allowed.sorted().joinToString(","),
        ),
    )

    fun decode(text: String): Loaded<LockRecord> {
        val fields = when (val opened = open(HEADER, text)) {
            is Loaded.Found -> opened.value
            is Loaded.Damaged -> return opened
            Loaded.Missing -> return Loaded.Missing
        }
        return try {
            val record = LockRecord(
                totalMs = fields.getValue("total").toLong(),
                remainingMs = fields.getValue("remaining").toLong(),
                plannedEndWallMs = fields.getValue("plannedEnd").toLong(),
                savedElapsedMs = fields.getValue("savedElapsed").toLong(),
                savedWallMs = fields.getValue("savedWall").toLong(),
                bootCount = fields.getValue("boot").toInt(),
                clockChanged = fields.getValue("clockChanged").toBooleanStrict(),
                allowed = splitList(fields.getValue("allowed")),
            )
            if (record.isSane()) Loaded.Found(record) else Loaded.Damaged("values out of range")
        } catch (e: IllegalArgumentException) {
            Loaded.Damaged("unreadable value")
        } catch (e: NoSuchElementException) {
            Loaded.Damaged("missing value")
        }
    }

    internal fun splitList(value: String): Set<String> =
        value.split(',').filter { it.isNotEmpty() }.toSet()

    internal fun seal(header: String, fields: List<Pair<String, String>>): String {
        val body = buildString {
            append(header).append('\n')
            fields.forEach { (k, v) -> append(k).append('=').append(v).append('\n') }
        }
        return body + "crc=" + checksum(body) + "\n"
    }

    internal fun open(header: String, text: String): Loaded<Map<String, String>> {
        val at = text.lastIndexOf("crc=")
        if (at <= 0) return Loaded.Damaged("no checksum")
        val body = text.substring(0, at)
        if (text.substring(at + 4).trimEnd('\n') != checksum(body)) return Loaded.Damaged("checksum mismatch")
        val lines = body.trimEnd('\n').split('\n')
        if (lines.first() != header) return Loaded.Damaged("unknown format")
        val fields = lines.drop(1).associate { line ->
            val eq = line.indexOf('=')
            if (eq < 0) return Loaded.Damaged("unreadable line")
            line.substring(0, eq) to line.substring(eq + 1)
        }
        return Loaded.Found(fields)
    }

    private fun checksum(body: String): String =
        CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }.value.toString(16).padStart(8, '0')
}

/** Saved list of apps the user allowed, in the same checksummed form. */
object AllowedListCodec {
    private const val HEADER = "strictlock-allowed-1"

    fun encode(packages: Set<String>): String =
        LockCodec.seal(HEADER, listOf("allowed" to packages.sorted().joinToString(",")))

    fun decode(text: String): Loaded<Set<String>> = when (val opened = LockCodec.open(HEADER, text)) {
        is Loaded.Found -> {
            val list = opened.value["allowed"]?.let(LockCodec::splitList)
            if (list != null && list.all(LockRecord::isPackageName)) Loaded.Found(list) else Loaded.Damaged("bad list")
        }
        is Loaded.Damaged -> opened
        Loaded.Missing -> Loaded.Missing
    }
}

interface LockStore {
    fun load(): Loaded<LockRecord>
    /** Returns false when the write failed. */
    fun save(record: LockRecord): Boolean
    fun clear()
}

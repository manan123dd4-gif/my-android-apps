package app.strictlock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodecAndCrashTest {
    private val record = LockRecord(60 * MIN, 50 * MIN, 1_800_000_000_000, 5_000, 1_799_997_000_000, 3, false, setOf(NOTES, SMS))

    @Test fun `lock survives the trip to storage`() {
        assertEquals(Loaded.Found(record), LockCodec.decode(LockCodec.encode(record)))
        val empty = record.copy(allowed = emptySet())
        assertEquals(Loaded.Found(empty), LockCodec.decode(LockCodec.encode(empty)))
    }

    @Test fun `every single changed or missing character is noticed`() {
        val text = LockCodec.encode(record)
        for (i in text.indices.toList().dropLast(1)) {
            val changed = text.replaceRange(i, i + 1, if (text[i] == '7') "8" else "7")
            assertTrue("changed at $i", LockCodec.decode(changed) is Loaded.Damaged)
            assertTrue("cut at $i", LockCodec.decode(text.substring(0, i)) is Loaded.Damaged)
        }
    }

    @Test fun `correct checksum with impossible values is still damaged`() {
        val bad = listOf(
            record.copy(remainingMs = record.totalMs + 1),
            record.copy(remainingMs = -1),
            record.copy(totalMs = 181 * MIN),
            record.copy(allowed = setOf("not a package")),
        )
        bad.forEach { assertTrue(LockCodec.decode(LockCodec.encode(it)) is Loaded.Damaged) }
    }

    @Test fun `random bytes never crash the reader`() {
        val random = java.util.Random(42)
        repeat(2_000) {
            val bytes = ByteArray(random.nextInt(300)).also(random::nextBytes)
            assertTrue(LockCodec.decode(String(bytes, Charsets.UTF_8)) is Loaded.Damaged)
            CrashPolicy.decode(String(bytes, Charsets.UTF_8))
        }
    }

    @Test fun `allowed list survives and damage is noticed`() {
        val text = AllowedListCodec.encode(setOf(NOTES, SMS))
        assertEquals(Loaded.Found(setOf(NOTES, SMS)), AllowedListCodec.decode(text))
        assertTrue(AllowedListCodec.decode(text.replace("notes", "video")) is Loaded.Damaged)
        assertTrue(AllowedListCodec.decode(LockCodec.encode(record)) is Loaded.Damaged)
    }

    @Test fun `three crashes within five minutes are too many`() {
        val t = 1_000_000L
        val marks = listOf(CrashMark(3, t), CrashMark(3, t + 2 * MIN), CrashMark(3, t + 5 * MIN))
        assertTrue(CrashPolicy.tooMany(marks, 3, t + 5 * MIN))
        assertFalse(CrashPolicy.tooMany(marks, 3, t + 5 * MIN + 1))
        assertFalse(CrashPolicy.tooMany(marks.take(2), 3, t + 2 * MIN))
        assertFalse("crashes before a restart do not count", CrashPolicy.tooMany(marks, 4, t + 5 * MIN))
        assertEquals(marks, CrashPolicy.decode(CrashPolicy.encode(marks)))
    }
}

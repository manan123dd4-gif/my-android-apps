package app.strictlock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileLockStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `a lock written by one process is picked up by the next`() {
        val file = File(folder.root, "sub/lock.txt")
        val clock = FakeClock()
        val first = LockManager(clock, FileLockStore(TextFile(file)))
        first.start(30 * MIN, setOf(NOTES), ready = true)
        clock.pass(10 * MIN)
        val second = LockManager(clock, FileLockStore(TextFile(file)))
        assertEquals(20 * MIN, (second.restore() as Status.Running).view.remainingMs)
        second.finish(EndReason.TIME_UP)
        assertTrue(!file.exists())
    }

    @Test fun `empty and cut files count as damaged`() {
        val file = File(folder.root, "lock.txt")
        val store = FileLockStore(TextFile(file))
        file.writeText("")
        assertTrue(store.load() is Loaded.Damaged)
        file.writeText("strictlock-lock-1\ntotal=3")
        assertTrue(store.load() is Loaded.Damaged)
        file.delete()
        assertEquals(Loaded.Missing, store.load())
    }

    @Test fun `failed write is reported`() {
        val blocked = File(folder.newFile("plain-file"), "lock.txt")
        assertEquals(false, TextFile(blocked).write("x"))
    }
}

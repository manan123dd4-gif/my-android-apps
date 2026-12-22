package app.strictlock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockManagerTest {
    private val clock = FakeClock()
    private val store = FakeStore()
    private var manager = LockManager(clock, store)

    /** How long the phone has been on when the lock is picked up, in [FakeClock.reboot]. */
    private val UP = 20_000L

    private fun start(minutes: Long) = manager.start(minutes * MIN, setOf(NOTES), ready = true)
    private fun remaining() = manager.view()!!.remainingMs
    private fun processDies() {
        manager = LockManager(clock, store)
    }

    // --- starting and the timer ---

    @Test fun `only five minutes to three hours can start`() {
        assertEquals(StartResult.BadDuration, start(4))
        assertEquals(StartResult.BadDuration, start(181))
        assertTrue(start(5) is StartResult.Started)
        manager.finish(EndReason.TIME_UP)
        assertTrue(start(180) is StartResult.Started)
    }

    @Test fun `does not start until the checklist is ready`() {
        assertEquals(StartResult.NotReady, manager.start(5 * MIN, emptySet(), ready = false))
        assertFalse(manager.isRunning)
        assertNull(store.text)
    }

    @Test fun `does not start when it cannot be saved`() {
        store.failWrites = true
        assertEquals(StartResult.CouldNotSave, start(5))
        assertFalse(manager.isRunning)
    }

    @Test fun `ends by itself exactly when the time is up`() {
        start(5)
        clock.pass(5 * MIN - 1)
        assertTrue(manager.tick(true) is Status.Running)
        clock.pass(1)
        assertEquals(Status.Ended(EndReason.TIME_UP), manager.tick(true))
        assertNull(store.text)
        assertFalse(manager.isRunning)
    }

    @Test fun `ends after a long sleep with no ticks in between`() {
        start(30)
        clock.pass(400 * MIN)
        assertEquals(Status.Ended(EndReason.TIME_UP), manager.tick(true))
    }

    @Test fun `a second start cannot replace a running or saved lock`() {
        start(60)
        assertEquals(StartResult.AlreadyRunning, start(5))
        processDies()
        assertEquals(StartResult.AlreadyRunning, start(5))
        manager.restore()
        assertEquals(60 * MIN, remaining())
    }

    @Test fun `remaining time never goes up on its own`() {
        start(60)
        var last = remaining()
        repeat(200) { i ->
            when (i % 5) {
                0 -> clock.pass(7_000)
                1 -> clock.wall += 3_600_000
                2 -> clock.wall -= 5_400_000
                3 -> { processDies(); manager.restore() }
                else -> if (i % 20 == 4) { clock.reboot(offMs = 1_000); processDies(); manager.restore() }
            }
            manager.tick(true)
            val now = manager.view()?.remainingMs ?: 0
            assertTrue("went up from $last to $now at step $i", now <= last)
            last = now
        }
    }

    // --- saving ---

    @Test fun `saves every thirty seconds and not more often`() {
        start(10)
        assertEquals(1, store.saves)
        repeat(29) { clock.pass(1_000); manager.tick(true) }
        assertEquals(1, store.saves)
        clock.pass(1_000)
        manager.tick(true)
        assertEquals(2, store.saves)
        val r = store.record()
        assertEquals(10 * MIN - 30_000, r.remainingMs)
        assertEquals(clock.boot, r.bootCount)
        assertEquals(clock.wall + r.remainingMs, r.plannedEndWallMs)
    }

    @Test fun `extending saves at once`() {
        start(10)
        manager.extend(5 * MIN)
        assertEquals(2, store.saves)
        assertEquals(15 * MIN, store.record().remainingMs)
    }

    // --- extending ---

    @Test fun `can extend up to three hours in total and never shorten`() {
        start(170)
        clock.pass(60 * MIN)
        assertFalse(manager.extend(11 * MIN))
        assertFalse(manager.extend(0))
        assertFalse(manager.extend(-5 * MIN))
        assertEquals(110 * MIN, remaining())
        assertTrue(manager.extend(10 * MIN))
        assertEquals(120 * MIN, remaining())
        assertEquals(0, manager.view()!!.canExtendMs)
        assertFalse(manager.extend(1))
    }

    // --- app process restart, same boot ---

    @Test fun `process restart keeps counting time that passed`() {
        start(60)
        clock.pass(10 * MIN)
        manager.tick(true)
        clock.pass(5 * MIN)
        processDies()
        assertTrue(manager.restore() is Status.Running)
        assertEquals(45 * MIN, remaining())
        assertEquals(setOf(NOTES), manager.view()!!.allowed)
    }

    @Test fun `process restart after the end finishes the lock`() {
        start(5)
        clock.pass(6 * MIN)
        processDies()
        assertEquals(Status.Ended(EndReason.TIME_UP), manager.restore())
    }

    @Test fun `nothing saved means no lock`() {
        assertEquals(Status.NoLock, manager.restore())
    }

    // --- phone restart ---

    @Test fun `short restart uses the time left until the planned end`() {
        start(60)
        clock.pass(10 * MIN)
        manager.tick(true)
        clock.reboot(offMs = 2 * MIN, upMs = MIN)
        processDies()
        manager.restore()
        assertEquals(47 * MIN, remaining())
    }

    @Test fun `restart uses the saved time when that is smaller`() {
        start(60)
        clock.pass(10 * MIN)
        manager.tick(true)
        // Planned end is further away than the saved time by a few seconds only, below the change limit.
        clock.boot += 1
        clock.elapsed = 100
        clock.wall -= 3_000
        processDies()
        manager.restore()
        assertEquals(50 * MIN, remaining())
    }

    @Test fun `phone off past the planned end finishes the lock`() {
        start(30)
        clock.reboot(offMs = 31 * MIN)
        processDies()
        assertEquals(Status.Ended(EndReason.TIME_UP), manager.restore())
        assertNull(store.text)
    }

    @Test fun `restart is noticed even if the boot count is stuck`() {
        start(60)
        clock.pass(10 * MIN)
        manager.tick(true)
        clock.reboot(offMs = 0, upMs = 5_000)
        clock.boot -= 1
        processDies()
        manager.restore()
        assertEquals(50 * MIN - 5_000, remaining())
    }

    // --- clock changes ---

    @Test fun `moving the clock while the phone is on changes nothing`() {
        start(60)
        clock.pass(10 * MIN)
        clock.wall += 24 * 60 * MIN
        assertTrue(manager.tick(true) is Status.Running)
        assertEquals(50 * MIN, remaining())
        clock.wall -= 48 * 60 * MIN
        manager.tick(true)
        assertEquals(50 * MIN, remaining())
        assertEquals(clock.wall + 50 * MIN, manager.view()!!.endWallMs)
    }

    @Test fun `clock moved forward then restart uses only the saved time`() {
        start(60)
        clock.pass(10 * MIN)
        clock.wall += 5 * 60 * MIN
        manager.tick(true)
        assertTrue(store.record().clockChanged)
        clock.reboot(offMs = 20 * MIN)
        processDies()
        manager.restore()
        assertEquals(50 * MIN - UP, remaining())
    }

    @Test fun `clock moved back before the last save is noticed after a restart`() {
        start(60)
        clock.pass(10 * MIN)
        manager.tick(true)
        clock.reboot(offMs = MIN)
        clock.wall -= 3 * 60 * MIN
        processDies()
        manager.restore()
        assertEquals(50 * MIN - UP, remaining())
        assertTrue(store.record().clockChanged)
    }

    @Test fun `clock moved while the app was dead is noticed in the same boot`() {
        start(60)
        clock.pass(MIN)
        processDies()
        clock.wall += 60 * MIN
        manager.restore()
        assertEquals(59 * MIN, remaining())
        assertTrue(store.record().clockChanged)
    }

    @Test fun `a second restart after a clock change still uses the saved time`() {
        start(60)
        clock.wall += 5 * 60 * MIN
        manager.tick(true)
        repeat(2) {
            clock.reboot(offMs = 30 * MIN)
            processDies()
            manager.restore()
        }
        assertEquals(60 * MIN - 2 * UP, remaining())
    }

    @Test fun `after a clock change a sudden restart never adds time`() {
        for (lastSecond in 0..40) {
            val c = FakeClock()
            val s = FakeStore()
            val first = LockManager(c, s)
            first.start(60 * MIN, emptySet(), ready = true)
            c.wall += 2 * 60 * MIN
            repeat(60 + lastSecond) { c.pass(1_000); first.tick(true) }
            val shown = first.view()!!.remainingMs
            c.reboot(offMs = 0, upMs = 6_000)
            val second = LockManager(c, s)
            second.restore()
            assertTrue("at $lastSecond", second.view()!!.remainingMs <= shown)
        }
    }

    @Test fun `small automatic clock corrections are not a change`() {
        start(60)
        clock.wall += 4_000
        manager.tick(true)
        manager.saveNow()
        assertFalse(store.record().clockChanged)
    }

    // --- damaged data ---

    @Test fun `damaged file ends the lock on restore`() {
        start(60)
        store.text = store.text!!.replace("remaining=3600000", "remaining=9900000")
        processDies()
        assertEquals(Status.Ended(EndReason.DATA_DAMAGED), manager.restore())
        assertNull(store.text)
    }

    @Test fun `damage during a lock ends it at the next save`() {
        start(60)
        store.text = "garbage"
        clock.pass(30_000)
        assertEquals(Status.Ended(EndReason.DATA_DAMAGED), manager.tick(true))
    }

    @Test fun `a file that disappears during a lock ends it`() {
        start(60)
        store.text = null
        clock.pass(30_000)
        assertEquals(Status.Ended(EndReason.DATA_DAMAGED), manager.tick(true))
    }

    // --- lost permission and the test button ---

    @Test fun `losing a needed permission ends the lock at once`() {
        start(60)
        assertEquals(Status.Ended(EndReason.PERMISSION_LOST), manager.tick(false))
        assertNull(store.text)
        assertFalse(manager.isRunning)
    }

    @Test fun `test button ends the lock after sixty seconds`() {
        start(60)
        manager.requestTestEnd()
        clock.pass(30_000)
        manager.requestTestEnd() // pressing again does not restart the wait
        clock.pass(29_999)
        assertTrue(manager.tick(true) is Status.Running)
        clock.pass(1)
        assertEquals(Status.Ended(EndReason.TEST_BUTTON), manager.tick(true))
    }

    @Test fun `test button can be cancelled`() {
        start(60)
        manager.requestTestEnd()
        manager.cancelTestEnd()
        clock.pass(2 * MIN)
        assertTrue(manager.tick(true) is Status.Running)
        assertNull(manager.view()!!.testEndInMs)
    }
}

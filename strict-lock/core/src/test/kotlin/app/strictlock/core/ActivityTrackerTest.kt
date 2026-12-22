package app.strictlock.core

import app.strictlock.core.ScreenEventType.PAUSED
import app.strictlock.core.ScreenEventType.RESET
import app.strictlock.core.ScreenEventType.RESUMED
import app.strictlock.core.ScreenEventType.STOPPED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityTrackerTest {
    private val tracker = ActivityTracker()
    private val a = ref(NOTES)
    private val b = ref(VIDEO)
    private var t = 0L

    private fun feed(vararg e: Pair<ScreenEventType, ScreenRef>, at: Long = t + 100) {
        t = at
        tracker.feed(e.map { ScreenEvent(at, it.first, it.second) }, at)
    }

    @Test fun `ordinary switch between apps`() {
        feed(RESUMED to a)
        feed(PAUSED to a, RESUMED to b, STOPPED to a)
        assertEquals(listOf(b), tracker.resumed())
        assertTrue(tracker.floating(t + 10_000, 3_000).isEmpty())
    }

    @Test fun `split screen keeps both`() {
        feed(RESUMED to a, RESUMED to b)
        assertEquals(setOf(a, b), tracker.resumed().toSet())
    }

    @Test fun `picture in picture is paused and never stopped`() {
        feed(RESUMED to b)
        feed(PAUSED to b, RESUMED to a)
        assertTrue(tracker.floating(t + 1_000, 3_000).isEmpty())
        assertEquals(listOf(b), tracker.floating(t + 3_000, 3_000))
        feed(STOPPED to b)
        assertTrue(tracker.floating(t + 3_000, 3_000).isEmpty())
    }

    @Test fun `a second copy of the same screen stays resumed when the first stops`() {
        feed(RESUMED to b)
        feed(PAUSED to b, RESUMED to b, STOPPED to b)
        assertEquals(listOf(b), tracker.resumed())
        feed(PAUSED to b, RESUMED to a, STOPPED to b)
        assertEquals(listOf(a), tracker.resumed())
    }

    @Test fun `a crashed app that stops without pausing is forgotten`() {
        feed(RESUMED to b)
        feed(STOPPED to b)
        assertTrue(tracker.resumed().isEmpty())
    }

    @Test fun `counts how long nothing is in front`() {
        feed(RESUMED to a)
        assertEquals(0, tracker.emptyForMs(t))
        feed(PAUSED to a)
        assertEquals(2_000, tracker.emptyForMs(t + 2_000))
        feed(RESUMED to b)
        assertEquals(0, tracker.emptyForMs(t))
    }

    @Test fun `restart of the phone clears everything`() {
        feed(RESUMED to a)
        feed(RESET to ScreenRef("", ""))
        assertTrue(tracker.resumed().isEmpty())
    }
}

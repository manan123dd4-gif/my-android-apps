package app.strictlock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockerTest {
    private val policy = AllowPolicy(ROLES, setOf(NOTES))
    private var now = 10_000L
    private var screen = state(ref(OWN))
    private val log = mutableListOf<String>()
    private var cover = false

    private val blocker: AppBlocker = ScreenBlocker(
        object : ScreenSensor {
            override fun read() = screen
            override fun reset() { log += "reset" }
        },
        object : BlockSurface {
            override fun showCover(ref: ScreenRef, protectedScreen: Boolean) { cover = true; log += "cover" }
            override fun hideCover() { cover = false }
            override fun openFocus() { log += "focus" }
            override fun closeFloating(ref: ScreenRef) { log += "float" }
        },
        { now },
    ).also { it.begin(policy); log.clear() }

    private fun state(vararg refs: ScreenRef, call: CallState = CallState.NONE) =
        ScreenState(interactive = true, keyguardLocked = false, call = call, resumed = refs.toList())

    private fun decide(s: ScreenState) = BlockDecision.decide(s, policy)

    @Test fun `blocked app is covered first and then Focus comes forward`() {
        screen = state(ref(VIDEO))
        blocker.check()
        assertEquals(listOf("cover", "focus"), log)
        screen = state(ref(OWN))
        blocker.check()
        assertFalse(cover)
    }

    @Test fun `home brings Focus back without a cover`() {
        screen = state(ref(HOME))
        blocker.check()
        assertEquals(listOf("focus"), log)
        assertFalse(cover)
    }

    @Test fun `recent apps opened over Focus or an allowed app brings Focus back`() {
        assertTrue(decide(state(ref(OWN), ref(HOME))) is BlockAction.Focus)
        assertTrue(decide(state(ref(NOTES), ref(HOME))) is BlockAction.Focus)
        assertEquals(BlockAction.Clear, decide(state(ref(HOME), ref(NOTES))))
    }

    @Test fun `allowed app is left alone`() {
        screen = state(ref(NOTES))
        assertEquals(BlockAction.Clear, blocker.check())
        assertTrue(log.isEmpty())
    }

    @Test fun `split screen with one blocked half is covered`() {
        assertTrue(decide(state(ref(NOTES), ref(VIDEO))) is BlockAction.CoverAndFocus)
        assertTrue("phone app next to a blocked app", decide(state(ref(PHONE), ref(VIDEO))) is BlockAction.CoverAndFocus)
        assertTrue("pop-up over Focus", decide(state(ref(OWN), ref(VIDEO))) is BlockAction.CoverAndFocus)
    }

    @Test fun `no cover is ever shown during any call`() {
        val screens = listOf(ref(VIDEO), ref(SETTINGS), ref(HOME), ref(PHONE), ref("com.example.incall"), ref(OWN))
        for (call in listOf(CallState.RINGING, CallState.PHONE, CallState.INTERNET)) {
            for (a in screens) for (b in screens) {
                cover = true
                screen = state(a, b, call = call)
                blocker.check()
                assertFalse("$call $a $b", cover)
            }
        }
    }

    @Test fun `call screen is never covered even if the call state is not known`() {
        assertEquals(BlockAction.Clear, decide(state(ref("com.example.incall"), ref(VIDEO))))
        assertEquals(BlockAction.Clear, decide(state(ref(PHONE, "InCallActivity"), ref(VIDEO))))
    }

    @Test fun `nothing is pushed over a ringing call`() {
        assertEquals(BlockAction.Clear, decide(state(ref(VIDEO), call = CallState.RINGING)))
        assertEquals(BlockAction.Clear, decide(state(ref(HOME), call = CallState.RINGING)))
    }

    @Test fun `settings stay closed during calls but without a cover`() {
        assertTrue(decide(state(ref(SETTINGS), call = CallState.PHONE)) is BlockAction.Focus)
        assertTrue(decide(state(ref(SETTINGS), call = CallState.INTERNET)) is BlockAction.Focus)
        assertEquals("may be the call itself", BlockAction.Clear, decide(state(ref(VIDEO), call = CallState.INTERNET)))
    }

    @Test fun `alarm over a blocked app is not covered`() {
        assertEquals(BlockAction.Clear, decide(state(ref("com.example.clock", "AlarmActivity"), ref(VIDEO))))
    }

    @Test fun `lock screen and screen off are left alone`() {
        assertEquals(BlockAction.Clear, decide(state(ref(VIDEO)).copy(keyguardLocked = true)))
        assertEquals(BlockAction.Clear, decide(state(ref(VIDEO)).copy(interactive = false)))
    }

    @Test fun `an app this app cannot see brings Focus back after a moment`() {
        assertEquals(BlockAction.Clear, decide(state().copy(emptyForMs = 1_000)))
        assertTrue(decide(state().copy(emptyForMs = 2_500)) is BlockAction.Focus)
    }

    @Test fun `Focus is not relaunched on every check`() {
        screen = state(ref(VIDEO))
        repeat(3) { blocker.check(); now += 200 }
        assertEquals(1, log.count { it == "focus" })
        now += 700
        blocker.check()
        assertEquals(2, log.count { it == "focus" })
    }

    @Test fun `peek lifts the cover for four seconds and not again for thirty`() {
        screen = state(ref(OWN), ref(VIDEO))
        blocker.check()
        assertTrue(cover)
        assertTrue(blocker.peek())
        now += 3_900
        blocker.check()
        assertFalse(cover)
        now += 200
        blocker.check()
        assertTrue(cover)
        assertFalse(blocker.peek())
        now += 30_000
        assertTrue(blocker.peek())
    }

    @Test fun `peek never opens settings`() {
        screen = state(ref(SETTINGS))
        blocker.peek()
        blocker.check()
        assertTrue(cover)
    }

    @Test fun `floating window is closed at most three times in a row`() {
        screen = state(ref(OWN)).copy(floating = listOf(ref(VIDEO)))
        repeat(10) { blocker.check(); now += 5_000 }
        assertEquals(3, log.count { it == "float" })
        assertFalse(cover)
    }

    @Test fun `ending always removes the cover and stops reacting`() {
        screen = state(ref(VIDEO))
        blocker.check()
        blocker.end()
        assertFalse(cover)
        assertEquals(BlockAction.Clear, blocker.check())
        assertFalse(cover)
    }
}

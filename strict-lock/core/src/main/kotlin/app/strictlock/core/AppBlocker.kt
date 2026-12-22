package app.strictlock.core

/**
 * The one door to the blocking code. The lock service only knows this interface, so blocking can
 * be tested on its own and replaced in a later stage without touching the timer.
 */
interface AppBlocker {
    fun begin(policy: AllowPolicy)

    /** Looks at the screen once and reacts. */
    fun check(): BlockAction

    /** Lifts the cover for a few seconds so a pop-up window can be closed. False if used too recently. */
    fun peek(): Boolean

    /** The screen went off: forget what was on it and take the cover away. */
    fun pause()

    /** Always removes the cover. Safe to call more than once. */
    fun end()
}

enum class CallState {
    NONE,

    /** Any incoming call that is still ringing. */
    RINGING,

    /** A call over the phone network, dialling or connected. */
    PHONE,

    /** A call inside an app such as WhatsApp. */
    INTERNET,
}

data class ScreenState(
    val interactive: Boolean,
    val keyguardLocked: Boolean,
    val call: CallState,
    /** Everything in front, the most recently opened last. */
    val resumed: List<ScreenRef>,
    /** Partly visible for a while: picture-in-picture or similar. */
    val floating: List<ScreenRef> = emptyList(),
    /** How long nothing has been in front as far as this app can see. */
    val emptyForMs: Long = 0,
)

sealed interface BlockAction {
    /** Nothing to do, and no cover may be up. */
    data object Clear : BlockAction

    /** Bring the Focus screen back without a cover. */
    data class Focus(val why: String) : BlockAction

    /** Cover at once, then bring the Focus screen to the front. */
    data class CoverAndFocus(val ref: ScreenRef, val protectedScreen: Boolean) : BlockAction

    /** A blocked app is still showing in a small floating window. */
    data class CloseFloating(val ref: ScreenRef) : BlockAction
}

/** The decision itself: no Android, no state, no side effects. */
object BlockDecision {
    /** Long enough for an allowed app to open, short enough to catch what cannot be seen. */
    const val EMPTY_LIMIT_MS = 2_500L

    fun decide(state: ScreenState, policy: AllowPolicy): BlockAction {
        if (!state.interactive || state.keyguardLocked) return BlockAction.Clear
        // Safety first: nothing is covered or pushed aside while a call rings.
        if (state.call == CallState.RINGING) return BlockAction.Clear

        val verdicts = state.resumed.associateWith(policy::classify)
        if (Verdict.SAFETY in verdicts.values) return BlockAction.Clear

        val protected = verdicts.entries.firstOrNull { it.value == Verdict.PROTECTED }?.key
        val blocked = verdicts.entries.firstOrNull { it.value == Verdict.BLOCKED }?.key

        when (state.call) {
            // The app on screen may be the call itself, so only Settings and uninstall are closed.
            CallState.INTERNET ->
                return if (protected != null) BlockAction.Focus("settings during call") else BlockAction.Clear
            // Never a cover during a call. The Focus screen comes forward and the call goes on.
            CallState.PHONE ->
                return if (protected != null || blocked != null) BlockAction.Focus("blocked app during call") else BlockAction.Clear
            else -> Unit
        }

        if (protected != null) return BlockAction.CoverAndFocus(protected, protectedScreen = true)
        if (blocked != null) return BlockAction.CoverAndFocus(blocked, protectedScreen = false)

        val usable = verdicts.values.any { it == Verdict.OWN || it == Verdict.ALLOWED }
        // The home app also draws the recent apps view, and the app behind it can still count as open.
        val homeInFront = state.resumed.lastOrNull()?.let(verdicts::get) == Verdict.HOME
        if (homeInFront || (!usable && Verdict.HOME in verdicts.values)) return BlockAction.Focus("home screen")
        if (state.resumed.isEmpty() && state.emptyForMs >= EMPTY_LIMIT_MS) return BlockAction.Focus("nothing visible to StrictLock")

        val floating = state.floating.firstOrNull {
            val v = policy.classify(it)
            v == Verdict.BLOCKED || v == Verdict.PROTECTED
        }
        if (usable && floating != null) return BlockAction.CloseFloating(floating)
        return BlockAction.Clear
    }
}

/** Reads the screen. The Android version uses Usage Access. */
interface ScreenSensor {
    fun read(): ScreenState
    fun reset()
}

/** Acts on the screen. The Android version uses WindowManager and startActivity. */
interface BlockSurface {
    fun showCover(ref: ScreenRef, protectedScreen: Boolean)
    fun hideCover()
    fun openFocus()
    fun closeFloating(ref: ScreenRef)
}

class ScreenBlocker(
    private val sensor: ScreenSensor,
    private val surface: BlockSurface,
    private val elapsedMs: () -> Long,
) : AppBlocker {
    private var policy: AllowPolicy? = null
    private var lastFocusAt = NEVER
    private var peekUntil = NEVER
    private var lastPeekAt = NEVER
    private var floatingTries = 0
    private var lastFloatingAt = NEVER

    override fun begin(policy: AllowPolicy) {
        this.policy = policy
        lastFocusAt = NEVER
        peekUntil = NEVER
        lastPeekAt = NEVER
        floatingTries = 0
        lastFloatingAt = NEVER
        sensor.reset()
    }

    override fun check(): BlockAction {
        val policy = policy ?: return BlockAction.Clear
        val now = elapsedMs()
        val action = BlockDecision.decide(sensor.read(), policy)
        when (action) {
            BlockAction.Clear -> surface.hideCover()
            is BlockAction.Focus -> {
                surface.hideCover()
                openFocus(now)
            }
            is BlockAction.CoverAndFocus -> if (now < peekUntil && !action.protectedScreen) {
                surface.hideCover()
            } else {
                surface.showCover(action.ref, action.protectedScreen)
                openFocus(now)
            }
            is BlockAction.CloseFloating -> {
                surface.hideCover()
                if (floatingTries < MAX_FLOATING_TRIES && now - lastFloatingAt >= FLOATING_RETRY_MS) {
                    floatingTries++
                    lastFloatingAt = now
                    surface.closeFloating(action.ref)
                }
            }
        }
        if (action !is BlockAction.CloseFloating && now - lastFloatingAt > FLOATING_FORGET_MS) floatingTries = 0
        return action
    }

    override fun peek(): Boolean {
        val now = elapsedMs()
        if (policy == null || (lastPeekAt != NEVER && now - lastPeekAt < PEEK_EVERY_MS)) return false
        lastPeekAt = now
        peekUntil = now + PEEK_MS
        surface.hideCover()
        return true
    }

    override fun pause() {
        sensor.reset()
        surface.hideCover()
    }

    override fun end() {
        policy = null
        surface.hideCover()
    }

    private fun openFocus(now: Long) {
        if (now - lastFocusAt < FOCUS_RETRY_MS) return
        lastFocusAt = now
        surface.openFocus()
    }

    companion object {
        /** Far enough in the past for every "how long ago" test, without overflowing. */
        private const val NEVER = Long.MIN_VALUE / 4
        const val FOCUS_RETRY_MS = 700L
        const val PEEK_MS = 4_000L
        const val PEEK_EVERY_MS = 30_000L
        const val FLOATING_RETRY_MS = 5_000L
        const val MAX_FLOATING_TRIES = 3
        const val FLOATING_FORGET_MS = 60_000L
    }
}

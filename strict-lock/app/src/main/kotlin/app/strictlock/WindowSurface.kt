package app.strictlock

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.util.Log
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import app.strictlock.core.BlockSurface
import app.strictlock.core.LockView
import app.strictlock.core.ScreenRef

/** Draws the cover and brings the Focus screen forward. Main thread only. */
class WindowSurface(
    private val service: Context,
    private val onPeek: () -> Unit,
    private val onTestEnd: () -> Unit,
) : BlockSurface {
    private val windowContext = service
        .createDisplayContext(service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY))
        .createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val windows = windowContext.getSystemService(WindowManager::class.java)

    private var cover: Cover? = null
    var coversShown = 0
        private set

    val isCovering: Boolean get() = cover != null

    override fun showCover(ref: ScreenRef, protectedScreen: Boolean) {
        cover?.let {
            it.setReason(protectedScreen)
            return
        }
        val next = Cover(protectedScreen)
        try {
            windows.addView(next.root, params())
            cover = next
            coversShown++
            service.hub.view.value?.let(next::update)
        } catch (e: RuntimeException) {
            // The overlay permission can disappear at any moment. The next check ends the lock.
            Log.w(TAG, "Could not show the cover", e)
        }
    }

    override fun hideCover() {
        val old = cover ?: return
        cover = null
        try {
            windows.removeViewImmediate(old.root)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "The cover was already gone", e)
        }
    }

    override fun openFocus() = start(
        Intent(service, FocusActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
    )

    override fun closeFloating(ref: ScreenRef) = start(
        Intent(service, PipCloserActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
    )

    fun update(view: LockView) {
        cover?.update(view)
    }

    private fun start(intent: Intent) {
        try {
            service.startActivity(intent)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not open ${intent.component?.shortClassName}", e)
        }
    }

    private fun params() = LayoutParams(
        LayoutParams.MATCH_PARENT,
        LayoutParams.MATCH_PARENT,
        LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.OPAQUE,
    ).apply {
        title = "StrictLock cover"
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }

    /**
     * Plain views, so the cover appears without waiting for anything to load. It works as a small
     * Focus screen of its own in case the real one cannot get in front of a pop-up window.
     */
    private inner class Cover(protectedScreen: Boolean) {
        private val title = text(24f)
        private val time = text(56f)
        private val until = text(18f)
        private val test = button("") { onTestEnd() }
        val root: LinearLayout = LinearLayout(windowContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BACKGROUND)
            val side = dp(24)
            setPadding(side, side, side, side)
            contentDescription = "StrictLock cover"
            addView(title)
            addView(time)
            addView(until)
            addView(button("Back to Focus") { openFocus() })
            addView(button("Phone") { start(phoneIntent(service)) })
            addView(button("Lift for 4 seconds to close a pop-up window") { onPeek() })
            addView(test)
        }

        init {
            setReason(protectedScreen)
        }

        fun setReason(protectedScreen: Boolean) {
            title.text = if (protectedScreen) "Settings and uninstall are locked" else "This app is locked"
        }

        fun update(view: LockView) {
            time.text = Texts.countdown(view.remainingMs)
            until.text = Texts.until(service, view.endWallMs)
            test.text = Texts.testEndButton(view.testEndInMs)
        }

        private fun text(size: Float) = TextView(windowContext).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }

        private fun button(label: String, onClick: () -> Unit) = Button(windowContext).apply {
            text = label
            isAllCaps = false
            setOnClickListener { _: View -> onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(300), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }

        private fun dp(value: Int): Int =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), windowContext.resources.displayMetrics).toInt()
    }

    private companion object {
        const val TAG = "StrictLock"
        val BACKGROUND = Color.rgb(16, 24, 38)
    }
}

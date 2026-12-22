package app.strictlock

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Rational

/**
 * Android shows one picture-in-picture window at a time. Opening one here for a moment pushes the
 * other app's window out. This one then closes itself and the Focus screen returns.
 */
class PipCloserActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var tried = false

    override fun onResume() {
        super.onResume()
        if (tried) return
        tried = true
        val entered = try {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(1, 1)).build())
        } catch (e: IllegalStateException) {
            false
        }
        handler.postDelayed(::close, if (entered) 1_500L else 0L)
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(inPip, newConfig)
        if (inPip) handler.postDelayed(::close, 300)
    }

    private fun close() {
        if (isFinishing) return
        if (hub.lockSaved()) startActivity(Intent(this, FocusActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finishAndRemoveTask()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

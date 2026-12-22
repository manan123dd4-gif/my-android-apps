package app.strictlock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Starts the lock service again after a restart, an update, or when an alarm finds it missing. */
class LockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!context.hub.runService()) Log.w("StrictLock", "Android refused to start the lock service")
    }

    companion object {
        const val ACTION_END = "app.strictlock.END"
        const val ACTION_RESTART = "app.strictlock.RESTART"
    }
}

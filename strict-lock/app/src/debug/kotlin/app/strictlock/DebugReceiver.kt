package app.strictlock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.io.File

/** Test controls for the emulator script. Debug builds only. */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val hub = context.hub
        resultData = when (intent.getStringExtra("do")) {
            "allow" -> hub.allowedApps.set(intent.getStringExtra("pkg").orEmpty(), true).toString()
            "disallow" -> hub.allowedApps.set(intent.getStringExtra("pkg").orEmpty(), false).toString()
            "start" -> hub.start(intent.getIntExtra("minutes", 5) * 60_000L).toString()
            "extend" -> hub.extend(intent.getIntExtra("minutes", 5) * 60_000L).toString()
            "testend" -> hub.toggleTestEnd().toString()
            "ready" -> Readiness.check(context).toString()
            "state" -> "view=${hub.view.value} lastEnd=${hub.lastEnd}"
            "damage" -> {
                File(context.createDeviceProtectedStorageContext().filesDir, "lock/lock.txt").writeText("damaged")
                "done"
            }
            "crash" -> {
                Handler(Looper.getMainLooper()).postDelayed({ error("crash asked for by the test") }, 200)
                "soon"
            }
            else -> "unknown"
        }
    }
}

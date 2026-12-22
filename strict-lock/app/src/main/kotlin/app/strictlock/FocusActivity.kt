package app.strictlock

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.strictlock.ui.FocusScreen
import app.strictlock.ui.StrictLockTheme

/** The full-screen page shown during a lock. */
class FocusActivity : ComponentActivity() {
    private var readiness by mutableStateOf<Readiness?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val lock by hub.view.collectAsStateWithLifecycle()
            BackHandler { }
            StrictLockTheme(dark = true) {
                lock?.let {
                    FocusScreen(
                        lock = it,
                        readiness = readiness,
                        onPhone = { open(phoneIntent(this)) },
                        onOpen = { pkg -> packageManager.getLaunchIntentForPackage(pkg)?.let(::open) },
                        onExtend = { ms -> hub.extend(ms) },
                        onTestEnd = { hub.toggleTestEnd() },
                    )
                }
            }
            LaunchedEffect(lock == null) {
                if (lock == null && !hub.lockSaved()) finishAndRemoveTask()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        readiness = Readiness.check(this)
        // Also repairs the case where Android stopped the service.
        if (hub.lockSaved()) hub.runService() else finishAndRemoveTask()
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            android.widget.Toast.makeText(this, "That app did not open", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

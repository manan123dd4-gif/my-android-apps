package app.strictlock

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.strictlock.core.StartResult
import app.strictlock.ui.SetupScreen
import app.strictlock.ui.StrictLockTheme

/** Setup: checklist, allowed apps and the timer. It closes itself while a lock is on. */
class MainActivity : ComponentActivity() {
    private var readiness by mutableStateOf<Readiness?>(null)
    private var message by mutableStateOf<String?>(null)

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        readiness = Readiness.check(this)
        // Android stops showing its question after two refusals, so go to the settings page.
        if (!granted) open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        LockNotification.createChannels(this)
        setContent {
            StrictLockTheme {
                SetupScreen(
                    readiness = readiness,
                    message = message,
                    onFix = ::fix,
                    onOpenAppInfo = { open(appPage(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)) },
                    onStart = ::startLock,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (hub.lockSaved()) {
            showFocus()
            return
        }
        readiness = Readiness.check(this)
        message = hub.lastEnd?.let(Texts::ended)
    }

    private fun startLock(durationMs: Long) {
        when (hub.start(durationMs)) {
            is StartResult.Started, StartResult.AlreadyRunning -> showFocus()
            StartResult.NotReady -> readiness = Readiness.check(this)
            StartResult.CouldNotSave -> message = "The lock did not start because it could not be saved. Free some storage and try again."
            StartResult.BadDuration -> message = "Choose between 5 minutes and 3 hours."
        }
    }

    private fun showFocus() {
        hub.runService()
        startActivity(Intent(this, FocusActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun fix(item: ChecklistItem) {
        when (item) {
            ChecklistItem.USAGE -> open(appPage(Settings.ACTION_USAGE_ACCESS_SETTINGS), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            ChecklistItem.OVERLAY -> open(appPage(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            ChecklistItem.NOTIFICATIONS -> askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            ChecklistItem.BATTERY -> open(
                appPage(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS),
                appPage(Settings.ACTION_APPLICATION_DETAILS_SETTINGS),
            )
        }
    }

    private fun appPage(action: String) = Intent(action, Uri.parse("package:$packageName"))

    /** Opens the first page this phone has. */
    private fun open(vararg choices: Intent) {
        for (intent in choices) {
            try {
                startActivity(intent)
                return
            } catch (e: android.content.ActivityNotFoundException) {
                continue
            }
        }
        message = "This phone did not open that settings page. Open Settings, Apps, StrictLock instead."
    }
}

enum class ChecklistItem { USAGE, OVERLAY, NOTIFICATIONS, BATTERY }

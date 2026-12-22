package app.strictlock

import android.content.Context
import android.content.Intent
import app.strictlock.core.AllowPolicy
import app.strictlock.core.AllowedApps
import app.strictlock.core.DeviceRoles
import app.strictlock.core.EndReason
import app.strictlock.core.Loaded
import app.strictlock.core.LockManager
import app.strictlock.core.LockView
import app.strictlock.core.StartResult
import app.strictlock.core.Status
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Joins the timer, the saved files and the screens. Used from the main thread only. */
class LockHub(private val context: Context, private val files: LockFiles) {
    private val manager = LockManager(PhoneClock(context), files.lock)
    val roles = RolesFinder(context)

    private val _view = MutableStateFlow<LockView?>(null)

    /** The running lock, or null. */
    val view: StateFlow<LockView?> = _view

    private var knownRoles: DeviceRoles? = null
    fun deviceRoles(refresh: Boolean = false): DeviceRoles =
        knownRoles?.takeUnless { refresh } ?: roles.find().also { knownRoles = it }

    val allowedApps = AllowedApps(
        roles = { deviceRoles() },
        // A saved lock counts too, so the list is safe before the lock has been picked up again.
        lockRunning = { lockSaved() },
        read = files::readAllowed,
        write = files::writeAllowed,
    )

    val lastEnd: EndReason? get() = files.readLastEnd()

    fun lockSaved(): Boolean = manager.isRunning || files.lock.load() !is Loaded.Missing

    fun policy(allowed: Set<String>): AllowPolicy = AllowPolicy(deviceRoles(refresh = true), allowed, roles::isSystemHelper)

    fun start(durationMs: Long): StartResult {
        val result = manager.start(durationMs, allowedApps.effective(), Readiness.check(context).all)
        if (result is StartResult.Started) {
            files.writeLastEnd(null)
            _view.value = result.view
            if (!runService()) end(EndReason.PERMISSION_LOST)
        }
        return result
    }

    /** Starts the service if a lock is saved. Returns false when Android refused. */
    fun runService(): Boolean = try {
        if (lockSaved()) context.startForegroundService(Intent(context, LockService::class.java))
        true
    } catch (e: IllegalStateException) {
        false
    }

    fun restore(): Status = publish(manager.restore())

    /** Before the first unlock after a restart, permissions cannot be judged, so only time counts. */
    fun tick(userUnlocked: Boolean): Status =
        publish(manager.tick(requiredPermissionsHeld = !userUnlocked || Readiness.canLockWork(context)))

    fun extend(addMs: Long): Boolean = manager.extend(addMs).also { _view.value = manager.view() }

    fun toggleTestEnd() {
        if (manager.view()?.testEndInMs == null) manager.requestTestEnd() else manager.cancelTestEnd()
        _view.value = manager.view()
    }

    fun saveNow() = manager.saveNow()

    private fun end(reason: EndReason) {
        publish(manager.finish(reason))
    }

    private fun publish(status: Status): Status {
        if (status is Status.Ended) files.writeLastEnd(status.reason)
        _view.value = (status as? Status.Running)?.view
        return status
    }
}

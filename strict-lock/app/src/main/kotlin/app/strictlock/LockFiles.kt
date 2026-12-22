package app.strictlock

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import app.strictlock.core.AllowedListCodec
import app.strictlock.core.EndReason
import app.strictlock.core.FileLockStore
import app.strictlock.core.Loaded
import app.strictlock.core.LockClock
import app.strictlock.core.TextFile
import java.io.File

/**
 * Everything StrictLock stores. It sits in device-protected storage, which Android can read
 * right after a restart, so the lock is ready the moment the phone is unlocked.
 */
class LockFiles(context: Context) {
    private val dir = File(context.createDeviceProtectedStorageContext().filesDir, "lock")

    val lock = FileLockStore(TextFile(File(dir, "lock.txt")))
    val crashes = TextFile(File(dir, "crashes.txt"))
    private val allowed = TextFile(File(dir, "allowed.txt"))
    private val lastEnd = TextFile(File(dir, "last-end.txt"))

    fun readAllowed(): Loaded<Set<String>> = allowed.read()?.let(AllowedListCodec::decode) ?: Loaded.Missing
    fun writeAllowed(packages: Set<String>) {
        allowed.write(AllowedListCodec.encode(packages))
    }

    fun readLastEnd(): EndReason? = lastEnd.read()?.let { name -> EndReason.entries.find { it.name == name } }
    fun writeLastEnd(reason: EndReason?) {
        if (reason == null) lastEnd.delete() else lastEnd.write(reason.name)
    }
}

class PhoneClock(private val context: Context) : LockClock {
    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()
    override fun wallMs(): Long = System.currentTimeMillis()
    override fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
}

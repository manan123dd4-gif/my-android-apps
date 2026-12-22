package app.strictlock

import android.app.Application

class StrictLockApp : Application() {
    lateinit var hub: LockHub
        private set

    override fun onCreate() {
        super.onCreate()
        val files = LockFiles(this)
        CrashGuard.install(this, files)
        hub = LockHub(this, files)
    }
}

val android.content.Context.hub: LockHub
    get() = (applicationContext as StrictLockApp).hub

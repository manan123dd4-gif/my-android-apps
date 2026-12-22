package app.strictlock.core

class FakeClock(var elapsed: Long = 1_000_000, var wall: Long = 1_800_000_000_000, var boot: Int = 7) : LockClock {
    override fun elapsedMs() = elapsed
    override fun wallMs() = wall
    override fun bootCount() = boot

    /** Time passes with the phone on. */
    fun pass(ms: Long) {
        elapsed += ms
        wall += ms
    }

    /** The phone is off for [offMs], then has been on for [upMs]. */
    fun reboot(offMs: Long, upMs: Long = 20_000) {
        boot += 1
        wall += offMs + upMs
        elapsed = upMs
    }
}

/** Keeps the encoded text, so every test also goes through the real file format. */
class FakeStore : LockStore {
    var text: String? = null
    var failWrites = false
    var saves = 0

    override fun load(): Loaded<LockRecord> = text?.let(LockCodec::decode) ?: Loaded.Missing
    override fun save(record: LockRecord): Boolean {
        if (failWrites) return false
        text = LockCodec.encode(record)
        saves++
        return true
    }
    override fun clear() {
        text = null
    }
    fun record() = (load() as Loaded.Found).value
}

const val MIN = 60_000L
const val PHONE = "com.example.phone"
const val CONTACTS = "com.example.contacts"
const val SMS = "com.example.sms"
const val NOTES = "com.example.notes"
const val VIDEO = "com.example.video"
const val SETTINGS = "com.example.settings"
const val INSTALLER = "com.example.installer"
const val HOME = "com.example.home"
const val OWN = "app.strictlock"

val ROLES = DeviceRoles(
    ownPackage = OWN,
    dialers = setOf(PHONE),
    contacts = setOf(CONTACTS),
    sms = setOf(SMS),
    callScreens = setOf("com.example.incall"),
    alarms = setOf("com.example.clock"),
    keyboards = setOf("com.example.keyboard"),
    emergency = setOf("com.example.sos"),
    emergencyScreens = setOf(ScreenRef(SETTINGS, "com.example.settings.MedicalInfo")),
    systemUi = setOf("com.android.systemui", "android"),
    permissionPrompts = setOf("com.example.permissions"),
    home = setOf(HOME),
    settings = setOf(SETTINGS),
    installers = setOf(INSTALLER),
)

fun ref(pkg: String, cls: String = "Main") = ScreenRef(pkg, "$pkg.$cls")

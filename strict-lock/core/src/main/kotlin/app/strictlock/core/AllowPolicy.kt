package app.strictlock.core

data class ScreenRef(val pkg: String, val cls: String)

enum class Verdict {
    /** StrictLock itself. */
    OWN,

    /** Calls, alarms, emergency and permission screens. Nothing may ever cover these. */
    SAFETY,

    /** On the allowed list, or a system helper such as the photo picker. */
    ALLOWED,
    HOME,
    BLOCKED,

    /** Settings, app info and uninstall. Blocked even if someone puts them on the list. */
    PROTECTED,
}

/** What the phone says about itself. Filled from system lookups, not from fixed Samsung names. */
data class DeviceRoles(
    val ownPackage: String,
    val dialers: Set<String>,
    val contacts: Set<String>,
    val sms: Set<String>,
    val callScreens: Set<String> = emptySet(),
    val alarms: Set<String> = emptySet(),
    val keyboards: Set<String> = emptySet(),
    val emergency: Set<String> = emptySet(),
    /** Exact emergency screens, so one of them can live inside a blocked package. */
    val emergencyScreens: Set<ScreenRef> = emptySet(),
    val systemUi: Set<String> = emptySet(),
    val permissionPrompts: Set<String> = emptySet(),
    val home: Set<String> = emptySet(),
    val settings: Set<String> = emptySet(),
    val installers: Set<String> = emptySet(),
) {
    /** Shown in setup as switched on and fixed. */
    val alwaysAllowed: Set<String> get() = (dialers + contacts + sms) - settings - installers

    /** Never offered in setup, because allowing one would open the lock. */
    val neverSelectable: Set<String> get() = (settings + installers + home + ownPackage) - (dialers + contacts + sms)
}

class AllowPolicy(
    private val roles: DeviceRoles,
    userAllowed: Set<String>,
    /** True for a system app with no launcher icon, such as the photo or file picker. */
    private val isSystemHelper: (String) -> Boolean = { false },
) {
    private val userAllowed = userAllowed - roles.neverSelectable
    private val always = roles.alwaysAllowed

    fun classify(ref: ScreenRef): Verdict {
        val (pkg, cls) = ref
        return when {
            pkg == roles.ownPackage -> Verdict.OWN
            ref in roles.emergencyScreens -> Verdict.SAFETY
            pkg in roles.permissionPrompts && pkg !in roles.installers ->
                if (MANAGE_PERMISSIONS.any { cls.contains(it, ignoreCase = true) }) Verdict.PROTECTED else Verdict.SAFETY
            pkg in roles.permissionPrompts && PROMPTS.any { cls.contains(it, ignoreCase = true) } -> Verdict.SAFETY
            pkg in roles.settings ->
                if (SETTINGS_SAFE.any { cls.contains(it, ignoreCase = true) }) Verdict.SAFETY else Verdict.PROTECTED
            pkg in roles.installers -> Verdict.PROTECTED
            pkg in roles.callScreens || pkg in roles.alarms || pkg in roles.emergency ||
                pkg in roles.keyboards || pkg in roles.systemUi -> Verdict.SAFETY
            // The phone app also hosts the call screen on some phones.
            pkg in roles.dialers && cls.contains("call", ignoreCase = true) -> Verdict.SAFETY
            pkg in always -> Verdict.ALLOWED
            pkg in roles.home -> Verdict.HOME
            pkg in userAllowed -> Verdict.ALLOWED
            isSystemHelper(pkg) -> Verdict.ALLOWED
            else -> Verdict.BLOCKED
        }
    }

    private companion object {
        val PROMPTS = listOf("GrantPermissions", "RequestRole")
        val MANAGE_PERMISSIONS = listOf("ManagePermission", "AppPermission", "DefaultApp", "SpecialAppAccess", "HandheldDefault")

        /** PIN confirmation for other apps, and the small volume and internet panels. */
        val SETTINGS_SAFE = listOf("ConfirmDeviceCredential", "ConfirmLock", "SettingsPanelActivity")
    }
}

/** The saved list of allowed apps. Refuses every change while a lock runs. */
class AllowedApps(
    private val roles: () -> DeviceRoles,
    private val lockRunning: () -> Boolean,
    private val read: () -> Loaded<Set<String>>,
    private val write: (Set<String>) -> Unit,
) {
    fun chosen(): Set<String> = (read() as? Loaded.Found)?.value.orEmpty() - roles().neverSelectable

    /** What a lock would allow: the user's choice plus phone, contacts and messages. */
    fun effective(): Set<String> = chosen() + roles().alwaysAllowed

    fun set(pkg: String, allowed: Boolean): Boolean {
        val r = roles()
        if (lockRunning() || pkg in r.alwaysAllowed || pkg in r.neverSelectable) return false
        val now = chosen()
        write(if (allowed) now + pkg else now - pkg)
        return true
    }
}

package app.strictlock

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.NameNotFoundException
import android.content.pm.ResolveInfo
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import app.strictlock.core.DeviceRoles
import app.strictlock.core.ScreenRef

/**
 * Asks Android which apps are the phone app, call screen, clock, keyboard and so on.
 *
 * The short name lists are only a second net for parts that cannot be looked up. A name from a
 * list counts only if it is a system app on this phone, so an installed app cannot pose as one.
 */
class RolesFinder(private val context: Context) {
    private val pm = context.packageManager

    fun find(): DeviceRoles {
        val telecom = context.getSystemService(TelecomManager::class.java)
        val dialers = setOfNotNull(telecom?.defaultDialerPackage, telecom?.systemDialerPackage)
        val prompts = activities(Intent("android.content.pm.action.REQUEST_PERMISSIONS")).filter(::isSystem).toSet()
        return DeviceRoles(
            ownPackage = context.packageName,
            dialers = dialers,
            contacts = contacts(),
            sms = setOfNotNull(Telephony.Sms.getDefaultSmsPackage(context)),
            callScreens = callScreens() - dialers,
            alarms = alarms(),
            keyboards = keyboards(),
            emergency = systemOnly(EMERGENCY_NAMES) +
                activities(Intent(ACTION_EMERGENCY_DIAL)).filter(::isSystem).filter { !hasIcon(it) },
            emergencyScreens = emergencyScreens(),
            systemUi = systemOnly(SYSTEM_UI_NAMES) + "android",
            permissionPrompts = prompts,
            home = activities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) - context.packageName -
                settingsPackages(),
            settings = settingsPackages() + systemOnly(SETTINGS_NAMES),
            installers = activities(Intent(Intent.ACTION_DELETE, Uri.parse("package:${context.packageName}")))
                .filter(::isSystem).toSet() + systemOnly(INSTALLER_NAMES),
        )
    }

    /** Photo pickers, file pickers and similar: part of the system, with no icon of their own. */
    fun isSystemHelper(pkg: String): Boolean = isSystem(pkg) && !hasIcon(pkg)

    /** Apps that could remove StrictLock if they were allowed. */
    fun appStores(): Set<String> = activities(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}")))

    private fun contacts(): Set<String> {
        val view = Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS)
        return setOfNotNull(default(view), default(main)).filter(::isSystem).toSet()
            // No default chosen: allow every contacts app that came with the phone.
            .ifEmpty { (activities(view) + activities(main)).filter(::isSystem).toSet() }
    }

    /** The system's own in-call screen. Samsung keeps it in a separate app from the phone app. */
    private fun callScreens(): Set<String> {
        val services = pm.queryIntentServices(
            Intent("android.telecom.InCallService"),
            PackageManager.ResolveInfoFlags.of((PackageManager.GET_META_DATA or DIRECT_BOOT).toLong()),
        )
        return services.map { it.serviceInfo }
            .filter { it.metaData?.getBoolean("android.telecom.IN_CALL_SERVICE_UI", false) == true }
            .map { it.packageName }.filter(::isSystem).toSet() + systemOnly(CALL_NAMES)
    }

    private fun alarms(): Set<String> {
        val clocks = activities(Intent(AlarmClock.ACTION_SHOW_ALARMS))
        val searchApps = activities(Intent(Intent.ACTION_WEB_SEARCH))
        val next = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.showIntent?.creatorPackage
        return (clocks.filter(::isSystem) + listOfNotNull(next).filter { it in clocks }).toSet() - searchApps
    }

    private fun keyboards(): Set<String> {
        val manager = context.getSystemService(InputMethodManager::class.java)
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
        return (manager.enabledInputMethodList.map { it.packageName } + listOfNotNull(current))
            .filter { it.isNotEmpty() }
            // Voice typing lives inside the Google app on many phones, and that app is a browser.
            .minus(activities(Intent(Intent.ACTION_WEB_SEARCH))).toSet()
    }

    private fun emergencyScreens(): Set<ScreenRef> = listOf(ACTION_EMERGENCY_INFO, ACTION_EMERGENCY_DIAL)
        .flatMap(::resolve)
        .map { ScreenRef(it.activityInfo.packageName, it.activityInfo.name) }
        .filter { isSystem(it.pkg) }.toSet()

    private fun settingsPackages(): Set<String> {
        val app = Uri.parse("package:${context.packageName}")
        return listOf(
            Intent(Settings.ACTION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_DATE_SETTINGS),
            Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
        ).flatMap { activities(it) }.filter(::isSystem).toSet()
    }

    private fun resolve(action: String): List<ResolveInfo> = resolve(Intent(action))

    private fun resolve(intent: Intent): List<ResolveInfo> =
        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(DIRECT_BOOT.toLong()))

    private fun activities(intent: Intent): Set<String> = resolve(intent).map { it.activityInfo.packageName }.toSet()

    private fun default(intent: Intent): String? =
        pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            ?.activityInfo?.packageName?.takeIf { it != "android" }

    private fun systemOnly(names: List<String>): Set<String> = names.filter(::isSystem).toSet()

    private fun isSystem(pkg: String): Boolean = try {
        val flags = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0)).flags
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    } catch (e: NameNotFoundException) {
        false
    }

    private fun hasIcon(pkg: String): Boolean = pm.getLaunchIntentForPackage(pkg) != null

    private companion object {
        const val DIRECT_BOOT = PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE
        const val ACTION_EMERGENCY_INFO = "android.telephony.action.EMERGENCY_ASSISTANCE"
        const val ACTION_EMERGENCY_DIAL = "com.android.phone.EmergencyDialer.DIAL"

        val CALL_NAMES = listOf(
            "com.android.phone", "com.android.server.telecom", "com.android.incallui",
            "com.samsung.android.incallui", "com.samsung.android.app.telephonyui",
        )
        val EMERGENCY_NAMES = listOf(
            "com.android.emergency", "com.google.android.apps.safetyhub",
            "com.sec.android.app.safetyassurance", "com.samsung.android.emergency",
            "com.android.cellbroadcastreceiver", "com.google.android.cellbroadcastreceiver",
        )
        val SYSTEM_UI_NAMES = listOf(
            "com.android.systemui", "com.android.intentresolver",
            "com.samsung.android.biometrics.app.setting", "com.android.credentialmanager",
        )
        val SETTINGS_NAMES = listOf(
            "com.android.settings", "com.samsung.android.lool", "com.samsung.android.sm.policy",
            "com.samsung.accessibility", "com.samsung.android.app.routines", "com.samsung.android.forest",
            "com.google.android.apps.wellbeing",
        )
        val INSTALLER_NAMES = listOf("com.android.packageinstaller", "com.google.android.packageinstaller")
    }
}

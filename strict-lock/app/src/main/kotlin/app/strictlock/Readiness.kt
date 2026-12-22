package app.strictlock

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

/** The first-run checklist. A lock cannot start until every line is true. */
data class Readiness(
    val usageAccess: Boolean,
    val overlay: Boolean,
    val notifications: Boolean,
    val batteryUnrestricted: Boolean,
) {
    val all: Boolean get() = usageAccess && overlay && notifications && batteryUnrestricted

    /** Without these two the lock cannot work at all, so losing one ends it. */
    val lockCanWork: Boolean get() = usageAccess && overlay

    companion object {
        fun check(context: Context) = Readiness(
            usageAccess = hasUsageAccess(context),
            overlay = Settings.canDrawOverlays(context),
            notifications = canNotify(context),
            batteryUnrestricted = context.getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName),
        )

        fun canLockWork(context: Context) = hasUsageAccess(context) && Settings.canDrawOverlays(context)

        private fun hasUsageAccess(context: Context): Boolean {
            val mode = context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
            return if (mode == AppOpsManager.MODE_DEFAULT) {
                context.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
            } else {
                mode == AppOpsManager.MODE_ALLOWED
            }
        }

        private fun canNotify(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = manager.getNotificationChannel(LockNotification.CHANNEL_RUNNING)
            return manager.areNotificationsEnabled() && channel?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }
}

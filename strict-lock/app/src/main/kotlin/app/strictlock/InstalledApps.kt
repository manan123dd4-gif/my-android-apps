package app.strictlock

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

data class AppItem(
    val pkg: String,
    val label: String,
    val icon: ImageBitmap,
    val fixed: Boolean,
    /** An app store can uninstall StrictLock, so it gets a warning. */
    val risky: Boolean,
)

object InstalledApps {
    private const val ICON_PX = 128

    /** Every app with an icon in the launcher, except the ones that may never be allowed. */
    fun all(context: Context): List<AppItem> {
        val pm = context.packageManager
        val roles = context.hub.deviceRoles()
        val stores = context.hub.roles.appStores()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val found = pm.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo.packageName }.toSet() + roles.alwaysAllowed
        return (found - roles.neverSelectable)
            .mapNotNull { load(context, it, fixed = it in roles.alwaysAllowed, risky = it in stores) }
            .sortedWith(compareByDescending<AppItem> { it.fixed }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    /** The allowed apps for the Focus screen. The phone app has its own button there. */
    fun openable(context: Context, packages: Set<String>): List<AppItem> =
        (packages - setOfNotNull(phoneIntent(context).`package`)).filter { context.packageManager.getLaunchIntentForPackage(it) != null }
            .mapNotNull { load(context, it, fixed = false, risky = false) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })

    private fun load(context: Context, pkg: String, fixed: Boolean, risky: Boolean): AppItem? = try {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        AppItem(
            pkg = pkg,
            label = pm.getApplicationLabel(info).toString(),
            icon = pm.getApplicationIcon(info).toBitmap(ICON_PX, ICON_PX).asImageBitmap(),
            fixed = fixed,
            risky = risky,
        )
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}

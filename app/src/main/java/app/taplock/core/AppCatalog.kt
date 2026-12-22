package app.taplock.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

data class AppInfo(val packageName: String, val label: String)

/** Installed-app lookups and the list of system packages that must never be blocked. */
object AppCatalog {
    private var essentialsCache: Set<String> = emptySet()
    private var essentialsAt = 0L

    private val alwaysAllowed = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.emergency",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.android.intentresolver",
    )

    fun launchableApps(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }
            .distinctBy { it.first }
            .map { AppInfo(it.first, it.second) }
            .sortedBy { it.label.lowercase() }
    }

    fun label(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }

    fun icon(context: Context, pkg: String): Drawable? = try {
        context.packageManager.getApplicationIcon(pkg)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Packages TapLock never blocks: itself, launchers, keyboards, the dialer and core system UI. */
    fun essentials(context: Context): Set<String> {
        val nowMs = SystemClock.elapsedRealtime()
        if (essentialsCache.isNotEmpty() && nowMs - essentialsAt < 60_000) return essentialsCache
        val pm = context.packageManager
        val set = HashSet<String>(alwaysAllowed)
        set += context.packageName
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(home, 0).forEach { set += it.activityInfo.packageName }
        } catch (_: Exception) {
        }
        set += keyboards(context)
        try {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { set += it }
        } catch (_: Exception) {
        }
        essentialsCache = set
        essentialsAt = nowMs
        return set
    }

    private var keyboardsCache: Set<String> = emptySet()
    private var keyboardsAt = 0L

    /** Packages of enabled on-screen keyboards. */
    fun keyboards(context: Context): Set<String> {
        val nowMs = SystemClock.elapsedRealtime()
        if (keyboardsAt != 0L && nowMs - keyboardsAt < 60_000) return keyboardsCache
        keyboardsCache = try {
            context.getSystemService(InputMethodManager::class.java)
                ?.enabledInputMethodList?.map { it.packageName }?.toSet() ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
        keyboardsAt = nowMs
        return keyboardsCache
    }
}

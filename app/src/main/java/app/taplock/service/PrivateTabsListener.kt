package app.taplock.service

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat

/**
 * Watches for the "Close all Incognito / Private tabs" notification that Chromium browsers and
 * Firefox show while private tabs are open, so TapLock can close them while a profile blocks
 * private browsing. It looks only at those browsers' notifications and stores nothing.
 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

class PrivateTabsListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        connectedAt = System.currentTimeMillis()
        BlockerService.instance?.checkPrivateTabs()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isPrivateTabs(sbn)) BlockerService.instance?.onPrivateTabs(sbn.packageName)
    }

    companion object {
        private const val TAG = "TapLockPrivate"

        @Volatile
        var instance: PrivateTabsListener? = null
            private set

        /** When notification access last connected (e.g. the user just turned it on). */
        @Volatile
        var connectedAt = 0L
            private set

        /** When TapLock last opened its notification-access page in Settings. */
        @Volatile
        var openedSettingsAt = 0L
            private set

        /** Chromium browsers post this notification (tag "incognito_tabs_open", channel "incognito"). */
        private val CHROMIUM = setOf(
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
            "com.brave.browser", "com.microsoft.emmx", "com.vivaldi.browser", "com.kiwibrowser.browser",
        )
        private val FIREFOX = setOf("org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix")

        fun isPrivateTabs(sbn: StatusBarNotification): Boolean = when (sbn.packageName) {
            in CHROMIUM -> sbn.tag == "incognito_tabs_open" || sbn.notification.channelId == "incognito"
            in FIREFOX -> sbn.notification.channelId == "browsing-session"
            else -> false
        }

        /** Browsers that currently have private tabs open (empty without notification access). */
        fun browsersWithPrivateTabs(): Set<String> {
            val listener = instance ?: return emptySet()
            return try {
                listener.activeNotifications.orEmpty().filter(::isPrivateTabs).map { it.packageName }.toSet()
            } catch (e: Exception) {
                emptySet()
            }
        }

        /** Presses [pkg]'s "close private tabs" notification. False if there is none or it failed. */
        fun closePrivateTabs(pkg: String): Boolean {
            val listener = instance ?: return false
            val sbn = try {
                listener.activeNotifications.orEmpty().firstOrNull { it.packageName == pkg && isPrivateTabs(it) }
            } catch (e: Exception) {
                null
            } ?: return false
            val intent = sbn.notification.contentIntent ?: return false
            return try {
                val options = if (Build.VERSION.SDK_INT >= 34) {
                    ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                        .toBundle()
                } else {
                    null
                }
                intent.send(listener, 0, null, null, null, null, options)
                Log.d(TAG, "Closed private tabs in $pkg")
                true
            } catch (e: PendingIntent.CanceledException) {
                Log.w(TAG, "Couldn't close private tabs in $pkg", e)
                false
            }
        }

        fun isEnabled(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        fun openSettings(context: Context) {
            val component = ComponentName(context, PrivateTabsListener::class.java).flattenToString()
            val intent = if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component)
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
            // From an activity, open it in TapLock's own task: Back returns to TapLock, and no
            // older Settings pages (which strict mode guards) sit underneath it.
            val activity = context.findActivity()
            val flags = if (activity == null) Intent.FLAG_ACTIVITY_NEW_TASK else 0
            openedSettingsAt = System.currentTimeMillis()
            try {
                (activity ?: context).startActivity(intent.addFlags(flags))
            } catch (e: Exception) {
                (activity ?: context).startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(flags))
            }
        }
    }
}

package app.taplock.core

/**
 * Which system settings screens strict mode keeps closed. Strict mode guards every settings
 * screen that mentions TapLock (so it can't be switched off or uninstalled), except the ones that
 * can only give TapLock more access: the runtime permission pop-up, and TapLock's own
 * notification-access page while that access is still off.
 */
object StrictGuard {
    enum class Verdict {
        /** Leave the screen (strict mode). */
        GUARD,

        /** Let the user stay: they can only grant access here. */
        ALLOW,

        /** Notification access was just turned on: take the user back to TapLock. */
        GRANTED,
    }

    private const val PERMISSION_POPUP = "GrantPermissionsActivity"
    private const val NOTIFICATION_ACCESS_PAGE = "NotificationAccessDetailsActivity"

    /**
     * Window class names of dialogs and pop-ups. They keep the verdict of the screen under them,
     * so "Allow notification access?" on the access page is fine, while a dialog on any other
     * page stays guarded.
     */
    fun isOverlay(windowClass: String): Boolean =
        windowClass.startsWith("android.widget.") || windowClass.startsWith("android.view.") ||
            windowClass.contains("Dialog") || windowClass.contains("Popup")

    /**
     * [screen] is the class of the settings screen in front (null if unknown, which is guarded).
     * [justGranted] means notification access was turned on in the last few seconds.
     */
    fun verdict(screen: String?, notificationAccessOn: Boolean, justGranted: Boolean): Verdict = when {
        screen == null -> Verdict.GUARD
        screen.endsWith(PERMISSION_POPUP) -> Verdict.ALLOW
        screen.endsWith(NOTIFICATION_ACCESS_PAGE) -> when {
            !notificationAccessOn -> Verdict.ALLOW
            justGranted -> Verdict.GRANTED
            else -> Verdict.GUARD // once it's on, it can't be turned off while strict mode runs
        }
        else -> Verdict.GUARD
    }
}

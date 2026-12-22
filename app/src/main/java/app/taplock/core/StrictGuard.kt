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
     * [screen] is the activity class of the settings screen in front; dialogs and other windows
     * keep the screen under them, so "Allow notification access?" on the access page is fine
     * while a dialog on any other page stays guarded. Null means it isn't known yet: that's
     * guarded, except right after TapLock itself opened the access page ([justOpenedAccessPage]),
     * while Android hasn't said which screen is in front yet.
     * [justGranted] means notification access was turned on in the last few seconds.
     */
    fun verdict(
        screen: String?,
        notificationAccessOn: Boolean,
        justGranted: Boolean,
        justOpenedAccessPage: Boolean = false,
    ): Verdict = when {
        screen == null -> if (justOpenedAccessPage && !notificationAccessOn) Verdict.ALLOW else Verdict.GUARD
        screen.endsWith(PERMISSION_POPUP) -> Verdict.ALLOW
        screen.endsWith(NOTIFICATION_ACCESS_PAGE) -> when {
            !notificationAccessOn -> Verdict.ALLOW
            justGranted -> Verdict.GRANTED
            else -> Verdict.GUARD // once it's on, it can't be turned off while strict mode runs
        }
        else -> Verdict.GUARD
    }
}

package app.taplock.core

import app.taplock.core.StrictGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrictGuardTest {
    private val accessPage = "com.android.settings.Settings\$NotificationAccessDetailsActivity"

    @Test
    fun notificationAccessCanOnlyBeTurnedOn() {
        assertEquals(Verdict.ALLOW, StrictGuard.verdict(accessPage, notificationAccessOn = false, justGranted = false))
        assertEquals(Verdict.GRANTED, StrictGuard.verdict(accessPage, notificationAccessOn = true, justGranted = true))
        assertEquals(Verdict.GUARD, StrictGuard.verdict(accessPage, notificationAccessOn = true, justGranted = false))
    }

    @Test
    fun screensThatCouldTurnTapLockOffStayGuarded() {
        listOf(
            "com.android.settings.Settings\$AccessibilitySettingsActivity",
            "com.android.settings.SubSettings",
            "com.android.settings.applications.InstalledAppDetails",
            "com.android.settings.Settings\$NotificationAccessSettingsActivity",
            "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity",
        ).forEach { screen ->
            assertEquals(screen, Verdict.GUARD, StrictGuard.verdict(screen, notificationAccessOn = false, justGranted = false))
        }
        assertEquals(Verdict.GUARD, StrictGuard.verdict(null, notificationAccessOn = false, justGranted = false))
    }

    @Test
    fun permissionPopupIsAllowed() {
        val popup = "com.android.permissioncontroller.permission.ui.GrantPermissionsActivity"
        assertEquals(Verdict.ALLOW, StrictGuard.verdict(popup, notificationAccessOn = true, justGranted = false))
    }

    @Test
    fun dialogsKeepTheScreenUnderThem() {
        assertTrue(StrictGuard.isOverlay("android.app.AlertDialog"))
        assertTrue(StrictGuard.isOverlay("androidx.appcompat.app.AlertDialog"))
        assertTrue(StrictGuard.isOverlay("android.widget.FrameLayout"))
        assertFalse(StrictGuard.isOverlay(accessPage))
        assertFalse(StrictGuard.isOverlay("com.android.settings.SubSettings"))
    }
}

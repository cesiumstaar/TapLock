package app.taplock.core

import app.taplock.data.AppData
import app.taplock.data.EndReason
import app.taplock.data.KeyType
import app.taplock.data.Profile
import app.taplock.data.StartSource
import app.taplock.data.TimeWindow
import app.taplock.data.UnlockKey
import app.taplock.data.UnlockMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class EngineTest {
    private val zone = ZoneId.of("UTC")
    private val min = 60_000L

    /** 2026-12-21 is a Monday. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private val nfcKey = UnlockKey("k1", "Desk tag", KeyType.NFC, "04A1B2C3")
    private val qrKey = UnlockKey("k2", "Fridge code", KeyType.QR, "taplock://key/abc")

    private fun profile(
        method: UnlockMethod = UnlockMethod.NFC,
        apps: Set<String> = setOf("com.instagram.android", "com.zhiliaoapp.musically"),
        build: Profile.() -> Profile = { this },
    ) = Profile(id = "p1", name = "Work", apps = apps, unlockMethod = method, keys = listOf(nfcKey, qrKey)).build()

    private fun data(p: Profile) = AppData(profiles = listOf(p))

    @Test
    fun manualProfileStartsAndStopsWithButton() {
        var d = data(profile(UnlockMethod.MANUAL))
        val start = Engine.startSession(d, "p1", at(21, 10), zone, StartSource.MANUAL, null)
        assertTrue(start.ok)
        d = start.data
        assertNotNull(Engine.blockingHit(d, "com.instagram.android", at(21, 10, 5), emptySet()))
        val stop = Engine.stopManually(d, "p1", at(21, 11), zone)
        assertTrue(stop.ok)
        assertTrue(stop.data.sessions.isEmpty())
        assertEquals(EndReason.MANUAL, stop.data.history.single().reason)
    }

    @Test
    fun nfcProfileOnlyUnlocksWithItsTag() {
        var d = Engine.startSession(data(profile()), "p1", at(21, 10), zone, StartSource.MANUAL, null).data

        assertFalse(Engine.stopManually(d, "p1", at(21, 10, 1), zone).ok)
        val unknown = Engine.handleScan(d, KeyType.NFC, "DEADBEEF", at(21, 10, 2), zone)
        assertFalse(unknown.ok)
        assertEquals(1, unknown.data.sessions.size)
        // A paired QR code doesn't unlock an NFC-only profile.
        val wrongType = Engine.handleScan(d, KeyType.QR, qrKey.value, at(21, 10, 3), zone)
        assertFalse(wrongType.ok)
        assertEquals(1, wrongType.data.sessions.size)

        val unlock = Engine.handleScan(d, KeyType.NFC, nfcKey.value, at(21, 10, 4), zone)
        assertTrue(unlock.ok)
        d = unlock.data
        assertTrue(d.sessions.isEmpty())
        assertEquals(EndReason.SCAN, d.history.single().reason)
    }

    @Test
    fun scanningInactiveProfileStartsItWithDefaultTimer() {
        val p = profile { copy(defaultTimerMinutes = 30) }
        val out = Engine.handleScan(data(p), KeyType.NFC, nfcKey.value, at(21, 9), zone)
        assertTrue(out.ok)
        val s = out.data.sessions.single()
        assertEquals(StartSource.NFC, s.source)
        assertEquals(at(21, 9, 30), s.endsAt)
        // Timer expiry ends it.
        val after = Engine.tick(out.data, at(21, 9, 30), zone)
        assertTrue(after.sessions.isEmpty())
        assertEquals(EndReason.TIMER, after.history.single().reason)
    }

    @Test
    fun unlockWindowRestrictsWhenScansWork() {
        val p = profile { copy(unlockWindow = TimeWindow(days = (1..7).toSet(), startMinute = 18 * 60, endMinute = 22 * 60)) }
        val d = Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        val tooEarly = Engine.handleScan(d, KeyType.NFC, nfcKey.value, at(21, 12), zone)
        assertFalse(tooEarly.ok)
        assertEquals(1, tooEarly.data.sessions.size)
        assertTrue(tooEarly.message.contains("only be unlocked"))
        val inWindow = Engine.handleScan(d, KeyType.NFC, nfcKey.value, at(21, 19), zone)
        assertTrue(inWindow.ok)
        assertTrue(inWindow.data.sessions.isEmpty())
    }

    @Test
    fun noEarlyUnlockNeedsTimerAndIgnoresScans() {
        val p = profile(UnlockMethod.NONE)
        assertFalse(Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, null).ok)
        val d = Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, 60).data
        assertFalse(Engine.handleScan(d, KeyType.NFC, nfcKey.value, at(21, 9, 10), zone).ok)
        assertFalse(Engine.stopManually(d, "p1", at(21, 9, 10), zone).ok)
        assertTrue(Engine.tick(d, at(21, 10), zone).sessions.isEmpty())
    }

    @Test
    fun scheduleStartsEndsAndRespectsEarlyStop() {
        val p = profile { copy(schedule = TimeWindow(days = setOf(1, 2, 3, 4, 5), startMinute = 9 * 60, endMinute = 17 * 60)) }
        var d = data(p)
        assertTrue(Engine.tick(d, at(21, 8, 59), zone).sessions.isEmpty())

        d = Engine.tick(d, at(21, 9), zone)
        val s = d.sessions.single()
        assertEquals(StartSource.SCHEDULE, s.source)
        assertEquals(at(21, 17), s.endsAt)

        // Unlock early with the tag: the schedule must not restart it until the window closes.
        d = Engine.handleScan(d, KeyType.NFC, nfcKey.value, at(21, 12), zone).data
        assertTrue(d.sessions.isEmpty())
        d = Engine.tick(d, at(21, 12, 1), zone)
        assertTrue(d.sessions.isEmpty())
        assertTrue(Engine.tick(d, at(21, 16, 59), zone).sessions.isEmpty())

        // Next weekday it starts again and ends with the window.
        d = Engine.tick(d, at(22, 9, 1), zone)
        assertEquals(1, d.sessions.size)
        d = Engine.tick(d, at(22, 17), zone)
        assertTrue(d.sessions.isEmpty())
        assertEquals(EndReason.SCHEDULE_END, d.history.last().reason)

        // Not on the weekend (2026-12-26 is a Saturday).
        assertTrue(Engine.tick(d, at(26, 10), zone).sessions.isEmpty())
    }

    @Test
    fun savingInsideScheduleWindowWaitsForNextWindow() {
        val p = profile { copy(schedule = TimeWindow(days = setOf(1, 2, 3, 4, 5), startMinute = 9 * 60, endMinute = 17 * 60)) }
        val saved = Engine.saveProfile(AppData(), p, at(21, 10), zone)
        assertTrue(saved.ok)
        assertTrue(Engine.tick(saved.data, at(21, 10, 1), zone).sessions.isEmpty())
        assertEquals(1, Engine.tick(saved.data, at(22, 9), zone).sessions.size)
    }

    @Test
    fun breaksPauseBlockingAndRunOut() {
        val p = profile { copy(breakAllowanceMinutes = 10, allowMultipleBreaks = false) }
        var d = Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        d = Engine.startBreak(d, "p1", at(21, 9, 30)).data
        assertNull(Engine.blockingHit(d, "com.instagram.android", at(21, 9, 35), emptySet()))
        d = Engine.tick(d, at(21, 9, 40), zone)
        assertFalse(d.sessions.single().onBreak)
        assertNotNull(Engine.blockingHit(d, "com.instagram.android", at(21, 9, 41), emptySet()))
        assertFalse(Engine.canStartBreak(d.profile("p1")!!, d.sessions.single(), at(21, 9, 41)))
    }

    @Test
    fun multipleBreaksShareTheAllowance() {
        val p = profile { copy(breakAllowanceMinutes = 10, allowMultipleBreaks = true) }
        var d = Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        d = Engine.startBreak(d, "p1", at(21, 9, 0)).data
        d = Engine.endBreak(d, "p1", at(21, 9, 4)).data
        val s = d.sessions.single()
        assertEquals(6 * min, Engine.breakRemainingMs(p, s, at(21, 9, 5)))
        assertTrue(Engine.canStartBreak(p, s, at(21, 9, 5)))
    }

    @Test
    fun temporaryOpensAreLimited() {
        val p = profile { copy(tempOpenCount = 2, tempOpenMinutes = 5) }
        var d = Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        val ig = "com.instagram.android"
        d = Engine.useTempOpen(d, "p1", ig, at(21, 9, 10)).data
        assertNull(Engine.blockingHit(d, ig, at(21, 9, 12), emptySet()))
        assertNotNull(Engine.blockingHit(d, "com.zhiliaoapp.musically", at(21, 9, 12), emptySet()))
        assertNotNull(Engine.blockingHit(d, ig, at(21, 9, 16), emptySet()))
        d = Engine.useTempOpen(d, "p1", ig, at(21, 9, 20)).data
        assertFalse(Engine.useTempOpen(d, "p1", ig, at(21, 9, 30)).ok)
    }

    @Test
    fun emergencyUnblocksAreRationedAndRefill() {
        val p = profile()
        var d = Engine.refreshEmergency(data(p), at(1, 0))
        repeat(3) { i ->
            d = Engine.startSession(d, "p1", at(21, 9 + i), zone, StartSource.MANUAL, null).data
            val out = Engine.emergencyUnblock(d, at(21, 9 + i, 30), zone)
            assertTrue(out.ok)
            d = out.data
        }
        assertEquals(0, d.emergency.remaining)
        d = Engine.startSession(d, "p1", at(21, 13), zone, StartSource.MANUAL, null).data
        assertFalse(Engine.emergencyUnblock(d, at(21, 14), zone).ok)
        // Four weeks after the period started it refills.
        val later = at(1, 0) + 28L * 24 * 60 * min
        assertTrue(Engine.emergencyUnblock(d, later, zone).ok)
    }

    @Test
    fun allowModeBlocksEverythingButSelectedAndEssentials() {
        val p = profile(UnlockMethod.MANUAL, apps = setOf("com.spotify.music")) { copy(allowMode = true) }
        val d = Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        val essentials = setOf("com.google.android.apps.nexuslauncher")
        assertNull(Engine.blockingHit(d, "com.spotify.music", at(21, 9, 1), essentials))
        assertNull(Engine.blockingHit(d, "com.google.android.apps.nexuslauncher", at(21, 9, 1), essentials))
        assertNotNull(Engine.blockingHit(d, "com.reddit.frontpage", at(21, 9, 1), essentials))
    }

    @Test
    fun websitesMatchSubdomains() {
        val p = profile(UnlockMethod.MANUAL, apps = emptySet()) { copy(domains = listOf("youtube.com")) }
        val d = Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        val chrome = "com.android.chrome"
        assertNotNull(Engine.domainHit(d, "youtube.com/watch?v=x", chrome, at(21, 9, 1)))
        assertNotNull(Engine.domainHit(d, "https://music.youtube.com/", chrome, at(21, 9, 1)))
        assertNotNull(Engine.domainHit(d, "m.youtube.com", chrome, at(21, 9, 1)))
        assertNull(Engine.domainHit(d, "notyoutube.com", chrome, at(21, 9, 1)))
        assertNull(Engine.domainHit(d, "search youtube", chrome, at(21, 9, 1)))
    }

    @Test
    fun normalizeDomain() {
        assertEquals("youtube.com", Engine.normalizeDomain("https://www.YouTube.com/watch?v=1"))
        assertEquals("reddit.com", Engine.normalizeDomain("reddit.com:443/r/all"))
        assertNull(Engine.normalizeDomain("not a domain"))
        assertNull(Engine.normalizeDomain("localhost"))
    }

    @Test
    fun activeProfilesAreLocked() {
        val d = Engine.startSession(data(profile()), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        assertFalse(Engine.saveProfile(d, profile(UnlockMethod.MANUAL), at(21, 9, 1), zone).ok)
        assertFalse(Engine.deleteProfile(d, "p1").ok)
    }

    @Test
    fun lockedProfilesOnlyAcceptMoreBlocks() {
        val p = profile { copy(domains = listOf("reddit.com")) }
        val d = Engine.startSession(data(p), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        val t = at(21, 9, 5)

        // Adding an app and a website (and renaming) is fine, and the session keeps running.
        val added = Engine.saveProfile(d, p.copy(name = "Deep work", apps = p.apps + "com.x", domains = p.domains + "https://www.YouTube.com/"), t, zone)
        assertTrue(added.message, added.ok)
        assertEquals(setOf("com.instagram.android", "com.zhiliaoapp.musically", "com.x"), added.data.profile("p1")!!.apps)
        assertEquals(listOf("reddit.com", "youtube.com"), added.data.profile("p1")!!.domains)
        assertEquals(1, added.data.sessions.size)

        // Removing anything, or loosening any other setting, is refused.
        assertFalse(Engine.saveProfile(d, p.copy(apps = setOf("com.instagram.android")), t, zone).ok)
        assertFalse(Engine.saveProfile(d, p.copy(domains = emptyList()), t, zone).ok)
        assertFalse(Engine.saveProfile(d, p.copy(unlockMethod = UnlockMethod.MANUAL), t, zone).ok)
        assertFalse(Engine.saveProfile(d, p.copy(keys = p.keys + UnlockKey("k9", "New", KeyType.QR, "x")), t, zone).ok)
        assertFalse(Engine.saveProfile(d, p.copy(unlockWindow = null, breakAllowanceMinutes = 30), t, zone).ok)

        // In allow mode the list is what stays usable, so only removals are additions to the block.
        val allow = profile { copy(allowMode = true) }
        val d2 = Engine.startSession(data(allow), "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        assertTrue(Engine.saveProfile(d2, allow.copy(apps = setOf("com.instagram.android")), t, zone).ok)
        assertFalse(Engine.saveProfile(d2, allow.copy(apps = allow.apps + "com.x"), t, zone).ok)
    }

    @Test
    fun overrideKeysEndOrEditAnythingForFiveMinutes() {
        val override = UnlockKey("o1", "Drawer tag", KeyType.NFC, "04FFEE01")
        val universal = UnlockKey("u1", "Safe code", KeyType.QR, "taplock://key/universal")
        // Unlocks only on Fridays, and the "Rest" profile can't be ended early at all.
        val work = profile {
            copy(overrideKeys = listOf(override), unlockWindow = TimeWindow(days = setOf(5), startMinute = 0, endMinute = 22 * 60))
        }
        val rest = Profile(id = "p2", name = "Rest", apps = setOf("com.x"), unlockMethod = UnlockMethod.NONE, defaultTimerMinutes = 60)
        var d = AppData(profiles = listOf(work, rest))
        d = Engine.startSession(d, "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        d = Engine.startSession(d, "p2", at(21, 9), zone, StartSource.MANUAL, 60).data
        val t = at(21, 9, 10) // Monday

        // Normal rules hold: wrong day, and "Rest" has no early unlock.
        assertFalse(Engine.handleScan(d, KeyType.NFC, nfcKey.value, t, zone).ok)
        assertFalse(Engine.stopManually(d, "p2", t, zone).ok)

        // The profile's override key opens a pass for that profile only; it starts and stops nothing by itself.
        val scanned = Engine.handleScan(d, KeyType.NFC, "04FFEE01", t, zone)
        assertTrue(scanned.ok)
        assertEquals(2, scanned.data.sessions.size)
        assertTrue(Engine.overrideCovers(scanned.data, "p1", t))
        assertFalse(Engine.overrideCovers(scanned.data, "p2", t))
        // While covered, the profile can be fully edited and turned off despite the unlock window.
        assertTrue(Engine.saveProfile(scanned.data, work.copy(apps = emptySet(), domains = listOf("x.com"), unlockWindow = null), t, zone).ok)
        val off = Engine.stopManually(scanned.data, "p1", t, zone)
        assertTrue(off.message, off.ok)
        assertEquals(EndReason.OVERRIDE, off.data.history.last().reason)

        // The pass runs out after 5 minutes.
        val later = Engine.tick(scanned.data, t + 5 * min, zone)
        assertNull(later.overridePass)
        assertFalse(Engine.overrideUnlock(later, "p1", t + 5 * min, zone).ok)

        // A universal key can't be added while profiles run...
        assertFalse(Engine.setMasterKeys(d, listOf(universal), t).ok)
        // ...but once there, it covers every profile.
        val withUniversal = d.copy(settings = d.settings.copy(masterKeys = listOf(universal)))
        val all = Engine.handleScan(withUniversal, KeyType.QR, universal.value, t, zone)
        assertTrue(Engine.overrideCovers(all.data, "p2", t))
        val allOff = Engine.overrideUnlockAll(all.data, t, zone)
        assertTrue(allOff.data.sessions.isEmpty())

        // An override key can't also be an unlock key.
        assertFalse(Engine.validate(work.copy(overrideKeys = listOf(nfcKey))).isEmpty())
    }

    @Test
    fun privateBrowsingBlockFollowsTheSession() {
        val chrome = "com.android.chrome"
        val p = profile(UnlockMethod.MANUAL) { copy(apps = emptySet(), blockPrivateBrowsing = true, breakAllowanceMinutes = 10) }
        assertTrue(Engine.validate(p).isEmpty()) // blocking private tabs alone is enough
        var d = data(p)
        assertNull(Engine.privateBrowsingHit(d, chrome, at(21, 9)))
        d = Engine.startSession(d, "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        assertNotNull(Engine.privateBrowsingHit(d, chrome, at(21, 9, 1)))
        // Not during a break.
        val onBreak = Engine.startBreak(d, "p1", at(21, 9, 2)).data
        assertNull(Engine.privateBrowsingHit(onBreak, chrome, at(21, 9, 3)))
        // While on, it can be switched on (stricter) but not off.
        assertFalse(Engine.saveProfile(d, p.copy(blockPrivateBrowsing = false), at(21, 9, 4), zone).ok)
        val off = data(profile(UnlockMethod.MANUAL))
        val running = Engine.startSession(off, "p1", at(21, 9), zone, StartSource.MANUAL, null).data
        assertTrue(Engine.saveProfile(running, profile(UnlockMethod.MANUAL).copy(blockPrivateBrowsing = true), at(21, 9, 4), zone).ok)
    }

    @Test
    fun randomNfcIdsAreRejected() {
        assertTrue(Engine.isRandomNfcUid("0803BB5E")) // bank/transit card style random ID
        assertFalse(Engine.isRandomNfcUid("04A1B2C3D4E580")) // NTAG 7-byte UID
        assertFalse(Engine.isRandomNfcUid("A1B2C3D4")) // fixed 4-byte UID
        val bad = profile { copy(keys = listOf(UnlockKey("k9", "NFC tag 1", KeyType.NFC, "0803BB5E"))) }
        assertTrue(Engine.validate(bad).any { it.contains("changes its ID") })
        // A profile whose only key can never match must not lock you in.
        assertFalse(Engine.startSession(data(bad), "p1", at(21, 9), zone, StartSource.MANUAL, null).ok)
    }

    @Test
    fun validationRequiresMatchingKeys() {
        val noKeys = profile(UnlockMethod.QR) { copy(keys = listOf(nfcKey)) }
        assertTrue(Engine.validate(noKeys).any { it.contains("QR") })
        assertTrue(Engine.validate(profile(UnlockMethod.NFC_OR_QR)).isEmpty())
        val noneNoTimer = profile(UnlockMethod.NONE)
        assertFalse(Engine.validate(noneNoTimer).isEmpty())
        assertTrue(Engine.validate(noneNoTimer.copy(defaultTimerMinutes = 60)).isEmpty())
    }
}

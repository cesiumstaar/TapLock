package app.taplock.core

import app.taplock.data.AppData
import app.taplock.data.EndReason
import app.taplock.data.Profile
import app.taplock.data.SessionRecord
import app.taplock.data.UrgeCount
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class UrgesTest {
    private val zone = ZoneId.of("UTC")

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun date(day: Int) = LocalDate.of(2026, 12, day)

    private val social = Profile(
        id = "p1", name = "Social",
        apps = setOf("com.instagram.android", "com.zhiliaoapp.musically"),
    )

    private fun ranOn(day: Int) = SessionRecord("p1", "Social", at(day, 9), at(day, 17), EndReason.TIMER)

    @Test
    fun tiersFollowTotalUrges() {
        // 0 / 1–5 / 6–10 / 11–20 / 21–50 / 51+
        val levels = listOf(0, 1, 5, 6, 10, 11, 20, 21, 50, 51, 500).map { Urges.tierFor(it).level }
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5), levels)
        assertEquals(Urges.TIERS.indices.toList(), Urges.TIERS.map { it.level })
        assertEquals(listOf("0 urges", "1–5 urges", "6–10 urges", "11–20 urges", "21–50 urges", "51+ urges"), (0..5).map { Urges.describe(it) })

        // Custom limits: 0 / 1–2 / 3–4 / 5–8 / 9–15 / 16+.
        val mine = listOf(2, 4, 8, 15)
        assertEquals(listOf(1, 2, 3, 4, 5), listOf(2, 3, 8, 15, 16).map { Urges.tierFor(it, mine).level })
        assertEquals("16+ urges", Urges.describe(5, mine))
        // Nonsense limits fall back to the defaults.
        assertEquals(1, Urges.tierFor(5, listOf(10, 5, 20, 50)).level)
    }

    @Test
    fun recordCountsPerDayProfileAndTarget() {
        var d = AppData(profiles = listOf(social))
        repeat(3) { d = Urges.record(d, "p1", "com.instagram.android", at(21, 10), zone) }
        d = Urges.record(d, "p1", "com.zhiliaoapp.musically", at(21, 11), zone)
        d = Urges.record(d, "p1", Urges.webTarget("reddit.com"), at(21, 12), zone)
        d = Urges.record(d, "p1", "com.instagram.android", at(22, 9), zone)

        assertEquals(4, d.urges.size)
        assertEquals(5, Urges.count(d, date(21), "p1"))
        assertEquals(3, Urges.count(d, date(21), "p1", "com.instagram.android"))
        assertEquals(1, Urges.count(d, date(22)))
        assertEquals(4, Urges.countRange(d, date(15), date(22), target = "com.instagram.android"))
        assertEquals(
            listOf("com.instagram.android" to 4, "com.zhiliaoapp.musically" to 1, "web:reddit.com" to 1),
            Urges.topTargets(d, date(15), date(22), "p1"),
        )
        assertEquals("reddit.com", Urges.domainOf("web:reddit.com"))
    }

    @Test
    fun oldUrgesArePruned() {
        val old = UrgeCount("2025-01-01", "p1", "com.instagram.android", 7)
        val d = Urges.record(AppData(urges = listOf(old)), "p1", "com.instagram.android", at(21, 10), zone)
        assertEquals(listOf("2026-12-21"), d.urges.map { it.date })
    }

    @Test
    fun itemsCountAppsAndSitesOrWhatAllowModeBlocked() {
        val blockList = social.copy(domains = listOf("reddit.com"))
        assertEquals(3, Urges.items(AppData(profiles = listOf(blockList)), date(21), "p1", null))
        assertEquals(1, Urges.items(AppData(profiles = listOf(blockList)), date(21), "p1", "com.instagram.android"))

        val allowList = social.copy(allowMode = true)
        var d = AppData(profiles = listOf(allowList))
        assertEquals(1, Urges.items(d, date(21), "p1", null)) // never divides by zero
        d = Urges.record(d, "p1", "com.a", at(21, 10), zone)
        d = Urges.record(d, "p1", "com.b", at(21, 10), zone)
        d = Urges.record(d, "p1", "com.b", at(21, 11), zone)
        assertEquals(2, Urges.items(d, date(21), "p1", null))
    }

    @Test
    fun streaksSkipDaysTheProfileWasOff() {
        // Ran Mon 21, Sun 20, Fri 18 with no urges; off on Sat 19; 8 urges on Thu 17.
        var d = AppData(profiles = listOf(social), history = listOf(ranOn(21), ranOn(20), ranOn(18)))
        repeat(8) { d = Urges.record(d, "p1", "com.instagram.android", at(17, 10), zone) }
        val now = at(21, 20)

        assertEquals(3, Urges.streak(d, "p1", null, maxLevel = 0, now, zone))
        assertEquals(3, Urges.streak(d, "p1", null, maxLevel = 1, now, zone))

        // One urge on Sunday ends the Unbothered streak but not the Locked In one.
        d = Urges.record(d, "p1", "com.instagram.android", at(20, 15), zone)
        assertEquals(1, Urges.streak(d, "p1", null, maxLevel = 0, now, zone))
        assertEquals(3, Urges.streak(d, "p1", null, maxLevel = 1, now, zone))
        assertEquals(Urges.TIERS[1], Urges.tier(d, date(20), "p1", null))

        // A bad day today resets everything.
        repeat(6) { d = Urges.record(d, "p1", "com.zhiliaoapp.musically", at(21, 19), zone) }
        assertEquals(0, Urges.streak(d, "p1", null, maxLevel = 1, now, zone))
    }

    @Test
    fun todayDoesNotBreakTheStreakBeforeTheProfileRuns() {
        val d = AppData(profiles = listOf(social), history = listOf(ranOn(20), ranOn(19)))
        assertEquals(2, Urges.streak(d, "p1", null, maxLevel = 0, at(21, 8), zone))
    }
}

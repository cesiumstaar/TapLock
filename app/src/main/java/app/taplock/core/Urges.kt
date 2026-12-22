package app.taplock.core

import app.taplock.data.AppData
import app.taplock.data.UrgeCount
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Urge tracking: every time TapLock has to block something you tried to open counts as one urge.
 * Counts are kept per day, per profile and per target (an app package, or "web:<domain>").
 */
object Urges {
    private const val KEEP_DAYS = 400L
    private const val STREAK_LOOKBACK_DAYS = 366

    data class Tier(val level: Int, val name: String, val emoji: String, val description: String)

    val TIERS = listOf(
        Tier(0, "Unbothered", "👑", "Zero urges"),
        Tier(1, "Locked In", "🔒", "Under 1 urge per app"),
        Tier(2, "Lowkey Tempted", "👀", "1–2 urges per app"),
        Tier(3, "Slipping", "🫠", "2–4 urges per app"),
        Tier(4, "Down Bad", "😩", "4–10 urges per app"),
        Tier(5, "Cooked", "💀", "10+ urges per app"),
    )

    /** Tier for [urges] spread over [items] apps/websites (urges per item: 0, <1, <2, <4, <10, 10+). */
    fun tierFor(urges: Int, items: Int): Tier {
        if (urges <= 0) return TIERS[0]
        val perItem = urges.toDouble() / items.coerceAtLeast(1)
        return when {
            perItem < 1 -> TIERS[1]
            perItem < 2 -> TIERS[2]
            perItem < 4 -> TIERS[3]
            perItem < 10 -> TIERS[4]
            else -> TIERS[5]
        }
    }

    /** Target used for blocked private / incognito tabs. */
    const val PRIVATE_TARGET = "private:tabs"

    fun webTarget(domain: String) = "web:$domain"
    fun isWeb(target: String) = target.startsWith("web:")
    fun domainOf(target: String) = target.removePrefix("web:")

    fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun record(data: AppData, profileId: String, target: String, now: Long, zone: ZoneId): AppData {
        val date = day(now, zone).toString()
        var found = false
        val updated = data.urges.map {
            if (it.date == date && it.profileId == profileId && it.target == target) {
                found = true
                it.copy(count = it.count + 1)
            } else it
        }
        val all = if (found) updated else updated + UrgeCount(date, profileId, target, 1)
        val cutoff = day(now, zone).minusDays(KEEP_DAYS).toString()
        return data.copy(urges = all.filter { it.date >= cutoff })
    }

    /** Urges on [date], optionally only for one profile and/or one target. */
    fun count(data: AppData, date: LocalDate, profileId: String? = null, target: String? = null): Int {
        val d = date.toString()
        return data.urges.filter {
            it.date == d && (profileId == null || it.profileId == profileId) && (target == null || it.target == target)
        }.sumOf { it.count }
    }

    fun countRange(data: AppData, from: LocalDate, to: LocalDate, profileId: String? = null, target: String? = null): Int {
        val a = from.toString()
        val b = to.toString()
        return data.urges.filter {
            it.date >= a && it.date <= b && (profileId == null || it.profileId == profileId) && (target == null || it.target == target)
        }.sumOf { it.count }
    }

    /**
     * How many apps/websites the tier is measured against. A single target is 1; a profile is its
     * apps + websites (in allow mode, the number of different things it actually blocked that day).
     */
    fun items(data: AppData, date: LocalDate, profileId: String?, target: String?): Int {
        if (target != null) return 1
        val profiles = if (profileId == null) data.profiles else listOfNotNull(data.profile(profileId))
        return profiles.sumOf { p ->
            if (p.allowMode) {
                data.urges.filter { it.date == date.toString() && it.profileId == p.id }.map { it.target }.distinct().size
            } else {
                p.apps.size + p.domains.size + if (p.blockPrivateBrowsing) 1 else 0
            }
        }.coerceAtLeast(1)
    }

    fun tier(data: AppData, date: LocalDate, profileId: String?, target: String?): Tier =
        tierFor(count(data, date, profileId, target), items(data, date, profileId, target))

    /** Whether the profile (or any profile, if null) was on at some point during [date]. */
    fun activeOn(data: AppData, date: LocalDate, profileId: String?, now: Long, zone: ZoneId): Boolean {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val past = data.history.any { (profileId == null || it.profileId == profileId) && it.startedAt < end && it.endedAt > start }
        val running = data.sessions.any { (profileId == null || it.profileId == profileId) && it.startedAt < end && now > start }
        val hadUrges = count(data, date, profileId) > 0
        return past || running || hadUrges
    }

    /**
     * Consecutive days, ending today, with a tier at or below [maxLevel] (0 = Unbothered only).
     * Days the profile wasn't on are skipped: they neither break nor extend the streak.
     * Today only counts once it qualifies; a bad today breaks the streak.
     */
    fun streak(data: AppData, profileId: String?, target: String?, maxLevel: Int, now: Long, zone: ZoneId): Int {
        var streak = 0
        var date = day(now, zone)
        repeat(STREAK_LOOKBACK_DAYS) {
            if (activeOn(data, date, profileId, now, zone)) {
                if (tier(data, date, profileId, target).level <= maxLevel) streak++ else return streak
            }
            date = date.minusDays(1)
        }
        return streak
    }

    /** Targets with at least one urge in the range, most urges first. */
    fun topTargets(data: AppData, from: LocalDate, to: LocalDate, profileId: String?): List<Pair<String, Int>> {
        val a = from.toString()
        val b = to.toString()
        return data.urges.filter { it.date >= a && it.date <= b && (profileId == null || it.profileId == profileId) }
            .groupBy { it.target }
            .map { (target, list) -> target to list.sumOf { it.count } }
            .sortedByDescending { it.second }
    }
}

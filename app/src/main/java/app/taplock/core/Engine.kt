package app.taplock.core

import app.taplock.data.AppData
import app.taplock.data.EndReason
import app.taplock.data.KeyType
import app.taplock.data.OverridePass
import app.taplock.data.Profile
import app.taplock.data.Session
import app.taplock.data.SessionRecord
import app.taplock.data.StartSource
import app.taplock.data.UnlockKey
import app.taplock.data.UnlockMethod
import java.time.ZoneId
import java.util.UUID

/** Result of an action: the new state, whether it succeeded, and a message for the user. */
data class Outcome(val data: AppData, val ok: Boolean, val message: String)

/** The profile + session responsible for blocking something right now. */
/** [domain] is the profile's blocked-website entry that matched, for website hits. */
data class BlockHit(val profile: Profile, val session: Session, val domain: String? = null)

/**
 * All TapLock rules as pure functions of (state, time). No Android dependencies,
 * so everything here is unit-testable.
 */
object Engine {
    const val EMERGENCY_UNBLOCKS_PER_PERIOD = 3
    private const val MINUTE = 60_000L
    const val OVERRIDE_PASS_MINUTES = 5
    private const val WEEK = 7 * 24 * 60 * MINUTE
    private const val HISTORY_LIMIT = 1000

    // ---------------------------------------------------------------- sessions

    fun startSession(
        data: AppData,
        profileId: String,
        now: Long,
        zone: ZoneId,
        source: StartSource,
        timerMinutes: Int?,
    ): Outcome {
        val profile = data.profile(profileId) ?: return Outcome(data, false, "Profile not found")
        if (data.session(profileId) != null) return Outcome(data, false, "${profile.name} is already on")
        if (!hasUsableKey(profile)) {
            return Outcome(data, false, "${profile.name} has no working key to unlock it — edit the profile first")
        }

        val scheduleEnd = profile.schedule
            ?.takeIf { TimeWindows.contains(it, now, zone) }
            ?.let { TimeWindows.currentEnd(it, now, zone) }
        val timerEnd = timerMinutes?.takeIf { it > 0 }?.let { now + it * MINUTE }
        val endsAt = when (source) {
            StartSource.SCHEDULE -> scheduleEnd
            else -> timerEnd
        }
        if (profile.unlockMethod == UnlockMethod.NONE && endsAt == null) {
            return Outcome(data, false, "${profile.name} has no early unlock, so it needs a timer")
        }
        val session = Session(
            id = UUID.randomUUID().toString(),
            profileId = profileId,
            startedAt = now,
            endsAt = endsAt,
            source = source,
        )
        return Outcome(data.copy(sessions = data.sessions + session), true, "${profile.name} is on")
    }

    /** Why the user can't end this session right now, or null if they can. */
    fun earlyStopBlocker(profile: Profile, now: Long, zone: ZoneId, viaScan: KeyType?): String? {
        val method = profile.unlockMethod
        if (viaScan == null && method != UnlockMethod.MANUAL) {
            return when (method) {
                UnlockMethod.NONE -> "${profile.name} can't be ended early"
                UnlockMethod.NFC -> "Tap your NFC tag to unlock ${profile.name}"
                UnlockMethod.QR -> "Scan your QR code to unlock ${profile.name}"
                else -> "Scan your NFC tag or QR code to unlock ${profile.name}"
            }
        }
        if (viaScan != null && !method.acceptsScan(viaScan)) {
            return if (method == UnlockMethod.NONE) "${profile.name} can't be ended early"
            else "${profile.name} can't be unlocked with ${if (viaScan == KeyType.NFC) "an NFC tag" else "a QR code"}"
        }
        val window = profile.unlockWindow
        if (window != null && !TimeWindows.contains(window, now, zone)) {
            return "${profile.name} can only be unlocked ${TimeWindows.describe(window)}"
        }
        return null
    }

    fun stopManually(data: AppData, profileId: String, now: Long, zone: ZoneId): Outcome {
        val profile = data.profile(profileId) ?: return Outcome(data, false, "Profile not found")
        val session = data.session(profileId) ?: return Outcome(data, false, "${profile.name} isn't on")
        if (overrideCovers(data, profileId, now)) return overrideUnlock(data, profileId, now, zone)
        earlyStopBlocker(profile, now, zone, viaScan = null)?.let { return Outcome(data, false, it) }
        return Outcome(endSession(data, session, now, zone, EndReason.MANUAL), true, "${profile.name} is off")
    }

    fun endSession(data: AppData, session: Session, now: Long, zone: ZoneId, reason: EndReason): AppData {
        val profile = data.profile(session.profileId)
        val breakMs = session.breakUsedMs + (session.breakStartedAt?.let { now - it } ?: 0L)
        val record = SessionRecord(
            profileId = session.profileId,
            profileName = profile?.name ?: "Deleted profile",
            startedAt = session.startedAt,
            endedAt = now,
            reason = reason,
            breakMs = breakMs,
        )
        // If the user ends a session early while its schedule window is open, keep the
        // schedule from immediately starting it again until the window closes.
        val userEnded = reason == EndReason.MANUAL || reason == EndReason.SCAN ||
            reason == EndReason.EMERGENCY || reason == EndReason.OVERRIDE
        val profiles = if (profile != null && userEnded && profile.schedule != null &&
            TimeWindows.contains(profile.schedule, now, zone)
        ) {
            val until = TimeWindows.currentEnd(profile.schedule, now, zone)
            data.profiles.map { if (it.id == profile.id) it.copy(scheduleSuppressedUntil = until) else it }
        } else data.profiles

        return data.copy(
            profiles = profiles,
            sessions = data.sessions.filterNot { it.id == session.id },
            history = (data.history + record).takeLast(HISTORY_LIMIT),
        )
    }

    // ---------------------------------------------------------------- scanning

    /**
     * A key was scanned. Override keys (a profile's, or a universal one) open an override pass;
     * unlock keys toggle every profile they are paired with.
     */
    fun handleScan(data: AppData, type: KeyType, value: String, now: Long, zone: ZoneId): Outcome {
        val code = value.trim()
        val universal = matches(data.settings.masterKeys, type, code)
        val overrideFor = data.profiles.filter { matches(it.overrideKeys, type, code) }.map { it.id }.toSet()
        if (universal || overrideFor.isNotEmpty()) return grantOverride(data, universal, overrideFor, now)
        val matches = data.profiles.filter { p -> p.keys.any { it.type == type && it.value == code } }
        if (matches.isEmpty()) {
            val what = if (type == KeyType.NFC) "NFC tag" else "code"
            return Outcome(data, false, "This $what isn't paired with any profile")
        }
        var d = data
        var anyOk = false
        val messages = mutableListOf<String>()
        val source = if (type == KeyType.NFC) StartSource.NFC else StartSource.QR
        for (p in matches) {
            val session = d.session(p.id)
            if (session != null) {
                val blocker = earlyStopBlocker(p, now, zone, viaScan = type)
                if (blocker != null) {
                    messages += blocker
                } else {
                    d = endSession(d, session, now, zone, EndReason.SCAN)
                    messages += "${p.name} unlocked"
                    anyOk = true
                }
            } else {
                val out = startSession(d, p.id, now, zone, source, p.defaultTimerMinutes)
                d = out.data
                messages += out.message
                anyOk = anyOk || out.ok
            }
        }
        return Outcome(d, anyOk, messages.joinToString("\n"))
    }

    // ---------------------------------------------------------------- override keys

    private fun matches(keys: List<UnlockKey>, type: KeyType, code: String) =
        keys.any { it.type == type && it.value == code }

    /** Whether an override pass currently lets [profileId] be ended or edited freely. */
    fun overrideCovers(data: AppData, profileId: String, now: Long): Boolean {
        val pass = data.overridePass ?: return false
        return now < pass.until && (pass.all || profileId in pass.profileIds)
    }

    fun overrideActive(data: AppData, now: Long): Boolean = data.overridePass.let { it != null && now < it.until }

    /** Opens (or widens) the override pass after an override key was scanned. Never starts anything. */
    private fun grantOverride(data: AppData, all: Boolean, profileIds: Set<String>, now: Long): Outcome {
        val current = data.overridePass?.takeIf { now < it.until }
        val pass = OverridePass(
            until = now + OVERRIDE_PASS_MINUTES * MINUTE,
            all = all || current?.all == true,
            profileIds = profileIds + current?.profileIds.orEmpty(),
        )
        val what = if (pass.all) "any profile" else pass.profileIds.mapNotNull { data.profile(it)?.name }.joinToString(" and ")
        return Outcome(
            data.copy(overridePass = pass),
            true,
            "Override key: for $OVERRIDE_PASS_MINUTES minutes you can turn off or edit $what",
        )
    }

    /** Ends [profileId] under an override pass, whatever its unlock method, window or timer. */
    fun overrideUnlock(data: AppData, profileId: String, now: Long, zone: ZoneId): Outcome {
        val p = data.profile(profileId) ?: return Outcome(data, false, "Profile not found")
        val s = data.session(profileId) ?: return Outcome(data, false, "${p.name} isn't on")
        if (!overrideCovers(data, profileId, now)) return Outcome(data, false, "Scan an override key first")
        return Outcome(endSession(data, s, now, zone, EndReason.OVERRIDE), true, "${p.name} is off")
    }

    fun overrideUnlockAll(data: AppData, now: Long, zone: ZoneId): Outcome {
        var d = data
        val names = mutableListOf<String>()
        for (s in data.sessions) {
            if (!overrideCovers(data, s.profileId, now)) continue
            d = endSession(d, s, now, zone, EndReason.OVERRIDE)
            names += data.profile(s.profileId)?.name ?: continue
        }
        return if (names.isEmpty()) Outcome(data, false, "Nothing to turn off")
        else Outcome(d, true, "${names.joinToString(", ")} turned off")
    }

    fun endOverride(data: AppData): AppData = data.copy(overridePass = null)

    /** Replaces the universal override keys. Adding one needs every profile off, or a universal pass. */
    fun setMasterKeys(data: AppData, keys: List<UnlockKey>, now: Long): Outcome {
        val adds = keys.any { k -> !matches(data.settings.masterKeys, k.type, k.value) }
        val free = data.sessions.isEmpty() || data.overridePass.let { it != null && it.all && now < it.until }
        if (adds && !free) {
            return Outcome(data, false, "Turn off running profiles (or scan a universal key) before adding a universal key")
        }
        return Outcome(data.copy(settings = data.settings.copy(masterKeys = keys)), true, if (adds) "Universal key added" else "Removed")
    }

    // ---------------------------------------------------------------- breaks

    fun breakRemainingMs(profile: Profile, session: Session, now: Long): Long {
        val running = session.breakStartedAt?.let { now - it } ?: 0L
        return (profile.breakAllowanceMinutes * MINUTE - session.breakUsedMs - running).coerceAtLeast(0)
    }

    fun canStartBreak(profile: Profile, session: Session, now: Long): Boolean =
        profile.breakAllowanceMinutes > 0 && !session.onBreak &&
            (profile.allowMultipleBreaks || session.breaksTaken == 0) &&
            breakRemainingMs(profile, session, now) > 0

    fun startBreak(data: AppData, profileId: String, now: Long): Outcome {
        val p = data.profile(profileId) ?: return Outcome(data, false, "Profile not found")
        val s = data.session(profileId) ?: return Outcome(data, false, "${p.name} isn't on")
        if (!canStartBreak(p, s, now)) return Outcome(data, false, "No break time left")
        val updated = s.copy(breakStartedAt = now, breaksTaken = s.breaksTaken + 1)
        return Outcome(replace(data, updated), true, "Break started")
    }

    fun endBreak(data: AppData, profileId: String, now: Long): Outcome {
        val s = data.session(profileId) ?: return Outcome(data, false, "Not on")
        val started = s.breakStartedAt ?: return Outcome(data, false, "Not on a break")
        val p = data.profile(profileId)
        val allowance = (p?.breakAllowanceMinutes ?: 0) * MINUTE
        val used = (s.breakUsedMs + (now - started)).coerceAtMost(allowance)
        return Outcome(replace(data, s.copy(breakStartedAt = null, breakUsedMs = used)), true, "Break over")
    }

    // ---------------------------------------------------------------- temporary opens

    fun tempOpensLeft(profile: Profile, session: Session): Int =
        (profile.tempOpenCount - session.tempOpensUsed).coerceAtLeast(0)

    fun useTempOpen(data: AppData, profileId: String, pkg: String, now: Long): Outcome {
        val p = data.profile(profileId) ?: return Outcome(data, false, "Profile not found")
        val s = data.session(profileId) ?: return Outcome(data, false, "${p.name} isn't on")
        if (tempOpensLeft(p, s) <= 0) return Outcome(data, false, "No temporary opens left")
        val updated = s.copy(
            tempOpensUsed = s.tempOpensUsed + 1,
            tempPackage = pkg,
            tempUntil = now + p.tempOpenMinutes * MINUTE,
        )
        return Outcome(replace(data, updated), true, "Unlocked for ${p.tempOpenMinutes} min")
    }

    // ---------------------------------------------------------------- emergency

    fun refreshEmergency(data: AppData, now: Long): AppData {
        val e = data.emergency
        return when {
            e.periodStart == 0L -> data.copy(emergency = e.copy(periodStart = now))
            now >= e.periodStart + e.periodWeeks * WEEK ->
                data.copy(emergency = e.copy(remaining = EMERGENCY_UNBLOCKS_PER_PERIOD, periodStart = now))
            else -> data
        }
    }

    fun emergencyResetAt(data: AppData): Long =
        data.emergency.periodStart + data.emergency.periodWeeks * WEEK

    fun emergencyUnblock(data: AppData, now: Long, zone: ZoneId): Outcome {
        var d = refreshEmergency(data, now)
        if (d.emergency.remaining <= 0) return Outcome(d, false, "No emergency unblocks left")
        if (d.sessions.isEmpty()) return Outcome(d, false, "Nothing is blocked right now")
        for (s in d.sessions.toList()) d = endSession(d, s, now, zone, EndReason.EMERGENCY)
        d = d.copy(emergency = d.emergency.copy(remaining = d.emergency.remaining - 1))
        return Outcome(d, true, "Everything is unblocked")
    }

    fun setEmergencyPeriod(data: AppData, weeks: Int, now: Long): AppData =
        data.copy(emergency = data.emergency.copy(periodWeeks = weeks.coerceIn(1, 12), periodStart = now))

    // ---------------------------------------------------------------- clock

    /** Ends expired sessions/breaks and starts scheduled sessions. Call often. */
    fun tick(data: AppData, now: Long, zone: ZoneId): AppData {
        var d = data
        if (d.overridePass.let { it != null && now >= it.until }) d = endOverride(d)
        for (s in d.sessions.toList()) {
            val p = d.profile(s.profileId)
            when {
                p == null -> d = endSession(d, s, now, zone, EndReason.DELETED)
                s.endsAt != null && now >= s.endsAt -> d = endSession(
                    d, s, now, zone,
                    if (s.source == StartSource.SCHEDULE) EndReason.SCHEDULE_END else EndReason.TIMER,
                )
                s.onBreak && breakRemainingMs(p, s, now) <= 0 -> d = endBreak(d, p.id, now).data
                s.tempPackage != null && now >= s.tempUntil ->
                    d = replace(d, s.copy(tempPackage = null, tempUntil = 0))
            }
        }
        for (p in d.profiles) {
            val schedule = p.schedule ?: continue
            if (d.session(p.id) != null) continue
            if (now < p.scheduleSuppressedUntil) continue
            if (!TimeWindows.contains(schedule, now, zone)) continue
            d = startSession(d, p.id, now, zone, StartSource.SCHEDULE, null).data
        }
        return d
    }

    // ---------------------------------------------------------------- blocking

    /** Which session (if any) blocks [pkg] right now. [essentials] are never blocked. */
    fun blockingHit(data: AppData, pkg: String, now: Long, essentials: Set<String>): BlockHit? {
        if (pkg in essentials) return null
        for (s in data.sessions) {
            val p = data.profile(s.profileId) ?: continue
            if (s.onBreak) continue
            if (s.tempPackage == pkg && now < s.tempUntil) continue
            if (s.endsAt != null && now >= s.endsAt) continue
            val listed = pkg in p.apps
            if (if (p.allowMode) !listed else listed) return BlockHit(p, s)
        }
        return null
    }

    /** Which session (if any) blocks the website [host] opened in [browserPkg]. */
    fun domainHit(data: AppData, host: String, browserPkg: String, now: Long): BlockHit? {
        val h = normalizeDomain(host) ?: return null
        for (s in data.sessions) {
            val p = data.profile(s.profileId) ?: continue
            if (s.onBreak) continue
            if (s.tempPackage == browserPkg && now < s.tempUntil) continue
            if (s.endsAt != null && now >= s.endsAt) continue
            val match = p.domains.firstOrNull { d -> h == d || h.endsWith(".$d") }
            if (match != null) return BlockHit(p, s, match)
        }
        return null
    }

    /** The session (if any) that blocks private / incognito tabs in [browserPkg] right now. */
    fun privateBrowsingHit(data: AppData, browserPkg: String, now: Long): BlockHit? {
        for (s in data.sessions) {
            val p = data.profile(s.profileId) ?: continue
            if (!p.blockPrivateBrowsing || s.onBreak) continue
            if (s.tempPackage == browserPkg && now < s.tempUntil) continue
            if (s.endsAt != null && now >= s.endsAt) continue
            return BlockHit(p, s)
        }
        return null
    }

    fun strictActive(data: AppData): Boolean =
        data.sessions.any { s -> data.profile(s.profileId)?.strictMode == true }

    /** "https://www.YouTube.com/watch?v=1" -> "youtube.com"; null if it doesn't look like a domain. */
    fun normalizeDomain(input: String): String? {
        var s = input.trim().lowercase()
        if (s.isEmpty() || s.contains(' ')) return null
        s = s.substringAfter("://")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        s = s.removePrefix("www.").removePrefix("m.").trimEnd('.')
        if (!s.contains('.') || s.startsWith('.')) return null
        if (!s.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        return s
    }

    /**
     * ISO 14443-3: a 4-byte NFC UID starting with 0x08 is a random ID that changes on every tap
     * (bank/transit cards, ID badges, phones). It can't work as a key.
     */
    fun isRandomNfcUid(uidHex: String): Boolean = uidHex.isEmpty() || (uidHex.length == 8 && uidHex.startsWith("08"))

    /** False if the unlock method needs a key but none of the paired keys can ever match. */
    fun hasUsableKey(p: Profile): Boolean {
        val needed = p.unlockMethod.needsKeyType
        if (needed.isEmpty()) return true
        return p.keys.any { it.type in needed && !(it.type == KeyType.NFC && isRandomNfcUid(it.value)) }
    }

    // ---------------------------------------------------------------- profiles

    /** Problems that prevent saving [p], or empty if it's valid. */
    fun validate(p: Profile): List<String> {
        val problems = mutableListOf<String>()
        if (p.name.isBlank()) problems += "Give the profile a name"
        if (!p.allowMode && p.apps.isEmpty() && p.domains.isEmpty() && !p.blockPrivateBrowsing) {
            problems += "Pick at least one app or website to block"
        }
        val needed = p.unlockMethod.needsKeyType
        if (needed.isNotEmpty() && p.keys.none { it.type in needed }) {
            problems += when (p.unlockMethod) {
                UnlockMethod.NFC -> "Pair at least one NFC tag"
                UnlockMethod.QR -> "Pair at least one QR code or barcode"
                else -> "Pair at least one NFC tag or QR code"
            }
        }
        (p.keys + p.overrideKeys).filter { it.type == KeyType.NFC && isRandomNfcUid(it.value) }.forEach {
            problems += "\"${it.name}\" changes its ID on every tap and can never unlock — remove it"
        }
        p.overrideKeys.filter { o -> matches(p.keys, o.type, o.value) }.forEach {
            problems += "\"${it.name}\" is both an unlock key and an override key — keep it in one list"
        }
        if (p.unlockMethod == UnlockMethod.NONE && p.defaultTimerMinutes == null && p.schedule == null) {
            problems += "With no early unlock, set a default timer or a schedule"
        }
        if (p.schedule != null && p.schedule.days.isEmpty()) problems += "Pick at least one day for the schedule"
        if (p.unlockWindow != null && p.unlockWindow.days.isEmpty()) problems += "Pick at least one day for the unlock window"
        return problems
    }

    /** True while [profileId] is on (and no override pass covers it): edits may then only add blocks. */
    fun editLocked(data: AppData, profileId: String, now: Long): Boolean =
        data.session(profileId) != null && !overrideCovers(data, profileId, now)

    /**
     * Why [edited] can't be saved over [saved] while the profile is on, or null if it only
     * adds blocks: more apps / websites (in allow mode, fewer allowed apps) and a new name.
     */
    fun lockedEditProblem(saved: Profile, edited: Profile): String? {
        val domains = edited.domains.mapNotNull { normalizeDomain(it) }.distinct()
        val onlyBlocksChanged = saved.copy(
            name = edited.name, apps = edited.apps, domains = domains, blockPrivateBrowsing = edited.blockPrivateBrowsing,
        ) ==
            edited.copy(domains = domains, scheduleSuppressedUntil = saved.scheduleSuppressedUntil, createdAt = saved.createdAt)
        val stricterApps = if (saved.allowMode) saved.apps.containsAll(edited.apps) else edited.apps.containsAll(saved.apps)
        return when {
            edited.name.isBlank() -> "Give the profile a name"
            !onlyBlocksChanged || !stricterApps || !domains.containsAll(saved.domains) ||
                (saved.blockPrivateBrowsing && !edited.blockPrivateBrowsing) ->
                "${saved.name} is on, so you can only add apps and websites to it"
            else -> null
        }
    }

    /**
     * Saves a new or edited profile. While a profile is on, only additions are accepted
     * (see [lockedEditProblem]). If the schedule window is already open, the schedule begins
     * with the next window (so saving doesn't lock you out by surprise).
     */
    fun saveProfile(data: AppData, profile: Profile, now: Long, zone: ZoneId): Outcome {
        val saved = data.profile(profile.id)
        if (saved != null && editLocked(data, profile.id, now)) {
            lockedEditProblem(saved, profile)?.let { return Outcome(data, false, it) }
            val added = saved.copy(
                name = profile.name.trim(),
                apps = profile.apps,
                domains = profile.domains.mapNotNull { normalizeDomain(it) }.distinct(),
                blockPrivateBrowsing = profile.blockPrivateBrowsing,
            )
            val profiles = data.profiles.map { if (it.id == profile.id) added else it }
            return Outcome(data.copy(profiles = profiles), true, "Saved · ${added.name} stays on")
        }
        validate(profile).firstOrNull()?.let { return Outcome(data, false, it) }
        val schedule = profile.schedule
        val suppressed = if (schedule != null && TimeWindows.contains(schedule, now, zone))
            TimeWindows.currentEnd(schedule, now, zone) else 0L
        val cleaned = profile.copy(
            name = profile.name.trim(),
            domains = profile.domains.mapNotNull { normalizeDomain(it) }.distinct(),
            scheduleSuppressedUntil = suppressed,
            createdAt = if (profile.createdAt == 0L) now else profile.createdAt,
        )
        val exists = data.profiles.any { it.id == profile.id }
        val profiles = if (exists) data.profiles.map { if (it.id == profile.id) cleaned else it }
        else data.profiles + cleaned
        val note = if (suppressed > 0) " · schedule starts with the next window" else ""
        return Outcome(data.copy(profiles = profiles), true, "Saved$note")
    }

    fun deleteProfile(data: AppData, profileId: String): Outcome {
        val p = data.profile(profileId) ?: return Outcome(data, false, "Profile not found")
        if (data.session(profileId) != null) return Outcome(data, false, "${p.name} is on and can't be deleted")
        return Outcome(data.copy(profiles = data.profiles.filterNot { it.id == profileId }), true, "Deleted ${p.name}")
    }

    private fun replace(data: AppData, session: Session): AppData =
        data.copy(sessions = data.sessions.map { if (it.id == session.id) session else it })
}

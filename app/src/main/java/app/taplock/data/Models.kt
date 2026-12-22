package app.taplock.data

import kotlinx.serialization.Serializable

/** Kind of physical key that can start/stop a profile. */
@Serializable
enum class KeyType { NFC, QR }

/** A physical NFC tag or QR code / barcode paired with a profile. */
@Serializable
data class UnlockKey(
    val id: String,
    val name: String,
    val type: KeyType,
    /** NFC: tag UID as hex. QR: the raw decoded text of the code. */
    val value: String,
)

/** What is required to end a session before its timer / schedule runs out. */
@Serializable
enum class UnlockMethod {
    /** A Stop button in the app (scanning a paired key also works). */
    MANUAL,

    /** Only scanning a paired NFC tag. */
    NFC,

    /** Only scanning a paired QR code or barcode. */
    QR,

    /** Scanning any paired NFC tag or QR code. */
    NFC_OR_QR,

    /** No early unlock at all; the session only ends with its timer or schedule. */
    NONE;

    fun acceptsScan(type: KeyType): Boolean = when (this) {
        MANUAL, NFC_OR_QR -> true
        NFC -> type == KeyType.NFC
        QR -> type == KeyType.QR
        NONE -> false
    }

    val needsKeyType: Set<KeyType>
        get() = when (this) {
            NFC -> setOf(KeyType.NFC)
            QR -> setOf(KeyType.QR)
            NFC_OR_QR -> setOf(KeyType.NFC, KeyType.QR)
            else -> emptySet()
        }
}

/**
 * A weekly time window, e.g. Mon-Fri 09:00-17:00.
 * Days use ISO numbering: 1 = Monday ... 7 = Sunday.
 * If [endMinute] <= [startMinute] the window runs overnight into the next day
 * (and start == end means the whole day).
 */
@Serializable
data class TimeWindow(
    val days: Set<Int> = setOf(1, 2, 3, 4, 5),
    val startMinute: Int = 9 * 60,
    val endMinute: Int = 17 * 60,
)

@Serializable
data class Profile(
    val id: String,
    val name: String,
    /** Apps to block (or, in [allowMode], the only apps that stay usable). */
    val apps: Set<String> = emptySet(),
    val allowMode: Boolean = false,
    /** Website domains blocked in supported browsers, e.g. "youtube.com". */
    val domains: List<String> = emptyList(),
    /** Close incognito / private tabs in supported browsers while this profile is on. */
    val blockPrivateBrowsing: Boolean = false,
    val unlockMethod: UnlockMethod = UnlockMethod.MANUAL,
    val keys: List<UnlockKey> = emptyList(),
    /**
     * Keys that override this profile's rules: scanning one lets you end or edit it right away,
     * even outside the unlock window or with no early unlock. They never start it.
     */
    val overrideKeys: List<UnlockKey> = emptyList(),
    /** Timer preselected when starting; null = no timer. */
    val defaultTimerMinutes: Int? = null,
    /** When set, the profile turns itself on during this window. */
    val schedule: TimeWindow? = null,
    /** When set, scans / Stop only end a session inside this window. */
    val unlockWindow: TimeWindow? = null,
    /** Total break minutes per session; 0 disables breaks. */
    val breakAllowanceMinutes: Int = 0,
    val allowMultipleBreaks: Boolean = true,
    /** Number of short "temporary opens" of a blocked app per session; 0 disables. */
    val tempOpenCount: Int = 0,
    val tempOpenMinutes: Int = 5,
    /** Blocks the system screens that could switch TapLock off while a session runs. */
    val strictMode: Boolean = false,
    /** The schedule will not auto-start again before this time (after an early stop). */
    val scheduleSuppressedUntil: Long = 0,
    val createdAt: Long = 0,
)

@Serializable
enum class StartSource { MANUAL, NFC, QR, SCHEDULE }

@Serializable
data class Session(
    val id: String,
    val profileId: String,
    val startedAt: Long,
    /** Timer / schedule end; null = runs until unlocked. */
    val endsAt: Long? = null,
    val source: StartSource = StartSource.MANUAL,
    val breakStartedAt: Long? = null,
    val breakUsedMs: Long = 0,
    val breaksTaken: Int = 0,
    val tempOpensUsed: Int = 0,
    val tempPackage: String? = null,
    val tempUntil: Long = 0,
) {
    val onBreak: Boolean get() = breakStartedAt != null
}

@Serializable
enum class EndReason { MANUAL, SCAN, TIMER, SCHEDULE_END, EMERGENCY, DELETED, OVERRIDE }

@Serializable
data class SessionRecord(
    val profileId: String,
    val profileName: String,
    val startedAt: Long,
    val endedAt: Long,
    val reason: EndReason,
    val breakMs: Long = 0,
)

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Android 12+: take the app's colours from the wallpaper instead of TapLock's palette. */
    val wallpaperColors: Boolean = false,
    /** Optional details about the user. They never leave the phone. */
    val userName: String = "",
    val userPhone: String = "",
    val userEmail: String = "",
    /** Upper urge counts for tiers 1–4 (tier 0 is zero urges, tier 5 is anything above the last). */
    val tierLimits: List<Int> = listOf(5, 10, 20, 50),
    /** Universal override keys: they work like every profile's override keys. */
    val masterKeys: List<UnlockKey> = emptyList(),
)

/** After an override key is scanned: until [until], the covered profiles can be ended or edited freely. */
@Serializable
data class OverridePass(
    val until: Long,
    /** True for a universal key: covers every profile. */
    val all: Boolean = false,
    val profileIds: Set<String> = emptySet(),
)

/** How many times [target] (an app package, or "web:<domain>") was blocked by a profile on [date]. */
@Serializable
data class UrgeCount(
    val date: String, // ISO yyyy-MM-dd, local time
    val profileId: String,
    val target: String,
    val count: Int,
)

@Serializable
data class EmergencyState(
    val remaining: Int = 3,
    val periodWeeks: Int = 4,
    val periodStart: Long = 0,
)

@Serializable
data class AppData(
    val profiles: List<Profile> = emptyList(),
    val sessions: List<Session> = emptyList(),
    val history: List<SessionRecord> = emptyList(),
    val emergency: EmergencyState = EmergencyState(),
    val urges: List<UrgeCount> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val overridePass: OverridePass? = null,
) {
    fun profile(id: String): Profile? = profiles.firstOrNull { it.id == id }
    fun session(profileId: String): Session? = sessions.firstOrNull { it.profileId == profileId }
}

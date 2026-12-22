package app.taplock.core

import app.taplock.data.AppData
import app.taplock.data.KeyType
import app.taplock.data.Profile
import app.taplock.data.Repository
import app.taplock.data.StartSource
import app.taplock.data.ThemeMode
import app.taplock.data.UnlockKey
import java.time.ZoneId

/** Applies [Engine] rules to the shared [Repository] using the real clock. */
object Actions {
    private fun now() = System.currentTimeMillis()
    private fun zone(): ZoneId = ZoneId.systemDefault()

    private inline fun perform(crossinline f: (AppData) -> Outcome): Outcome {
        var result: Outcome? = null
        Repository.update { d ->
            val out = f(Engine.tick(d, now(), zone()))
            result = out
            out.data
        }
        return result!!
    }

    fun tick() {
        Repository.update { Engine.tick(it, now(), zone()) }
    }

    fun start(profileId: String, timerMinutes: Int?) =
        perform { Engine.startSession(it, profileId, now(), zone(), StartSource.MANUAL, timerMinutes) }

    fun stop(profileId: String) = perform { Engine.stopManually(it, profileId, now(), zone()) }

    fun scan(type: KeyType, value: String) = perform { Engine.handleScan(it, type, value, now(), zone()) }

    fun startBreak(profileId: String) = perform { Engine.startBreak(it, profileId, now()) }

    fun endBreak(profileId: String) = perform { Engine.endBreak(it, profileId, now()) }

    fun tempOpen(profileId: String, pkg: String) = perform { Engine.useTempOpen(it, profileId, pkg, now()) }

    fun emergencyUnblock() = perform { Engine.emergencyUnblock(it, now(), zone()) }

    fun setEmergencyPeriod(weeks: Int) {
        Repository.update { Engine.setEmergencyPeriod(Engine.refreshEmergency(it, now()), weeks, now()) }
    }

    fun refreshEmergency() {
        Repository.update { Engine.refreshEmergency(it, now()) }
    }

    fun saveProfile(profile: Profile) = perform { Engine.saveProfile(it, profile, now(), zone()) }

    fun deleteProfile(profileId: String) = perform { Engine.deleteProfile(it, profileId) }

    fun overrideUnlock(profileId: String) = perform { Engine.overrideUnlock(it, profileId, now(), zone()) }

    fun overrideUnlockAll() = perform { Engine.overrideUnlockAll(it, now(), zone()) }

    fun endOverride() {
        Repository.update { Engine.endOverride(it) }
    }

    fun setMasterKeys(keys: List<UnlockKey>) = perform { Engine.setMasterKeys(it, keys, now()) }

    fun setTierLimits(limits: List<Int>) {
        Repository.update { it.copy(settings = it.settings.copy(tierLimits = limits)) }
    }

    fun setTheme(mode: ThemeMode) {
        Repository.update { it.copy(settings = it.settings.copy(theme = mode)) }
    }

    fun setWallpaperColors(on: Boolean) {
        Repository.update { it.copy(settings = it.settings.copy(wallpaperColors = on)) }
    }

    fun setUserDetails(name: String, phone: String, email: String) {
        Repository.update {
            it.copy(settings = it.settings.copy(userName = name.trim(), userPhone = phone.trim(), userEmail = email.trim()))
        }
    }

    /** Counts one blocked attempt to open [target] (a package, or "web:<domain>"). */
    fun recordUrge(profileId: String, target: String) {
        Repository.update { Urges.record(it, profileId, target, now(), zone()) }
    }
}

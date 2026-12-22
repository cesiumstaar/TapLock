package app.taplock.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.taplock.data.Profile
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.UUID

enum class ScanPurpose { Toggle, PairNfc, PairQr }

/** Which list a newly paired key goes into. */
enum class KeySlot { UNLOCK, OVERRIDE, UNIVERSAL }

sealed interface Route {
    data object Home : Route
    data class Edit(val isNew: Boolean) : Route
    data object PickApps : Route
    data class Scan(val purpose: ScanPurpose, val slot: KeySlot = KeySlot.UNLOCK) : Route
    data class ShowQr(val value: String, val title: String) : Route
    data object Emergency : Route
}

/** A tiny back stack. The profile being edited lives in [draft] so sub-screens can change it. */
class Nav {
    val stack = mutableStateListOf<Route>(Route.Home)
    var draft by mutableStateOf<Profile?>(null)

    /** Selected bottom tab on the main screen (0 Home, 1 Stats, 2 Settings). */
    var tab by mutableIntStateOf(0)

    val current: Route get() = stack.last()

    fun push(route: Route) {
        stack.add(route)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        val removed = stack.removeAt(stack.lastIndex)
        if (removed is Route.Edit) draft = null
        return true
    }

    fun newProfile() {
        draft = Profile(id = UUID.randomUUID().toString(), name = "")
        push(Route.Edit(isNew = true))
    }

    fun edit(profile: Profile) {
        draft = profile
        push(Route.Edit(isNew = false))
    }

    fun updateDraft(transform: (Profile) -> Profile) {
        draft = draft?.let(transform)
    }
}

/** One-off messages (snackbars) and navigation requests from outside Compose. */
object UiEvents {
    private val messages = Channel<String>(Channel.BUFFERED)
    val messageFlow = messages.receiveAsFlow()

    private val routes = Channel<Route>(Channel.BUFFERED)
    val routeFlow = routes.receiveAsFlow()

    fun post(message: String) {
        if (message.isNotBlank()) messages.trySend(message)
    }

    fun navigate(route: Route) {
        routes.trySend(route)
    }
}

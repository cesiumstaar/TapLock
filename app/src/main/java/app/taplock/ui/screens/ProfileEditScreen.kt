package app.taplock.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.taplock.R
import app.taplock.core.Actions
import app.taplock.core.Engine
import app.taplock.data.AppData
import app.taplock.data.KeyType
import app.taplock.data.Profile
import app.taplock.data.TimeWindow
import app.taplock.data.UnlockKey
import app.taplock.data.UnlockMethod
import app.taplock.nfc.NfcHelper
import app.taplock.service.PrivateTabsListener
import kotlinx.coroutines.delay
import app.taplock.ui.KeySlot
import app.taplock.ui.Nav
import app.taplock.ui.Route
import app.taplock.ui.ScanPurpose
import app.taplock.ui.UiEvents
import app.taplock.util.Fmt
import app.taplock.util.QrCodes
import java.util.UUID

private const val OVERRIDE_MINUTES = Engine.OVERRIDE_PASS_MINUTES

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditScreen(nav: Nav, isNew: Boolean, data: AppData) {
    val draft = nav.draft ?: return
    val saved = data.profile(draft.id)
    // While the profile is on, it can only get stricter: add apps and websites.
    val locked = !isNew && saved != null && Engine.editLocked(data, draft.id, System.currentTimeMillis())
    var confirmDelete by remember { mutableStateOf(false) }
    val update: ((Profile) -> Profile) -> Unit = { nav.updateDraft(it) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "New profile" else if (locked) "Add to ${saved?.name}" else "Edit profile") },
                navigationIcon = { BackButton { nav.pop() } },
                actions = {
                    TextButton(onClick = {
                        val current = nav.draft ?: return@TextButton
                        val out = Actions.saveProfile(current)
                        UiEvents.post(out.message)
                        if (out.ok) nav.pop()
                    }) { Text("Save") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (locked) {
                LockedNotice(saved?.name.orEmpty())
            } else {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { v -> update { it.copy(name = v) } },
                    label = { Text("Name (e.g. Work, Study, Bedtime)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionCard("What to block", icon = Icons.Filled.Lock) {
                ListItem(
                    headlineContent = { Text(if (draft.allowMode) "Apps that stay usable" else "Apps to block") },
                    supportingContent = { Text("${draft.apps.size} selected") },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    modifier = Modifier.selectable(selected = false, onClick = { nav.push(Route.PickApps) }),
                )
                if (!locked) {
                    SwitchRow(
                        "Allow mode",
                        "Block every app except the selected ones. Phone, keyboard, launcher and Settings always work.",
                        draft.allowMode,
                    ) { on -> update { it.copy(allowMode = on) } }
                }
                DomainEditor(draft.domains, fixed = if (locked) saved?.domains.orEmpty().toSet() else emptySet()) { list ->
                    update { it.copy(domains = list) }
                }
                SwitchRow(
                    "Private browsing",
                    "Closes incognito and private tabs in Chrome, Brave, Edge, Vivaldi and Firefox while this profile is on.",
                    draft.blockPrivateBrowsing,
                    // While on, it can be switched on but not off.
                    enabled = !(locked && saved?.blockPrivateBrowsing == true),
                ) { on -> update { it.copy(blockPrivateBrowsing = on) } }
                if (draft.blockPrivateBrowsing) NotificationAccessHint()
            }

            if (!locked) {
                SectionCard("How it unlocks", "What it takes to end a session early.", icon = ImageVector.vectorResource(R.drawable.ic_key)) {
                    UnlockMethodPicker(draft.unlockMethod) { m -> update { it.copy(unlockMethod = m) } }
                    Text("Paired keys", style = MaterialTheme.typography.titleSmall)
                    KeyListEditor(
                        keys = draft.keys,
                        slot = KeySlot.UNLOCK,
                        nav = nav,
                        emptyText = "No keys yet. Any paired key can also start this profile with a scan.",
                        qrTitle = draft.name.ifBlank { "TapLock" },
                        onRemove = { key -> update { p -> p.copy(keys = p.keys.filterNot { it.id == key.id }) } },
                        onCreate = { key -> update { it.copy(keys = it.keys + key) }; true },
                    )
                }

                SectionCard(
                    "Override keys",
                    "Scanning one lets you turn this profile off or change it for $OVERRIDE_MINUTES minutes, even outside the " +
                        "unlock window or with no early unlock. It never starts the profile. Keep it somewhere hard to reach.",
                    icon = Icons.Filled.Warning,
                ) {
                    KeyListEditor(
                        keys = draft.overrideKeys,
                        slot = KeySlot.OVERRIDE,
                        nav = nav,
                        emptyText = "None yet. Universal override keys (in Settings) work for every profile.",
                        qrTitle = "${draft.name.ifBlank { "TapLock" }} override",
                        onRemove = { key -> update { p -> p.copy(overrideKeys = p.overrideKeys.filterNot { it.id == key.id }) } },
                        onCreate = { key -> update { it.copy(overrideKeys = it.overrideKeys + key) }; true },
                    )
                }

                SectionCard(
                    "Timer",
                    "Preselected when you start this profile. Sessions end by themselves when it runs out.",
                    icon = ImageVector.vectorResource(R.drawable.ic_timer),
                ) {
                    ChoiceChips(
                        listOf<Pair<Int?, String>>(null to "None") + listOf(15, 30, 60, 120, 240, 480).map { it to Fmt.minutes(it) },
                        draft.defaultTimerMinutes,
                    ) { m -> update { it.copy(defaultTimerMinutes = m) } }
                }

                SectionCard("Schedule", "Turns this profile on automatically during these hours.", icon = Icons.Filled.DateRange) {
                    WindowEditor("Turn on automatically", draft.schedule, TimeWindow()) { w ->
                        update { it.copy(schedule = w) }
                    }
                }

                SectionCard(
                    "Unlock window",
                    "Optional: your NFC tag, QR code or Stop button only work during these hours. Outside them, the block holds.",
                    icon = Icons.Filled.DateRange,
                ) {
                    WindowEditor(
                        "Limit when unlocking works",
                        draft.unlockWindow,
                        TimeWindow(days = (1..7).toSet(), startMinute = 18 * 60, endMinute = 22 * 60),
                    ) { w -> update { it.copy(unlockWindow = w) } }
                }

                SectionCard("Breaks", "Pause blocking for a while without ending the session. No tag needed.", icon = Icons.Filled.PlayArrow) {
                    SwitchRow("Allow breaks", null, draft.breakAllowanceMinutes > 0) { on ->
                        update { it.copy(breakAllowanceMinutes = if (on) 15 else 0) }
                    }
                    if (draft.breakAllowanceMinutes > 0) {
                        Text("Break time per session", style = MaterialTheme.typography.bodyMedium)
                        ChoiceChips(listOf(5, 10, 15, 20, 30).map { it to Fmt.minutes(it) }, draft.breakAllowanceMinutes) { m ->
                            update { it.copy(breakAllowanceMinutes = m) }
                        }
                        SwitchRow("Split into several breaks", "Unused break time can be used later in the session", draft.allowMultipleBreaks) { on ->
                            update { it.copy(allowMultipleBreaks = on) }
                        }
                    }
                }

                SectionCard(
                    "Temporary opens",
                    "Let yourself open a blocked app briefly a few times per session — e.g. 3 × 5 minutes.",
                    icon = Icons.Filled.Refresh,
                ) {
                    ChoiceChips(listOf(0 to "Off", 1 to "1×", 2 to "2×", 3 to "3×", 5 to "5×"), draft.tempOpenCount) { n ->
                        update { it.copy(tempOpenCount = n) }
                    }
                    if (draft.tempOpenCount > 0) {
                        ChoiceChips(listOf(1, 3, 5, 10, 15).map { it to Fmt.minutes(it) }, draft.tempOpenMinutes) { m ->
                            update { it.copy(tempOpenMinutes = m) }
                        }
                    }
                }

                SectionCard("Strict mode", icon = Icons.Filled.Warning) {
                    SwitchRow(
                        "Strict mode",
                        "While this profile is on, TapLock blocks the Settings screens that could switch it off or uninstall it. Emergency unblocks still work.",
                        draft.strictMode,
                    ) { on -> update { it.copy(strictMode = on) } }
                }

                val problems = Engine.validate(draft)
                if (problems.isNotEmpty() && (draft.name.isNotBlank() || !isNew)) {
                    Text(
                        problems.joinToString("\n") { "• $it" },
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                if (!isNew) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Delete profile")
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${draft.name}?") },
            text = { Text("Its paired tags and codes will stop working for this profile.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        val out = Actions.deleteProfile(draft.id)
                        UiEvents.post(out.message)
                        if (out.ok) nav.pop()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** Shown while "Private browsing" is on but TapLock can't see the browsers' private-tab notifications. */
@Composable
private fun NotificationAccessHint() {
    val context = LocalContext.current
    if (rememberNotificationAccess()) return
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Allow notification access so TapLock can close private tabs for you. It only looks for the " +
                    "browsers' \"close private tabs\" notification and never reads or stores anything else. " +
                    "Without it, only the private new-tab page is blocked.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Button(onClick = { PrivateTabsListener.openSettings(context) }) { Text("Allow notification access") }
        }
    }
}

/** Whether TapLock has notification access, re-checked every second (it changes in Settings). */
@Composable
fun rememberNotificationAccess(): Boolean {
    val context = LocalContext.current
    val granted by produceState(PrivateTabsListener.isEnabled(context)) {
        while (true) {
            value = PrivateTabsListener.isEnabled(context)
            delay(1000)
        }
    }
    return granted
}

@Composable
private fun LockedNotice(name: String) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                Icons.Filled.Lock,
                size = 36.dp,
                container = MaterialTheme.colorScheme.secondary,
                tint = MaterialTheme.colorScheme.onSecondary,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                "$name is on, so you can only add apps and websites to block. To remove them or change " +
                    "anything else, wait until it's off or scan an override key.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun UnlockMethodPicker(selected: UnlockMethod, onSelect: (UnlockMethod) -> Unit) {
    val options = listOf(
        UnlockMethod.NFC to ("NFC tag" to "Tap a paired NFC tag to unlock. Keep it somewhere out of reach."),
        UnlockMethod.QR to ("QR code or barcode" to "Scan a paired code — print one and put it in another room."),
        UnlockMethod.NFC_OR_QR to ("NFC tag or QR code" to "Either of your paired keys works."),
        UnlockMethod.MANUAL to ("Stop button" to "End it from the app any time. Least friction."),
        UnlockMethod.NONE to ("No early unlock" to "Only the timer or schedule ends it."),
    )
    Column {
        options.forEach { (method, text) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = method == selected, onClick = { onSelect(method) })
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = method == selected, onClick = { onSelect(method) })
                Column {
                    Text(text.first, style = MaterialTheme.typography.bodyLarge)
                    Text(text.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DomainEditor(domains: List<String>, fixed: Set<String> = emptySet(), onChange: (List<String>) -> Unit) {
    var input by remember { mutableStateOf("") }
    fun add() {
        val d = Engine.normalizeDomain(input)
        if (d == null) {
            UiEvents.post("That doesn't look like a website (try youtube.com)")
            return
        }
        if (d !in domains) onChange(domains + d)
        input = ""
    }
    Text("Websites", style = MaterialTheme.typography.bodyLarge)
    Text(
        "Blocked in Chrome, Firefox, Edge, Brave, Samsung Internet, Opera, DuckDuckGo and Vivaldi. Subdomains are included.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            placeholder = { Text("e.g. youtube.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = { add() }, enabled = input.isNotBlank()) { Text("Add") }
    }
    if (domains.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            domains.forEach { d ->
                val removable = d !in fixed
                InputChip(
                    selected = false,
                    onClick = { if (removable) onChange(domains - d) },
                    label = { Text(d) },
                    trailingIcon = if (removable) {
                        { Icon(Icons.Filled.Close, contentDescription = "Remove $d", Modifier.size(18.dp)) }
                    } else {
                        { Icon(Icons.Filled.Lock, contentDescription = "Locked while on", Modifier.size(16.dp)) }
                    },
                )
            }
        }
    }
}

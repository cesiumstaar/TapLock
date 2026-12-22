package app.taplock.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.taplock.core.Actions
import app.taplock.core.Engine
import app.taplock.core.TimeWindows
import app.taplock.data.AppData
import app.taplock.data.Profile
import app.taplock.data.Session
import app.taplock.data.StartSource
import app.taplock.data.UnlockMethod
import app.taplock.nfc.NfcHelper
import app.taplock.service.BlockerService
import app.taplock.ui.Nav
import app.taplock.ui.Route
import app.taplock.ui.ScanPurpose
import app.taplock.ui.UiEvents
import app.taplock.util.Fmt
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(data: AppData, now: Long, accessibilityOn: Boolean, nav: Nav) {
    val context = LocalContext.current
    var startDialogFor by remember { mutableStateOf<Profile?>(null) }
    var notificationsGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsGranted = it
    }
    val active = data.sessions.mapNotNull { s -> data.profile(s.profileId)?.let { it to s } }
    val nfcOff = NfcHelper.isAvailable(context) && !NfcHelper.isEnabled(context) &&
        data.profiles.any { p -> p.keys.any { it.type == app.taplock.data.KeyType.NFC } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("TapLock", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { nav.push(Route.Insights) }) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Insights")
                    }
                    IconButton(onClick = { nav.push(Route.Emergency) }) {
                        Icon(Icons.Filled.Warning, contentDescription = "Emergency unblock")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.newProfile() },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New profile") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!accessibilityOn) item { AccessibilityCard() }
            if (!notificationsGranted && Build.VERSION.SDK_INT >= 33) {
                item {
                    NoticeCard(
                        title = "Show active sessions",
                        body = "Allow notifications so TapLock can show what's blocked and how long is left.",
                        action = "Allow",
                    ) { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                }
            }
            if (nfcOff) {
                item {
                    NoticeCard("NFC is off", "Turn on NFC to use your tags.", "Turn on") {
                        context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                    }
                }
            }

            item {
                ScanCard(nfcAvailable = NfcHelper.isAvailable(context)) { nav.push(Route.Scan(ScanPurpose.Toggle)) }
            }

            if (active.isNotEmpty()) {
                item { SectionTitle("On now") }
                items(active, key = { it.second.id }) { (p, s) ->
                    ActiveSessionCard(p, s, now, onScan = { nav.push(Route.Scan(ScanPurpose.Toggle)) })
                }
            }

            item { SectionTitle("Profiles") }
            if (data.profiles.isEmpty()) {
                item {
                    Text(
                        "Create a profile: pick the apps to block, then choose how it unlocks — an NFC tag, a QR code, a timer or a schedule.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(data.profiles, key = { it.id }) { p ->
                ProfileCard(
                    profile = p,
                    active = data.session(p.id) != null,
                    onStart = { startDialogFor = p },
                    onEdit = { nav.edit(p) },
                )
            }
            item { Spacer(Modifier.height(88.dp)) }
        }
    }

    startDialogFor?.let { p ->
        StartDialog(p, onDismiss = { startDialogFor = null }) { minutes ->
            startDialogFor = null
            UiEvents.post(Actions.start(p.id, minutes).message)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun AccessibilityCard() {
    val context = LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Turn on blocking", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "TapLock uses Android's Accessibility service to see which app is open, so it can cover the apps " +
                    "and websites you choose to block. It reads browser address bars only to block websites, and " +
                    "nothing ever leaves your phone.\n\nIn the next screen, open \"TapLock\" (it may be under " +
                    "\"Installed apps\") and switch it on.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { BlockerService.openSettings(context) }) { Text("Open Accessibility settings") }
        }
    }
}

@Composable
private fun NoticeCard(title: String, body: String, action: String, onAction: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun ScanCard(nfcAvailable: Boolean, onScan: () -> Unit) {
    Card(
        onClick = onScan,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Scan to lock or unlock", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    if (nfcAvailable) "Scan a QR code, or just tap a paired NFC tag against your phone"
                    else "Scan a paired QR code or barcode",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.width(12.dp))
            KeyIcon(app.taplock.data.KeyType.QR, size = 36.dp, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveSessionCard(p: Profile, s: Session, now: Long, onScan: () -> Unit) {
    val context = LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(p.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            Text(blockSummary(p), style = MaterialTheme.typography.bodyMedium)
            val timeText = when {
                s.onBreak -> "On a break · ${Fmt.countdown(Engine.breakRemainingMs(p, s, now))} left"
                s.endsAt != null -> "${Fmt.countdown(s.endsAt - now)} left · ends ${Fmt.clock(context, s.endsAt)}" +
                    if (s.source == StartSource.SCHEDULE) " (schedule)" else ""
                else -> "On for ${Fmt.duration(now - s.startedAt)} · until you unlock"
            }
            Text(timeText, style = MaterialTheme.typography.titleMedium)
            p.unlockWindow?.let { w ->
                if (!TimeWindows.contains(w, now, ZoneId.systemDefault()) && p.unlockMethod != UnlockMethod.NONE) {
                    Text(
                        "Unlocking only works ${TimeWindows.describe(w)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (p.unlockMethod) {
                    UnlockMethod.MANUAL -> Button(onClick = { UiEvents.post(Actions.stop(p.id).message) }) { Text("Stop") }
                    UnlockMethod.NONE -> Text("No early unlock", modifier = Modifier.padding(vertical = 12.dp))
                    else -> Button(onClick = onScan) { Text("Scan to unlock") }
                }
                if (s.onBreak) {
                    FilledTonalButton(onClick = { UiEvents.post(Actions.endBreak(p.id).message) }) { Text("End break") }
                } else if (Engine.canStartBreak(p, s, now)) {
                    FilledTonalButton(onClick = { UiEvents.post(Actions.startBreak(p.id).message) }) {
                        Text("Break (${Fmt.duration(Engine.breakRemainingMs(p, s, now))})")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileCard(profile: Profile, active: Boolean, onStart: () -> Unit, onEdit: () -> Unit) {
    Card(
        onClick = { if (!active) onEdit() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (active) {
                    Icon(Icons.Filled.Lock, contentDescription = "On — locked for editing", tint = MaterialTheme.colorScheme.tertiary)
                } else {
                    IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edit") }
                }
            }
            Text(blockSummary(profile), style = MaterialTheme.typography.bodyMedium)
            Text(
                listOfNotNull(
                    "Unlock: ${Fmt.unlock(profile.unlockMethod)}",
                    profile.defaultTimerMinutes?.let { "Timer ${Fmt.minutes(it)}" },
                    profile.schedule?.let { "Auto ${TimeWindows.describe(it)}" },
                    if (profile.strictMode) "Strict" else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!active) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onStart) { Text("Start now") }
            }
        }
    }
}

private fun blockSummary(p: Profile): String {
    val apps = if (p.allowMode) "All apps except ${p.apps.size}" else "${p.apps.size} app${if (p.apps.size == 1) "" else "s"}"
    val sites = if (p.domains.isNotEmpty()) " · ${p.domains.size} website${if (p.domains.size == 1) "" else "s"}" else ""
    return "Blocks $apps$sites"
}

@Composable
private fun StartDialog(p: Profile, onDismiss: () -> Unit, onStart: (Int?) -> Unit) {
    val needsTimer = p.unlockMethod == UnlockMethod.NONE
    val options = buildList {
        if (!needsTimer) add(null)
        addAll(listOf(15, 30, 60, 120, 240, 480))
        p.defaultTimerMinutes?.let { if (it !in this) add(it) }
    }
    var selected by remember { mutableStateOf(p.defaultTimerMinutes ?: if (needsTimer) 60 else null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start ${p.name}") },
        text = {
            Column {
                Text(
                    when (p.unlockMethod) {
                        UnlockMethod.MANUAL -> "You can stop it from TapLock."
                        UnlockMethod.NFC -> "Only your NFC tag can end it early."
                        UnlockMethod.QR -> "Only your QR code can end it early."
                        UnlockMethod.NFC_OR_QR -> "Only your NFC tag or QR code can end it early."
                        UnlockMethod.NONE -> "It can't be ended early — only the timer ends it (or an emergency unblock)."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                options.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = selected == option, onClick = { selected = option })
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == option, onClick = { selected = option })
                        Text(option?.let { "Timer: ${Fmt.minutes(it)}" } ?: "No timer")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onStart(selected) }, colors = ButtonDefaults.buttonColors()) { Text("Start") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

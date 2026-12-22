package app.taplock.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.taplock.R
import app.taplock.core.Actions
import app.taplock.core.Engine
import app.taplock.core.TimeWindows
import app.taplock.data.AppData
import app.taplock.data.KeyType
import app.taplock.data.Profile
import app.taplock.data.Session
import app.taplock.data.StartSource
import app.taplock.data.UnlockMethod
import app.taplock.nfc.NfcHelper
import app.taplock.service.BlockerService
import app.taplock.service.PrivateTabsListener
import app.taplock.ui.Nav
import app.taplock.ui.Route
import app.taplock.ui.ScanPurpose
import app.taplock.ui.UiEvents
import app.taplock.util.Fmt
import java.time.ZoneId

private val Tabular = TextStyle(fontFeatureSettings = "tnum")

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
    val notificationAccess = rememberNotificationAccess()
    val nfcOff = NfcHelper.isAvailable(context) && !NfcHelper.isEnabled(context) &&
        data.profiles.any { p -> p.keys.any { it.type == KeyType.NFC } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        val name = data.settings.userName.substringBefore(' ')
                        Text(if (name.isBlank()) "TapLock" else "Hi, $name", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            when (active.size) {
                                0 -> "Nothing is blocked right now"
                                1 -> "${active[0].first.name} is on"
                                else -> "${active.size} profiles are on"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { nav.push(Route.Emergency) }) {
                        Icon(Icons.Filled.Warning, contentDescription = "Emergency unblock")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        contentWindowInsets = WindowInsets(0),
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!accessibilityOn) item { AccessibilityCard() }
            if (!notificationsGranted && Build.VERSION.SDK_INT >= 33) {
                item {
                    NoticeCard(
                        icon = Icons.Filled.Notifications,
                        title = "Show active sessions",
                        body = "Allow notifications so TapLock can show what's blocked and how long is left.",
                        action = "Allow",
                    ) { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                }
            }
            if (data.profiles.any { it.blockPrivateBrowsing } && !notificationAccess) {
                item {
                    NoticeCard(
                        icon = Icons.Filled.Notifications,
                        title = "Close private tabs automatically",
                        body = "Allow notification access so TapLock can close incognito tabs while a profile blocks them.",
                        action = "Allow",
                    ) { PrivateTabsListener.openSettings(context) }
                }
            }
            if (nfcOff) {
                item {
                    NoticeCard(ImageVector.vectorResource(R.drawable.ic_nfc), "NFC is off", "Turn on NFC to use your tags.", "Turn on") {
                        context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                    }
                }
            }

            if (Engine.overrideActive(data, now)) {
                item { OverrideBanner(data, now) }
            }

            item {
                ScanCard(nfcAvailable = NfcHelper.isAvailable(context)) { nav.push(Route.Scan(ScanPurpose.Toggle)) }
            }

            if (active.isNotEmpty()) {
                item { SectionHeader("On now") }
                items(active, key = { it.second.id }) { (p, s) ->
                    ActiveSessionCard(
                        p, s, now,
                        covered = Engine.overrideCovers(data, p.id, now),
                        onScan = { nav.push(Route.Scan(ScanPurpose.Toggle)) },
                    )
                }
            }

            item { SectionHeader("Profiles") }
            if (data.profiles.isEmpty()) {
                item { EmptyProfiles() }
            }
            items(data.profiles, key = { it.id }) { p ->
                ProfileCard(
                    profile = p,
                    active = data.session(p.id) != null,
                    onStart = { startDialogFor = p },
                    onEdit = { nav.edit(p) },
                )
            }
            item { Spacer(Modifier.height(96.dp)) }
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
private fun AccessibilityCard() {
    val context = LocalContext.current
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(
                    Icons.Filled.Lock,
                    size = 36.dp,
                    container = MaterialTheme.colorScheme.error,
                    tint = MaterialTheme.colorScheme.onError,
                )
                Spacer(Modifier.width(12.dp))
                Text("Turn on blocking", style = MaterialTheme.typography.titleMedium)
            }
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
private fun NoticeCard(icon: ImageVector, title: String, body: String, action: String, onAction: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                icon,
                size = 36.dp,
                container = MaterialTheme.colorScheme.secondary,
                tint = MaterialTheme.colorScheme.onSecondary,
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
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
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                KeyIcon(
                    if (nfcAvailable) KeyType.NFC else KeyType.QR,
                    size = 28.dp,
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
            ) {
                Text("Scan to lock or unlock", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (nfcAvailable) "Tap a paired NFC tag on the back of your phone, or scan a QR code"
                    else "Scan a paired QR code or barcode",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveSessionCard(p: Profile, s: Session, now: Long, covered: Boolean, onScan: () -> Unit) {
    val context = LocalContext.current
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(
                    Icons.Filled.Lock,
                    container = MaterialTheme.colorScheme.primary,
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(p.name, style = MaterialTheme.typography.titleLarge)
                    Text(blockSummary(p), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when {
                s.onBreak -> {
                    Text(
                        "${Fmt.countdown(Engine.breakRemainingMs(p, s, now))} of break left",
                        style = MaterialTheme.typography.headlineSmall.merge(Tabular),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                s.endsAt != null -> {
                    Text(
                        "${Fmt.countdown(s.endsAt - now)} left",
                        style = MaterialTheme.typography.headlineSmall.merge(Tabular),
                    )
                    val total = (s.endsAt - s.startedAt).coerceAtLeast(1)
                    LinearProgressIndicator(
                        progress = { ((now - s.startedAt).toFloat() / total).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        drawStopIndicator = {},
                    )
                    Text(
                        "Ends ${Fmt.clock(context, s.endsAt)}" + if (s.source == StartSource.SCHEDULE) " · schedule" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Text(
                        "On for ${Fmt.duration(now - s.startedAt)}",
                        style = MaterialTheme.typography.headlineSmall.merge(Tabular),
                    )
                    Text("Until you unlock it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            p.unlockWindow?.let { w ->
                if (!TimeWindows.contains(w, now, ZoneId.systemDefault()) && p.unlockMethod != UnlockMethod.NONE) {
                    Pill(
                        "Unlocks only ${TimeWindows.describe(w)}",
                        icon = Icons.Filled.DateRange,
                        container = MaterialTheme.colorScheme.errorContainer,
                        content = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    covered -> Button(onClick = { UiEvents.post(Actions.overrideUnlock(p.id).message) }) { Text("Turn off now") }
                    else -> when (p.unlockMethod) {
                    UnlockMethod.MANUAL -> Button(onClick = { UiEvents.post(Actions.stop(p.id).message) }) { Text("Stop") }
                    UnlockMethod.NONE -> Pill("No early unlock", icon = Icons.Filled.Lock)
                    else -> Button(onClick = onScan) { Text("Scan to unlock") }
                    }
                }
                if (s.onBreak) {
                    FilledTonalButton(onClick = { UiEvents.post(Actions.endBreak(p.id).message) }) { Text("End break") }
                } else if (Engine.canStartBreak(p, s, now)) {
                    FilledTonalButton(onClick = { UiEvents.post(Actions.startBreak(p.id).message) }) {
                        Text("Break · ${Fmt.duration(Engine.breakRemainingMs(p, s, now))}")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverrideBanner(data: AppData, now: Long) {
    val pass = data.overridePass ?: return
    val covered = data.sessions.filter { Engine.overrideCovers(data, it.profileId, now) }
    val what = if (pass.all) "any profile" else pass.profileIds.mapNotNull { data.profile(it)?.name }.joinToString(" and ")
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(
                    ImageVector.vectorResource(R.drawable.ic_key),
                    container = MaterialTheme.colorScheme.tertiary,
                    tint = MaterialTheme.colorScheme.onTertiary,
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text("Override is on", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${Fmt.countdown(pass.until - now)} left to turn off or edit $what",
                        style = MaterialTheme.typography.bodySmall.merge(Tabular),
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (covered.isNotEmpty()) {
                    val label = if (covered.size == 1) "Turn off ${data.profile(covered[0].profileId)?.name}" else "Turn off all ${covered.size}"
                    Button(onClick = { UiEvents.post(Actions.overrideUnlockAll().message) }) { Text(label) }
                }
                TextButton(onClick = { Actions.endOverride() }) { Text("Done") }
            }
        }
    }
}

private val avatarColors = listOf(
    Color(0xFF6B7BB8), Color(0xFF5E8C70), Color(0xFFB07A62),
    Color(0xFF8A6FA8), Color(0xFF4F8A93), Color(0xFFA8845A),
)

@Composable
private fun ProfileAvatar(name: String) {
    val color = avatarColors[(name.hashCode() and Int.MAX_VALUE) % avatarColors.size]
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleMedium,
            color = color,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCard(profile: Profile, active: Boolean, onStart: () -> Unit, onEdit: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(
                onClickLabel = if (active) "Add apps to ${profile.name}" else "Edit ${profile.name}",
                role = Role.Button,
                onClick = onEdit,
            ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(profile.name)
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                ) {
                    Text(profile.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(blockSummary(profile), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (active) {
                    Pill(
                        "On",
                        icon = Icons.Filled.Lock,
                        container = MaterialTheme.colorScheme.primary,
                        content = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    FilledTonalButton(onClick = onStart, contentPadding = PaddingValues(horizontal = 16.dp)) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Start")
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Pill(Fmt.unlock(profile.unlockMethod).replaceFirstChar { it.uppercase() }, icon = unlockIcon(profile.unlockMethod))
                profile.defaultTimerMinutes?.let { Pill(Fmt.minutes(it), icon = ImageVector.vectorResource(R.drawable.ic_timer)) }
                profile.schedule?.let { Pill(TimeWindows.describe(it), icon = Icons.Filled.DateRange) }
                if (profile.strictMode) Pill("Strict", icon = Icons.Filled.Warning)
            }
        }
    }
}

@Composable
private fun unlockIcon(method: UnlockMethod): ImageVector = when (method) {
    UnlockMethod.NFC, UnlockMethod.NFC_OR_QR -> ImageVector.vectorResource(R.drawable.ic_nfc)
    UnlockMethod.QR -> ImageVector.vectorResource(R.drawable.ic_qr)
    UnlockMethod.MANUAL -> ImageVector.vectorResource(R.drawable.ic_key)
    UnlockMethod.NONE -> Icons.Filled.Lock
}

@Composable
private fun EmptyProfiles() {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconBadge(Icons.Filled.Lock, size = 56.dp)
            Text("No profiles yet", style = MaterialTheme.typography.titleMedium)
            Text(
                "Pick the apps to block, then choose how it unlocks: an NFC tag, a QR code, a timer or a schedule.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun blockSummary(p: Profile): String {
    val apps = if (p.allowMode) "all apps except ${p.apps.size}" else "${p.apps.size} app${if (p.apps.size == 1) "" else "s"}"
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
        icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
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
                            .clip(MaterialTheme.shapes.small)
                            .selectable(selected = selected == option, role = Role.RadioButton, onClick = { selected = option })
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == option, onClick = null, modifier = Modifier.padding(12.dp))
                        Text(option?.let { "Timer: ${Fmt.minutes(it)}" } ?: "No timer")
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onStart(selected) }) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

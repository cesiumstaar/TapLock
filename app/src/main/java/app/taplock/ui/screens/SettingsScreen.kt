package app.taplock.ui.screens

import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.taplock.core.Urges
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.taplock.R
import app.taplock.core.Actions
import app.taplock.core.Engine
import app.taplock.data.AppData
import app.taplock.data.ThemeMode
import app.taplock.ui.KeySlot
import app.taplock.ui.Nav
import app.taplock.ui.UiEvents
import app.taplock.util.Links
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: Nav, data: AppData) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.headlineSmall) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        contentWindowInsets = WindowInsets(0),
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
            YouCard(data)

            SectionCard("Appearance", icon = ImageVector.vectorResource(R.drawable.ic_palette)) {
                Text("Theme", style = MaterialTheme.typography.bodyLarge)
                val modes = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = data.settings.theme == mode,
                            onClick = { Actions.setTheme(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = i, count = modes.size),
                        ) { Text(label) }
                    }
                }
                if (Build.VERSION.SDK_INT >= 31) {
                    SwitchRow(
                        "Wallpaper colours",
                        "Use colours from your wallpaper instead of TapLock's calm palette",
                        data.settings.wallpaperColors,
                    ) { Actions.setWallpaperColors(it) }
                }
            }

            UrgeTiersCard(data)

            SectionCard(
                "Universal override keys",
                "Like every profile's override key at once: scan one to turn off or change any profile for " +
                    "${Engine.OVERRIDE_PASS_MINUTES} minutes. Keep it somewhere really hard to reach, or with a friend.",
                icon = ImageVector.vectorResource(R.drawable.ic_key),
            ) {
                val keys = data.settings.masterKeys
                KeyListEditor(
                    keys = keys,
                    slot = KeySlot.UNIVERSAL,
                    nav = nav,
                    emptyText = "None yet. You can add one while no profile is on.",
                    qrTitle = "TapLock universal key",
                    onRemove = { key -> UiEvents.post(Actions.setMasterKeys(keys.filterNot { it.id == key.id }).message) },
                    onCreate = { key ->
                        val out = Actions.setMasterKeys(keys + key)
                        if (!out.ok) UiEvents.post(out.message)
                        out.ok
                    },
                )
            }

            SectionCard(
                "Help make TapLock better",
                "TapLock is free and open source. Ideas, bug reports and code are all welcome.",
                icon = Icons.Filled.Favorite,
            ) {
                if (Links.hasRepo) {
                    LinkRow(Icons.Filled.Create, "Suggest an improvement", "Open an issue on GitHub") {
                        Links.open(context, Links.newIssue())
                    }
                    LinkRow(ImageVector.vectorResource(R.drawable.ic_code), "Contribute on GitHub", "Read the code and open a pull request") {
                        Links.open(context, Links.REPO)
                    }
                    LinkRow(Icons.Filled.Share, "Share TapLock", "Send the link to a friend") { Links.shareApp(context) }
                } else {
                    Text(
                        "The GitHub link will appear here once the project is published.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionCard("About", icon = Icons.Filled.Info) {
                val version = remember {
                    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
                }
                Text("TapLock $version", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Everything TapLock knows (profiles, keys, stats and your details) stays on this phone. " +
                        "It has no account, no ads and no tracking.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun YouCard(data: AppData) {
    val s = data.settings
    var name by rememberSaveable { mutableStateOf(s.userName) }
    var phone by rememberSaveable { mutableStateOf(s.userPhone) }
    var email by rememberSaveable { mutableStateOf(s.userEmail) }
    // Save shortly after typing stops rather than on every keystroke.
    LaunchedEffect(name, phone, email) {
        delay(600)
        if (name.trim() != s.userName || phone.trim() != s.userPhone || email.trim() != s.userEmail) {
            Actions.setUserDetails(name, phone, email)
        }
    }
    SectionCard("You", "Optional. Only stored on this phone.", icon = Icons.Filled.Person) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it },
            label = { Text("Phone number") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Tier ranges, folded away until the user opens it. */
@Composable
private fun UrgeTiersCard(data: AppData) {
    val saved = data.settings.tierLimits.takeIf { Urges.validLimits(it) } ?: Urges.DEFAULT_LIMITS
    var open by rememberSaveable { mutableStateOf(false) }
    val chevron by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.animateContentSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = if (open) "Hide tier ranges" else "Change tier ranges") { open = !open }
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(ImageVector.vectorResource(R.drawable.ic_insights), size = 32.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Urge tiers", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    Text(
                        "0 · " + (1..5).joinToString(" · ") { Urges.describe(it, saved).removeSuffix(" urges") } + " urges a day",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.rotate(chevron))
            }
            if (open) TierLimitsEditor(saved)
        }
    }
}

@Composable
private fun TierLimitsEditor(saved: List<Int>) {
    val focus = LocalFocusManager.current
    var fields by remember(saved) { mutableStateOf(saved.map { it.toString() }) }
    val parsed = fields.map { it.trim().toIntOrNull() }
    val limits = parsed.filterNotNull().takeIf { it.size == 4 }
    val valid = limits != null && Urges.validLimits(limits) && limits.last() <= 9999
    Column(
        Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Your tier is based on how many times you tried to open something blocked today. " +
                "Set the most urges each tier allows.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val shown = if (valid) limits!! else saved
        Urges.TIERS.forEach { t ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(tierColor(t.level)))
                Spacer(Modifier.width(12.dp))
                Text("${t.emoji}  ${t.name}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                if (t.level in 1..4) {
                    val i = t.level - 1
                    val bad = parsed[i] == null || (valid.not() && !fieldOk(parsed, i))
                    OutlinedTextField(
                        value = fields[i],
                        onValueChange = { v -> fields = fields.toMutableList().also { it[i] = v.filter(Char::isDigit).take(4) } },
                        prefix = { Text("up to ") },
                        singleLine = true,
                        isError = bad,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = if (i < 3) ImeAction.Next else ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                        modifier = Modifier
                            .width(132.dp)
                            .semantics { contentDescription = "Most urges for ${t.name}" },
                    )
                } else {
                    Text(
                        Urges.describe(t.level, shown),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (!valid) {
            Text(
                "Each number has to be bigger than the one above it, starting at 1.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (saved != Urges.DEFAULT_LIMITS || fields != Urges.DEFAULT_LIMITS.map { it.toString() }) {
                TextButton(onClick = {
                    fields = Urges.DEFAULT_LIMITS.map { it.toString() }
                    Actions.setTierLimits(Urges.DEFAULT_LIMITS)
                    focus.clearFocus()
                    UiEvents.post("Tier ranges reset")
                }) { Text("Reset to default") }
            }
            Button(
                enabled = valid && limits != saved,
                onClick = {
                    Actions.setTierLimits(limits!!)
                    focus.clearFocus()
                    UiEvents.post("Tier ranges saved")
                },
            ) { Text("Save") }
        }
    }
}

/** Whether field [i] is in order with the ones around it. */
private fun fieldOk(values: List<Int?>, i: Int): Boolean {
    val v = values[i] ?: return false
    val before = values.getOrNull(i - 1)
    val after = values.getOrNull(i + 1)
    return v >= 1 && (before == null || v > before) && (after == null || v < after)
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(
            icon,
            size = 36.dp,
            container = MaterialTheme.colorScheme.secondaryContainer,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

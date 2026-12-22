package app.taplock.ui.screens

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.taplock.core.AppCatalog
import app.taplock.core.Engine
import app.taplock.data.AppData
import app.taplock.core.AppInfo
import app.taplock.ui.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerScreen(nav: Nav, data: AppData) {
    val context = LocalContext.current
    val draft = nav.draft ?: return
    // While the profile is on, already-blocked apps can't be unblocked (in allow mode: no new allowed apps).
    val saved = data.profile(draft.id)?.takeIf { Engine.editLocked(data, it.id, System.currentTimeMillis()) }
    fun canToggle(pkg: String, checked: Boolean): Boolean = when {
        saved == null -> true
        saved.allowMode -> checked || pkg in saved.apps // un-allow anything; re-allow only what was allowed
        else -> !checked || pkg !in saved.apps // block anything; unblock only what was just added
    }
    var query by remember { mutableStateOf("") }
    val initiallySelected = remember { draft.apps }
    val apps by produceState<List<AppInfo>?>(null) {
        value = withContext(Dispatchers.IO) { AppCatalog.launchableApps(context) }
            .sortedByDescending { it.packageName in initiallySelected }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (draft.allowMode) "Apps to keep (${draft.apps.size})" else "Apps to block (${draft.apps.size})") },
                navigationIcon = { BackButton { nav.pop() } },
                actions = { TextButton(onClick = { nav.pop() }) { Text("Done") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search apps") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val list = apps
            if (list == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                val filtered = if (query.isBlank()) list
                else list.filter { it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(filtered, key = { it.packageName }) { app ->
                        val checked = app.packageName in draft.apps
                        val enabled = canToggle(app.packageName, checked)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .toggleable(value = checked, enabled = enabled, role = Role.Checkbox) { toggle(nav, app.packageName) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(app.packageName)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(app.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                        }
                    }
                }
            }
        }
    }
}

private fun toggle(nav: Nav, pkg: String) {
    nav.updateDraft { p -> p.copy(apps = if (pkg in p.apps) p.apps - pkg else p.apps + pkg) }
}

package app.taplock.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.taplock.core.Actions
import app.taplock.core.Engine
import app.taplock.data.AppData
import app.taplock.ui.Nav
import app.taplock.ui.UiEvents
import app.taplock.util.Fmt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmergencyScreen(nav: Nav, data: AppData) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Actions.refreshEmergency() }
    val e = data.emergency
    val activeNames = data.sessions.mapNotNull { data.profile(it.profileId)?.name }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Emergency unblock") }, navigationIcon = { BackButton { nav.pop() } }) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(56.dp))
            Text(
                "Lost your tag or really need your phone? An emergency unblock ends every active session right away.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                when (e.remaining) {
                    0 -> "No emergency unblocks left"
                    1 -> "1 emergency unblock left"
                    else -> "${e.remaining} emergency unblocks left"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            if (e.periodStart > 0) {
                Text(
                    "Refills to ${Engine.EMERGENCY_UNBLOCKS_PER_PERIOD} on ${Fmt.date(context, Engine.emergencyResetAt(data))}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard("Refill period", if (activeNames.isNotEmpty()) "Can't be changed while something is blocked." else "Changing it restarts the period from today.") {
                ChoiceChips(listOf(1 to "1 week", 2 to "2 weeks", 4 to "4 weeks", 8 to "8 weeks"), e.periodWeeks) { w ->
                    if (activeNames.isEmpty() && w != e.periodWeeks) Actions.setEmergencyPeriod(w)
                }
            }

            Button(
                onClick = { confirm = true },
                enabled = e.remaining > 0 && activeNames.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) { Text("Emergency unblock") }
            if (activeNames.isEmpty()) {
                Text("Nothing is blocked right now.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Use an emergency unblock?") },
            text = {
                Text("This ends ${activeNames.joinToString(", ")} and uses 1 of your ${e.remaining} remaining unblocks.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirm = false
                        val out = Actions.emergencyUnblock()
                        UiEvents.post(out.message)
                        if (out.ok) nav.pop()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Unblock everything") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

package app.taplock.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.taplock.data.AppData
import app.taplock.data.EndReason
import app.taplock.ui.Nav
import app.taplock.util.Fmt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(nav: Nav, data: AppData, now: Long) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    fun dayOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    // Focus time per day (attributed to the day a session started), including sessions still running.
    val perDay = HashMap<LocalDate, Long>()
    data.history.forEach { r ->
        perDay.merge(dayOf(r.startedAt), (r.endedAt - r.startedAt - r.breakMs).coerceAtLeast(0)) { a, b -> a + b }
    }
    data.sessions.forEach { s ->
        val breakMs = s.breakUsedMs + (s.breakStartedAt?.let { now - it } ?: 0L)
        perDay.merge(dayOf(s.startedAt), (now - s.startedAt - breakMs).coerceAtLeast(0)) { a, b -> a + b }
    }
    val last7 = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val week = last7.sumOf { perDay[it] ?: 0L }
    val maxDay = (last7.maxOfOrNull { perDay[it] ?: 0L } ?: 0L).coerceAtLeast(1L)
    var streak = 0
    var day = if ((perDay[today] ?: 0L) >= 60_000) today else today.minusDays(1)
    while ((perDay[day] ?: 0L) >= 60_000) {
        streak++
        day = day.minusDays(1)
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Focus history") }, navigationIcon = { BackButton { nav.pop() } }) },
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard("Today", Fmt.duration(perDay[today] ?: 0L), Modifier.weight(1f))
                    StatCard("7 days", Fmt.duration(week), Modifier.weight(1f))
                    StatCard("Streak", "$streak day${if (streak == 1) "" else "s"}", Modifier.weight(1f))
                }
            }
            item {
                SectionCard("Last 7 days") {
                    last7.forEach { d ->
                        val ms = perDay[d] ?: 0L
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (d == today) "Today" else d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.width(56.dp),
                            )
                            LinearProgressIndicator(
                                progress = { ms.toFloat() / maxDay },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(10.dp),
                                drawStopIndicator = {},
                            )
                            Text(
                                Fmt.duration(ms),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .width(64.dp)
                                    .padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
            item { Text("Sessions", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            if (data.history.isEmpty()) {
                item { Text("Finished sessions will show up here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(data.history.asReversed().take(200)) { r ->
                Column(Modifier.fillMaxWidth()) {
                    Row {
                        Text(r.profileName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(Fmt.duration(r.endedAt - r.startedAt - r.breakMs), style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(
                        "${Fmt.dateTime(context, r.startedAt)} · ${reasonLabel(r.reason)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

private fun reasonLabel(r: EndReason) = when (r) {
    EndReason.MANUAL -> "stopped"
    EndReason.SCAN -> "unlocked with key"
    EndReason.TIMER -> "timer finished"
    EndReason.SCHEDULE_END -> "schedule ended"
    EndReason.EMERGENCY -> "emergency unblock"
    EndReason.DELETED -> "profile deleted"
}

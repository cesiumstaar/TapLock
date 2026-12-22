package app.taplock.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.taplock.core.AppCatalog
import app.taplock.core.Urges
import app.taplock.data.AppData
import app.taplock.data.EndReason
import app.taplock.util.Fmt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val TABS = listOf("Urges", "Focus")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(data: AppData, now: Long) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Stats", style = MaterialTheme.typography.headlineSmall) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PrimaryTabRow(selectedTabIndex = tab) {
                TABS.forEachIndexed { i, title ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) })
                }
            }
            if (tab == 0) UrgesTab(data, now) else FocusTab(data, now)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Urges

private val GOOD = Color(0xFF4E9A6B)

internal fun tierColor(level: Int): Color = when (level) {
    0 -> Color(0xFFD4A020) // gold
    1 -> Color(0xFF4E9A6B)
    2 -> Color(0xFF9A9A3C)
    3 -> Color(0xFFD4842E)
    4 -> Color(0xFFC9622F)
    else -> Color(0xFFBF4540)
}

private fun plural(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

private class TargetRow(val target: String, val thisWeek: Int, val lastWeek: Int)

private class UrgeStats(
    val today: Int,
    val items: Int,
    val tier: Urges.Tier,
    val unbotheredStreak: Int,
    val lockedInStreak: Int,
    val days: List<LocalDate>,
    val dayCounts: List<Int>,
    val dayTiers: List<Urges.Tier?>, // null: the profile wasn't on that day
    val thisWeek: Int,
    val lastWeek: Int,
    val weekStarts: List<LocalDate>,
    val weekCounts: List<Int>,
    val targets: List<TargetRow>,
)

private fun urgeStats(data: AppData, profileId: String?, target: String?, now: Long, zone: ZoneId): UrgeStats {
    val today = Urges.day(now, zone)
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val weekStarts = (5 downTo 0).map { today.minusDays(it * 7L + 6) }
    val targets = Urges.topTargets(data, today.minusDays(13), today, profileId).map { (t, _) ->
        TargetRow(
            t,
            Urges.countRange(data, today.minusDays(6), today, profileId, t),
            Urges.countRange(data, today.minusDays(13), today.minusDays(7), profileId, t),
        )
    }.sortedWith(compareByDescending<TargetRow> { it.thisWeek }.thenByDescending { it.lastWeek })
    return UrgeStats(
        today = Urges.count(data, today, profileId, target),
        items = Urges.items(data, today, profileId, target),
        tier = Urges.tier(data, today, profileId, target),
        unbotheredStreak = Urges.streak(data, profileId, target, 0, now, zone),
        lockedInStreak = Urges.streak(data, profileId, target, 1, now, zone),
        days = days,
        dayCounts = days.map { Urges.count(data, it, profileId, target) },
        dayTiers = days.map { d ->
            if (Urges.activeOn(data, d, profileId, now, zone)) Urges.tier(data, d, profileId, target) else null
        },
        thisWeek = Urges.countRange(data, today.minusDays(6), today, profileId, target),
        lastWeek = Urges.countRange(data, today.minusDays(13), today.minusDays(7), profileId, target),
        weekStarts = weekStarts,
        weekCounts = weekStarts.map { Urges.countRange(data, it, it.plusDays(6), profileId, target) },
        targets = targets,
    )
}

@Composable
private fun targetLabel(target: String): String {
    val context = LocalContext.current
    return remember(target) {
        when {
            target == Urges.PRIVATE_TARGET -> "Private tabs"
            Urges.isWeb(target) -> Urges.domainOf(target)
            else -> AppCatalog.label(context, target)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UrgesTab(data: AppData, now: Long) {
    val zone = ZoneId.systemDefault()
    val today = Urges.day(now, zone)
    var selectedProfile by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val profileId = selectedProfile?.takeIf { data.profile(it) != null }
    val target = selectedTarget
    // Streaks look back up to a year, so only recompute when the data, filter or day changes.
    val stats = remember(data, profileId, target, today) { urgeStats(data, profileId, target, now, zone) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (data.profiles.isNotEmpty()) {
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = profileId == null,
                        onClick = { selectedProfile = null; selectedTarget = null },
                        label = { Text("All profiles") },
                    )
                    data.profiles.forEach { p ->
                        FilterChip(
                            selected = profileId == p.id,
                            onClick = { selectedProfile = p.id; selectedTarget = null },
                            label = { Text(p.name) },
                        )
                    }
                }
            }
        }
        if (target != null) {
            item {
                InputChip(
                    selected = true,
                    onClick = { selectedTarget = null },
                    label = { Text("Only ${targetLabel(target)}") },
                    trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Show all apps", Modifier.size(18.dp)) },
                )
            }
        }
        item { TierHero(stats, target) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("👑 Unbothered streak", plural(stats.unbotheredStreak, "day"), Modifier.weight(1f))
                StatCard("🔒 Locked In+ streak", plural(stats.lockedInStreak, "day"), Modifier.weight(1f))
            }
        }
        item { WeekCompare(stats) }
        item {
            SectionCard("Last 7 days", "Each day's tier. Days the profile was off are greyed out.") {
                Columns(
                    values = stats.dayCounts,
                    labels = stats.days.map { if (it == today) "Today" else it.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) },
                    tops = stats.dayTiers.map { it?.emoji ?: "–" },
                    colors = stats.dayTiers.map { it?.let { t -> tierColor(t.level) } ?: MaterialTheme.colorScheme.outlineVariant },
                )
            }
        }
        item {
            val fmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()) }
            SectionCard("Weekly trend", "Urges per week over the last 6 weeks. Going down = winning.") {
                Columns(
                    values = stats.weekCounts,
                    labels = stats.weekStarts.mapIndexed { i, d -> if (i == stats.weekStarts.lastIndex) "This wk" else d.format(fmt) },
                    tops = null,
                    colors = stats.weekCounts.indices.map { i ->
                        if (i == stats.weekCounts.lastIndex) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    },
                )
            }
        }
        if (target == null) {
            item {
                SectionCard("By app", "Last 7 days vs the 7 before. Tap one to see just that app.") {
                    if (stats.targets.isEmpty()) {
                        Text(
                            "No urges in the last two weeks.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    stats.targets.forEach { row -> TargetRowView(row) { selectedTarget = row.target } }
                }
            }
        }
        item { TierLadder(stats.tier.level, data.settings.tierLimits) }
    }
}

@Composable
private fun TierHero(stats: UrgeStats, target: String?) {
    val color = tierColor(stats.tier.level)
    OutlinedCard(
        Modifier.fillMaxWidth(),
        border = BorderStroke(2.dp, color),
        colors = CardDefaults.outlinedCardColors(containerColor = color.copy(alpha = 0.10f)),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stats.tier.emoji, fontSize = 48.sp)
            Column(Modifier.padding(start = 16.dp)) {
                Text("Today's tier", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stats.tier.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                val across = if (target != null) targetLabel(target) else "across ${plural(stats.items, "app")} & sites"
                Text("${plural(stats.today, "urge")} $across", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun WeekCompare(stats: UrgeStats) {
    val cur = stats.thisWeek
    val prev = stats.lastWeek
    val (text, color) = when {
        cur == 0 && prev == 0 -> "No urges either week" to null
        prev == 0 -> "Up from 0 the week before" to MaterialTheme.colorScheme.error
        cur < prev -> "↓ ${(prev - cur) * 100 / prev}% vs the 7 days before" to GOOD
        cur > prev -> "↑ ${(cur - prev) * 100 / prev}% vs the 7 days before" to MaterialTheme.colorScheme.error
        else -> "Same as the 7 days before" to null
    }
    SectionCard("This week") {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$cur", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Text(
                " ${if (cur == 1) "urge" else "urges"} in the last 7 days  ·  $prev the week before",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = color ?: MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A small column chart: one bar per value, with an optional emoji above and a label below. */
@Composable
private fun Columns(values: List<Int>, labels: List<String>, tops: List<String>?, colors: List<Color>) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        values.forEachIndexed { i, v ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (tops != null) Text(tops[i], fontSize = 18.sp)
                Text("$v", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Box(
                    Modifier
                        .height(88.dp)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.62f)
                            .fillMaxHeight((v.toFloat() / max).coerceAtLeast(0.04f))
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                            .background(if (v == 0) colors[i].copy(alpha = 0.35f) else colors[i]),
                    )
                }
                Text(
                    labels[i],
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TargetRowView(row: TargetRow, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (Urges.isWeb(row.target) || row.target == Urges.PRIVATE_TARGET) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Text(if (Urges.isWeb(row.target)) "🌐" else "🕶️", fontSize = 24.sp)
            }
        } else {
            AppIcon(row.target, 36.dp)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Text(targetLabel(row.target), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${row.lastWeek} the week before",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val diff = row.thisWeek - row.lastWeek
        Column(horizontalAlignment = Alignment.End) {
            Text("${row.thisWeek}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                when {
                    diff < 0 -> "↓ ${-diff}"
                    diff > 0 -> "↑ $diff"
                    else -> "same"
                },
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    diff < 0 -> GOOD
                    diff > 0 -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun TierLadder(current: Int, limits: List<Int>) {
    SectionCard("Tiers", "Based on today's total urges. You can change the ranges in Settings.") {
        Urges.TIERS.forEach { t ->
            val isCurrent = t.level == current
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(tierColor(t.level)),
                )
                Text(t.emoji, fontSize = 20.sp, modifier = Modifier.padding(start = 10.dp))
                Text(
                    t.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .weight(1f),
                )
                Text(
                    if (isCurrent) "you, today" else Urges.describe(t.level, limits),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    color = if (isCurrent) tierColor(t.level) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Focus time

@Composable
private fun FocusTab(data: AppData, now: Long) {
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

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Today", Fmt.duration(perDay[today] ?: 0L), Modifier.weight(1f))
                StatCard("7 days", Fmt.duration(week), Modifier.weight(1f))
                StatCard("Streak", plural(streak, "day"), Modifier.weight(1f))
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
    EndReason.OVERRIDE -> "override key"
}

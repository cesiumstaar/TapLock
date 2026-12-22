package app.taplock.core

import app.taplock.data.TimeWindow
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

object TimeWindows {

    private fun zoned(now: Long, zone: ZoneId): ZonedDateTime = Instant.ofEpochMilli(now).atZone(zone)

    private fun prevDay(day: Int) = if (day == 1) 7 else day - 1

    fun contains(w: TimeWindow, now: Long, zone: ZoneId): Boolean {
        if (w.days.isEmpty()) return false
        val t = zoned(now, zone)
        val m = t.hour * 60 + t.minute
        val d = t.dayOfWeek.value
        return when {
            w.startMinute < w.endMinute -> d in w.days && m >= w.startMinute && m < w.endMinute
            w.startMinute == w.endMinute -> d in w.days
            else -> (d in w.days && m >= w.startMinute) || (prevDay(d) in w.days && m < w.endMinute)
        }
    }

    /** End of the window occurrence that contains [now]. Only meaningful when [contains] is true. */
    fun currentEnd(w: TimeWindow, now: Long, zone: ZoneId): Long {
        val t = zoned(now, zone)
        val m = t.hour * 60 + t.minute
        val endTime = LocalTime.of(w.endMinute / 60, w.endMinute % 60)
        val end: ZonedDateTime = when {
            w.startMinute < w.endMinute -> t.with(endTime)
            w.startMinute == w.endMinute -> t.toLocalDate().plusDays(1).atStartOfDay(zone)
            m >= w.startMinute -> t.toLocalDate().plusDays(1).atTime(endTime).atZone(zone)
            else -> t.with(endTime)
        }
        return end.withSecond(0).withNano(0).toInstant().toEpochMilli()
    }

    /** Next time the window opens strictly after [now], or null if it has no days. */
    fun nextStart(w: TimeWindow, now: Long, zone: ZoneId): Long? {
        if (w.days.isEmpty()) return null
        val t = zoned(now, zone)
        val startTime = LocalTime.of(w.startMinute / 60, w.startMinute % 60)
        for (i in 0..7) {
            val day = t.toLocalDate().plusDays(i.toLong())
            if (day.dayOfWeek.value !in w.days) continue
            val candidate = day.atTime(startTime).atZone(zone)
            if (candidate.isAfter(t)) return candidate.toInstant().toEpochMilli()
        }
        return null
    }

    fun formatMinute(minuteOfDay: Int, use24h: Boolean = false): String {
        val h = minuteOfDay / 60
        val m = minuteOfDay % 60
        if (use24h) return "%02d:%02d".format(h, m)
        val suffix = if (h < 12) "AM" else "PM"
        val h12 = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        return "%d:%02d %s".format(h12, m, suffix)
    }

    fun describeDays(days: Set<Int>): String {
        if (days.isEmpty()) return "No days"
        if (days.size == 7) return "Every day"
        if (days == setOf(1, 2, 3, 4, 5)) return "Weekdays"
        if (days == setOf(6, 7)) return "Weekends"
        return days.sorted().joinToString(" ") {
            DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.getDefault())
        }
    }

    fun describe(w: TimeWindow): String {
        val time = if (w.startMinute == w.endMinute) "all day"
        else "${formatMinute(w.startMinute)} – ${formatMinute(w.endMinute)}"
        return "${describeDays(w.days)} · $time"
    }
}

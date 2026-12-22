package app.taplock.core

import app.taplock.data.TimeWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TimeWindowsTest {
    private val zone = ZoneId.of("UTC")

    /** 2026-12-21 is a Monday. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private val workday = TimeWindow(days = setOf(1, 2, 3, 4, 5), startMinute = 9 * 60, endMinute = 17 * 60)
    private val nights = TimeWindow(days = setOf(1, 2, 3, 4, 5), startMinute = 22 * 60, endMinute = 7 * 60)

    @Test
    fun daytimeWindow() {
        assertTrue(TimeWindows.contains(workday, at(21, 9), zone))
        assertTrue(TimeWindows.contains(workday, at(21, 16, 59), zone))
        assertFalse(TimeWindows.contains(workday, at(21, 17), zone))
        assertFalse(TimeWindows.contains(workday, at(21, 8, 59), zone))
        assertFalse(TimeWindows.contains(workday, at(26, 12), zone)) // Saturday
        assertEquals(at(21, 17), TimeWindows.currentEnd(workday, at(21, 10, 30), zone))
    }

    @Test
    fun overnightWindowBelongsToTheDayItStarts() {
        assertTrue(TimeWindows.contains(nights, at(21, 23), zone)) // Mon night
        assertTrue(TimeWindows.contains(nights, at(22, 6, 59), zone)) // Tue early morning, from Mon
        assertFalse(TimeWindows.contains(nights, at(22, 7), zone))
        assertTrue(TimeWindows.contains(nights, at(26, 2), zone)) // Sat 2am, from Fri night
        assertFalse(TimeWindows.contains(nights, at(26, 23), zone)) // Sat night not selected
        assertFalse(TimeWindows.contains(nights, at(21, 3), zone)) // Mon 3am: Sunday not selected
        assertEquals(at(22, 7), TimeWindows.currentEnd(nights, at(21, 23), zone))
        assertEquals(at(22, 7), TimeWindows.currentEnd(nights, at(22, 1), zone))
    }

    @Test
    fun nextStart() {
        assertEquals(at(22, 9), TimeWindows.nextStart(workday, at(21, 10), zone))
        assertEquals(at(28, 9), TimeWindows.nextStart(workday, at(25, 18), zone)) // Fri evening -> Mon
    }

    @Test
    fun describe() {
        assertEquals("Weekdays · 9:00 AM – 5:00 PM", TimeWindows.describe(workday))
    }
}

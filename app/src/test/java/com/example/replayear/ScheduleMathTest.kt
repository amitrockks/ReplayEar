package com.example.replayear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Random

class ScheduleMathTest {

    private val utc: ZoneId = ZoneId.of("UTC")

    private fun at(zone: ZoneId, y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toInstant().toEpochMilli()

    private fun local(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone)

    // 11 Dec 2026 is a Friday.

    @Test
    fun laterToday_firesToday() {
        val now = at(utc, 2026, 12, 11, 8, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, ScheduleMath.ALL_DAYS, utc)
        assertEquals(at(utc, 2026, 12, 11, 9, 0), next)
    }

    @Test
    fun alreadyPassedToday_firesTomorrow() {
        val now = at(utc, 2026, 12, 11, 10, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, ScheduleMath.ALL_DAYS, utc)
        assertEquals(at(utc, 2026, 12, 12, 9, 0), next)
    }

    @Test
    fun exactlyAtTheTime_movesToTheNextDay() {
        val now = at(utc, 2026, 12, 11, 9, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, ScheduleMath.ALL_DAYS, utc)
        assertEquals(at(utc, 2026, 12, 12, 9, 0), next)
    }

    @Test
    fun oneSecondBefore_stillFiresToday() {
        val now = at(utc, 2026, 12, 11, 8, 59, 59)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, ScheduleMath.ALL_DAYS, utc)
        assertEquals(at(utc, 2026, 12, 11, 9, 0), next)
    }

    @Test
    fun mondayOnly_fromFriday_firesNextMonday() {
        val now = at(utc, 2026, 12, 11, 8, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, ScheduleMath.bitFor(DayOfWeek.MONDAY), utc)
        assertEquals(at(utc, 2026, 12, 14, 9, 0), next)
    }

    @Test
    fun fridayOnly_afterTheTime_firesNextFriday() {
        val now = at(utc, 2026, 12, 11, 10, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, ScheduleMath.bitFor(DayOfWeek.FRIDAY), utc)
        assertEquals(at(utc, 2026, 12, 18, 9, 0), next)
    }

    @Test
    fun weekdays_fromFridayAfternoon_firesMonday() {
        val now = at(utc, 2026, 12, 11, 15, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, 0b0011111, utc)
        assertEquals(at(utc, 2026, 12, 14, 9, 0), next)
    }

    @Test
    fun weekends_fromFriday_firesSaturday() {
        val now = at(utc, 2026, 12, 11, 15, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, 0b1100000, utc)
        assertEquals(at(utc, 2026, 12, 12, 9, 0), next)
    }

    @Test
    fun noDaysSelected_returnsNull() {
        val now = at(utc, 2026, 12, 11, 8, 0)
        assertNull(ScheduleMath.nextTriggerMillis(now, 9, 0, 0, utc))
        assertNull(ScheduleMath.nextTriggerMillis(now, 9, 0, 0x80, utc))   // a bit outside Mon..Sun
    }

    @Test
    fun usesTheGivenTimeZone() {
        val kolkata = ZoneId.of("Asia/Kolkata")                // UTC+5:30
        val now = at(kolkata, 2026, 12, 11, 8, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 9, 0, ScheduleMath.ALL_DAYS, kolkata)!!
        assertEquals(at(utc, 2026, 12, 11, 3, 30), next)
    }

    @Test
    fun aTimeThatDoesNotExistOnDstDay_stillFiresOnThatDay() {
        // US clocks jump from 2:00 to 3:00 on 8 Mar 2026, so 2:30 does not exist that day.
        val ny = ZoneId.of("America/New_York")
        val now = at(ny, 2026, 3, 7, 23, 0)
        val next = ScheduleMath.nextTriggerMillis(now, 2, 30, ScheduleMath.ALL_DAYS, ny)
        assertNotNull(next)
        assertTrue(next!! > now)
        val when_ = local(next, ny)
        assertEquals(8, when_.dayOfMonth)
        assertEquals(3, when_.monthValue)
    }

    @Test
    fun randomInputs_alwaysGiveASoonerOrEqualWeekAndTheRightWeekdayAndTime() {
        val rng = Random(7)
        repeat(2_000) {
            val now = at(utc, 2026, 1, 1, 0, 0) + rng.nextInt(365 * 24 * 60) * 60_000L + rng.nextInt(60_000)
            val hour = rng.nextInt(24)
            val minute = rng.nextInt(60)
            val mask = 1 + rng.nextInt(127)                    // at least one day
            val next = ScheduleMath.nextTriggerMillis(now, hour, minute, mask, utc)
            assertNotNull(next)
            assertTrue("must be in the future", next!! > now)
            assertTrue("must be within a week", next - now <= 7L * 24 * 3_600_000)
            val t = local(next, utc)
            assertEquals(hour, t.hour)
            assertEquals(minute, t.minute)
            assertTrue("must be a selected day", ((mask shr (t.dayOfWeek.value - 1)) and 1) == 1)
        }
    }

    @Test
    fun formatClock_coversMidnightNoonAndAfternoon() {
        assertEquals("12:00 AM", ScheduleMath.formatClock(0, 0))
        assertEquals("9:00 AM", ScheduleMath.formatClock(9, 0))
        assertEquals("12:05 PM", ScheduleMath.formatClock(12, 5))
        assertEquals("1:30 PM", ScheduleMath.formatClock(13, 30))
        assertEquals("11:59 PM", ScheduleMath.formatClock(23, 59))
    }

    @Test
    fun daysSummary_namesCommonPatterns() {
        assertEquals("Every day", ScheduleMath.daysSummary(127))
        assertEquals("Weekdays", ScheduleMath.daysSummary(0b0011111))
        assertEquals("Weekends", ScheduleMath.daysSummary(0b1100000))
        assertEquals("Mon, Wed", ScheduleMath.daysSummary(0b0000101))
        assertEquals("Sun", ScheduleMath.daysSummary(0b1000000))
        assertEquals("No days", ScheduleMath.daysSummary(0))
    }
}

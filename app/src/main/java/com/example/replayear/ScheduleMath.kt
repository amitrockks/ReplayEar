package com.example.replayear

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/**
 * Pure scheduling logic with no Android classes, so it can be unit-tested on a computer.
 *
 * Days are a bitmask: bit 0 = Monday ... bit 6 = Sunday.
 */
object ScheduleMath {
    const val ALL_DAYS = 0x7F
    private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    /**
     * The next moment strictly after [nowMillis] that falls on a selected day at [hour]:[minute]
     * in [zone], or null if no day is selected.
     */
    fun nextTriggerMillis(
        nowMillis: Long,
        hour: Int,
        minute: Int,
        daysMask: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if ((daysMask and ALL_DAYS) == 0) return null
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        // Today plus the next seven days always contains the next occurrence.
        for (offset in 0..7) {
            val date = today.plusDays(offset.toLong())
            val dayBit = date.dayOfWeek.value - 1          // Monday = 1 -> bit 0
            if (((daysMask shr dayBit) and 1) == 0) continue
            val candidate = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
            if (candidate > nowMillis) return candidate
        }
        return null
    }

    /** 9:05 pm -> "9:05 PM", midnight -> "12:00 AM" */
    fun formatClock(hour: Int, minute: Int): String {
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        val suffix = if (hour < 12) "AM" else "PM"
        return "$h12:${minute.toString().padStart(2, '0')} $suffix"
    }

    fun daysSummary(daysMask: Int): String {
        val mask = daysMask and ALL_DAYS
        return when (mask) {
            0 -> "No days"
            ALL_DAYS -> "Every day"
            0b0011111 -> "Weekdays"
            0b1100000 -> "Weekends"
            else -> DAY_NAMES.filterIndexed { i, _ -> ((mask shr i) and 1) == 1 }.joinToString(", ")
        }
    }

    /** Which bit stands for a given day of the week. */
    fun bitFor(day: DayOfWeek): Int = 1 shl (day.value - 1)
}

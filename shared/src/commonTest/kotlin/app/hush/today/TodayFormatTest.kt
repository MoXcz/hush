// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.today.ui.steppedTarget
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class TodayFormatTest {
    private val monday = LocalDate(2026, 12, 7)

    @Test
    fun `day titles and clock times are spelled out`() {
        assertEquals("Monday, 7 December", formatDayTitle(monday))
        assertEquals("09:05", formatClock(LocalTime(9, 5)))
        assertEquals("45 min", formatMinutes(45))
        assertEquals("1 h", formatMinutes(60))
        assertEquals("1 h 30 min", formatMinutes(90))
    }

    @Test
    fun `a carried to-do says the weekday within the week, else the date`() {
        assertEquals("Fri", formatSince(LocalDate(2026, 12, 4), monday))
        assertEquals("Tue", formatSince(LocalDate(2026, 12, 1), monday))
        assertEquals("27 Nov", formatSince(LocalDate(2026, 11, 27), monday))
    }

    @Test
    fun `weekdays read as a range, a list or every day`() {
        val weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        assertEquals("Mon–Fri", formatWeekdays(weekdays))
        assertEquals("Sat, Sun", formatWeekdays(setOf(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)))
        assertEquals("Mon, Wed, Fri", formatWeekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)))
        assertEquals("Every day", formatWeekdays(DayOfWeek.entries.toSet()))
        assertEquals("", formatWeekdays(emptySet()))
    }

    @Test
    fun `a custom target steps by five minutes within 5 min to 8 h`() {
        assertEquals(35, steppedTarget(30, up = true))
        assertEquals(25, steppedTarget(30, up = false))
        assertEquals(20, steppedTarget(22, up = false))
        assertEquals(25, steppedTarget(22, up = true))
        assertEquals(5, steppedTarget(5, up = false))
        assertEquals(480, steppedTarget(480, up = true))
    }
}

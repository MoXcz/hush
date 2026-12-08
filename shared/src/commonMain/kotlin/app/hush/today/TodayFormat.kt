// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber

// The UI is English only, so names are spelled out here instead of asking the platform's locale.

/** "Monday, 7 December". */
fun formatDayTitle(day: LocalDate): String = "${day.dayOfWeek.fullName()}, ${day.day} ${day.month.fullName()}"

/** "Fri" within the last six days, else "27 Nov". */
fun formatSince(
    createdDay: LocalDate,
    today: LocalDate,
): String =
    if (createdDay.daysUntil(today) in 1..6) {
        createdDay.dayOfWeek.fullName().take(3)
    } else {
        "${createdDay.day} ${createdDay.month.fullName().take(3)}"
    }

/** "Every day", "Mon–Fri", "Sat, Sun"; empty for no days. */
fun formatWeekdays(days: Set<DayOfWeek>): String {
    if (days.size == 7) return "Every day"
    val sorted = days.sortedBy { it.isoDayNumber }
    val consecutive = sorted.zipWithNext().all { (a, b) -> b.isoDayNumber == a.isoDayNumber + 1 }
    return if (sorted.size >= 3 && consecutive) {
        "${sorted.first().shortName()}–${sorted.last().shortName()}"
    } else {
        sorted.joinToString(", ") { it.shortName() }
    }
}

fun DayOfWeek.shortName(): String = fullName().take(3)

/** "19:00". */
fun formatClock(time: LocalTime): String = "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"

/** "15 min", "1 h", "1 h 30 min". */
fun formatMinutes(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> "$minutes min"
        rest == 0 -> "$hours h"
        else -> "$hours h $rest min"
    }
}

private fun DayOfWeek.fullName(): String = name.lowercase().replaceFirstChar { it.uppercase() }

private fun Month.fullName(): String = name.lowercase().replaceFirstChar { it.uppercase() }

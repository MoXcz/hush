// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.history.Session
import app.hush.stats.FocusStats
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

/** Focus time of one day, per to-do: finished work phases that started on [day], overflow included. */
object DayProgress {
    fun byItem(
        sessions: List<Session>,
        day: LocalDate,
        zone: TimeZone,
    ): Map<String, Duration> =
        onDay(sessions, day, zone)
            .mapNotNull { session -> session.agendaItemUid?.let { it to FocusStats.focusTime(session) } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, times) -> times.fold(Duration.ZERO, Duration::plus) }

    /** All focus time of [day], with or without a to-do. */
    fun total(
        sessions: List<Session>,
        day: LocalDate,
        zone: TimeZone,
    ): Duration = onDay(sessions, day, zone).fold(Duration.ZERO) { sum, it -> sum + FocusStats.focusTime(it) }

    private fun onDay(
        sessions: List<Session>,
        day: LocalDate,
        zone: TimeZone,
    ): List<Session> = sessions.filter { it.startedAt.toLocalDateTime(zone).date == day }
}

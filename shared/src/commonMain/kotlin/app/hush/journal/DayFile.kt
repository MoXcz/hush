// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.journal

import app.hush.history.Session
import app.hush.history.SessionOutcome
import app.hush.history.SessionType
import app.hush.stats.FocusStats
import app.hush.today.AgendaItem
import app.hush.today.AgendaKind
import app.hush.today.DayProgress
import app.hush.today.formatClock
import app.hush.today.formatSince
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

/** Everything one day's file shows. */
data class DayContent(
    val day: LocalDate,
    /** The day's to-dos and notes, deleted ones left out. */
    val items: List<AgendaItem>,
    /** Finished sessions; only work phases that started on [day] are used. */
    val sessions: List<Session>,
    /** Text of every to-do a session points at, wherever that to-do is now. */
    val todoTexts: Map<String, String>,
    /** Tag names by tag id, for sessions without a to-do. */
    val tagNames: Map<Long, String>,
    val zone: TimeZone,
)

/**
 * The Markdown file of one day, as `<folder>/YYYY-MM-DD.md`. Properties at the top are what
 * Obsidian Bases can query; the body is for reading. Hush only writes it, never reads it back.
 */
object DayFile {
    const val HEADER = "<!-- Written by Hush. Edits here are replaced. -->"

    fun fileName(day: LocalDate): String = "$day.md"

    /** The file's text, or null when the day has nothing to show (no file). */
    fun render(content: DayContent): String? {
        val day = content.day
        val zone = content.zone
        val todos = content.items.filter { it.kind == AgendaKind.Todo }
        val notes = content.items.filter { it.kind == AgendaKind.Note }.sortedBy { it.createdAt }
        val sessions =
            content.sessions
                .filter { it.type == SessionType.Work && it.endedAt != null && it.startedAt.toLocalDateTime(zone).date == day }
                .sortedBy { it.startedAt }
        if (todos.isEmpty() && notes.isEmpty() && sessions.isEmpty()) return null

        val progress = DayProgress.byItem(sessions, day, zone)
        val focus = sessions.fold(Duration.ZERO) { sum, it -> sum + FocusStats.focusTime(it) }
        val done = todos.filter { it.done }
        val open = todos.filter { !it.done }
        return buildString {
            line("---")
            line("date: $day")
            line("focus_minutes: ${focus.inWholeMinutes}")
            line("sessions: ${sessions.size}")
            line("todos_done: ${done.size}")
            line("todos_open: ${open.size}")
            line("tags:")
            line("  - hush")
            line("---")
            line(HEADER)
            if (todos.isNotEmpty()) {
                line()
                line("## To-dos")
                (done + open).forEach { line(todoLine(it, progress[it.uid] ?: Duration.ZERO, day)) }
            }
            if (sessions.isNotEmpty()) {
                line()
                line("## Sessions")
                sessions.forEach { line(sessionLine(it, content)) }
            }
            if (notes.isNotEmpty()) {
                line()
                line("## Log")
                notes.forEach { line("- ${formatClock(it.createdAt.toLocalDateTime(zone).time)} ${oneLine(it.text)}") }
            }
        }
    }

    private fun todoLine(
        item: AgendaItem,
        time: Duration,
        day: LocalDate,
    ): String {
        val minutes = time.inWholeMinutes
        val parts =
            buildList {
                add(oneLine(item.text))
                val target = item.targetMinutes
                when {
                    target != null -> add("$minutes / $target min")
                    minutes > 0 -> add("$minutes min")
                }
                item.remindAt?.takeIf { !item.done }?.let { add("⏰ ${formatClock(it)}") }
                if (item.createdDay != item.day) add("since ${formatSince(item.createdDay, day)}")
            }
        return "- [${if (item.done) "x" else " "}] ${parts.joinToString(" · ")}"
    }

    private fun sessionLine(
        session: Session,
        content: DayContent,
    ): String {
        val zone = content.zone
        val start = formatClock(session.startedAt.toLocalDateTime(zone).time)
        val end = formatClock(session.endedAt!!.toLocalDateTime(zone).time)
        val name =
            session.agendaItemUid?.let(content.todoTexts::get)
                ?: session.tagId?.let { content.tagNames[it.value] }
                ?: "Focus"
        val minutes = FocusStats.focusTime(session).inWholeMinutes
        val over = minutes - session.plannedMinutes
        val extra =
            when {
                session.outcome == SessionOutcome.Stopped -> " (stopped)"
                over > 0 -> " ($over over)"
                else -> ""
            }
        return "- $start–$end · ${oneLine(name)} · $minutes min$extra"
    }

    // A list item is one line; a newline in the text would end it.
    private fun oneLine(text: String): String = text.replace(Regex("\\s*\\R\\s*"), " ").trim()

    private fun StringBuilder.line(text: String = "") {
        append(text).append('\n')
    }
}

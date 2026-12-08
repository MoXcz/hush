// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.journal

import app.hush.history.Session
import app.hush.history.SessionId
import app.hush.history.SessionOutcome
import app.hush.history.SessionType
import app.hush.tags.TagId
import app.hush.today.AgendaItem
import app.hush.today.AgendaKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class DayFileTest {
    private val day = LocalDate(2026, 12, 7)
    private val zone = TimeZone.UTC
    private val morning = Instant.parse("2026-12-07T07:00:00Z")
    private var nextId = 1L

    private fun todo(
        uid: String,
        text: String,
        target: Int? = 30,
        done: Boolean = false,
        remind: LocalTime? = null,
        createdDay: LocalDate = day,
        position: Int = 0,
    ) = AgendaItem(
        uid,
        day,
        AgendaKind.Todo,
        text,
        morning,
        target,
        remind,
        createdDay = createdDay,
        doneAt = if (done) morning else null,
        position = position,
    )

    private fun note(
        at: String,
        text: String,
    ) = AgendaItem("note-$at", day, AgendaKind.Note, text, Instant.parse("2026-12-07T$at:00Z"))

    private fun session(
        start: String,
        focused: Int,
        planned: Int,
        todo: String? = null,
        stopped: Boolean = false,
        tag: Long? = 1,
    ): Session {
        val startedAt = Instant.parse("2026-12-07T$start:00Z")
        return Session(
            SessionId(nextId++),
            SessionType.Work,
            null,
            planned,
            startedAt,
            startedAt + focused.minutes,
            if (stopped) SessionOutcome.Stopped else SessionOutcome.Completed,
            tag?.let(::TagId),
            focused = focused.minutes,
            agendaItemUid = todo,
        )
    }

    @Test
    fun `renders the day as on the design page`() {
        val items =
            listOf(
                todo("aleman", "Aprender Alemán", done = true, position = 0),
                todo("boot", "Boot.dev", position = 1),
                todo("libros", "Libros (Go, Concurrency, Rust)", position = 2),
                todo("japones", "Aprender Japonés", position = 3),
                todo("neet", "NeetCode", remind = LocalTime(19, 0), position = 4),
                todo("datacamp", "Datacamp", position = 5),
                todo("banco", "Llamar al banco", target = null, done = true, remind = LocalTime(10, 0), position = 6),
                note("12:40", "Called the bank, appointment Thursday"),
            )
        val sessions =
            listOf(
                session("08:30", 32, planned = 32, todo = "aleman"),
                session("10:00", 22, planned = 15, todo = "boot"),
                session("11:00", 30, planned = 30, todo = "japones"),
                session("15:10", 15, planned = 15),
                session("16:00", 13, planned = 25, stopped = true),
            )
        val texts = items.associate { it.uid to it.text }
        val expected =
            """
            ---
            date: 2026-12-07
            focus_minutes: 112
            sessions: 5
            todos_done: 2
            todos_open: 5
            tags:
              - hush
            ---
            <!-- Written by Hush. Edits here are replaced. -->

            ## To-dos
            - [x] Aprender Alemán · 32 / 30 min
            - [x] Llamar al banco
            - [ ] Boot.dev · 22 / 30 min
            - [ ] Libros (Go, Concurrency, Rust) · 0 / 30 min
            - [ ] Aprender Japonés · 30 / 30 min
            - [ ] NeetCode · 0 / 30 min · ⏰ 19:00
            - [ ] Datacamp · 0 / 30 min

            ## Sessions
            - 08:30–09:02 · Aprender Alemán · 32 min
            - 10:00–10:22 · Boot.dev · 22 min (7 over)
            - 11:00–11:30 · Aprender Japonés · 30 min
            - 15:10–15:25 · Focus · 15 min
            - 16:00–16:13 · Focus · 13 min (stopped)

            ## Log
            - 12:40 Called the bank, appointment Thursday

            """.trimIndent()
        assertEquals(expected, DayFile.render(DayContent(day, items, sessions, texts, mapOf(1L to "Focus"), zone)))
    }

    @Test
    fun `Spanish text, a carried to-do, a multi-line note and a tag name`() {
        val items =
            listOf(
                todo("banco", "Llamar al banco ¿mañana?", target = null, createdDay = LocalDate(2026, 12, 4), remind = LocalTime(9, 5)),
                note("09:05", "Dormí mal,\nempiezo despacio 😴"),
            )
        val sessions = listOf(session("09:10", 25, planned = 25, tag = 3))
        val expected =
            """
            ---
            date: 2026-12-07
            focus_minutes: 25
            sessions: 1
            todos_done: 0
            todos_open: 1
            tags:
              - hush
            ---
            <!-- Written by Hush. Edits here are replaced. -->

            ## To-dos
            - [ ] Llamar al banco ¿mañana? · ⏰ 09:05 · since Fri

            ## Sessions
            - 09:10–09:35 · Lectura · 25 min

            ## Log
            - 09:05 Dormí mal, empiezo despacio 😴

            """.trimIndent()
        assertEquals(expected, DayFile.render(DayContent(day, items, sessions, emptyMap(), mapOf(3L to "Lectura"), zone)))
        assertEquals("2026-12-07.md", DayFile.fileName(day))
    }

    @Test
    fun `an empty day has no file, and other days' sessions don't count`() {
        val yesterday =
            Session(
                SessionId(9),
                SessionType.Work,
                null,
                25,
                Instant.parse("2026-12-06T23:50:00Z"),
                Instant.parse("2026-12-07T00:15:00Z"),
                SessionOutcome.Completed,
            )
        assertNull(DayFile.render(DayContent(day, emptyList(), listOf(yesterday), emptyMap(), emptyMap(), zone)))
    }
}

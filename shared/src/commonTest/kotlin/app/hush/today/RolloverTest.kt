// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

class RolloverTest {
    private val monday = LocalDate(2026, 12, 7)
    private val friday = LocalDate(2026, 12, 4)
    private val now = Instant.parse("2026-12-07T08:00:00Z")
    private val weekdays =
        DayTemplate(
            "weekdays",
            "Weekdays",
            setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
            position = 0,
            items =
                listOf(
                    TemplateItem("boot", "weekdays", "Boot.dev", 30, position = 1),
                    TemplateItem("aleman", "weekdays", "Aprender Alemán", 30, position = 0),
                    TemplateItem("neet", "weekdays", "NeetCode", 30, LocalTime(19, 0), position = 2),
                ),
        )
    private val weekend =
        DayTemplate(
            "weekend",
            "Weekend",
            setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
            position = 1,
            items = listOf(TemplateItem("libros", "weekend", "Libros", 60)),
        )
    private val mondays =
        DayTemplate("mon", "Mondays", setOf(DayOfWeek.MONDAY), position = 2, items = listOf(TemplateItem("gym", "mon", "Gym")))

    private fun plan(
        alreadyCopied: Boolean = false,
        templates: List<DayTemplate> = listOf(weekdays, weekend, mondays),
        openBefore: List<AgendaItem> = emptyList(),
        nextPosition: Int = 0,
    ) = Rollover.plan(monday, alreadyCopied, templates, openBefore, nextPosition, now)

    private fun todo(
        uid: String,
        day: LocalDate = friday,
        templateItemUid: String? = null,
        done: Boolean = false,
        kind: AgendaKind = AgendaKind.Todo,
    ) = AgendaItem(
        uid,
        day,
        kind,
        uid,
        createdAt = now,
        templateItemUid = templateItemUid,
        doneAt = if (done) now else null,
    )

    @Test
    fun `every template matching the weekday is copied in template and item order`() {
        val copies = plan().copies
        assertEquals(listOf("Aprender Alemán", "Boot.dev", "NeetCode", "Gym"), copies.map { it.text })
        assertEquals(listOf(0, 1, 2, 3), copies.map { it.position })
        assertTrue(copies.all { it.day == monday && it.kind == AgendaKind.Todo && it.createdDay == monday })
        assertEquals(LocalTime(19, 0), copies[2].remindAt)
        assertEquals(30, copies[0].targetMinutes)
    }

    @Test
    fun `a copy's uid comes from its template item and the day, so both devices make the same row`() {
        val copies = plan().copies
        assertEquals("aleman@2026-12-07", copies[0].uid)
        assertEquals("aleman", copies[0].templateItemUid)
        assertEquals(copies, plan().copies)
    }

    @Test
    fun `a day already filled gets no copies, so a deleted copy stays deleted`() {
        val plan = plan(alreadyCopied = true)
        assertTrue(plan.copies.isEmpty())
        assertTrue(!plan.markCopied)
    }

    @Test
    fun `unfinished one-off to-dos move to today and keep the day they were added`() {
        val moved = plan(openBefore = listOf(todo("bank")), nextPosition = 5).moved.single()
        assertEquals(monday, moved.day)
        assertEquals(friday, moved.createdDay)
        assertEquals("bank", moved.uid)
        assertEquals(9, moved.position)
    }

    @Test
    fun `unfinished template to-dos, finished to-dos and notes stay on their day`() {
        val plan =
            plan(
                openBefore =
                    listOf(
                        todo("boot@2026-12-04", templateItemUid = "boot"),
                        todo("done", done = true),
                        todo("note", kind = AgendaKind.Note),
                    ),
            )
        assertTrue(plan.moved.isEmpty())
    }

    @Test
    fun `running it again changes nothing`() {
        val first = plan(openBefore = listOf(todo("bank")))
        val second = plan(alreadyCopied = true, openBefore = first.moved)
        assertTrue(second.isEmpty)
    }

    @Test
    fun `weekdays round-trip through the stored mask`() {
        val days = setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)
        assertEquals(0b1000001, days.toMask())
        assertEquals(days, weekdaysOf(days.toMask()))
        assertEquals(DayOfWeek.entries.toSet(), weekdaysOf(0b1111111))
    }
}

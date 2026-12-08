// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.data.db

import androidx.room3.Room
import app.hush.core.AppDispatchers
import app.hush.sync.FakeDeviceIdentity
import app.hush.today.AgendaDraft
import app.hush.today.AgendaKind
import app.hush.today.RoomAgendaRepository
import app.hush.today.RoomTemplateRepository
import app.hush.today.TemplateItemDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class RoomAgendaRepositoryTest {
    private val database =
        buildAppDatabase(
            Room.databaseBuilder<AppDatabase>(Files.createTempDirectory("db").resolve("test.db").toString()),
            AppDispatchers(io = Dispatchers.IO, default = Dispatchers.Default),
        )
    private var now = Instant.parse("2026-12-07T14:00:00Z")
    private val clock =
        object : Clock {
            override fun now(): Instant = now
        }
    private val agenda = RoomAgendaRepository(database.agendaDao(), clock, FakeDeviceIdentity("phone"))
    private val templates = RoomTemplateRepository(database.templateDao(), clock, FakeDeviceIdentity("phone"))
    private val friday = LocalDate(2026, 12, 4)
    private val monday = LocalDate(2026, 12, 7)
    private val tuesday = LocalDate(2026, 12, 8)

    @AfterTest
    fun close() = database.close()

    private suspend fun itemTexts(): List<String> =
        templates.templates
            .first()[0]
            .items
            .map { it.text }

    private suspend fun weekdaysTemplate(): String {
        val uid = templates.addTemplate("Weekdays", setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY))
        templates.addItem(uid, TemplateItemDraft("Aprender Alemán", 30))
        templates.addItem(uid, TemplateItemDraft("NeetCode", 30, LocalTime(19, 0)))
        return uid
    }

    @Test
    fun `a to-do and a note keep any text, and a note drops target and reminder`() =
        runBlocking {
            val todo = agenda.add(monday, AgendaDraft(AgendaKind.Todo, "  Llamar al banco ", 30, LocalTime(10, 0)))
            val note = agenda.add(monday, AgendaDraft(AgendaKind.Note, "Dormí mal, empiezo despacio 😴", 15, LocalTime(9, 0)))
            val items = agenda.day(monday).first()
            assertEquals(listOf(todo, note), items.map { it.uid })
            assertEquals("Llamar al banco", items[0].text)
            assertEquals(LocalTime(10, 0), items[0].remindAt)
            assertEquals("Dormí mal, empiezo despacio 😴", items[1].text)
            assertNull(items[1].targetMinutes)
            assertNull(items[1].remindAt)
            assertEquals(now, items[1].createdAt)
            val row = assertNotNull(database.agendaDao().get(todo))
            assertEquals("phone", row.updatedBy)
            assertEquals(now.toEpochMilliseconds(), row.updatedAtMillis)
        }

    @Test
    fun `tick, untick, delete and restore`() =
        runBlocking {
            val uid = agenda.add(monday, AgendaDraft(AgendaKind.Todo, "Boot.dev", 30))
            agenda.setDone(uid, true)
            assertEquals(now, agenda.item(uid)?.doneAt)
            agenda.setDone(uid, false)
            assertNull(agenda.item(uid)?.doneAt)
            agenda.delete(uid)
            assertTrue(agenda.day(monday).first().isEmpty())
            assertTrue(assertNotNull(database.agendaDao().get(uid)).deleted)
            agenda.restore(uid)
            assertEquals(listOf(uid), agenda.day(monday).first().map { it.uid })
        }

    @Test
    fun `the first rollover of a day copies the templates once, and a deleted copy stays deleted`() =
        runBlocking {
            weekdaysTemplate()
            agenda.rollover(monday)
            val copies = agenda.day(monday).first()
            assertEquals(listOf("Aprender Alemán", "NeetCode"), copies.map { it.text })
            val row = assertNotNull(database.agendaDao().get(copies[0].uid))
            assertEquals(0L, row.updatedAtMillis)
            assertEquals("", row.updatedBy)

            agenda.delete(copies[0].uid)
            agenda.rollover(monday)
            assertEquals(listOf("NeetCode"), agenda.day(monday).first().map { it.text })
        }

    @Test
    fun `template edits reach the next day, never one already filled`() =
        runBlocking {
            val template = weekdaysTemplate()
            agenda.rollover(monday)
            val item =
                templates.templates
                    .first()
                    .single()
                    .items[0]
            templates.updateItem(item.uid, TemplateItemDraft("Deutsch", 45))
            templates.addItem(template, TemplateItemDraft("Gym"))
            agenda.rollover(monday)
            assertEquals(listOf("Aprender Alemán", "NeetCode"), agenda.day(monday).first().map { it.text })
            agenda.rollover(tuesday)
            assertEquals(listOf("Deutsch", "NeetCode", "Gym"), agenda.day(tuesday).first().map { it.text })
            assertEquals(45, agenda.day(tuesday).first()[0].targetMinutes)
        }

    @Test
    fun `unfinished one-off to-dos move to the new day, template copies stay behind`() =
        runBlocking {
            weekdaysTemplate()
            agenda.rollover(monday)
            val bank = agenda.add(monday, AgendaDraft(AgendaKind.Todo, "Llamar al banco"))
            val done = agenda.add(monday, AgendaDraft(AgendaKind.Todo, "Done"))
            agenda.setDone(done, true)
            agenda.add(monday, AgendaDraft(AgendaKind.Note, "A note"))
            now = Instant.parse("2026-12-08T14:00:00Z")
            agenda.rollover(tuesday)

            val tuesdayItems = agenda.day(tuesday).first()
            assertEquals(listOf("Aprender Alemán", "NeetCode", "Llamar al banco"), tuesdayItems.map { it.text })
            val moved = tuesdayItems.last()
            assertEquals(bank, moved.uid)
            assertEquals(monday, moved.createdDay)
            assertEquals(listOf("Aprender Alemán", "NeetCode", "Done", "A note"), agenda.day(monday).first().map { it.text })
        }

    @Test
    fun `a carried to-do keeps the day it was first added across several rollovers`() =
        runBlocking {
            agenda.add(friday, AgendaDraft(AgendaKind.Todo, "Llamar al banco"))
            agenda.rollover(monday)
            agenda.rollover(tuesday)
            assertEquals(
                friday,
                agenda
                    .day(tuesday)
                    .first()
                    .single()
                    .createdDay,
            )
        }

    @Test
    fun `templates reorder, and deleting one hides its items`() =
        runBlocking {
            val first = weekdaysTemplate()
            val second = templates.addTemplate("Weekend", setOf(DayOfWeek.SATURDAY))
            templates.moveTemplate(second, up = true)
            assertEquals(listOf("Weekend", "Weekdays"), templates.templates.first().map { it.name })
            val items = templates.templates.first()[1].items
            templates.moveItem(items[1].uid, up = true)
            assertEquals(
                listOf("NeetCode", "Aprender Alemán"),
                templates.templates
                    .first()[1]
                    .items
                    .map { it.text },
            )
            templates.deleteTemplate(first)
            assertEquals(listOf("Weekend"), templates.templates.first().map { it.name })
            agenda.rollover(monday)
            assertTrue(agenda.day(monday).first().isEmpty())
        }

    @Test
    fun `a note can't be ticked, and a deleted item can't be edited`() =
        runBlocking {
            val note = agenda.add(monday, AgendaDraft(AgendaKind.Note, "Note"))
            agenda.setDone(note, true)
            assertNull(agenda.item(note)?.doneAt)
            agenda.delete(note)
            agenda.edit(note, AgendaDraft(AgendaKind.Todo, "Changed"))
            assertEquals("Note", assertNotNull(database.agendaDao().get(note)).text)
        }

    @Test
    fun `moving past either end does nothing, and a deleted template can't be edited`() =
        runBlocking {
            val uid = weekdaysTemplate()
            templates.moveTemplate(uid, up = true)
            templates.moveTemplate(uid, up = false)
            val items =
                templates.templates
                    .first()
                    .single()
                    .items
            templates.moveItem(items.last().uid, up = false)
            assertEquals(
                listOf("Aprender Alemán", "NeetCode"),
                templates.templates
                    .first()
                    .single()
                    .items
                    .map { it.text },
            )
            templates.deleteTemplate(uid)
            templates.updateTemplate(uid, "Renamed", emptySet())
            templates.updateItem(items[0].uid, TemplateItemDraft("Renamed"))
            assertEquals("Weekdays", assertNotNull(database.templateDao().template(uid)).name)
            assertEquals(now.toEpochMilliseconds(), assertNotNull(database.templateDao().item(items[0].uid)).updatedAtMillis)
            assertTrue(assertNotNull(database.templateDao().item(items[0].uid)).deleted)
        }

    @Test
    fun `a day knows the one-off to-dos that moved on from it`() =
        runBlocking {
            weekdaysTemplate()
            agenda.rollover(monday)
            agenda.add(friday, AgendaDraft(AgendaKind.Todo, "Llamar al banco"))
            agenda.rollover(tuesday)
            assertEquals(listOf("Llamar al banco"), agenda.carriedPast(friday).first().map { it.text })
            assertEquals(listOf("Llamar al banco"), agenda.carriedPast(monday).first().map { it.text })
            assertTrue(agenda.carriedPast(tuesday).first().isEmpty())
        }
}

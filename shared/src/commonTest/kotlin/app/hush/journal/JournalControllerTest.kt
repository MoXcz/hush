// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.journal

import app.hush.history.FakeSessionRepository
import app.hush.tags.FakeTagRepository
import app.hush.timer.TestClock
import app.hush.today.AgendaDraft
import app.hush.today.AgendaKind
import app.hush.today.DayRollover
import app.hush.today.FakeAgendaRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class JournalControllerTest {
    // 21:00 UTC on Thursday 5 November.
    private val start = Instant.parse("2026-11-05T21:00:00Z")
    private val thursday = LocalDate(2026, 11, 5)
    private val friday = LocalDate(2026, 11, 6)
    private val storage = FakeJournalStorage()
    private lateinit var agenda: FakeAgendaRepository
    private lateinit var days: DayRollover

    private fun TestScope.controller(): JournalController {
        val clock = TestClock(testScheduler, start)
        agenda = FakeAgendaRepository(clock)
        days = DayRollover(agenda, clock, { TimeZone.UTC }, backgroundScope)
        return JournalController(agenda, FakeSessionRepository(), FakeTagRepository(), days, storage, { TimeZone.UTC }, backgroundScope)
    }

    @Test
    fun `a day is written a few seconds after a change, not on every keystroke`() =
        runTest {
            controller().start()
            runCurrent()
            agenda.add(thursday, AgendaDraft(AgendaKind.Todo, "Aprender Alemán", 30))
            advanceTimeBy(1.seconds)
            agenda.add(thursday, AgendaDraft(AgendaKind.Note, "Dormí mal"))
            advanceTimeBy(1.seconds)
            runCurrent()
            assertFalse(thursday in storage.files)
            advanceTimeBy(3.seconds)
            runCurrent()
            val file = storage.files.getValue(thursday)
            assertTrue("- [ ] Aprender Alemán · 0 / 30 min" in file, file)
            assertTrue("Dormí mal" in file, file)
            assertEquals(1, storage.writes.count { it == thursday })
        }

    @Test
    fun `nothing is written without a folder, and picking one writes the day`() =
        runTest {
            storage.folder.value = JournalFolder.NotSet
            controller().start()
            agenda.add(thursday, AgendaDraft(AgendaKind.Todo, "Boot.dev"))
            advanceTimeBy(10.seconds)
            runCurrent()
            assertTrue(storage.writes.isEmpty())
            storage.folder.value = JournalFolder.Ready("Hush")
            advanceTimeBy(5.seconds)
            runCurrent()
            assertTrue(thursday in storage.files)
        }

    @Test
    fun `an emptied day keeps its last file, since Hush never deletes from the vault`() =
        runTest {
            controller().start()
            val uid = agenda.add(thursday, AgendaDraft(AgendaKind.Todo, "Boot.dev"))
            advanceTimeBy(5.seconds)
            runCurrent()
            agenda.delete(uid)
            advanceTimeBy(5.seconds)
            runCurrent()
            assertTrue("Boot.dev" in storage.files.getValue(thursday))
            assertEquals(1, storage.writes.size)
        }

    @Test
    fun `a day's file keeps the one-off to-dos that moved on from it, open`() =
        runTest {
            controller().start()
            days.start()
            runCurrent()
            agenda.add(thursday, AgendaDraft(AgendaKind.Todo, "Llamar al banco"))
            advanceTimeBy(3.hours + 2.seconds)
            runCurrent()
            assertTrue("- [ ] Llamar al banco" in storage.files[thursday].orEmpty())
            advanceTimeBy(5.seconds)
            runCurrent()
            assertTrue("- [ ] Llamar al banco · since Thu" in storage.files.getValue(friday), storage.files.getValue(friday))
            assertTrue("- [ ] Llamar al banco" in storage.files.getValue(thursday), storage.files.getValue(thursday))
            assertTrue("todos_open: 1" in storage.files.getValue(thursday))
        }

    @Test
    fun `a folder picked again after it was lost gets the files even if nothing changed`() =
        runTest {
            controller().start()
            agenda.add(thursday, AgendaDraft(AgendaKind.Todo, "Boot.dev"))
            advanceTimeBy(5.seconds)
            runCurrent()
            storage.folder.value = JournalFolder.Lost
            runCurrent()
            storage.files.clear()
            storage.folder.value = JournalFolder.Ready("Hush")
            advanceTimeBy(5.seconds)
            runCurrent()
            assertTrue(thursday in storage.files)
        }

    @Test
    fun `picking another folder while one is ready writes the files there`() =
        runTest {
            controller().start()
            agenda.add(thursday, AgendaDraft(AgendaKind.Todo, "Boot.dev"))
            advanceTimeBy(5.seconds)
            runCurrent()
            storage.files.clear()
            storage.folder.value = JournalFolder.Ready("Journal", "content://other")
            advanceTimeBy(5.seconds)
            runCurrent()
            assertTrue(thursday in storage.files)
        }
}

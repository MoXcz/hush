// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today.ui

import app.hush.activities.FakeActivityRepository
import app.hush.blocker.fake.FakeBlocker
import app.hush.blocklists.FakeBlockListRepository
import app.hush.history.FakeSessionRepository
import app.hush.history.SessionOutcome
import app.hush.journal.FakeJournalStorage
import app.hush.journal.JournalFolder
import app.hush.settings.FakeSettingsRepository
import app.hush.tags.FakeTagRepository
import app.hush.timer.FakePhaseAlerts
import app.hush.timer.FakeTimerStateStore
import app.hush.timer.FakeWakeupScheduler
import app.hush.timer.StartRequests
import app.hush.timer.TestClock
import app.hush.timer.TimerController
import app.hush.today.AgendaDraft
import app.hush.today.AgendaKind
import app.hush.today.DayRollover
import app.hush.today.FakeAgendaRepository
import app.hush.today.TodoStarter
import app.hush.usage.FakeAppUsageReader
import app.hush.usage.FakeAppUsageRepository
import app.hush.usage.WorkUsageRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    // 09:00 in UTC on Thursday 5 November, as TestClock starts.
    private val today = LocalDate(2026, 11, 5)
    private val sessions = FakeSessionRepository()
    private val starts = StartRequests()
    private val journal = FakeJournalStorage()
    private lateinit var agenda: FakeAgendaRepository
    private lateinit var timer: TimerController

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.viewModel(): TodayViewModel {
        val clock = TestClock(testScheduler)
        agenda = FakeAgendaRepository(clock)
        val days = DayRollover(agenda, clock, { TimeZone.UTC }, backgroundScope)
        val activities = FakeActivityRepository()
        timer =
            TimerController(
                FakeBlocker(),
                FakeSettingsRepository(),
                FakeBlockListRepository(),
                FakeTagRepository(),
                activities,
                agenda,
                days,
                FakeTimerStateStore(),
                FakeWakeupScheduler(),
                FakePhaseAlerts(),
                sessions,
                WorkUsageRecorder(FakeAppUsageReader(), FakeAppUsageRepository(), backgroundScope),
                clock,
                backgroundScope,
            )
        runCurrent()
        return TodayViewModel(
            agenda,
            days,
            sessions,
            activities,
            timer,
            TodoStarter(timer, starts),
            { TimeZone.UTC },
            clock,
            journal,
        ).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            runCurrent()
        }
    }

    private fun TestScope.act(
        vm: TodayViewModel,
        action: TodayAction,
    ) {
        vm.onAction(action)
        runCurrent()
    }

    @Test
    fun `quick add makes a to-do with the picked target, or a note stamped with the time`() =
        runTest {
            val vm = viewModel()
            act(vm, TodayAction.SetQuickTarget(30))
            act(vm, TodayAction.QuickAdd("  Aprender Alemán "))
            act(vm, TodayAction.SetQuickKind(AgendaKind.Note))
            act(vm, TodayAction.QuickAdd("Dormí mal"))
            act(vm, TodayAction.QuickAdd("   "))
            val state = vm.uiState.value
            assertEquals(listOf("Aprender Alemán"), state.todos.map { it.item.text })
            assertEquals(
                30,
                state.todos
                    .single()
                    .item.targetMinutes,
            )
            assertEquals(listOf("Dormí mal"), state.notes.map { it.item.text })
            assertEquals(LocalTime(9, 0), state.notes.single().time)
            assertNull(
                state.notes
                    .single()
                    .item.targetMinutes,
            )
        }

    @Test
    fun `ticking moves a to-do to Done, and Undo brings it back`() =
        runTest {
            val vm = viewModel()
            val uid = agenda.add(today, AgendaDraft(AgendaKind.Todo, "Boot.dev"))
            act(vm, TodayAction.Tick(uid, true))
            assertTrue(
                vm.uiState.value.todos
                    .isEmpty(),
            )
            assertEquals(
                listOf(uid),
                vm.uiState.value.done
                    .map { it.item.uid },
            )
            assertEquals(TodayNotice.Ticked(uid, "Boot.dev"), vm.uiState.value.notice)
            act(vm, TodayAction.Undo)
            assertEquals(
                listOf(uid),
                vm.uiState.value.todos
                    .map { it.item.uid },
            )
            assertNull(vm.uiState.value.notice)
        }

    @Test
    fun `deleting can be undone`() =
        runTest {
            val vm = viewModel()
            val uid = agenda.add(today, AgendaDraft(AgendaKind.Todo, "Boot.dev"))
            act(vm, TodayAction.Delete(uid))
            assertTrue(
                vm.uiState.value.todos
                    .isEmpty(),
            )
            assertEquals(TodayNotice.Deleted(uid, "Boot.dev"), vm.uiState.value.notice)
            act(vm, TodayAction.Undo)
            assertEquals(
                listOf(uid),
                vm.uiState.value.todos
                    .map { it.item.uid },
            )
        }

    @Test
    fun `▶ picks the to-do, asks the timer to start and opens it`() =
        runTest {
            val vm = viewModel()
            val uid = agenda.add(today, AgendaDraft(AgendaKind.Todo, "Boot.dev", 30))
            act(vm, TodayAction.Start(uid))
            assertTrue(vm.uiState.value.openTimer)
            assertTrue(starts.pending.value)
            assertEquals(uid, timer.state.value.agendaItemUid)
            act(vm, TodayAction.TimerOpened)
            assertFalse(vm.uiState.value.openTimer)
        }

    @Test
    fun `▶ while a work phase runs says so and starts nothing`() =
        runTest {
            val vm = viewModel()
            val first = agenda.add(today, AgendaDraft(AgendaKind.Todo, "Boot.dev"))
            val second = agenda.add(today, AgendaDraft(AgendaKind.Todo, "NeetCode"))
            timer.selectAgendaItem(first)
            timer.start()
            runCurrent()
            act(vm, TodayAction.Start(second))
            assertEquals(TodayNotice.WorkInProgress, vm.uiState.value.notice)
            assertFalse(vm.uiState.value.openTimer)
            assertFalse(starts.pending.value)
            assertEquals(first, timer.state.value.agendaItemUid)
        }

    @Test
    fun `progress counts today's finished phases and the running one, overflow included`() =
        runTest {
            val vm = viewModel()
            val uid = agenda.add(today, AgendaDraft(AgendaKind.Todo, "Boot.dev", 30))
            val start = Instant.parse("2026-11-05T08:00:00Z")
            sessions.recordWork(
                null,
                null,
                15,
                start,
                start + 22.minutes,
                SessionOutcome.Completed,
                focused = 22.minutes,
                agendaItemUid = uid,
            )
            timer.selectAgendaItem(uid)
            timer.start()
            advanceTimeBy(10.minutes)
            runCurrent()
            val row =
                vm.uiState.value.todos
                    .single()
            assertEquals(32, row.minutes)
            assertTrue(row.running)
            assertTrue(row.reached)
            assertEquals(32, vm.uiState.value.focusMinutes)
        }

    @Test
    fun `the sheet adds and edits a to-do with a custom target, a reminder and a kind change`() =
        runTest {
            val vm = viewModel()
            act(vm, TodayAction.New)
            val editor = assertNotNull(vm.uiState.value.editor)
            assertFalse(editor.canSave)
            act(vm, TodayAction.EditorChanged(editor.copy(text = "NeetCode", targetMinutes = 45, remindAt = LocalTime(19, 0))))
            act(vm, TodayAction.Save)
            assertNull(vm.uiState.value.editor)
            val item =
                vm.uiState.value.todos
                    .single()
                    .item
            assertEquals(45, item.targetMinutes)
            assertEquals(LocalTime(19, 0), item.remindAt)

            act(vm, TodayAction.Edit(item.uid))
            act(vm, TodayAction.EditorChanged(assertNotNull(vm.uiState.value.editor).copy(kind = AgendaKind.Note)))
            act(vm, TodayAction.Save)
            assertTrue(
                vm.uiState.value.todos
                    .isEmpty(),
            )
            val note =
                vm.uiState.value.notes
                    .single()
                    .item
            assertNull(note.targetMinutes)
            assertNull(note.remindAt)
        }

    @Test
    fun `a carried to-do keeps the day it was added for its label`() =
        runTest {
            val vm = viewModel()
            agenda.add(LocalDate(2026, 11, 3), AgendaDraft(AgendaKind.Todo, "Llamar al banco"))
            agenda.rollover(today)
            runCurrent()
            val item =
                vm.uiState.value.todos
                    .single()
                    .item
            assertEquals(LocalDate(2026, 11, 3), item.createdDay)
            assertEquals(today, item.day)
        }

    @Test
    fun `a lost journal folder shows one line that opens the picker`() =
        runTest {
            val vm = viewModel()
            assertFalse(vm.uiState.value.journalLost)
            journal.folder.value = JournalFolder.Lost
            runCurrent()
            assertTrue(vm.uiState.value.journalLost)
            act(vm, TodayAction.PickJournalFolder)
            assertEquals(1, journal.picks)
        }
}

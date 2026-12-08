// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.history.FakeSessionRepository
import app.hush.history.SessionOutcome
import app.hush.settings.FakeSettingsRepository
import app.hush.settings.Settings
import app.hush.timer.TestClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class FakeReminderAlarms : ReminderAlarms {
    var next: Instant? = null
    var dayStart: Instant? = null

    override fun scheduleNext(at: Instant?) {
        next = at
    }

    override fun scheduleDayStart(at: Instant?) {
        dayStart = at
    }
}

class FakeReminderNotifier : ReminderNotifier {
    val shown = mutableListOf<Pair<String, Int>>()
    val cancelled = mutableListOf<String>()

    override fun show(
        item: AgendaItem,
        minutesToday: Int,
    ) {
        shown += item.text to minutesToday
    }

    override fun cancel(uid: String) {
        cancelled += uid
    }
}

class FakeReminderStore(
    var at: Instant? = null,
) : ReminderStore {
    override suspend fun lastChecked(): Instant? = at

    override suspend fun setLastChecked(at: Instant) {
        this.at = at
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RemindersTest {
    private val zone = TimeZone.UTC

    // TestClock starts at 09:00 UTC on Thursday 5 November.
    private val day = LocalDate(2026, 11, 5)
    private val nine = Instant.parse("2026-11-05T09:00:00Z")
    private val settings = FakeSettingsRepository()
    private val sessions = FakeSessionRepository()
    private val alarms = FakeReminderAlarms()
    private val notifier = FakeReminderNotifier()
    private val store = FakeReminderStore()
    private lateinit var agenda: FakeAgendaRepository

    private fun TestScope.controller(): ReminderController {
        val clock = TestClock(testScheduler)
        agenda = FakeAgendaRepository(clock)
        val days = DayRollover(agenda, clock, { zone }, backgroundScope)
        return ReminderController(agenda, days, settings, sessions, store, alarms, notifier, clock, { zone }, backgroundScope)
    }

    private fun item(
        uid: String,
        time: LocalTime?,
        kind: AgendaKind = AgendaKind.Todo,
        on: LocalDate = day,
        done: Boolean = false,
    ) = AgendaItem(uid, on, kind, uid, nine, remindAt = time, doneAt = if (done) nine else null)

    @Test
    fun `due reminders are open to-dos of today whose time passed since the last check, at most half an hour ago`() {
        val items =
            listOf(
                item("a", LocalTime(8, 50)),
                item("b", LocalTime(8, 20)),
                item("c", LocalTime(8, 55), done = true),
                item("d", LocalTime(8, 55), kind = AgendaKind.Note),
                item("e", LocalTime(8, 55), on = LocalDate(2026, 11, 4)),
                item("f", LocalTime(9, 30)),
                item("g", null),
            )
        assertEquals(listOf("a"), ReminderPlan.due(items, day, zone, since = nine - 2.hours, now = nine).map { it.uid })
        assertEquals(emptyList(), ReminderPlan.due(items, day, zone, since = nine - 5.minutes, now = nine))
        assertEquals(nine + 30.minutes, ReminderPlan.next(items, day, zone, nine))
        assertEquals(Instant.parse("2026-11-06T00:01:00Z"), ReminderPlan.dayStart(day, zone))
        assertEquals(Instant.parse("2026-11-06T06:01:00Z"), ReminderPlan.dayStart(day, TimeZone.of("America/Mexico_City")))
    }

    @Test
    fun `a check shows each due reminder once with today's progress and schedules the next`() =
        runTest {
            val reminders = controller()
            store.at = nine - 1.hours
            val bank = agenda.add(day, AgendaDraft(AgendaKind.Todo, "Llamar al banco", remindAt = LocalTime(8, 45)))
            agenda.add(day, AgendaDraft(AgendaKind.Todo, "NeetCode", 30, LocalTime(19, 0)))
            sessions.recordWork(
                null,
                null,
                25,
                nine - 2.hours,
                nine - 1.hours,
                SessionOutcome.Completed,
                agendaItemUid = bank,
                focused = 12.minutes,
            )
            reminders.check()
            assertEquals(listOf("Llamar al banco" to 12), notifier.shown)
            assertEquals(Instant.parse("2026-11-05T19:00:00Z"), alarms.next)
            assertEquals(Instant.parse("2026-11-06T00:01:00Z"), alarms.dayStart)
            assertEquals(nine, store.at)
            reminders.check()
            assertEquals(1, notifier.shown.size)
        }

    @Test
    fun `the first check ever shows nothing old`() =
        runTest {
            val reminders = controller()
            agenda.add(day, AgendaDraft(AgendaKind.Todo, "Old", remindAt = LocalTime(8, 59)))
            reminders.check()
            assertTrue(notifier.shown.isEmpty())
        }

    @Test
    fun `reminders fire on time while the app runs, and ticking takes one back`() =
        runTest {
            val reminders = controller()
            store.at = nine
            val uid = agenda.add(day, AgendaDraft(AgendaKind.Todo, "NeetCode", 30, LocalTime(9, 30)))
            reminders.start()
            runCurrent()
            assertEquals(nine + 30.minutes, alarms.next)
            advanceTimeBy(30.minutes)
            runCurrent()
            assertEquals(listOf("NeetCode" to 0), notifier.shown)
            agenda.setDone(uid, true)
            runCurrent()
            assertEquals(uid, notifier.cancelled.last())
            assertNull(alarms.next)
        }

    @Test
    fun `with reminders off nothing shows and no wakeups are kept`() =
        runTest {
            settings.settings.value = Settings(remindersOn = false)
            val reminders = controller()
            store.at = nine - 1.hours
            agenda.add(day, AgendaDraft(AgendaKind.Todo, "Llamar al banco", remindAt = LocalTime(8, 45)))
            agenda.add(day, AgendaDraft(AgendaKind.Todo, "NeetCode", remindAt = LocalTime(19, 0)))
            reminders.check()
            assertTrue(notifier.shown.isEmpty())
            assertNull(alarms.next)
            assertNull(alarms.dayStart)
        }

    @Test
    fun `the day-start wakeup fills the day so a template reminder exists without opening Hush`() =
        runTest {
            store.at = nine
            val templates =
                FakeTemplateRepository(
                    listOf(
                        DayTemplate(
                            "t",
                            "Daily",
                            kotlinx.datetime.DayOfWeek.entries
                                .toSet(),
                            items = listOf(TemplateItem("i", "t", "Read", remindAt = LocalTime(9, 30))),
                        ),
                    ),
                )
            val clock = TestClock(testScheduler)
            val agenda2 = FakeAgendaRepository(clock, templates)
            val days = DayRollover(agenda2, clock, { zone }, backgroundScope)
            val withTemplates =
                ReminderController(agenda2, days, settings, sessions, store, alarms, notifier, clock, { zone }, backgroundScope)
            withTemplates.check()
            assertEquals(listOf("i@2026-11-05"), agenda2.items.value.map { it.uid })
            assertEquals(nine + 30.minutes, alarms.next)
        }

    @Test
    fun `a failing check doesn't throw`() =
        runTest {
            val reminders = controller()
            val broken =
                object : ReminderStore {
                    override suspend fun lastChecked(): Instant? = throw IllegalStateException("unreadable")

                    override suspend fun setLastChecked(at: Instant) = Unit
                }
            val clock = TestClock(testScheduler)
            val days = DayRollover(agenda, clock, { zone }, backgroundScope)
            ReminderController(agenda, days, settings, sessions, broken, alarms, notifier, clock, { zone }, backgroundScope).check()
            reminders.check()
            assertTrue(notifier.shown.isEmpty())
        }

    @Test
    fun `a ticked to-do's reminder is taken back even if this process never showed it`() =
        runTest {
            val reminders = controller()
            val uid = agenda.add(day, AgendaDraft(AgendaKind.Todo, "NeetCode", remindAt = LocalTime(8, 0)))
            agenda.setDone(uid, true)
            reminders.check()
            assertTrue(uid in notifier.cancelled)
        }
}

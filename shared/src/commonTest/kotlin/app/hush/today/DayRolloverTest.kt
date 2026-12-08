// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.timer.TestClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class DayRolloverTest {
    private val zone = TimeZone.of("America/Mexico_City") // UTC-6

    // 22:00 local on Monday 7 December.
    private val start = Instant.parse("2026-12-08T04:00:00Z")

    @Test
    fun `rolls on start and again just after local midnight`() =
        runTest {
            val clock = TestClock(testScheduler, start)
            val templates =
                FakeTemplateRepository(
                    listOf(DayTemplate("t", "Daily", DayOfWeek.entries.toSet(), items = listOf(TemplateItem("i", "t", "Read")))),
                )
            val agenda = FakeAgendaRepository(clock, templates)
            val rollover = DayRollover(agenda, clock, { zone }, backgroundScope)
            rollover.start()
            runCurrent()
            assertEquals(listOf(LocalDate(2026, 12, 7)), agenda.rollovers)

            advanceTimeBy(2.hours)
            runCurrent()
            assertEquals(1, agenda.rollovers.size)
            advanceTimeBy(1.seconds + 1.minutes)
            runCurrent()
            assertEquals(listOf(LocalDate(2026, 12, 7), LocalDate(2026, 12, 8)), agenda.rollovers)
            assertEquals(listOf("i@2026-12-07", "i@2026-12-08"), agenda.items.value.map { it.uid })
        }

    @Test
    fun `rolling twice on the same day copies once`() =
        runTest {
            val clock = TestClock(testScheduler, start)
            val templates =
                FakeTemplateRepository(
                    listOf(DayTemplate("t", "Daily", DayOfWeek.entries.toSet(), items = listOf(TemplateItem("i", "t", "Read")))),
                )
            val agenda = FakeAgendaRepository(clock, templates)
            val rollover = DayRollover(agenda, clock, { zone }, backgroundScope)
            rollover.roll()
            agenda.delete("i@2026-12-07")
            rollover.roll()
            assertEquals(emptyList(), agenda.day(LocalDate(2026, 12, 7)).first())
        }

    @Test
    fun `a time zone change moves the day at once`() =
        runTest {
            val clock = TestClock(testScheduler, start)
            val agenda = FakeAgendaRepository(clock)
            var current = zone
            val rollover = DayRollover(agenda, clock, { current }, backgroundScope)
            assertEquals(LocalDate(2026, 12, 7), rollover.today())
            current = TimeZone.of("Europe/Berlin")
            assertEquals(LocalDate(2026, 12, 8), rollover.today())
        }

    @Test
    fun `a failing rollover doesn't end the midnight loop`() =
        runTest {
            val clock = TestClock(testScheduler, start)
            val agenda = FakeAgendaRepository(clock)
            var failures = 1
            val failingOnce =
                object : AgendaRepository by agenda {
                    override suspend fun rollover(today: LocalDate): RolloverPlan {
                        if (failures-- > 0) throw IllegalStateException("disk full")
                        return agenda.rollover(today)
                    }
                }
            DayRollover(failingOnce, clock, { zone }, backgroundScope).start()
            runCurrent()
            assertEquals(emptyList(), agenda.rollovers)
            advanceTimeBy(3.hours)
            runCurrent()
            assertEquals(listOf(LocalDate(2026, 12, 8)), agenda.rollovers)
        }
}

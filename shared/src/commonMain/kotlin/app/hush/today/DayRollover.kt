// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.core.TimeZoneSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Starts each local day: on app start, on every open (delays don't run in deep sleep) and at
 * midnight while the process lives. Safe to run any number of times.
 */
class DayRollover(
    private val agenda: AgendaRepository,
    private val clock: Clock,
    private val zones: TimeZoneSource,
    private val scope: CoroutineScope,
) {
    fun today(): LocalDate = clock.now().toLocalDateTime(zones.current()).date

    suspend fun roll(): RolloverPlan = agenda.rollover(today())

    fun launch() {
        scope.launch { rollQuietly() }
    }

    /** Rolls now and again just after every local midnight. */
    fun start(): Job =
        scope.launch {
            while (isActive) {
                rollQuietly()
                delay(untilNextDay())
            }
        }

    // A failed write must neither crash the app nor end the midnight loop; the next open retries.
    private suspend fun rollQuietly() {
        try {
            roll()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    // A second past midnight, so the clock reads the new day when the delay ends.
    private fun untilNextDay(): Duration {
        val next = today().plus(1, DateTimeUnit.DAY).atStartOfDayIn(zones.current())
        return (next - clock.now()).coerceAtLeast(Duration.ZERO) + 1.seconds
    }
}

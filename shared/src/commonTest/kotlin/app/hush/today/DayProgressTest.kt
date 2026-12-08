// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.history.Session
import app.hush.history.SessionId
import app.hush.history.SessionOutcome
import app.hush.history.SessionType
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class DayProgressTest {
    private val zone = TimeZone.of("America/Mexico_City") // UTC-6
    private val day = LocalDate(2026, 12, 7)
    private var nextId = 1L

    private fun work(
        startedAt: String,
        item: String?,
        focused: Int,
    ): Session {
        val start = Instant.parse(startedAt)
        return Session(
            SessionId(nextId++),
            SessionType.Work,
            null,
            25,
            start,
            start + focused.minutes,
            SessionOutcome.Completed,
            focused = focused.minutes,
            agendaItemUid = item,
        )
    }

    @Test
    fun `progress is the day's focus time per to-do, overflow included`() {
        val sessions =
            listOf(
                work("2026-12-07T14:30:00Z", "aleman", 32),
                work("2026-12-07T16:00:00Z", "boot", 22),
                work("2026-12-07T17:00:00Z", "aleman", 10),
                work("2026-12-07T18:00:00Z", null, 15),
            )
        assertEquals(mapOf("aleman" to 42.minutes, "boot" to 22.minutes), DayProgress.byItem(sessions, day, zone))
        assertEquals(79.minutes, DayProgress.total(sessions, day, zone))
    }

    @Test
    fun `a session counts on the local day it started, even across midnight`() {
        // 23:50 local on the 7th, ending after midnight.
        val late = work("2026-12-08T05:50:00Z", "aleman", 30)
        // 00:10 local on the 8th.
        val next = work("2026-12-08T06:10:00Z", "aleman", 30)
        assertEquals(mapOf("aleman" to 30.minutes), DayProgress.byItem(listOf(late, next), day, zone))
    }
}

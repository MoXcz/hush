// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.desktop

import app.hush.timer.WakeupScheduler
import app.hush.today.ReminderAlarms
import kotlin.time.Instant

/**
 * The desktop app can't be woken once it's closed. While it runs, the timer's once-a-second
 * ticker ends phases; a phase that ran out while it was closed is expired on the next start.
 */
class NoWakeups :
    WakeupScheduler,
    ReminderAlarms {
    // Reminders fire from ReminderController's own wait while the app runs.
    override fun scheduleNext(at: Instant?) = Unit

    override fun scheduleDayStart(at: Instant?) = Unit

    override fun schedulePhaseEnd(at: Instant) = Unit

    override fun cancelPhaseEnd() = Unit

    override fun scheduleLevelCheck(at: Instant) = Unit

    override fun cancelLevelCheck() = Unit
}

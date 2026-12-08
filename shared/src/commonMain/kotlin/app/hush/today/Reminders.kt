// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.core.TimeZoneSource
import app.hush.history.SessionRepository
import app.hush.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** Wakes the app for reminders even while it sleeps or is dead. Neither wakeup decides anything itself. */
interface ReminderAlarms {
    /** One wakeup at [at] (null cancels); replaces any earlier one. May come late: the time is a suggestion. */
    fun scheduleNext(at: Instant?)

    /** A wakeup just after the next local midnight (null cancels), so a day's reminders exist without opening Hush. */
    fun scheduleDayStart(at: Instant?)
}

/** Shows and takes back reminder notifications. */
interface ReminderNotifier {
    fun show(
        item: AgendaItem,
        minutesToday: Int,
    )

    fun cancel(uid: String)
}

/** When reminders were last checked, so each one is shown once. */
interface ReminderStore {
    suspend fun lastChecked(): Instant?

    suspend fun setLastChecked(at: Instant)
}

/** Which reminders are due and when the next one is, pure. */
object ReminderPlan {
    /** A reminder found later than this after its time is dropped: a stale suggestion is only noise. */
    val GRACE: Duration = 30.minutes

    /** Open to-dos of [day] whose reminder time is in (since, now], at most [GRACE] old. */
    fun due(
        items: List<AgendaItem>,
        day: LocalDate,
        zone: TimeZone,
        since: Instant,
        now: Instant,
    ): List<AgendaItem> {
        val from = maxOf(since, now - GRACE)
        return items.filter { item -> item.remindInstant(day, zone)?.let { it > from && it <= now } ?: false }
    }

    fun next(
        items: List<AgendaItem>,
        day: LocalDate,
        zone: TimeZone,
        now: Instant,
    ): Instant? = items.mapNotNull { it.remindInstant(day, zone) }.filter { it > now }.minOrNull()

    /** A minute past the next local midnight. */
    fun dayStart(
        day: LocalDate,
        zone: TimeZone,
    ): Instant = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone) + 1.minutes

    private fun AgendaItem.remindInstant(
        day: LocalDate,
        zone: TimeZone,
    ): Instant? {
        val time = remindAt ?: return null
        if (kind != AgendaKind.Todo || done || this.day != day) return null
        return day.atTime(time).toInstant(zone)
    }
}

/**
 * Posts one notification per to-do at its suggested time and keeps the wakeups in step with
 * today's list. [check] is the one place reminders fire; alarms, boot and an in-process wait all
 * call it, and a stored check time keeps it from showing one twice.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReminderController(
    private val agenda: AgendaRepository,
    private val days: DayRollover,
    private val settings: SettingsRepository,
    private val sessions: SessionRepository,
    private val store: ReminderStore,
    private val alarms: ReminderAlarms,
    private val notifier: ReminderNotifier,
    private val clock: Clock,
    private val zones: TimeZoneSource,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()
    private var shown = emptySet<String>()

    /** Follows today's list while the process lives: reschedules, takes back reminders of ticked or deleted to-dos. */
    fun start(): Job =
        scope.launch {
            val today = days.day.flatMapLatest { day -> agenda.day(day).map { day to it } }
            val on = settings.settings.map { it.remindersOn }.distinctUntilChanged()
            combine(on, today, ::Pair).collectLatest { (enabled, dayItems) ->
                val (day, items) = dayItems
                mutex.withLock { replan(enabled, day, items) }
                if (!enabled) return@collectLatest
                while (true) {
                    val next = ReminderPlan.next(agenda.day(day).first(), day, zones.current(), clock.now()) ?: break
                    delay(next - clock.now())
                    check()
                }
            }
        }

    /**
     * Starts the day if needed, shows what's due and schedules the next wakeup. A failure is
     * dropped: the next wakeup or open tries again.
     */
    suspend fun check() {
        try {
            days.roll()
            mutex.withLock { checkLocked() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun checkLocked() {
        val enabled = settings.settings.first().remindersOn
        val now = clock.now()
        val zone = zones.current()
        val day = days.today()
        val items = agenda.day(day).first()
        val since = store.lastChecked() ?: now
        // Stored before showing, so a cancelled check never shows one twice.
        store.setLastChecked(now)
        if (enabled) {
            val progress = DayProgress.byItem(sessions.history.first(), day, zone)
            ReminderPlan.due(items, day, zone, since, now).forEach { item ->
                notifier.show(item, progress[item.uid]?.inWholeMinutes?.toInt() ?: 0)
                shown = shown + item.uid
            }
        }
        replan(enabled, day, items)
    }

    // Called with the lock held.
    private fun replan(
        enabled: Boolean,
        day: LocalDate,
        items: List<AgendaItem>,
    ) {
        val open = items.filter { it.kind == AgendaKind.Todo && !it.done }.map { it.uid }.toSet()
        // Ticked ones by uid too: a reminder shown before the process died isn't in shown.
        val ticked = items.filter { it.done }.map { it.uid }
        (shown - open + ticked).forEach(notifier::cancel)
        shown = shown intersect open
        val zone = zones.current()
        alarms.scheduleNext(if (enabled) ReminderPlan.next(items, day, zone, clock.now()) else null)
        alarms.scheduleDayStart(if (enabled) ReminderPlan.dayStart(day, zone) else null)
    }
}

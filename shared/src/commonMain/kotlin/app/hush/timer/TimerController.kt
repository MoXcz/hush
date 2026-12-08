// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.timer

import app.hush.activities.Activity
import app.hush.activities.ActivityId
import app.hush.activities.ActivityRepository
import app.hush.blocker.BlockResult
import app.hush.blocker.Blocker
import app.hush.blocker.ProfileId
import app.hush.blocker.SessionStatus
import app.hush.blocklists.BlockListRepository
import app.hush.blocklists.ProfileRole
import app.hush.blocklists.profileFor
import app.hush.history.SessionOutcome
import app.hush.history.SessionRepository
import app.hush.settings.SettingsRepository
import app.hush.tags.Tag
import app.hush.tags.TagId
import app.hush.tags.TagRepository
import app.hush.today.AgendaKind
import app.hush.today.AgendaRepository
import app.hush.today.DayRollover
import app.hush.usage.WorkUsageRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** What a timer command did. Anything but [Ok] and [Unconfirmed] means the timer didn't change. */
enum class TimerCommandResult {
    Ok,

    /** The blocker denied the call: approval or setup is missing. */
    NeedsSetup,

    /** The blocker refused to start (e.g. its group is gone, or a session it can't end is live). */
    Refused,

    /** The blocker refused to stop: the profile can't stop early. */
    CantStopEarly,

    /** The blocker couldn't be reached, and it's known (or possible) that nothing changed. */
    Unreachable,

    /** The timer started, but the connection dropped and the blocker's state couldn't be read. */
    Unconfirmed,
}

/**
 * The one owner of the Pomodoro timer. UI, foreground service and phase-end wakeups only read
 * [state] or call these functions. Blocking goes through [Blocker] only: a work phase starts a
 * session, a work phase ending does nothing (the session expires by itself), pause stops it and
 * resume starts it again for the remaining minutes. With overflow on, a work phase that reaches its
 * end keeps counting (and blocking, renewed in chunks) until [finish]. No blocker call is ever
 * retried automatically.
 * Durations come from the selected tag; every tag blocks with the same Deep work list. The selected
 * activity can change at any time and is written into a work phase when it's recorded. A picked
 * to-do is fixed at Start like the tag, and its activity, if it has one, replaces the selected one.
 */
class TimerController(
    private val blocker: Blocker,
    private val settingsRepository: SettingsRepository,
    private val blockLists: BlockListRepository,
    tagRepository: TagRepository,
    private val activityRepository: ActivityRepository,
    private val agenda: AgendaRepository,
    private val days: DayRollover,
    private val store: TimerStateStore,
    private val wakeups: WakeupScheduler,
    private val alerts: PhaseAlerts,
    private val sessions: SessionRepository,
    private val usage: WorkUsageRecorder,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()
    private val restored = CompletableDeferred<Unit>()
    private val mutableState = MutableStateFlow(TimerState())
    private var durations = TimerDurations()
    private var tag: Tag? = null
    private var activity: Activity? = null
    private var agendaSelection: String? = null

    // A deleted or unknown selection falls back to the first remaining tag.
    private val selectedTag =
        combine(settingsRepository.settings.map { it.selectedTagId }.distinctUntilChanged(), tagRepository.tags) { id, tags ->
            tags.firstOrNull { it.id == id } ?: tags.firstOrNull()
        }.distinctUntilChanged()

    // A deleted or unknown selection means no activity.
    private val selectedActivity =
        combine(
            settingsRepository.settings.map { it.selectedActivityId }.distinctUntilChanged(),
            activityRepository.activities,
        ) { id, all ->
            all.firstOrNull { it.id == id }
        }.distinctUntilChanged()
    private var ticker: Job? = null

    val state: StateFlow<TimerState> = mutableState.asStateFlow()

    init {
        scope.launch {
            // A failed restore must neither hang waiters nor kill the tag collector: start fresh.
            try {
                mutex.withLock { restore() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                restored.complete(Unit)
            }
            launch {
                settingsRepository.settings.map { it.selectedAgendaItemUid }.distinctUntilChanged().collect { uid ->
                    mutex.withLock {
                        agendaSelection = uid
                        mutableState.update { it.copy(agendaItemUid = it.snapshot.agendaItemUidOr(uid)) }
                    }
                }
            }
            launch {
                selectedActivity.collect { newActivity ->
                    mutex.withLock {
                        activity = newActivity
                        mutableState.update { it.copy(activity = newActivity) }
                    }
                }
            }
            selectedTag.collect { newTag ->
                mutex.withLock {
                    apply(newTag)
                    publish(PomodoroEngine.withDurations(current(), durations))
                }
            }
        }
    }

    /** Suspends until the stored timer has been read back after process start. */
    suspend fun awaitRestore() = restored.await()

    /** Selects the tag for the next work phase. Refused (false) while a work phase is in progress. */
    suspend fun selectTag(id: TagId): Boolean {
        restored.await()
        return mutex.withLock {
            if (current().workInProgress) return@withLock false
            settingsRepository.setSelectedTag(id)
            true
        }
    }

    /**
     * Picks the to-do for the next work phase (null: none). Refused (false) while a work phase is in
     * progress, or if [uid] isn't an open to-do of today.
     */
    suspend fun selectAgendaItem(uid: String?): Boolean {
        restored.await()
        return mutex.withLock {
            if (current().workInProgress) return@withLock false
            if (uid != null && !isOpenToday(uid)) return@withLock false
            settingsRepository.setSelectedAgendaItem(uid)
            // Set here too, so a Start right after sees it before the settings flow catches up.
            agendaSelection = uid
            mutableState.update { it.copy(agendaItemUid = uid) }
            true
        }
    }

    /** Selects what the work phases are spent doing (null: nothing). Allowed at any time, also mid-phase. */
    suspend fun selectActivity(id: ActivityId?) {
        settingsRepository.setSelectedActivity(id)
    }

    suspend fun start(): TimerCommandResult =
        command { snapshot ->
            when {
                snapshot.run is RunState.Running || snapshot.run is RunState.Overflowing -> TimerCommandResult.Ok
                snapshot.phase != Phase.Work -> run(snapshot)
                else -> startWork(snapshot)
            }
        }

    /** Starts work now, for a Start asked for outside the timer: a break in the way is skipped, all under one lock. */
    suspend fun startWorkNow(): TimerCommandResult =
        command { snapshot ->
            when {
                snapshot.run.isLive && snapshot.phase == Phase.Work -> {
                    TimerCommandResult.Ok
                }

                snapshot.phase == Phase.Work -> {
                    startWork(snapshot)
                }

                // Breaks are never blocked, so nothing has to stop before moving on.
                else -> {
                    alerts.clear()
                    val work = PomodoroEngine.advance(snapshot, durations)
                    publish(work)
                    startWork(work)
                }
            }
        }

    suspend fun pause(): TimerCommandResult =
        command { snapshot ->
            if (!snapshot.run.isLive) return@command TimerCommandResult.Ok
            val stopped = stopBlocking(snapshot)
            if (stopped == TimerCommandResult.Ok) {
                publish(PomodoroEngine.pause(snapshot.copy(blocking = false, blockedUntil = null), clock.now()))
            }
            stopped
        }

    /** Ends a work phase in overtime: records it with the time over and stages the break. */
    suspend fun finish(): TimerCommandResult =
        command { snapshot -> if (snapshot.overtime) endAndAdvance(snapshot) else TimerCommandResult.Ok }

    private suspend fun endAndAdvance(snapshot: TimerSnapshot): TimerCommandResult {
        val stopped = stopBlocking(snapshot)
        if (stopped == TimerCommandResult.Ok) {
            alerts.clear()
            recordEndedWork(snapshot)
            publish(PomodoroEngine.advance(snapshot, durations))
        }
        return stopped
    }

    suspend fun skip(): TimerCommandResult = command(::endAndAdvance)

    suspend fun reset(): TimerCommandResult =
        command { snapshot ->
            val stopped = stopBlocking(snapshot)
            if (stopped == TimerCommandResult.Ok) {
                alerts.clear()
                recordEndedWork(snapshot)
                publish(PomodoroEngine.initial(durations))
            }
            stopped
        }

    /**
     * Ends the phase if its time is up and stages the next one, or moves a work phase into overtime
     * when overflow is on. During overtime it renews the block when due. Idempotent: the ticker, the
     * wakeup and restore can all call it, and only the first call after the end time does anything.
     */
    suspend fun expireIfDue(): Boolean {
        restored.await()
        return mutex.withLock { expireLocked() }
    }

    private suspend fun expireLocked(): Boolean {
        val snapshot = current()
        if (snapshot.run is RunState.Overflowing) {
            if (snapshot.renewalDue()) publish(renewBlock(snapshot))
            return false
        }
        if (!PomodoroEngine.isDue(snapshot, clock.now())) return false
        val next = PomodoroEngine.advance(snapshot, durations)
        if (snapshot.phase == Phase.Work && settingsRepository.settings.first().overflowAfterEnd) {
            val over = PomodoroEngine.overflowFrom(snapshot)
            publish(if (over.blocking) renewBlock(over) else over)
            alerts.overtimeStarted()
            return true
        }
        val endsAt = (snapshot.run as RunState.Running).endsAt
        if (snapshot.phase == Phase.Work) {
            recordWork(snapshot, endedAt = endsAt, outcome = SessionOutcome.Completed)
        }
        publish(next)
        alerts.phaseEnded(snapshot.phase, next.phase)
        return true
    }

    private fun TimerSnapshot.renewalDue(): Boolean {
        val until = blockedUntil ?: return false
        return blocking && clock.now() >= until - BLOCK_RENEW_LEAD
    }

    // Starting again replaces the running block's end. Without a confirmed block, blocking is
    // dropped and an earlier block runs out on its own. A block that can't stop early is never
    // renewed, or Finish could never stop it. Every path moves blockedUntil or clears blocking, so
    // the ticker can't spin on a renewal.
    private suspend fun renewBlock(snapshot: TimerSnapshot): TimerSnapshot {
        val unblocked = snapshot.copy(blocking = false, blockedUntil = null)
        if (!snapshot.canStopEarly) return unblocked
        val profile = blockLists.profileFor(ProfileRole.DeepWork) ?: return unblocked
        val renewed = snapshot.copy(blockedUntil = clock.now() + OVERFLOW_BLOCK_MINUTES.minutes)
        return when (blocker.start(profile, OVERFLOW_BLOCK_MINUTES)) {
            BlockResult.Ok -> renewed
            BlockResult.Denied, BlockResult.Refused -> unblocked
            BlockResult.ConnectionLost -> if (blocker.activeSession() == SessionStatus.None) unblocked else renewed
        }
    }

    // Only a work phase that was actually started counts; a staged one is just skipped. Overtime
    // means the phase ran out, so it counts as completed.
    private suspend fun recordEndedWork(snapshot: TimerSnapshot) {
        if (snapshot.phase != Phase.Work || snapshot.startedAt == null) return
        val outcome = if (snapshot.overtime) SessionOutcome.Completed else SessionOutcome.Stopped
        recordWork(snapshot, endedAt = clock.now(), outcome = outcome)
    }

    // Called with the lock held, so a phase can be written at most once. The apps are read after
    // the lock is released (the recorder launches its own job).
    private suspend fun recordWork(
        snapshot: TimerSnapshot,
        endedAt: Instant,
        outcome: SessionOutcome,
    ) {
        val startedAt = snapshot.startedAt ?: (endedAt - snapshot.duration)
        val uid =
            sessions.recordWork(
                profile = blockLists.profileFor(ProfileRole.DeepWork),
                tagId = snapshot.tagId ?: tag?.id,
                plannedMinutes = snapshot.duration.wholeMinutesUp(),
                startedAt = startedAt,
                endedAt = endedAt,
                outcome = outcome,
                activityId = agendaActivity(snapshot.agendaItemUid) ?: activity?.id,
                focused = PomodoroEngine.focused(snapshot, endedAt),
                agendaItemUid = snapshot.agendaItemUid,
            )
        usage.record(uid, startedAt, endedAt)
    }

    private suspend fun agendaActivity(uid: String?): ActivityId? {
        val activityUid = uid?.let { agenda.item(it) }?.activityUid ?: return null
        return activityRepository.activities
            .first()
            .firstOrNull { it.uid == activityUid }
            ?.id
    }

    // A stale pick (ticked, deleted, yesterday's) means no to-do.
    private suspend fun pickedAgendaItem(): String? = agendaSelection?.takeIf { isOpenToday(it) }

    private suspend fun isOpenToday(uid: String): Boolean {
        val item = agenda.item(uid) ?: return false
        return item.kind == AgendaKind.Todo && !item.done && item.day == days.today()
    }

    private suspend fun restore() {
        apply(selectedTag.first())
        activity = selectedActivity.first()
        agendaSelection = settingsRepository.settings.first().selectedAgendaItemUid
        val stored = store.load() ?: PomodoroEngine.initial(durations)
        publish(PomodoroEngine.withDurations(stored, durations))
        expireLocked()
    }

    private suspend fun startWork(snapshot: TimerSnapshot): TimerCommandResult {
        val profile = blockLists.profileFor(ProfileRole.DeepWork) ?: return run(snapshot.copy(blocking = false))
        val minutes =
            if (snapshot.overtime) OVERFLOW_BLOCK_MINUTES else PomodoroEngine.remaining(snapshot, clock.now()).wholeMinutesUp()
        return when (blocker.start(profile, minutes)) {
            BlockResult.Ok -> {
                runBlocked(snapshot, profile, minutes)
            }

            BlockResult.Denied -> {
                TimerCommandResult.NeedsSetup
            }

            BlockResult.Refused -> {
                TimerCommandResult.Refused
            }

            // The start may or may not have run, so look before doing anything; never call start again.
            BlockResult.ConnectionLost -> {
                when (blocker.activeSession()) {
                    is SessionStatus.Active -> {
                        runBlocked(snapshot, profile, minutes)
                    }

                    SessionStatus.None -> {
                        TimerCommandResult.Unreachable
                    }

                    // Run anyway, so the user isn't invited to press Start again and stack sessions.
                    is SessionStatus.Unknown -> {
                        runBlocked(snapshot, profile, minutes)
                        TimerCommandResult.Unconfirmed
                    }
                }
            }
        }
    }

    private suspend fun runBlocked(
        snapshot: TimerSnapshot,
        profile: ProfileId,
        minutes: Int,
    ): TimerCommandResult {
        // Not listed (e.g. unreachable) means unknown: show pause, the blocker still enforces its rule.
        val canStopEarly = blocker.profiles().firstOrNull { it.id == profile }?.canStopEarly ?: true
        val blockedUntil = clock.now() + minutes.minutes
        return run(snapshot.copy(blocking = true, canStopEarly = canStopEarly, blockedUntil = blockedUntil))
    }

    private suspend fun run(snapshot: TimerSnapshot): TimerCommandResult {
        alerts.clear()
        val tagged =
            if (snapshot.phase == Phase.Work && snapshot.run == RunState.Ready) {
                snapshot.copy(tagId = tag?.id, agendaItemUid = pickedAgendaItem())
            } else {
                snapshot
            }
        publish(PomodoroEngine.start(tagged, clock.now()))
        return TimerCommandResult.Ok
    }

    // Ok only when no session of ours can still be running, so pause never leaves apps blocked.
    private suspend fun stopBlocking(snapshot: TimerSnapshot): TimerCommandResult {
        if (!snapshot.blocking || !snapshot.run.isLive) return TimerCommandResult.Ok
        return when (blocker.stop()) {
            BlockResult.Ok -> {
                TimerCommandResult.Ok
            }

            BlockResult.Denied -> {
                TimerCommandResult.NeedsSetup
            }

            BlockResult.Refused -> {
                publish(snapshot.copy(canStopEarly = false))
                TimerCommandResult.CantStopEarly
            }

            BlockResult.ConnectionLost -> {
                when (blocker.activeSession()) {
                    SessionStatus.None -> TimerCommandResult.Ok
                    is SessionStatus.Active, is SessionStatus.Unknown -> TimerCommandResult.Unreachable
                }
            }
        }
    }

    private suspend fun command(block: suspend (TimerSnapshot) -> TimerCommandResult): TimerCommandResult {
        restored.await()
        return mutex.withLock { block(current()) }
    }

    private fun current(): TimerSnapshot = mutableState.value.snapshot

    private fun apply(newTag: Tag?) {
        tag = newTag
        durations = newTag?.durations ?: TimerDurations()
    }

    private suspend fun publish(snapshot: TimerSnapshot) {
        val now = clock.now()
        mutableState.value =
            TimerState(
                snapshot = snapshot,
                remaining = PomodoroEngine.remaining(snapshot, now),
                workPhasesPerSet = durations.longBreakAfter,
                tag = tag,
                activity = activity,
                overflow = PomodoroEngine.overflow(snapshot, now),
                agendaItemUid = snapshot.agendaItemUidOr(agendaSelection),
            )
        val run = snapshot.run
        val renewAt = snapshot.blockedUntil?.takeIf { snapshot.blocking }?.minus(BLOCK_RENEW_LEAD)
        when {
            run is RunState.Running -> wakeups.schedulePhaseEnd(run.endsAt)

            // The phase-end wakeup renews the block while the app sleeps.
            run is RunState.Overflowing && renewAt != null -> wakeups.schedulePhaseEnd(renewAt)

            else -> wakeups.cancelPhaseEnd()
        }
        if (run.isLive) ensureTicking()
        store.save(snapshot)
    }

    // The loop only republishes the remaining time; it stops itself once the timer isn't running.
    private fun ensureTicking() {
        if (ticker?.isActive == true) return
        ticker =
            scope.launch {
                while (isActive) {
                    val snapshot = current()
                    if (snapshot.run is RunState.Overflowing) {
                        if (snapshot.renewalDue()) {
                            expireIfDue()
                            continue
                        }
                        val over = PomodoroEngine.overflow(snapshot, clock.now()) ?: Duration.ZERO
                        mutableState.update { if (it.snapshot == snapshot) it.copy(overflow = over) else it }
                        delay(MILLIS_PER_SECOND - over.inWholeMilliseconds % MILLIS_PER_SECOND)
                        continue
                    }
                    val run = snapshot.run as? RunState.Running ?: break
                    val left = run.endsAt - clock.now()
                    if (left <= Duration.ZERO) {
                        expireIfDue()
                        continue
                    }
                    mutableState.update {
                        if (it.snapshot == snapshot) it.copy(remaining = left.coerceAtMost(snapshot.duration)) else it
                    }
                    // Wake on the next whole second of the countdown.
                    val toNextSecond = left.inWholeMilliseconds % MILLIS_PER_SECOND
                    delay(if (toNextSecond == 0L) MILLIS_PER_SECOND else toNextSecond)
                }
            }
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L

        /** Overtime blocks in chunks, so a lost wakeup leaves apps blocked for at most this long. */
        const val OVERFLOW_BLOCK_MINUTES = 15
        val BLOCK_RENEW_LEAD = 1.minutes
    }
}

private fun TimerSnapshot.agendaItemUidOr(selection: String?): String? = if (workInProgress) agendaItemUid else selection

private val RunState.isLive: Boolean get() = this is RunState.Running || this is RunState.Overflowing

/** Blocker sessions are whole minutes; round up so blocking covers the whole phase. At least 1. */
internal fun Duration.wholeMinutesUp(): Int {
    val millis = inWholeMilliseconds.coerceAtLeast(0)
    return ((millis + MILLIS_PER_MINUTE - 1) / MILLIS_PER_MINUTE).toInt().coerceAtLeast(1)
}

private const val MILLIS_PER_MINUTE = 60_000L

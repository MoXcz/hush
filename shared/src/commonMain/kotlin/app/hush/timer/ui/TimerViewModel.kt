// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.timer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hush.activities.ACTIVITY_NAME_MAX_LENGTH
import app.hush.activities.Activity
import app.hush.activities.ActivityRepository
import app.hush.blocklists.BlockListRepository
import app.hush.blocklists.ProfileRole
import app.hush.blocklists.profileFor
import app.hush.core.DeviceFeatures
import app.hush.core.TimeZoneSource
import app.hush.history.SessionRepository
import app.hush.tags.Tag
import app.hush.tags.TagRepository
import app.hush.timer.Phase
import app.hush.timer.PomodoroEngine
import app.hush.timer.RunState
import app.hush.timer.StartRequests
import app.hush.timer.TimerCommandResult
import app.hush.timer.TimerController
import app.hush.timer.TimerDurations
import app.hush.timer.TimerState
import app.hush.today.AgendaItem
import app.hush.today.AgendaKind
import app.hush.today.AgendaRepository
import app.hush.today.DayProgress
import app.hush.today.DayRollover
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class TimerViewModel(
    private val controller: TimerController,
    blockLists: BlockListRepository,
    tagRepository: TagRepository,
    private val activityRepository: ActivityRepository,
    agenda: AgendaRepository,
    days: DayRollover,
    sessions: SessionRepository,
    private val starts: StartRequests,
    private val zones: TimeZoneSource,
    private val clock: Clock,
    features: DeviceFeatures = DeviceFeatures(),
) : ViewModel() {
    private val notice = MutableStateFlow<TimerNotice?>(null)
    private val busy = MutableStateFlow(false)
    private val blockingOff =
        blockLists.lists.map { features.blocking && it.profileFor(ProfileRole.DeepWork) == null }.distinctUntilChanged()
    private val blockingPhoneOnly = !features.blocking

    private val todayTodos =
        days.day.flatMapLatest { day -> agenda.day(day).map { items -> day to items.filter { it.kind == AgendaKind.Todo } } }

    private val todoState =
        combine(todayTodos, sessions.history, controller.state, activityRepository.activities) { (day, items), history, timer, activities ->
            val uid = timer.agendaItemUid
            // A pick for the next phase only counts while it's still open; the running phase's to-do always shows.
            val todo = items.firstOrNull { it.uid == uid && (timer.snapshot.workInProgress || !it.done) }
            val running =
                if (todo != null && timer.snapshot.workInProgress) PomodoroEngine.focused(timer.snapshot, clock.now()) else Duration.ZERO
            val recorded = todo?.let { DayProgress.byItem(history, day, zones.current())[it.uid] } ?: Duration.ZERO
            val activity = todo?.activityUid?.let { uid -> activities.firstOrNull { it.uid == uid } }
            TodoState(todo, items.filter { !it.done }, (recorded + running).inWholeMinutes.toInt(), activity)
        }

    init {
        viewModelScope.launch {
            // Waits while another command runs, so a request is never dropped.
            combine(starts.pending, busy, ::Pair).collect { (pending, isBusy) ->
                if (pending && !isBusy && starts.take()) command { controller.startWorkNow() }
            }
        }
    }

    val uiState: StateFlow<TimerUiState> =
        combine(
            controller.state,
            blockingOff,
            combine(notice, busy, ::Pair),
            combine(tagRepository.tags, activityRepository.activities, ::Pair),
            todoState,
        ) { state, blockingOff, (notice, busy), (tags, activities), todo ->
            state
                .toUiState(
                    blockingOff = blockingOff,
                    blockingPhoneOnly = blockingPhoneOnly,
                    notice = notice,
                    busy = busy,
                    tags = tags,
                    activities = activities,
                ).copy(todo = todo.todo, todos = todo.open, todoMinutes = todo.minutes, todoActivity = todo.activity)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            controller.state.value.toUiState(blockingPhoneOnly = blockingPhoneOnly),
        )

    fun onAction(action: TimerAction) {
        when (action) {
            TimerAction.Start -> command { controller.start() }
            TimerAction.Pause -> command { controller.pause() }
            TimerAction.Skip -> command { controller.skip() }
            TimerAction.Reset -> command { controller.reset() }
            TimerAction.Finish -> command { controller.finish() }
            TimerAction.DismissNotice -> notice.value = null
            is TimerAction.SelectTag -> viewModelScope.launch { controller.selectTag(action.id) }
            is TimerAction.SelectActivity -> viewModelScope.launch { controller.selectActivity(action.id) }
            is TimerAction.SelectTodo -> viewModelScope.launch { controller.selectAgendaItem(action.uid) }
            is TimerAction.AddActivity -> addActivity(action.name)
        }
    }

    private fun addActivity(name: String) {
        val trimmed = name.trim().take(ACTIVITY_NAME_MAX_LENGTH)
        if (trimmed.isEmpty()) return
        viewModelScope.launch { controller.selectActivity(activityRepository.add(trimmed)) }
    }

    private fun command(block: suspend () -> TimerCommandResult) {
        if (busy.value) return
        busy.value = true
        notice.value = null
        viewModelScope.launch {
            try {
                notice.value = block().toNotice()
            } finally {
                busy.value = false
            }
        }
    }
}

private data class TodoState(
    val todo: AgendaItem?,
    val open: List<AgendaItem>,
    val minutes: Int,
    val activity: Activity?,
)

private fun TimerCommandResult.toNotice(): TimerNotice? =
    when (this) {
        TimerCommandResult.Ok -> null
        TimerCommandResult.NeedsSetup -> TimerNotice.NeedsSetup
        TimerCommandResult.Refused -> TimerNotice.Refused
        TimerCommandResult.CantStopEarly -> TimerNotice.CantStopEarly
        TimerCommandResult.Unreachable -> TimerNotice.Unreachable
        TimerCommandResult.Unconfirmed -> TimerNotice.Unconfirmed
    }

internal fun TimerState.toUiState(
    blockingOff: Boolean = false,
    blockingPhoneOnly: Boolean = false,
    notice: TimerNotice? = null,
    busy: Boolean = false,
    tags: List<Tag> = emptyList(),
    activities: List<Activity> = emptyList(),
): TimerUiState {
    val snapshot = snapshot
    val completed = snapshot.completedWorkPhases
    val next = PomodoroEngine.advance(snapshot, tag?.durations ?: TimerDurations())
    return TimerUiState(
        phase = snapshot.phase,
        remaining = remaining,
        progress = progress(),
        status =
            when (snapshot.run) {
                RunState.Ready -> TimerStatus.Ready
                is RunState.Running, is RunState.Overflowing -> TimerStatus.Running
                is RunState.Paused -> TimerStatus.Paused
            },
        workPhase = (if (snapshot.phase == Phase.Work) completed + 1 else completed).coerceAtLeast(1),
        workPhasesPerSet = workPhasesPerSet,
        canStopEarly = !(snapshot.blocking && !snapshot.canStopEarly),
        canReset = snapshot.run != RunState.Ready || snapshot.phase != Phase.Work || completed != 0,
        blockingOff = blockingOff,
        blockingPhoneOnly = blockingPhoneOnly,
        notice = notice,
        busy = busy,
        nextPhase = next.phase,
        nextDuration = next.duration,
        tag = tag,
        tags = tags,
        canSwitchTag = !snapshot.workInProgress,
        activity = activity,
        activities = activities,
        overtime = overflow,
    )
}

internal fun TimerState.progress(): Float {
    if (snapshot.overtime) return 1f
    val total = snapshot.duration
    if (total <= kotlin.time.Duration.ZERO) return 0f
    return (1.0 - remaining / total).toFloat().coerceIn(0f, 1f)
}

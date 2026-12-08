// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hush.activities.Activity
import app.hush.activities.ActivityRepository
import app.hush.core.TimeZoneSource
import app.hush.history.SessionRepository
import app.hush.journal.JournalFolder
import app.hush.journal.JournalStorage
import app.hush.timer.PomodoroEngine
import app.hush.timer.TimerController
import app.hush.today.AGENDA_TEXT_MAX_LENGTH
import app.hush.today.AgendaDraft
import app.hush.today.AgendaItem
import app.hush.today.AgendaKind
import app.hush.today.AgendaRepository
import app.hush.today.DayProgress
import app.hush.today.DayRollover
import app.hush.today.TARGET_MINUTES_RANGE
import app.hush.today.TodoStarter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration

/** A to-do as listed: its focus time today and whether a work phase on it is running now. */
@Immutable
data class TodoRow(
    val item: AgendaItem,
    val minutes: Int = 0,
    val running: Boolean = false,
) {
    val reached: Boolean get() = item.targetMinutes?.let { minutes >= it } ?: false
}

/** A note and the local time it was written. */
@Immutable
data class NoteRow(
    val item: AgendaItem,
    val time: LocalTime,
)

/** Something to acknowledge; ticks and deletes can be undone. */
sealed interface TodayNotice {
    data class Ticked(
        val uid: String,
        val text: String,
    ) : TodayNotice

    data class Deleted(
        val uid: String,
        val text: String,
    ) : TodayNotice

    /** ▶ while a work phase is in progress: nothing starts. */
    data object WorkInProgress : TodayNotice
}

/** The add and edit sheet. [uid] is null for a new item. */
@Immutable
data class AgendaEditor(
    val uid: String? = null,
    val kind: AgendaKind = AgendaKind.Todo,
    val text: String = "",
    val targetMinutes: Int? = null,
    val remindAt: LocalTime? = null,
    val activityUid: String? = null,
) {
    val canSave: Boolean get() = text.isNotBlank()

    fun draft(): AgendaDraft = AgendaDraft(kind, text, targetMinutes, remindAt, activityUid)
}

@Immutable
data class TodayUiState(
    val day: LocalDate = LocalDate(2026, 1, 1),
    val focusMinutes: Int = 0,
    val todos: List<TodoRow> = emptyList(),
    val notes: List<NoteRow> = emptyList(),
    val done: List<TodoRow> = emptyList(),
    val showDone: Boolean = false,
    val quickKind: AgendaKind = AgendaKind.Todo,
    val quickTarget: Int? = null,
    val editor: AgendaEditor? = null,
    val notice: TodayNotice? = null,
    /** ▶ picked a to-do: the screen switches to the timer and acknowledges with [TodayAction.TimerOpened]. */
    val openTimer: Boolean = false,
    val activities: List<Activity> = emptyList(),
    /** The journal folder can't be written to: one line asks to pick it again. */
    val journalLost: Boolean = false,
)

sealed interface TodayAction {
    data class QuickAdd(
        val text: String,
    ) : TodayAction

    data class SetQuickKind(
        val kind: AgendaKind,
    ) : TodayAction

    data class SetQuickTarget(
        val minutes: Int?,
    ) : TodayAction

    data class Tick(
        val uid: String,
        val done: Boolean,
    ) : TodayAction

    data class Delete(
        val uid: String,
    ) : TodayAction

    data object Undo : TodayAction

    data object DismissNotice : TodayAction

    data class Start(
        val uid: String,
    ) : TodayAction

    data object TimerOpened : TodayAction

    data object ToggleDone : TodayAction

    data object New : TodayAction

    data class Edit(
        val uid: String,
    ) : TodayAction

    data class EditorChanged(
        val editor: AgendaEditor,
    ) : TodayAction

    data object Save : TodayAction

    data object DeleteEdited : TodayAction

    data object CloseEditor : TodayAction

    data object PickJournalFolder : TodayAction
}

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(
    private val agenda: AgendaRepository,
    private val days: DayRollover,
    sessions: SessionRepository,
    activities: ActivityRepository,
    private val controller: TimerController,
    private val starter: TodoStarter,
    private val zones: TimeZoneSource,
    private val clock: Clock,
    private val journal: JournalStorage,
) : ViewModel() {
    private val local = MutableStateFlow(LocalState())

    private val items = days.day.flatMapLatest { day -> agenda.day(day).map { day to it } }

    val uiState: StateFlow<TodayUiState> =
        combine(
            items,
            sessions.history,
            controller.state,
            combine(activities.activities, journal.folder, ::Pair),
            local,
        ) { (day, all), history, timer, (acts, folder), ui ->
            val zone = zones.current()
            val running = timer.agendaItemUid.takeIf { timer.snapshot.workInProgress }
            val live = if (running != null) PomodoroEngine.focused(timer.snapshot, clock.now()) else Duration.ZERO
            val recorded = DayProgress.byItem(history, day, zone)

            fun row(item: AgendaItem): TodoRow {
                val extra = if (item.uid == running) live else Duration.ZERO
                val minutes = ((recorded[item.uid] ?: Duration.ZERO) + extra).inWholeMinutes.toInt()
                return TodoRow(item, minutes, item.uid == running)
            }
            val todos = all.filter { it.kind == AgendaKind.Todo }
            TodayUiState(
                day = day,
                focusMinutes = (DayProgress.total(history, day, zone) + live).inWholeMinutes.toInt(),
                todos = todos.filter { !it.done }.map(::row),
                notes =
                    all
                        .filter { it.kind == AgendaKind.Note }
                        .sortedBy { it.createdAt }
                        .map { NoteRow(it, it.createdAt.toLocalDateTime(zone).time) },
                done = todos.filter { it.done }.map(::row),
                showDone = ui.showDone,
                quickKind = ui.quickKind,
                quickTarget = ui.quickTarget,
                editor = ui.editor,
                notice = ui.notice,
                openTimer = ui.openTimer,
                activities = acts,
                journalLost = folder is JournalFolder.Lost,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState(day = days.day.value))

    init {
        // Covers a screen opened after midnight while the app slept.
        days.launch()
    }

    fun onAction(action: TodayAction) {
        when (action) {
            is TodayAction.QuickAdd -> quickAdd(action.text)
            is TodayAction.SetQuickKind -> local.update { it.copy(quickKind = action.kind) }
            is TodayAction.SetQuickTarget -> local.update { it.copy(quickTarget = action.minutes?.coerceIn(TARGET_MINUTES_RANGE)) }
            is TodayAction.Tick -> tick(action.uid, action.done)
            is TodayAction.Delete -> delete(action.uid)
            TodayAction.Undo -> undo()
            TodayAction.DismissNotice -> local.update { it.copy(notice = null) }
            is TodayAction.Start -> start(action.uid)
            TodayAction.TimerOpened -> local.update { it.copy(openTimer = false) }
            TodayAction.ToggleDone -> local.update { it.copy(showDone = !it.showDone) }
            TodayAction.New -> local.update { it.copy(editor = AgendaEditor(kind = it.quickKind, targetMinutes = it.quickTarget)) }
            is TodayAction.Edit -> edit(action.uid)
            is TodayAction.EditorChanged -> local.update { state -> state.copy(editor = action.editor.clean()) }
            TodayAction.Save -> save()
            TodayAction.DeleteEdited -> deleteEdited()
            TodayAction.CloseEditor -> local.update { it.copy(editor = null) }
            TodayAction.PickJournalFolder -> journal.pickFolder()
        }
    }

    private fun quickAdd(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val ui = local.value
        val target = if (ui.quickKind == AgendaKind.Todo) ui.quickTarget else null
        viewModelScope.launch { agenda.add(days.day.value, AgendaDraft(ui.quickKind, trimmed, target)) }
    }

    private fun tick(
        uid: String,
        done: Boolean,
    ) {
        viewModelScope.launch {
            val item = agenda.item(uid) ?: return@launch
            agenda.setDone(uid, done)
            local.update { it.copy(notice = if (done) TodayNotice.Ticked(uid, item.text) else null) }
        }
    }

    private fun delete(uid: String) {
        viewModelScope.launch {
            val item = agenda.item(uid) ?: return@launch
            agenda.delete(uid)
            local.update { it.copy(notice = TodayNotice.Deleted(uid, item.text)) }
        }
    }

    private fun undo() {
        val notice = local.value.notice
        local.update { it.copy(notice = null) }
        viewModelScope.launch {
            when (notice) {
                is TodayNotice.Ticked -> agenda.setDone(notice.uid, false)
                is TodayNotice.Deleted -> agenda.restore(notice.uid)
                TodayNotice.WorkInProgress, null -> Unit
            }
        }
    }

    private fun start(uid: String) {
        viewModelScope.launch {
            when {
                starter.start(uid) -> {
                    local.update { it.copy(openTimer = true, notice = null) }
                }

                controller.state.value.snapshot.workInProgress -> {
                    local.update { it.copy(notice = TodayNotice.WorkInProgress) }
                }
            }
        }
    }

    private fun edit(uid: String) {
        viewModelScope.launch {
            val item = agenda.item(uid) ?: return@launch
            local.update {
                it.copy(
                    editor = AgendaEditor(item.uid, item.kind, item.text, item.targetMinutes, item.remindAt, item.activityUid),
                )
            }
        }
    }

    private fun save() {
        val editor = local.value.editor?.takeIf { it.canSave } ?: return
        local.update { it.copy(editor = null) }
        viewModelScope.launch {
            if (editor.uid == null) agenda.add(days.day.value, editor.draft()) else agenda.edit(editor.uid, editor.draft())
        }
    }

    private fun deleteEdited() {
        val uid = local.value.editor?.uid ?: return
        local.update { it.copy(editor = null) }
        delete(uid)
    }
}

private data class LocalState(
    val showDone: Boolean = false,
    val quickKind: AgendaKind = AgendaKind.Todo,
    val quickTarget: Int? = null,
    val editor: AgendaEditor? = null,
    val notice: TodayNotice? = null,
    val openTimer: Boolean = false,
)

private fun AgendaEditor.clean(): AgendaEditor =
    copy(text = text.take(AGENDA_TEXT_MAX_LENGTH), targetMinutes = targetMinutes?.coerceIn(TARGET_MINUTES_RANGE))

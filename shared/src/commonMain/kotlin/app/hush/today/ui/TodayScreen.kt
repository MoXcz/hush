// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hush.resources.Res
import app.hush.resources.ic_add
import app.hush.resources.ic_delete
import app.hush.resources.ic_play_arrow
import app.hush.resources.today_add
import app.hush.resources.today_add_hint_note
import app.hush.resources.today_add_hint_todo
import app.hush.resources.today_all_done
import app.hush.resources.today_cancel
import app.hush.resources.today_daily
import app.hush.resources.today_delete
import app.hush.resources.today_done
import app.hush.resources.today_edit_note
import app.hush.resources.today_edit_todo
import app.hush.resources.today_focus
import app.hush.resources.today_journal_lost
import app.hush.resources.today_journal_pick
import app.hush.resources.today_kind_note
import app.hush.resources.today_kind_todo
import app.hush.resources.today_log
import app.hush.resources.today_more
import app.hush.resources.today_new
import app.hush.resources.today_notice_deleted
import app.hush.resources.today_notice_dismiss
import app.hush.resources.today_notice_done
import app.hush.resources.today_notice_running
import app.hush.resources.today_running
import app.hush.resources.today_save
import app.hush.resources.today_since
import app.hush.resources.today_start
import app.hush.resources.today_text
import app.hush.resources.today_title
import app.hush.resources.today_todo
import app.hush.resources.today_undo
import app.hush.today.AgendaItem
import app.hush.today.AgendaKind
import app.hush.today.formatClock
import app.hush.today.formatDayTitle
import app.hush.today.formatMinutes
import app.hush.today.formatSince
import app.hush.ui.AnimatedNotice
import app.hush.ui.NoticeCard
import app.hush.ui.ScreenTitle
import app.hush.ui.ScreenTopBar
import app.hush.ui.SectionTitle
import app.hush.ui.theme.HushTheme
import app.hush.ui.theme.segmentShape
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Instant

@Composable
fun TodayRoute(
    onOpenTimer: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TodayViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.openTimer) {
        if (state.openTimer) {
            viewModel.onAction(TodayAction.TimerOpened)
            onOpenTimer()
        }
    }
    TodayScreen(state = state, onAction = viewModel::onAction, modifier = modifier)
}

@Composable
fun TodayScreen(
    state: TodayUiState,
    onAction: (TodayAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    state.editor?.let { AgendaEditorSheet(editor = it, state = state, onAction = onAction) }
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).then(modifier)) {
        ScreenTopBar(title = { ScreenTitle(stringResource(Res.string.today_title)) })
        LazyColumn(
            modifier = Modifier.fillMaxSize().imePadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "header") {
                Text(
                    "${formatDayTitle(state.day)} · ${stringResource(Res.string.today_focus, state.focusMinutes)}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
            if (state.journalLost) {
                item(key = "journal") {
                    NoticeCard(
                        text = stringResource(Res.string.today_journal_lost),
                        actionLabel = stringResource(Res.string.today_journal_pick),
                        onAction = { onAction(TodayAction.PickJournalFolder) },
                    )
                }
            }
            item(key = "quick") { QuickAdd(state = state, onAction = onAction, modifier = Modifier.padding(horizontal = 16.dp)) }
            item(key = "notice") {
                AnimatedNotice(
                    notice = state.notice,
                    text = { it.message() },
                    actionLabel =
                        stringResource(
                            if (state.notice is TodayNotice.WorkInProgress) Res.string.today_notice_dismiss else Res.string.today_undo,
                        ),
                    onAction = {
                        onAction(
                            if (state.notice is TodayNotice.WorkInProgress) TodayAction.DismissNotice else TodayAction.Undo,
                        )
                    },
                )
            }
            item(key = "todo-title") { Section(stringResource(Res.string.today_todo)) }
            if (state.todos.isEmpty()) {
                item(key = "all-done") {
                    Text(
                        stringResource(Res.string.today_all_done),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    )
                }
            }
            itemsIndexed(state.todos, key = { _, it -> "todo-" + it.item.uid }) { index, row ->
                TodoItem(row, state.day, index, state.todos.size, onAction, Modifier.animateItem())
            }
            if (state.notes.isNotEmpty()) {
                item(key = "log-title") { Section(stringResource(Res.string.today_log)) }
                itemsIndexed(state.notes, key = { _, it -> "note-" + it.item.uid }) { index, note ->
                    NoteItem(note, index, state.notes.size, onAction, Modifier.animateItem())
                }
            }
            if (state.done.isNotEmpty()) {
                item(key = "done-title") {
                    TextButton(
                        onClick = { onAction(TodayAction.ToggleDone) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text((if (state.showDone) "▾ " else "▸ ") + stringResource(Res.string.today_done, state.done.size))
                    }
                }
                if (state.showDone) {
                    itemsIndexed(state.done, key = { _, it -> "done-" + it.item.uid }) { index, row ->
                        TodoItem(row, state.day, index, state.done.size, onAction, Modifier.animateItem())
                    }
                }
            }
            item(key = "bottom") { Box(Modifier.padding(bottom = 24.dp)) }
        }
    }
}

@Composable
private fun Section(text: String) {
    SectionTitle(text, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun TodayNotice.message(): String =
    when (this) {
        is TodayNotice.Ticked -> stringResource(Res.string.today_notice_done, text)
        is TodayNotice.Deleted -> stringResource(Res.string.today_notice_deleted, text)
        TodayNotice.WorkInProgress -> stringResource(Res.string.today_notice_running)
    }

@Composable
private fun QuickAdd(
    state: TodayUiState,
    onAction: (TodayAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val todo = state.quickKind == AgendaKind.Todo
    val add = {
        if (text.isNotBlank()) {
            onAction(TodayAction.QuickAdd(text))
            text = ""
        }
    }
    Column(modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(if (todo) Res.string.today_add_hint_todo else Res.string.today_add_hint_note)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(onClick = { add() }, enabled = text.isNotBlank()) {
                Icon(painterResource(Res.drawable.ic_add), contentDescription = stringResource(Res.string.today_add))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
            KindToggle(state.quickKind, onChange = { onAction(TodayAction.SetQuickKind(it)) })
            if (todo) {
                TARGET_PRESETS.forEach { preset ->
                    FilterChip(
                        selected = state.quickTarget == preset,
                        onClick = { onAction(TodayAction.SetQuickTarget(if (state.quickTarget == preset) null else preset)) },
                        label = { Text(formatMinutes(preset)) },
                    )
                }
            }
            TextButton(onClick = { onAction(TodayAction.New) }) { Text(stringResource(Res.string.today_more)) }
        }
    }
}

@Composable
private fun KindToggle(
    kind: AgendaKind,
    onChange: (AgendaKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier) {
        AgendaKind.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = kind == option,
                onClick = { onChange(option) },
                shape = SegmentedButtonDefaults.itemShape(index, AgendaKind.entries.size),
                label = {
                    Text(stringResource(if (option == AgendaKind.Todo) Res.string.today_kind_todo else Res.string.today_kind_note))
                },
            )
        }
    }
}

@Composable
private fun TodoItem(
    row: TodoRow,
    today: LocalDate,
    index: Int,
    count: Int,
    onAction: (TodayAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = row.item
    val swipe = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = swipe,
        enableDismissFromStartToEnd = false,
        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) onAction(TodayAction.Delete(item.uid)) },
        backgroundContent = {
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.CenterEnd) {
                Icon(painterResource(Res.drawable.ic_delete), contentDescription = stringResource(Res.string.today_delete))
            }
        },
        modifier = modifier.padding(horizontal = 16.dp),
    ) {
        ListItem(
            modifier = Modifier.clip(segmentShape(index, count)).clickable { onAction(TodayAction.Edit(item.uid)) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright),
            leadingContent = {
                Checkbox(
                    checked = item.done,
                    onCheckedChange = { onAction(TodayAction.Tick(item.uid, it)) },
                )
            },
            headlineContent = { Text(item.text) },
            supportingContent =
                metaLine(row, today)?.let { meta ->
                    {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(meta)
                            val target = item.targetMinutes
                            if (target != null && !item.done) {
                                LinearProgressIndicator(
                                    progress = { (row.minutes.toFloat() / target).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().widthIn(max = 320.dp),
                                )
                            }
                        }
                    }
                },
            trailingContent = {
                if (!item.done) {
                    IconButton(onClick = { onAction(TodayAction.Start(item.uid)) }) {
                        Icon(
                            painterResource(Res.drawable.ic_play_arrow),
                            contentDescription = stringResource(Res.string.today_start, item.text),
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun metaLine(
    row: TodoRow,
    today: LocalDate,
): String? {
    val item = row.item
    val parts =
        buildList {
            val target = item.targetMinutes
            when {
                target != null -> add((if (row.reached) "✓ " else "") + "${row.minutes} / ${formatMinutes(target)}")
                row.minutes > 0 -> add(formatMinutes(row.minutes))
            }
            item.remindAt?.takeIf { !item.done }?.let { add("⏰ ${formatClock(it)}") }
            if (item.fromTemplate) add(stringResource(Res.string.today_daily))
            if (item.createdDay != item.day) add(stringResource(Res.string.today_since, formatSince(item.createdDay, today)))
            if (row.running) add(stringResource(Res.string.today_running))
        }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Composable
private fun NoteItem(
    row: NoteRow,
    index: Int,
    count: Int,
    onAction: (TodayAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val note = row.item
    ListItem(
        modifier = modifier.padding(horizontal = 16.dp).clip(segmentShape(index, count)).clickable { onAction(TodayAction.Edit(note.uid)) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        leadingContent = {
            Text(formatClock(row.time), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        headlineContent = { Text(note.text) },
    )
}

@Composable
private fun AgendaEditorSheet(
    editor: AgendaEditor,
    state: TodayUiState,
    onAction: (TodayAction) -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val change = { next: AgendaEditor -> onAction(TodayAction.EditorChanged(next)) }
    val todo = editor.kind == AgendaKind.Todo
    ModalBottomSheet(
        onDismissRequest = { onAction(TodayAction.CloseEditor) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 16.dp)
                    .navigationBarsPadding()
                    .imePadding(),
        ) {
            Text(
                stringResource(
                    when {
                        editor.uid == null -> Res.string.today_new
                        todo -> Res.string.today_edit_todo
                        else -> Res.string.today_edit_note
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            OutlinedTextField(
                value = editor.text,
                onValueChange = { change(editor.copy(text = it)) },
                label = { Text(stringResource(Res.string.today_text)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            )
            KindToggle(editor.kind, onChange = { change(editor.copy(kind = it)) }, modifier = Modifier.padding(top = 12.dp))
            if (todo) {
                TargetField(editor.targetMinutes, onChange = { change(editor.copy(targetMinutes = it)) })
                ReminderField(editor.remindAt, onChange = { change(editor.copy(remindAt = it)) })
                ActivityField(state.activities, editor.activityUid, onChange = { change(editor.copy(activityUid = it)) })
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                if (editor.uid != null) {
                    TextButton(onClick = { onAction(TodayAction.DeleteEdited) }) { Text(stringResource(Res.string.today_delete)) }
                    Box(Modifier.weight(1f))
                }
                TextButton(onClick = { onAction(TodayAction.CloseEditor) }) { Text(stringResource(Res.string.today_cancel)) }
                androidx.compose.material3.Button(
                    onClick = { onAction(TodayAction.Save) },
                    enabled = editor.canSave,
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.today_save)) }
            }
        }
    }
}

@Preview
@Composable
private fun TodayScreenPreview() {
    val day = LocalDate(2026, 12, 7)
    val at = Instant.parse("2026-12-07T14:00:00Z")
    HushTheme {
        TodayScreen(
            state =
                TodayUiState(
                    day = day,
                    focusMinutes = 112,
                    todos =
                        listOf(
                            TodoRow(AgendaItem("a", day, AgendaKind.Todo, "Aprender Alemán", at, 30, templateItemUid = "t"), 32),
                            TodoRow(AgendaItem("b", day, AgendaKind.Todo, "Boot.dev", at, 30, templateItemUid = "t"), 12, running = true),
                            TodoRow(AgendaItem("c", day, AgendaKind.Todo, "Llamar al banco", at, createdDay = LocalDate(2026, 12, 4))),
                        ),
                    notes =
                        listOf(
                            NoteRow(AgendaItem("n", day, AgendaKind.Note, "Called the bank, appointment Thursday", at), LocalTime(12, 40)),
                        ),
                ),
            onAction = {},
        )
    }
}

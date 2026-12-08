// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hush.resources.Res
import app.hush.resources.ic_add
import app.hush.resources.ic_arrow_downward
import app.hush.resources.ic_arrow_upward
import app.hush.resources.templates_add
import app.hush.resources.templates_add_item
import app.hush.resources.templates_edit
import app.hush.resources.templates_hint
import app.hush.resources.templates_item_edit
import app.hush.resources.templates_item_new
import app.hush.resources.templates_move_down
import app.hush.resources.templates_move_up
import app.hush.resources.templates_name
import app.hush.resources.templates_name_and_days
import app.hush.resources.templates_new
import app.hush.resources.templates_no_days
import app.hush.resources.templates_title
import app.hush.resources.templates_weekdays
import app.hush.resources.today_cancel
import app.hush.resources.today_delete
import app.hush.resources.today_save
import app.hush.resources.today_text
import app.hush.today.DayTemplate
import app.hush.today.TemplateItem
import app.hush.today.formatClock
import app.hush.today.formatMinutes
import app.hush.today.formatWeekdays
import app.hush.today.shortName
import app.hush.ui.BackButton
import app.hush.ui.NavRow
import app.hush.ui.ScreenTitle
import app.hush.ui.ScreenTopBar
import app.hush.ui.SectionTitle
import app.hush.ui.theme.segmentedColors
import app.hush.ui.theme.segmentedShapes
import kotlinx.datetime.DayOfWeek
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun TemplatesRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TemplatesViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    TemplatesScreen(state = state, onAction = viewModel::onAction, onBack = onBack, modifier = modifier)
}

@Composable
fun TemplatesScreen(
    state: TemplatesUiState,
    onAction: (TemplatesAction) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    state.templateEditor?.let { TemplateSheet(it, state.templates, onAction) }
    state.itemEditor?.let { ItemSheet(it, state, onAction) }
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).then(modifier)) {
        ScreenTopBar(
            title = { ScreenTitle(stringResource(Res.string.templates_title)) },
            navigationIcon = { BackButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp)) },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "hint") {
                Text(
                    stringResource(Res.string.templates_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            state.templates.forEach { template ->
                item(key = "template-" + template.uid) { TemplateBlock(template, onAction, Modifier.animateItem()) }
            }
            item(key = "add") {
                FilledTonalButton(
                    onClick = { onAction(TemplatesAction.AddTemplate) },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.padding(top = 16.dp),
                ) { Text(stringResource(Res.string.templates_add)) }
            }
        }
    }
}

@Composable
private fun TemplateBlock(
    template: DayTemplate,
    onAction: (TemplatesAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SectionTitle(template.name)
        val rows = template.items.size + 2
        NavRow(
            label = stringResource(Res.string.templates_name_and_days),
            supporting = formatWeekdays(template.weekdays).ifEmpty { stringResource(Res.string.templates_no_days) },
            onClick = { onAction(TemplatesAction.EditTemplate(template.uid)) },
            index = 0,
            count = rows,
        )
        template.items.forEachIndexed { index, item ->
            NavRow(
                label = item.text,
                supporting = itemSummary(item),
                onClick = { onAction(TemplatesAction.EditItem(item.uid)) },
                index = index + 1,
                count = rows,
            )
        }
        SegmentedListItem(
            onClick = { onAction(TemplatesAction.AddItem(template.uid)) },
            shapes = segmentedShapes(rows - 1, rows),
            colors = segmentedColors,
            leadingContent = { Icon(painterResource(Res.drawable.ic_add), contentDescription = null) },
        ) { Text(stringResource(Res.string.templates_add_item)) }
    }
}

private fun itemSummary(item: TemplateItem): String? =
    listOfNotNull(item.targetMinutes?.let(::formatMinutes), item.remindAt?.let(::formatClock))
        .joinToString(" · ")
        .ifEmpty { null }

@Composable
private fun EditorSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 16.dp)
                    .navigationBarsPadding()
                    .imePadding(),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 12.dp))
            content()
        }
    }
}

@Composable
private fun SheetButtons(
    canSave: Boolean,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onDelete: (() -> Unit)?,
    onMove: ((Boolean) -> Unit)?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (onMove != null) {
            IconButton(onClick = { onMove(true) }, enabled = canMoveUp) {
                Icon(painterResource(Res.drawable.ic_arrow_upward), contentDescription = stringResource(Res.string.templates_move_up))
            }
            IconButton(onClick = { onMove(false) }, enabled = canMoveDown) {
                Icon(painterResource(Res.drawable.ic_arrow_downward), contentDescription = stringResource(Res.string.templates_move_down))
            }
        }
        if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(Res.string.today_delete)) }
        Box(Modifier.weight(1f))
        TextButton(onClick = onCancel) { Text(stringResource(Res.string.today_cancel)) }
        Button(onClick = onSave, enabled = canSave, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.today_save)) }
    }
}

@Composable
private fun TemplateSheet(
    editor: TemplateEditor,
    templates: List<DayTemplate>,
    onAction: (TemplatesAction) -> Unit,
) {
    val index = templates.indexOfFirst { it.uid == editor.uid }
    EditorSheet(
        title = stringResource(if (editor.uid == null) Res.string.templates_new else Res.string.templates_edit),
        onDismiss = { onAction(TemplatesAction.CloseEditor) },
    ) {
        OutlinedTextField(
            value = editor.name,
            onValueChange = { onAction(TemplatesAction.TemplateChanged(editor.copy(name = it))) },
            label = { Text(stringResource(Res.string.templates_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        )
        FieldLabel(stringResource(Res.string.templates_weekdays))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day ->
                val on = day in editor.weekdays
                FilterChip(
                    selected = on,
                    onClick = {
                        val days = if (on) editor.weekdays - day else editor.weekdays + day
                        onAction(TemplatesAction.TemplateChanged(editor.copy(weekdays = days)))
                    },
                    label = { Text(day.shortName()) },
                )
            }
        }
        SheetButtons(
            canSave = editor.canSave,
            onSave = { onAction(TemplatesAction.SaveTemplate) },
            onCancel = { onAction(TemplatesAction.CloseEditor) },
            onDelete = editor.uid?.let { { onAction(TemplatesAction.DeleteTemplate) } },
            onMove = editor.uid?.let { { up: Boolean -> onAction(TemplatesAction.MoveTemplate(up)) } },
            canMoveUp = index > 0,
            canMoveDown = index in 0 until templates.lastIndex,
        )
    }
}

@Composable
private fun ItemSheet(
    editor: TemplateItemEditor,
    state: TemplatesUiState,
    onAction: (TemplatesAction) -> Unit,
) {
    val items =
        state.templates
            .firstOrNull { it.uid == editor.templateUid }
            ?.items
            .orEmpty()
    val index = items.indexOfFirst { it.uid == editor.uid }
    val change = { next: TemplateItemEditor -> onAction(TemplatesAction.ItemChanged(next)) }
    EditorSheet(
        title = stringResource(if (editor.uid == null) Res.string.templates_item_new else Res.string.templates_item_edit),
        onDismiss = { onAction(TemplatesAction.CloseEditor) },
    ) {
        OutlinedTextField(
            value = editor.text,
            onValueChange = { change(editor.copy(text = it)) },
            label = { Text(stringResource(Res.string.today_text)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        )
        TargetField(editor.targetMinutes, onChange = { change(editor.copy(targetMinutes = it)) })
        ReminderField(editor.remindAt, onChange = { change(editor.copy(remindAt = it)) })
        ActivityField(state.activities, editor.activityUid, onChange = { change(editor.copy(activityUid = it)) })
        SheetButtons(
            canSave = editor.canSave,
            onSave = { onAction(TemplatesAction.SaveItem) },
            onCancel = { onAction(TemplatesAction.CloseEditor) },
            onDelete = editor.uid?.let { { onAction(TemplatesAction.DeleteItem) } },
            onMove = editor.uid?.let { { up: Boolean -> onAction(TemplatesAction.MoveItem(up)) } },
            canMoveUp = index > 0,
            canMoveDown = index in 0 until items.lastIndex,
        )
    }
}

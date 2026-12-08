// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.timer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hush.resources.Res
import app.hush.resources.ic_check
import app.hush.resources.ic_checklist
import app.hush.resources.todo_choose
import app.hush.resources.todo_empty
import app.hush.resources.todo_label
import app.hush.resources.todo_locked
import app.hush.resources.todo_none
import app.hush.today.AgendaItem
import app.hush.today.formatMinutes
import app.hush.ui.theme.segmentedColors
import app.hush.ui.theme.segmentedShapes
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TodoChip(
    todo: AgendaItem?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionScheme = MaterialTheme.motionScheme
    val none = stringResource(Res.string.todo_label)
    AssistChip(
        onClick = onClick,
        label = {
            AnimatedContent(
                todo?.text ?: none,
                transitionSpec = { fadeIn(motionScheme.defaultEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec()) },
            ) {
                Text(
                    it,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (todo == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp),
                )
            }
        },
        leadingIcon = {
            Icon(
                painterResource(Res.drawable.ic_checklist),
                contentDescription = stringResource(Res.string.todo_choose),
                modifier = Modifier.size(AssistChipDefaults.IconSize),
            )
        },
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier,
    )
}

/** Today's open to-dos; locked, like the tag, once a work phase has started. */
@Composable
internal fun TodoSheet(
    todos: List<AgendaItem>,
    selected: String?,
    canSwitch: Boolean,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val pick = { uid: String? ->
        onSelect(uid)
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(
                        rememberScrollState(),
                    ).padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                stringResource(Res.string.todo_choose),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
            )
            val hint =
                when {
                    !canSwitch -> Res.string.todo_locked
                    todos.isEmpty() -> Res.string.todo_empty
                    else -> null
                }
            if (hint != null) {
                Text(
                    stringResource(hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }
            val rows = todos.size + 1
            SegmentedListItem(
                selected = selected == null,
                onClick = { pick(null) },
                enabled = canSwitch,
                shapes = segmentedShapes(0, rows),
                colors = segmentedColors,
                trailingContent = { if (selected == null) Icon(painterResource(Res.drawable.ic_check), contentDescription = null) },
            ) { Text(stringResource(Res.string.todo_none)) }
            todos.forEachIndexed { index, todo ->
                val isSelected = todo.uid == selected
                SegmentedListItem(
                    selected = isSelected,
                    onClick = { pick(todo.uid) },
                    enabled = canSwitch,
                    shapes = segmentedShapes(index + 1, rows),
                    colors = segmentedColors,
                    supportingContent = todo.targetMinutes?.let { { Text(formatMinutes(it)) } },
                    trailingContent = { if (isSelected) Icon(painterResource(Res.drawable.ic_check), contentDescription = null) },
                ) { Text(todo.text) }
            }
        }
    }
}

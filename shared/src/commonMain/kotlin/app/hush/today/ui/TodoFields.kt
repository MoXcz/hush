// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hush.activities.Activity
import app.hush.resources.Res
import app.hush.resources.ic_add
import app.hush.resources.ic_close
import app.hush.resources.ic_remove
import app.hush.resources.today_activity
import app.hush.resources.today_activity_none
import app.hush.resources.today_cancel
import app.hush.resources.today_ok
import app.hush.resources.today_reminder
import app.hush.resources.today_reminder_clear
import app.hush.resources.today_reminder_none
import app.hush.resources.today_target
import app.hush.resources.today_target_custom
import app.hush.resources.today_target_less
import app.hush.resources.today_target_more
import app.hush.resources.today_target_none
import app.hush.today.TARGET_MINUTES_RANGE
import app.hush.today.formatClock
import app.hush.today.formatMinutes
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The fixed daily targets offered first; any other value is a custom one. */
internal val TARGET_PRESETS = listOf(15, 30, 60)

/** Custom targets step by 5 minutes. */
internal const val TARGET_STEP = 5

@Composable
internal fun FieldLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

/** None, the presets and Custom; Custom shows a stepper. */
@Composable
internal fun TargetField(
    minutes: Int?,
    onChange: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var custom by rememberSaveable { mutableStateOf(minutes != null && minutes !in TARGET_PRESETS) }
    Column(modifier) {
        FieldLabel(stringResource(Res.string.today_target))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = minutes == null,
                onClick = {
                    custom = false
                    onChange(null)
                },
                label = { Text(stringResource(Res.string.today_target_none)) },
            )
            TARGET_PRESETS.forEach { preset ->
                FilterChip(
                    selected = !custom && minutes == preset,
                    onClick = {
                        custom = false
                        onChange(preset)
                    },
                    label = { Text(formatMinutes(preset)) },
                )
            }
            FilterChip(
                selected = custom,
                onClick = {
                    custom = true
                    onChange(minutes ?: TARGET_PRESETS[1])
                },
                label = { Text(stringResource(Res.string.today_target_custom)) },
            )
        }
        if (custom && minutes != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalIconButton(
                    onClick = { onChange(steppedTarget(minutes, up = false)) },
                    enabled = minutes > TARGET_MINUTES_RANGE.first,
                ) { Icon(painterResource(Res.drawable.ic_remove), contentDescription = stringResource(Res.string.today_target_less)) }
                Text(formatMinutes(minutes), style = MaterialTheme.typography.titleMedium)
                FilledTonalIconButton(
                    onClick = { onChange(steppedTarget(minutes, up = true)) },
                    enabled = minutes < TARGET_MINUTES_RANGE.last,
                ) { Icon(painterResource(Res.drawable.ic_add), contentDescription = stringResource(Res.string.today_target_more)) }
            }
        }
    }
}

/** Snaps to the 5-minute grid, then steps along it. */
internal fun steppedTarget(
    minutes: Int,
    up: Boolean,
): Int {
    val onGrid = minutes - minutes % TARGET_STEP
    val next =
        when {
            up -> onGrid + TARGET_STEP
            minutes % TARGET_STEP != 0 -> onGrid
            else -> onGrid - TARGET_STEP
        }
    return next.coerceIn(TARGET_STEP, TARGET_MINUTES_RANGE.last)
}

@Composable
internal fun ReminderField(
    time: LocalTime?,
    onChange: (LocalTime?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        FieldLabel(stringResource(Res.string.today_reminder))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = time != null,
                onClick = { picking = true },
                label = { Text(time?.let(::formatClock) ?: stringResource(Res.string.today_reminder_none)) },
            )
            if (time != null) {
                IconButton(onClick = { onChange(null) }) {
                    Icon(painterResource(Res.drawable.ic_close), contentDescription = stringResource(Res.string.today_reminder_clear))
                }
            }
        }
    }
    if (picking) {
        val state = rememberTimePickerState(initialHour = time?.hour ?: 19, initialMinute = time?.minute ?: 0, is24Hour = true)
        TimePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picking = false
                    onChange(LocalTime(state.hour, state.minute))
                }) { Text(stringResource(Res.string.today_ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(Res.string.today_cancel)) } },
            title = { Text(stringResource(Res.string.today_reminder)) },
        ) { TimePicker(state = state) }
    }
}

@Composable
internal fun ActivityField(
    activities: List<Activity>,
    selectedUid: String?,
    onChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (activities.isEmpty()) return
    Column(modifier) {
        FieldLabel(stringResource(Res.string.today_activity))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = selectedUid == null,
                onClick = { onChange(null) },
                label = { Text(stringResource(Res.string.today_activity_none)) },
            )
            activities.forEach { activity ->
                FilterChip(
                    selected = activity.uid == selectedUid,
                    onClick = { onChange(activity.uid) },
                    label = { Text(activity.name) },
                )
            }
        }
    }
}

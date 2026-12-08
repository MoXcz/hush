// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.data.db

import app.hush.today.AgendaItem
import app.hush.today.AgendaKind
import app.hush.today.DayTemplate
import app.hush.today.TemplateItem
import app.hush.today.localTimeOf
import app.hush.today.toMask
import app.hush.today.toMinuteOfDay
import app.hush.today.weekdaysOf
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

internal fun AgendaItemEntity.toItem(): AgendaItem =
    AgendaItem(
        uid = uid,
        day = LocalDate.parse(day),
        kind = AgendaKind.entries.firstOrNull { it.name == kind } ?: AgendaKind.Todo,
        text = text,
        createdAt = Instant.fromEpochMilliseconds(createdAtMillis),
        targetMinutes = targetMinutes,
        remindAt = remindAtMinute?.let(::localTimeOf),
        activityUid = activityUid,
        templateItemUid = templateItemUid,
        createdDay = LocalDate.parse(createdDay),
        doneAt = doneAtMillis?.let(Instant::fromEpochMilliseconds),
        position = position,
    )

internal fun AgendaItem.toEntity(
    updatedAtMillis: Long,
    updatedBy: String,
    deleted: Boolean = false,
): AgendaItemEntity =
    AgendaItemEntity(
        uid = uid,
        day = day.toString(),
        kind = kind.name,
        text = text,
        targetMinutes = targetMinutes,
        remindAtMinute = remindAt?.toMinuteOfDay(),
        activityUid = activityUid,
        templateItemUid = templateItemUid,
        createdDay = createdDay.toString(),
        createdAtMillis = createdAt.toEpochMilliseconds(),
        doneAtMillis = doneAt?.toEpochMilliseconds(),
        position = position,
        deleted = deleted,
        updatedAtMillis = updatedAtMillis,
        updatedBy = updatedBy,
    )

internal fun TemplateEntity.toTemplate(items: List<TemplateItem>): DayTemplate =
    DayTemplate(uid, name, weekdaysOf(weekdays), position, items.sortedWith(compareBy({ it.position }, { it.uid })))

internal fun TemplateItemEntity.toItem(): TemplateItem =
    TemplateItem(uid, templateUid, text, targetMinutes, remindAtMinute?.let(::localTimeOf), activityUid, position)

internal fun DayTemplate.toEntity(
    updatedAtMillis: Long,
    updatedBy: String,
    deleted: Boolean = false,
): TemplateEntity = TemplateEntity(uid, name, weekdays.toMask(), position, deleted, updatedAtMillis, updatedBy)

internal fun TemplateItem.toEntity(
    updatedAtMillis: Long,
    updatedBy: String,
    deleted: Boolean = false,
): TemplateItemEntity =
    TemplateItemEntity(
        uid,
        templateUid,
        text,
        targetMinutes,
        remindAt?.toMinuteOfDay(),
        activityUid,
        position,
        deleted,
        updatedAtMillis,
        updatedBy,
    )

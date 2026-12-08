// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.data.db

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** Keyed by uid, so a template copy's uid can be derived from its template item and day. */
@Entity(tableName = "agenda_item", indices = [Index("day")])
data class AgendaItemEntity(
    @PrimaryKey val uid: String,
    val day: String,
    val kind: String,
    val text: String,
    val targetMinutes: Int? = null,
    val remindAtMinute: Int? = null,
    val activityUid: String? = null,
    val templateItemUid: String? = null,
    val createdDay: String,
    val createdAtMillis: Long,
    val doneAtMillis: Long? = null,
    val position: Int,
    val deleted: Boolean = false,
    val updatedAtMillis: Long,
    val updatedBy: String,
)

/** [weekdays] is a bitmask, Monday = bit 0. */
@Entity(tableName = "template")
data class TemplateEntity(
    @PrimaryKey val uid: String,
    val name: String,
    val weekdays: Int,
    val position: Int,
    val deleted: Boolean = false,
    val updatedAtMillis: Long,
    val updatedBy: String,
)

@Entity(tableName = "template_item", indices = [Index("templateUid")])
data class TemplateItemEntity(
    @PrimaryKey val uid: String,
    val templateUid: String,
    val text: String,
    val targetMinutes: Int? = null,
    val remindAtMinute: Int? = null,
    val activityUid: String? = null,
    val position: Int,
    val deleted: Boolean = false,
    val updatedAtMillis: Long,
    val updatedBy: String,
)

/** A day already filled from the templates. */
@Entity(tableName = "day_copy")
data class DayCopyEntity(
    @PrimaryKey val day: String,
    val copiedAtMillis: Long,
)

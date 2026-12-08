// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.data.db.TemplateDao
import app.hush.data.db.toEntity
import app.hush.data.db.toItem
import app.hush.data.db.toTemplate
import app.hush.sync.DeviceIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** A template item's fields as the editor sets them. */
data class TemplateItemDraft(
    val text: String,
    val targetMinutes: Int? = null,
    val remindAt: LocalTime? = null,
    val activityUid: String? = null,
)

/**
 * Day templates and their items. Edits only reach days filled after them: a day already copied
 * is never changed. Every write stamps the time and this device for sync.
 */
interface TemplateRepository {
    /** Templates in order, each with its items in order; deleted ones are left out. */
    val templates: Flow<List<DayTemplate>>

    /** Adds at the end; returns the new uid. */
    suspend fun addTemplate(
        name: String,
        weekdays: Set<DayOfWeek>,
    ): String

    suspend fun updateTemplate(
        uid: String,
        name: String,
        weekdays: Set<DayOfWeek>,
    )

    /** Hides the template and its items. */
    suspend fun deleteTemplate(uid: String)

    /** Moves the template one place up or down. */
    suspend fun moveTemplate(
        uid: String,
        up: Boolean,
    )

    suspend fun addItem(
        templateUid: String,
        draft: TemplateItemDraft,
    ): String

    suspend fun updateItem(
        uid: String,
        draft: TemplateItemDraft,
    )

    suspend fun deleteItem(uid: String)

    /** Moves the item one place up or down within its template. */
    suspend fun moveItem(
        uid: String,
        up: Boolean,
    )
}

class RoomTemplateRepository(
    private val dao: TemplateDao,
    private val clock: Clock,
    private val identity: DeviceIdentity,
) : TemplateRepository {
    override val templates: Flow<List<DayTemplate>> =
        combine(dao.templates(), dao.items()) { templates, items ->
            val byTemplate = items.map { it.toItem() }.groupBy { it.templateUid }
            templates.map { it.toTemplate(byTemplate[it.uid].orEmpty()) }
        }

    override suspend fun addTemplate(
        name: String,
        weekdays: Set<DayOfWeek>,
    ): String {
        val uid = Uuid.random().toString()
        val template = DayTemplate(uid, cleanName(name), weekdays, dao.nextTemplatePosition())
        dao.upsertTemplate(template.toEntity(now(), identity.deviceId()))
        return uid
    }

    override suspend fun updateTemplate(
        uid: String,
        name: String,
        weekdays: Set<DayOfWeek>,
    ) {
        val row = dao.template(uid)?.takeIf { !it.deleted } ?: return
        dao.upsertTemplate(
            row.toTemplate(emptyList()).copy(name = cleanName(name), weekdays = weekdays).toEntity(now(), identity.deviceId()),
        )
    }

    override suspend fun deleteTemplate(uid: String) {
        val row = dao.template(uid)?.takeIf { !it.deleted } ?: return
        val stamp = now()
        val self = identity.deviceId()
        dao.upsertTemplate(row.copy(deleted = true, updatedAtMillis = stamp, updatedBy = self))
        dao.itemsOf(uid).forEach { dao.upsertItem(it.copy(deleted = true, updatedAtMillis = stamp, updatedBy = self)) }
    }

    override suspend fun moveTemplate(
        uid: String,
        up: Boolean,
    ) {
        val order = dao.templatesNow().sortedWith(compareBy({ it.position }, { it.uid }))
        val reordered = order.moved(order.indexOfFirst { it.uid == uid }, up) ?: return
        val stamp = now()
        val self = identity.deviceId()
        reordered.forEachIndexed { index, row ->
            if (row.position != index) dao.upsertTemplate(row.copy(position = index, updatedAtMillis = stamp, updatedBy = self))
        }
    }

    override suspend fun addItem(
        templateUid: String,
        draft: TemplateItemDraft,
    ): String {
        val uid = Uuid.random().toString()
        val item = TemplateItem(uid, templateUid, "", position = dao.nextItemPosition(templateUid)).applying(draft)
        dao.upsertItem(item.toEntity(now(), identity.deviceId()))
        return uid
    }

    override suspend fun updateItem(
        uid: String,
        draft: TemplateItemDraft,
    ) {
        val row = dao.item(uid)?.takeIf { !it.deleted } ?: return
        dao.upsertItem(row.toItem().applying(draft).toEntity(now(), identity.deviceId()))
    }

    override suspend fun deleteItem(uid: String) {
        val row = dao.item(uid)?.takeIf { !it.deleted } ?: return
        dao.upsertItem(row.copy(deleted = true, updatedAtMillis = now(), updatedBy = identity.deviceId()))
    }

    override suspend fun moveItem(
        uid: String,
        up: Boolean,
    ) {
        val row = dao.item(uid)?.takeIf { !it.deleted } ?: return
        val order = dao.itemsOf(row.templateUid).sortedWith(compareBy({ it.position }, { it.uid }))
        val reordered = order.moved(order.indexOfFirst { it.uid == uid }, up) ?: return
        val stamp = now()
        val self = identity.deviceId()
        reordered.forEachIndexed { index, item ->
            if (item.position != index) dao.upsertItem(item.copy(position = index, updatedAtMillis = stamp, updatedBy = self))
        }
    }

    private fun now(): Long = clock.now().toEpochMilliseconds()
}

private fun cleanName(name: String): String = name.trim().take(TEMPLATE_NAME_MAX_LENGTH)

internal fun TemplateItem.applying(draft: TemplateItemDraft): TemplateItem =
    copy(
        text = draft.text.trim().take(AGENDA_TEXT_MAX_LENGTH),
        targetMinutes = draft.targetMinutes?.coerceIn(TARGET_MINUTES_RANGE),
        remindAt = draft.remindAt,
        activityUid = draft.activityUid,
    )

/** The list with the element at [index] swapped with its neighbour, or null if it can't move. */
internal fun <T> List<T>.moved(
    index: Int,
    up: Boolean,
): List<T>? {
    val target = if (up) index - 1 else index + 1
    if (index !in indices || target !in indices) return null
    return toMutableList().apply { add(target, removeAt(index)) }
}

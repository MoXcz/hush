// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.today

import app.hush.data.db.AgendaDao
import app.hush.data.db.toEntity
import app.hush.data.db.toItem
import app.hush.sync.DeviceIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** What a to-do or note says; the parts the add and edit sheet changes. */
data class AgendaDraft(
    val kind: AgendaKind,
    val text: String,
    val targetMinutes: Int? = null,
    val remindAt: LocalTime? = null,
    val activityUid: String? = null,
)

/** The Today list: to-dos and notes per day. Every write stamps the time and this device for sync. */
interface AgendaRepository {
    /** The to-dos and notes of [day], in list order; deleted ones are left out. */
    fun day(day: LocalDate): Flow<List<AgendaItem>>

    /** One-off to-dos that were open at the end of [day] and moved on to a later day. */
    fun carriedPast(day: LocalDate): Flow<List<AgendaItem>>

    suspend fun item(uid: String): AgendaItem?

    /** Adds at the end of [day]'s list. A note gets no target and no reminder. Returns the new uid. */
    suspend fun add(
        day: LocalDate,
        draft: AgendaDraft,
    ): String

    suspend fun edit(
        uid: String,
        draft: AgendaDraft,
    )

    /** Ticks or unticks a to-do; a note can't be ticked. */
    suspend fun setDone(
        uid: String,
        done: Boolean,
    )

    /** Hides the item; the tombstone syncs. [restore] brings it back (Undo). */
    suspend fun delete(uid: String)

    suspend fun restore(uid: String)

    /** Fills [today] from the templates once and moves unfinished one-off to-dos to it. See [Rollover]. */
    suspend fun rollover(today: LocalDate): RolloverPlan
}

class RoomAgendaRepository(
    private val dao: AgendaDao,
    private val clock: Clock,
    private val identity: DeviceIdentity,
) : AgendaRepository {
    override fun day(day: LocalDate): Flow<List<AgendaItem>> = dao.day(day.toString()).map { rows -> rows.map { it.toItem() } }

    override fun carriedPast(day: LocalDate): Flow<List<AgendaItem>> =
        dao.carriedPast(day.toString()).map { rows -> rows.map { it.toItem() } }

    override suspend fun item(uid: String): AgendaItem? = dao.get(uid)?.takeIf { !it.deleted }?.toItem()

    override suspend fun add(
        day: LocalDate,
        draft: AgendaDraft,
    ): String {
        val uid = Uuid.random().toString()
        val item =
            AgendaItem(
                uid = uid,
                day = day,
                kind = draft.kind,
                text = draft.text,
                createdAt = clock.now(),
            ).applying(draft)
        dao.insertAtEnd(item.toEntity(now(), identity.deviceId()))
        return uid
    }

    override suspend fun edit(
        uid: String,
        draft: AgendaDraft,
    ) = write(uid) { it.applying(draft) }

    override suspend fun setDone(
        uid: String,
        done: Boolean,
    ) = write(uid) { if (it.kind == AgendaKind.Todo) it.copy(doneAt = if (done) clock.now() else null) else it }

    override suspend fun delete(uid: String) {
        val row = dao.get(uid) ?: return
        dao.upsert(row.copy(deleted = true, updatedAtMillis = now(), updatedBy = identity.deviceId()))
    }

    override suspend fun restore(uid: String) {
        val row = dao.get(uid) ?: return
        dao.upsert(row.copy(deleted = false, updatedAtMillis = now(), updatedBy = identity.deviceId()))
    }

    override suspend fun rollover(today: LocalDate): RolloverPlan = dao.rollover(today, clock.now(), identity.deviceId())

    // An unchanged row isn't stamped, so it can't win a later sync over a real edit.
    private suspend fun write(
        uid: String,
        change: (AgendaItem) -> AgendaItem,
    ) {
        val item = dao.get(uid)?.takeIf { !it.deleted }?.toItem() ?: return
        val changed = change(item)
        if (changed != item) dao.upsert(changed.toEntity(now(), identity.deviceId()))
    }

    private fun now(): Long = clock.now().toEpochMilliseconds()
}

/** A note keeps only its text. */
internal fun AgendaItem.applying(draft: AgendaDraft): AgendaItem {
    val note = draft.kind == AgendaKind.Note
    return copy(
        kind = draft.kind,
        text = draft.text.trim().take(AGENDA_TEXT_MAX_LENGTH),
        targetMinutes = if (note) null else draft.targetMinutes?.coerceIn(TARGET_MINUTES_RANGE),
        remindAt = if (note) null else draft.remindAt,
        activityUid = if (note) null else draft.activityUid,
        doneAt = if (note) null else doneAt,
    )
}

// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import app.hush.today.Rollover
import app.hush.today.RolloverPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

@Dao
interface AgendaDao {
    @Query("SELECT * FROM agenda_item WHERE day = :day AND deleted = 0 ORDER BY position, createdAtMillis")
    fun day(day: String): Flow<List<AgendaItemEntity>>

    @Query(
        "SELECT * FROM agenda_item WHERE createdDay <= :day AND day > :day AND kind = 'Todo' AND templateItemUid IS NULL " +
            "AND deleted = 0 ORDER BY position, createdAtMillis",
    )
    fun carriedPast(day: String): Flow<List<AgendaItemEntity>>

    @Query("SELECT * FROM agenda_item WHERE uid = :uid")
    suspend fun get(uid: String): AgendaItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: AgendaItemEntity)

    // A copy that exists already (or was deleted: its tombstone) is left alone.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(items: List<AgendaItemEntity>)

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM agenda_item WHERE day = :day")
    suspend fun nextPosition(day: String): Int

    @Transaction
    suspend fun insertAtEnd(item: AgendaItemEntity) = upsert(item.copy(position = nextPosition(item.day)))

    @Query(
        "SELECT * FROM agenda_item WHERE day < :day AND kind = 'Todo' AND deleted = 0 AND doneAtMillis IS NULL " +
            "AND templateItemUid IS NULL",
    )
    suspend fun openOneOffsBefore(day: String): List<AgendaItemEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM day_copy WHERE day = :day)")
    suspend fun isCopied(day: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markCopied(copy: DayCopyEntity)

    @Query("SELECT * FROM template WHERE deleted = 0")
    suspend fun activeTemplates(): List<TemplateEntity>

    @Query("SELECT * FROM template_item WHERE deleted = 0")
    suspend fun activeTemplateItems(): List<TemplateItemEntity>

    // One transaction, so two rollovers can't both copy the day.
    @Transaction
    suspend fun rollover(
        today: LocalDate,
        now: Instant,
        self: String,
    ): RolloverPlan {
        val day = today.toString()
        val items = activeTemplateItems().map { it.toItem() }.groupBy { it.templateUid }
        val plan =
            Rollover.plan(
                today = today,
                alreadyCopied = isCopied(day),
                templates = activeTemplates().map { it.toTemplate(items[it.uid].orEmpty()) },
                openBefore = openOneOffsBefore(day).map { it.toItem() },
                nextPosition = nextPosition(day),
                now = now,
            )
        // Copies stamp 0, so any real edit or delete on either device wins over a fresh copy.
        if (plan.copies.isNotEmpty()) insertNew(plan.copies.map { it.toEntity(updatedAtMillis = 0, updatedBy = "") })
        plan.moved.forEach { upsert(it.toEntity(now.toEpochMilliseconds(), self)) }
        if (plan.markCopied) markCopied(DayCopyEntity(day, now.toEpochMilliseconds()))
        return plan
    }
}

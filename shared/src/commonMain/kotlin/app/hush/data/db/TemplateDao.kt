// SPDX-License-Identifier: GPL-3.0-or-later
package app.hush.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TemplateDao {
    @Query("SELECT * FROM template WHERE deleted = 0 ORDER BY position, uid")
    fun templates(): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM template_item WHERE deleted = 0 ORDER BY position, uid")
    fun items(): Flow<List<TemplateItemEntity>>

    @Query("SELECT * FROM template WHERE deleted = 0")
    suspend fun templatesNow(): List<TemplateEntity>

    @Query("SELECT * FROM template WHERE uid = :uid")
    suspend fun template(uid: String): TemplateEntity?

    @Query("SELECT * FROM template_item WHERE uid = :uid")
    suspend fun item(uid: String): TemplateItemEntity?

    @Query("SELECT * FROM template_item WHERE templateUid = :templateUid AND deleted = 0")
    suspend fun itemsOf(templateUid: String): List<TemplateItemEntity>

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM template")
    suspend fun nextTemplatePosition(): Int

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM template_item WHERE templateUid = :templateUid")
    suspend fun nextItemPosition(templateUid: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: TemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: TemplateItemEntity)
}

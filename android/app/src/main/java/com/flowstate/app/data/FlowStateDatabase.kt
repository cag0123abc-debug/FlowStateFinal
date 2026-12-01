package com.flowstate.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Canonical native representation of a FlowState item.
 * legacyJson deliberately preserves every original field during migration,
 * including fields not yet represented by the native UI.
 */
@Entity(tableName = "flow_items")
data class FlowItemEntity(
    @PrimaryKey val id: String,
    val title: String,
    val type: String,
    val section: String,
    val dueAtMillis: Long?,
    val completed: Boolean,
    val createdAtMillis: Long?,
    val updatedAtMillis: Long,
    val legacyJson: String,
    val deletedAtMillis: Long? = null
)

@Entity(tableName = "flow_classes")
data class FlowClassEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sortOrder: Int,
    val legacyJson: String
)

@Entity(tableName = "flow_metadata")
data class FlowMetadataEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Dao
interface FlowStateDao {
    @Query("SELECT * FROM flow_items WHERE deletedAtMillis IS NULL ORDER BY CASE WHEN dueAtMillis IS NULL THEN 1 ELSE 0 END, dueAtMillis ASC")
    fun observeItems(): Flow<List<FlowItemEntity>>

    @Query("SELECT * FROM flow_items WHERE section = :section AND deletedAtMillis IS NULL ORDER BY dueAtMillis ASC")
    fun observeItemsForSection(section: String): Flow<List<FlowItemEntity>>

    @Query("SELECT * FROM flow_items WHERE deletedAtMillis IS NOT NULL ORDER BY deletedAtMillis DESC")
    fun observeTrash(): Flow<List<FlowItemEntity>>

    @Query("SELECT * FROM flow_items WHERE id = :id LIMIT 1")
    suspend fun getItem(id: String): FlowItemEntity?

    @Query("SELECT * FROM flow_items")
    suspend fun getAllItems(): List<FlowItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: FlowItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<FlowItemEntity>)

    @Query("UPDATE flow_items SET deletedAtMillis = :trashedAtMillis, updatedAtMillis = :trashedAtMillis WHERE id = :id AND deletedAtMillis IS NULL")
    suspend fun deleteItem(id: String, trashedAtMillis: Long = System.currentTimeMillis())

    @Query("UPDATE flow_items SET deletedAtMillis = NULL, updatedAtMillis = :restoredAtMillis WHERE id = :id")
    suspend fun restoreItem(id: String, restoredAtMillis: Long = System.currentTimeMillis())

    @Query("DELETE FROM flow_items WHERE id = :id")
    suspend fun permanentlyDeleteItem(id: String)

    @Query("SELECT * FROM flow_classes ORDER BY sortOrder ASC")
    fun observeClasses(): Flow<List<FlowClassEntity>>

    @Query("SELECT * FROM flow_classes ORDER BY sortOrder ASC")
    suspend fun getAllClasses(): List<FlowClassEntity>

    @Query("DELETE FROM flow_classes WHERE id = :id")
    suspend fun deleteClass(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertClasses(classes: List<FlowClassEntity>)

    @Query("SELECT * FROM flow_metadata WHERE `key` = :key LIMIT 1")
    suspend fun getMetadata(key: String): FlowMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMetadata(value: FlowMetadataEntity)
}

@Database(
    entities = [FlowItemEntity::class, FlowClassEntity::class, FlowMetadataEntity::class],
    version = 2,
    exportSchema = true
)
abstract class FlowStateDatabase : RoomDatabase() {
    abstract fun flowStateDao(): FlowStateDao
}

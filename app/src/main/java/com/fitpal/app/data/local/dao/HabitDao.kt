package com.fitpal.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.fitpal.app.data.local.entity.HabitEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HabitDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(habit: HabitEntity): Long

    @Update
    suspend fun update(habit: HabitEntity)

    @Query("SELECT * FROM habits WHERE status = :status ORDER BY proposedAt DESC LIMIT 1")
    fun observeLatest(status: String): Flow<HabitEntity?>

    @Query("SELECT * FROM habits WHERE status = :status ORDER BY proposedAt DESC LIMIT 1")
    suspend fun latest(status: String): HabitEntity?

    @Query("SELECT * FROM habits WHERE status = :status ORDER BY COALESCE(endedAt, proposedAt) DESC")
    fun observeAll(status: String): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits WHERE status IN ('BUILT','STOPPED','DISMISSED') AND COALESCE(endedAt, proposedAt) >= :since ORDER BY proposedAt DESC")
    suspend fun endedSince(since: Long): List<HabitEntity>

    @Query("SELECT MAX(proposedAt) FROM habits")
    suspend fun lastProposedAt(): Long?

    @Query("SELECT * FROM habits WHERE id = :id")
    suspend fun get(id: Long): HabitEntity?
}

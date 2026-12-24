package com.fitpal.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.fitpal.app.data.local.entity.LandEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LandDao {
    @Query("SELECT * FROM lands WHERE endedAt IS NULL ORDER BY id DESC LIMIT 1")
    suspend fun current(): LandEntity?

    @Query("SELECT * FROM lands WHERE endedAt IS NULL ORDER BY id DESC LIMIT 1")
    fun observeCurrent(): Flow<LandEntity?>

    @Query("SELECT * FROM lands WHERE endedAt IS NOT NULL ORDER BY year DESC, id DESC")
    suspend fun finished(): List<LandEntity>

    @Insert
    suspend fun insert(land: LandEntity): Long

    @Query("UPDATE lands SET state = :state, nextDate = :nextDate, playedDate = :playedDate, updatedAt = :now WHERE id = :id")
    suspend fun save(id: Long, state: String, nextDate: String, playedDate: String, now: Long)

    @Query("UPDATE lands SET state = :state, endedAt = :now, picturePath = :picture WHERE id = :id")
    suspend fun finish(id: Long, state: String, picture: String?, now: Long)

    @Query("DELETE FROM lands")
    suspend fun clearAll()
}

package com.fitpal.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitpal.app.data.local.entity.MenuScanEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MenuScanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(scan: MenuScanEntity): Long

    @Query("SELECT * FROM menu_scans WHERE id = :id")
    suspend fun get(id: Long): MenuScanEntity?

    @Query("SELECT * FROM menu_scans WHERE id = :id")
    fun observe(id: Long): Flow<MenuScanEntity?>

    @Query("SELECT * FROM menu_scans ORDER BY createdAt DESC")
    fun all(): Flow<List<MenuScanEntity>>

    @Query("SELECT * FROM menu_scans ORDER BY createdAt DESC")
    suspend fun allOnce(): List<MenuScanEntity>

    @Query("DELETE FROM menu_scans WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM menu_scans")
    suspend fun deleteAll()
}

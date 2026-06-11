package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedTeamDao {
    @Query("SELECT * FROM saved_teams ORDER BY name ASC")
    fun getAll(): Flow<List<SavedTeamEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedTeamEntity)

    @Query("DELETE FROM saved_teams WHERE id = :id")
    suspend fun deleteById(id: String)
}

package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedStreamKeyDao {
    @Query("SELECT * FROM saved_stream_keys ORDER BY name ASC")
    fun getAll(): Flow<List<SavedStreamKeyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedStreamKeyEntity)

    @Query("DELETE FROM saved_stream_keys WHERE id = :id")
    suspend fun deleteById(id: String)
}

package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedTorneopalApiKeyDao {
    @Query("SELECT * FROM saved_torneopal_api_keys ORDER BY name ASC")
    fun getAll(): Flow<List<SavedTorneopalApiKeyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedTorneopalApiKeyEntity)

    @Query("DELETE FROM saved_torneopal_api_keys WHERE id = :id")
    suspend fun deleteById(id: String)
}

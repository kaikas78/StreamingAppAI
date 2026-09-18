package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedTorneopalCredentialDao {
    @Query("SELECT * FROM saved_torneopal_credentials ORDER BY name ASC")
    fun getAll(): Flow<List<SavedTorneopalCredentialEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedTorneopalCredentialEntity)

    @Query("DELETE FROM saved_torneopal_credentials WHERE id = :id")
    suspend fun deleteById(id: String)
}

package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedTorneopalTeamIdDao {
    @Query("SELECT * FROM saved_torneopal_team_ids ORDER BY name ASC")
    fun getAll(): Flow<List<SavedTorneopalTeamIdEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedTorneopalTeamIdEntity)

    @Query("DELETE FROM saved_torneopal_team_ids WHERE id = :id")
    suspend fun deleteById(id: String)

    /** Cascades a [SavedTorneopalApiKeyDao] deletion — removes every team_id saved under that key. */
    @Query("DELETE FROM saved_torneopal_team_ids WHERE apiKeyId = :apiKeyId")
    suspend fun deleteByApiKeyId(apiKeyId: String)
}

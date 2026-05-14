package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AdvertisementDao {
    @Query("SELECT * FROM advertisements ORDER BY `order` ASC")
    suspend fun getAll(): List<AdvertisementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AdvertisementEntity)

    @Query("DELETE FROM advertisements WHERE id = :id")
    suspend fun deleteById(id: String)
}

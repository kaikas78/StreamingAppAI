package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [AdvertisementEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun advertisementDao(): AdvertisementDao
}

package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [AdvertisementEntity::class, SavedTeamEntity::class, SavedStreamKeyEntity::class],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun advertisementDao(): AdvertisementDao
    abstract fun savedTeamDao(): SavedTeamDao
    abstract fun savedStreamKeyDao(): SavedStreamKeyDao
}

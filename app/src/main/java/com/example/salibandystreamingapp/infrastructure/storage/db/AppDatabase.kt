package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [AdvertisementEntity::class, SavedTeamEntity::class, SavedStreamKeyEntity::class, SavedTorneopalApiKeyEntity::class, SavedTorneopalTeamIdEntity::class],
    version = 8,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun advertisementDao(): AdvertisementDao
    abstract fun savedTeamDao(): SavedTeamDao
    abstract fun savedStreamKeyDao(): SavedStreamKeyDao
    abstract fun savedTorneopalApiKeyDao(): SavedTorneopalApiKeyDao
    abstract fun savedTorneopalTeamIdDao(): SavedTorneopalTeamIdDao
}

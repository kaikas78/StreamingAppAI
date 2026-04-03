package com.example.trainingapplication.infrastructure.storage.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "advertisements")
data class AdvertisementEntity(
    @PrimaryKey val id: String,
    val name: String,
    val localImagePath: String,
    val durationSeconds: Int,
    val order: Int
)

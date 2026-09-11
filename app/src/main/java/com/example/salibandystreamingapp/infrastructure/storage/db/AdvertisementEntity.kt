package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "advertisements")
data class AdvertisementEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sourceUri: String,
    val mediaType: String,
    val pageIndex: Int,
    val durationSeconds: Int,
    val order: Int,
    val includeInRotation: Boolean = true
)

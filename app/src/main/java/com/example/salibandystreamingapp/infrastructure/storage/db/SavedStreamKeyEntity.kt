package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_stream_keys")
data class SavedStreamKeyEntity(
    @PrimaryKey val id: String,
    val name: String,
    val key: String
)

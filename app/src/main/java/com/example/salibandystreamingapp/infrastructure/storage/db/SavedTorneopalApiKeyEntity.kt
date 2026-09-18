package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Room row for [com.example.salibandystreamingapp.domain.model.SavedTorneopalApiKey]. */
@Entity(tableName = "saved_torneopal_api_keys")
data class SavedTorneopalApiKeyEntity(
    @PrimaryKey val id: String,
    val name: String,
    val apiKey: String
)

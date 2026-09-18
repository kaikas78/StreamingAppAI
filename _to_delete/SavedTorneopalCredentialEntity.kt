package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Room row for [com.example.salibandystreamingapp.domain.model.SavedTorneopalCredential]. */
@Entity(tableName = "saved_torneopal_credentials")
data class SavedTorneopalCredentialEntity(
    @PrimaryKey val id: String,
    val name: String,
    val apiKey: String,
    val teamId: String
)

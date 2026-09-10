package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_teams")
data class SavedTeamEntity(
    @PrimaryKey val id: String,
    val name: String,
    val shortName: String,
    val logoUri: String,
    val rosterCsv: String,
    val bgColorHex: String = ""
)

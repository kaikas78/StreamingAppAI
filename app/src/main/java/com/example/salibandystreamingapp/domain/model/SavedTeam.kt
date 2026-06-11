package com.example.salibandystreamingapp.domain.model

data class SavedTeam(
    val id: String,
    val name: String,
    val shortName: String,
    val logoUri: String,
    val rosterCsv: String
)

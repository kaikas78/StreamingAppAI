package com.example.salibandystreamingapp.domain.model

data class TeamId(val value: String)

data class Team(
    val id: TeamId,
    val name: String,
    val shortName: String,
    val logoUri: String?
)

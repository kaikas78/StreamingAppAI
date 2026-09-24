package com.example.salibandystreamingapp.domain.model

data class GameId(val value: String)

data class Game(
    val id: GameId,
    val homeTeam: Team,
    val awayTeam: Team,
    val scheduledStart: Long,
    val venue: String,
    val tournamentName: String
)

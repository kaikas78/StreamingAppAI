package com.example.salibandystreamingapp.infrastructure.torneopal.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TeamDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("short_name") val shortName: String? = null,
    @SerialName("logo_url") val logoUrl: String? = null
)

@Serializable
data class GameDto(
    @SerialName("id") val id: String,
    @SerialName("home_team") val homeTeam: TeamDto,
    @SerialName("away_team") val awayTeam: TeamDto,
    @SerialName("scheduled_start") val scheduledStart: Long,
    @SerialName("venue") val venue: String? = null,
    @SerialName("tournament_name") val tournamentName: String? = null,
    @SerialName("status") val status: String? = null
)

@Serializable
data class GamesResponse(
    @SerialName("games") val games: List<GameDto> = emptyList()
)

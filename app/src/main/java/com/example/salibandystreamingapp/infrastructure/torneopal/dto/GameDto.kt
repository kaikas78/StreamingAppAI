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

/**
 * Used only by `getGameDetail` currently. NOTE: this schema (flat fields,
 * `id`/`home_team`/`away_team`) was never verified against Torneopal's real
 * "Taso" API and is very likely wrong in the same way [MatchDto] used to be
 * for the game list (see that file) — `getGameDetail`/`getLiveScore`/
 * `getGoals` have not yet been tested against production and may need the
 * same kind of rewrite once someone hits a broken game-detail/score screen.
 */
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


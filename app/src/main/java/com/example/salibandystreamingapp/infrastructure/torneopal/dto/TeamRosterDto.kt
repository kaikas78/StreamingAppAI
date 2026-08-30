package com.example.salibandystreamingapp.infrastructure.torneopal.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A single player entry within a Torneopal team roster (`getTeam`) response.
 * Field names follow Torneopal's "taso/rest" API (shirt_number, first_name,
 * last_name); most fields are optional/defaulted so an unexpected or
 * partially-missing response fails soft rather than crashing deserialization.
 */
@Serializable
data class RosterPlayerDto(
    @SerialName("player_id") val playerId: String? = null,
    @SerialName("first_name") val firstName: String? = null,
    @SerialName("last_name") val lastName: String? = null,
    @SerialName("shirt_number") val shirtNumber: Int? = null,
    @SerialName("captain") val captain: Boolean? = null,
    @SerialName("position") val position: String? = null,
)

/**
 * Response of the Torneopal `getTeam` endpoint when called with
 * `team_id` + `roster` (e.g. `roster=current`) — contains the team's roster
 * as a `players` array.
 */
@Serializable
data class TeamRosterDto(
    @SerialName("id") val id: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("players") val players: List<RosterPlayerDto> = emptyList(),
)

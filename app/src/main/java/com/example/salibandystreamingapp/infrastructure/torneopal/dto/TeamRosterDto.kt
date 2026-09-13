package com.example.salibandystreamingapp.infrastructure.torneopal.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A single player entry within a Torneopal team roster (`getTeam`) response.
 * Field names follow Torneopal's real "taso/rest" API, confirmed by live
 * testing against `salibandy-api.torneopal.net` (September 2026): every
 * scalar field that could plausibly be typed comes back as a JSON *string*
 * even when it looks numeric or boolean (`"shirt_number":"4"`,
 * `"captain":""` for a non-captain rather than `false`) — the previous
 * `shirtNumber: Int?`/`captain: Boolean?` typing was never actually verified
 * and an empty-string `captain` value would throw on every player, which is
 * one of the real reasons roster fetching kept failing. Numeric fields are
 * modeled as [String] here and parsed with `toIntOrNull()` in
 * [TorneopalMapper], the same pattern already used for [MatchDto]'s score
 * fields.
 */
@Serializable
data class RosterPlayerDto(
    @SerialName("player_id") val playerId: String? = null,
    @SerialName("first_name") val firstName: String? = null,
    @SerialName("last_name") val lastName: String? = null,
    @SerialName("shirt_number") val shirtNumber: String? = null,
    @SerialName("captain") val captain: String? = null,
    @SerialName("position") val position: String? = null,
    /**
     * Date the player was removed from the team, "0000-00-00 00:00:00" (or
     * blank) while still on the roster. A real `getTeam` response includes
     * every player who was EVER on the team, past seasons included — this is
     * what actually distinguishes a current squad member from someone who
     * left, and [TorneopalMapper.mapRoster] filters on it.
     */
    @SerialName("removed") val removed: String? = null,
    /** "1" = inactive; also excluded from the current roster. */
    @SerialName("inactive") val inactive: String? = null,
)

/**
 * The `team` object inside a `getTeam` response — contains the team's full
 * player history (not just the current roster, see [RosterPlayerDto.removed])
 * as a `players` array.
 */
@Serializable
data class TeamRosterDto(
    @SerialName("team_id") val id: String? = null,
    @SerialName("team_name") val name: String? = null,
    @SerialName("players") val players: List<RosterPlayerDto> = emptyList(),
)

/**
 * Envelope for `getTeam`: `{"call": {...}, "team": {..., "players": [...]}}`.
 * The old code called `apiService.getTeam(...)` expecting a flat
 * `{"id":..., "name":..., "players": [...]}"` body with no envelope and no
 * "team" nesting — same class of bug as the old `GamesResponse` (see
 * `MatchDto.kt`), and likely the main reason automatic roster fetching kept
 * failing even after the method name below was fixed.
 */
@Serializable
data class TeamDetailResponse(
    @SerialName("call") val call: TorneopalCallInfo? = null,
    @SerialName("team") val team: TeamRosterDto? = null,
)

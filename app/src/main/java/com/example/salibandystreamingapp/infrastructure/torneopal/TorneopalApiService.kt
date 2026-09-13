package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.infrastructure.torneopal.dto.GameDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.GoalsResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchesResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.ScoreDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamDetailResponse
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Path
import retrofit2.http.Query

interface TorneopalApiService {
    /**
     * Returns matches for a single team, across all seasons — Torneopal's
     * real "Taso" API (`getMatches`) has no useful server-side date filter,
     * and this api_key is only authorized when `team_id` is the *sole*
     * filter parameter (adding `competition_id`/`category_id`/`club_id`
     * alongside it returns "Not authorized 2" — confirmed by live testing).
     * Callers filter the returned list down to a specific date themselves.
     */
    @GET("getMatches")
    suspend fun getMatches(@Query("team_id") teamId: String): MatchesResponse?

    @GET("games/{gameId}")
    suspend fun getGameDetail(@Path("gameId") gameId: String): GameDto?

    @GET("games/{gameId}/score")
    suspend fun getLiveScore(@Path("gameId") gameId: String): ScoreDto?

    /** Returns all goal events for a game in chronological order (latest last). */
    @GET("games/{gameId}/goals")
    suspend fun getGoals(@Path("gameId") gameId: String): GoalsResponse?

    /**
     * Returns a team's full player history (not just the current roster —
     * see [com.example.salibandystreamingapp.infrastructure.torneopal.dto.RosterPlayerDto.removed])
     * via Torneopal's real `getTeam` call. The method name was previously
     * guessed as bare "team" (giving "Unkown method", the same failure mode
     * `getMatches` had as "games") — confirmed by live testing that the
     * real path is "getTeam". [roster] is accepted by the real API without
     * error but doesn't appear to change what's returned; kept for now in
     * case that's wrong for some team/competition combination.
     */
    @GET("getTeam")
    suspend fun getTeam(
        @Query("team_id") teamId: String,
        @Query("roster") roster: String = "current",
    ): TeamDetailResponse?

    /**
     * Same call as [getTeam], but marked (via the `X-Torneopal-Skip-Api-Key`
     * header — stripped and acted on by [TorneopalAuthInterceptor], never
     * actually sent over the wire) to go out with NO api_key at all.
     *
     * Confirmed by live testing (September 2026, against a real match day):
     * this app's api_key is scoped to our own club (see [getTeam]'s KDoc) and
     * Torneopal rejects it outright for any other club's team_id — exactly
     * the case for an opponent's roster, which is why automatic opponent
     * roster fetching kept failing. Watching the public tulospalvelu.salibandy.fi
     * results site's own network traffic while it displayed an opposing
     * team's roster showed it calling this exact `getTeam` endpoint with no
     * api_key at all and getting back a normal HTTP 200 roster response —
     * for a team_id outside our club, which our own keyed call cannot read.
     * [TorneopalApiAdapter.getTeamRoster] tries the keyed [getTeam] call
     * first (verified to work for our own teams) and falls back to this
     * key-less call so opponent rosters can be fetched too, the same way the
     * public results site itself does it.
     */
    @Headers("X-Torneopal-Skip-Api-Key: 1")
    @GET("getTeam")
    suspend fun getTeamNoAuth(
        @Query("team_id") teamId: String,
        @Query("roster") roster: String = "current",
    ): TeamDetailResponse?
}

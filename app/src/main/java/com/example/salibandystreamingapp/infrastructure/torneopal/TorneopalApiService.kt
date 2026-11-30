package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.infrastructure.torneopal.dto.GameDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.LiveScoreResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchDetailResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchesResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.ScoreDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamDetailResponse
import retrofit2.http.GET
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

    /**
     * Returns full match detail — including the complete event log under
     * `match.events` (goals, assists, substitutions, etc.) — via the real
     * Torneopal `getMatch` call. Replaces a guessed `games/{gameId}/goals`
     * REST endpoint that doesn't exist on the real API (confirmed by live
     * testing, same failure mode "team"/"games" had before those were
     * fixed): calling it returned `{"call":{"status":"error","error":"Unkown
     * method"}}`, which is why the goal-scorer banner never actually showed
     * a name. See [com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchEventDto]
     * for how a goal (and its assist, if any) are found within `events`.
     */
    @GET("getMatch")
    suspend fun getMatch(@Query("match_id") matchId: String): MatchDetailResponse?

    /**
     * Live score + official game clock for one match. Documented as never
     * cached and pollable up to once per second — unlike [getMatches], which
     * Torneopal caches for up to a minute (the cause of the scoreboard clock
     * drifting between goals). See [LiveScoreResponse].
     */
    @GET("getScore")
    suspend fun getScore(@Query("match_id") matchId: String): LiveScoreResponse?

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
}

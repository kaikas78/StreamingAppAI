package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.infrastructure.torneopal.dto.GameDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.GamesResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.GoalsResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.ScoreDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamRosterDto
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface TorneopalApiService {
    @GET("games")
    suspend fun getGames(@Query("date") date: String): GamesResponse?

    @GET("games/{gameId}")
    suspend fun getGameDetail(@Path("gameId") gameId: String): GameDto?

    @GET("games/{gameId}/score")
    suspend fun getLiveScore(@Path("gameId") gameId: String): ScoreDto?

    /** Returns all goal events for a game in chronological order (latest last). */
    @GET("games/{gameId}/goals")
    suspend fun getGoals(@Path("gameId") gameId: String): GoalsResponse?

    /**
     * Returns a team's roster (squad), per Torneopal's `getTeam` call.
     * [roster] defaults to `"current"` — the team's current-season roster.
     */
    @GET("team")
    suspend fun getTeam(
        @Query("team_id") teamId: String,
        @Query("roster") roster: String = "current",
    ): TeamRosterDto?
}

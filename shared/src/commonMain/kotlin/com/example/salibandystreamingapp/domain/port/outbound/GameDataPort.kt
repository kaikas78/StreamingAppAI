package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.TeamId
import java.time.LocalDate

interface GameDataPort {
    suspend fun getUpcomingGames(): Result<List<Game>>
    /**
     * Same as [getUpcomingGames] but for an arbitrary [date] instead of
     * always "today" — lets the operator browse a future day's schedule
     * (e.g. tomorrow's games) to set up teams/rosters ahead of time, when
     * nothing is scheduled today.
     */
    suspend fun getGamesForDate(date: LocalDate): Result<List<Game>>
    suspend fun getLiveScore(gameId: GameId): Result<Score>
    suspend fun getGameDetail(gameId: GameId): Result<Game>
    /**
     * Returns the most recent [GoalEvent] for [gameId], or `null` when no
     * goals have been scored yet or the integration is disabled.
     */
    suspend fun getLastGoal(gameId: GameId): Result<GoalEvent?>
    /**
     * Returns the most recent [PenaltyEvent] for [gameId], or `null` when no
     * penalties have occurred yet or the integration is disabled. Unlike
     * [getLastGoal] this has no score-change signal to trigger on, so it's
     * meant to be called on-demand (operator presses a button after seeing
     * a penalty on the ice), not polled.
     */
    suspend fun getLastPenalty(gameId: GameId): Result<PenaltyEvent?>
    /**
     * Returns the current roster (squad) for [teamId] — an optional
     * alternative to manually typing the "number,name" CSV roster.
     */
    suspend fun getTeamRoster(teamId: TeamId): Result<List<Player>>
    /**
     * Returns the real period length (seconds) for [gameId] straight from
     * Torneopal's own match data (`period_lengths_sec`), or `null` when
     * Torneopal is disabled or the match doesn't report one. Lets the app's
     * configured max-round-time follow the actual competition's period
     * length (e.g. 15 minutes for some youth age groups vs. this app's
     * 20-minute default) instead of relying on the operator to know and
     * type it in manually.
     */
    suspend fun getPeriodLengthSeconds(gameId: GameId): Result<Int?>
}

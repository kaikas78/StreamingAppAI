package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.Score

interface GameDataPort {
    suspend fun getUpcomingGames(): Result<List<Game>>
    suspend fun getLiveScore(gameId: GameId): Result<Score>
    suspend fun getGameDetail(gameId: GameId): Result<Game>
    /**
     * Returns the most recent [GoalEvent] for [gameId], or `null` when no
     * goals have been scored yet or the integration is disabled.
     */
    suspend fun getLastGoal(gameId: GameId): Result<GoalEvent?>
}

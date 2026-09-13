package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.Score
import kotlinx.coroutines.flow.Flow

interface SyncScoreUseCase {
    fun execute(gameId: GameId, intervalSeconds: Int = 30): Flow<Score>

    /**
     * Fetches the score/clock once, immediately, outside the recurring
     * [execute] poll loop. Used to correct the game clock right at the
     * moment it stops (period end, operator pause) instead of waiting for
     * the next scheduled poll tick.
     */
    suspend fun fetchOnce(gameId: GameId): Result<Score>
}

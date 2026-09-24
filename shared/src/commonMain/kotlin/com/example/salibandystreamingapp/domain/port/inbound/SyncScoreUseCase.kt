package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.Score
import kotlinx.coroutines.flow.Flow

interface SyncScoreUseCase {
    fun execute(gameId: GameId, intervalSeconds: Int = 30): Flow<Score>

    /**
     * Same poll loop as [execute], but re-reads the interval from
     * [intervalSecondsProvider] before every `delay` instead of fixing it
     * once when the Flow is created — lets the caller change the polling
     * interval (e.g. a persisted setting) while the Flow keeps running,
     * without having to cancel and recreate it.
     *
     * Used by [com.example.salibandystreamingapp.presentation.streaming.StreamingViewModel.startScoreSync]
     * so a poll-interval change made in Overlay Settings mid-stream takes
     * effect on the next tick — see
     * [com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort.getEventPollIntervalSeconds].
     */
    fun executeWithDynamicInterval(gameId: GameId, intervalSecondsProvider: suspend () -> Int): Flow<Score>

    /**
     * Fetches the score/clock once, immediately, outside the recurring
     * [execute] poll loop. Used to correct the game clock right at the
     * moment it stops (period end, operator pause) instead of waiting for
     * the next scheduled poll tick.
     */
    suspend fun fetchOnce(gameId: GameId): Result<Score>
}

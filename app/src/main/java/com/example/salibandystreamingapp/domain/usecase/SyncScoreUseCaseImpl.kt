package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.port.inbound.SyncScoreUseCase
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import javax.inject.Inject

class SyncScoreUseCaseImpl @Inject constructor(
    private val gameDataPort: GameDataPort
) : SyncScoreUseCase {
    override fun execute(gameId: GameId, intervalSeconds: Int): Flow<Score> = flow {
        while (currentCoroutineContext().isActive) {
            gameDataPort.getLiveScore(gameId)
                .onSuccess { emit(it) }
                .onFailure { /* log, do not crash — game may be in intermission */ }
            delay(intervalSeconds * 1000L)
        }
    }

    override suspend fun fetchOnce(gameId: GameId): Result<Score> =
        gameDataPort.getLiveScore(gameId)
}

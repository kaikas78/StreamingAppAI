package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.platform.logWarning
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.port.inbound.SyncScoreUseCase
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive

class SyncScoreUseCaseImpl constructor(
    private val gameDataPort: GameDataPort
) : SyncScoreUseCase {
    override fun execute(gameId: GameId, intervalSeconds: Int): Flow<Score> = flow {
        while (currentCoroutineContext().isActive) {
            gameDataPort.getLiveScore(gameId)
                .onSuccess { emit(it) }
                // TEMP diagnostic — filter Logcat on tag "ClockSync" (see
                // also StreamingViewModel.maybeApplyClockCorrection) to
                // confirm whether getLiveScore is even succeeding at all.
                // Remove once the "clock never updates from Torneopal"
                // report is root-caused.
                .onFailure { e -> logWarning("ClockSync", "getLiveScore failed: ${e.message}", e) }
            delay(intervalSeconds * 1000L)
        }
    }

    override fun executeWithDynamicInterval(
        gameId: GameId,
        intervalSecondsProvider: suspend () -> Int
    ): Flow<Score> = flow {
        while (currentCoroutineContext().isActive) {
            gameDataPort.getLiveScore(gameId)
                .onSuccess { emit(it) }
                .onFailure { e -> logWarning("ClockSync", "getLiveScore failed: ${e.message}", e) }
            delay(intervalSecondsProvider() * 1000L)
        }
    }

    override suspend fun fetchOnce(gameId: GameId): Result<Score> =
        gameDataPort.getLiveScore(gameId)
}

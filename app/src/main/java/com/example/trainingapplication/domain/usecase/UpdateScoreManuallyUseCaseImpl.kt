package com.example.trainingapplication.domain.usecase

import com.example.trainingapplication.domain.model.ScoreboardState
import com.example.trainingapplication.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.trainingapplication.domain.port.outbound.OverlayRendererPort
import javax.inject.Inject

class UpdateScoreManuallyUseCaseImpl @Inject constructor(
    private val overlayRendererPort: OverlayRendererPort
) : UpdateScoreManuallyUseCase {

    private var currentState: ScoreboardState? = null

    override suspend fun execute(
        sessionId: String,
        homeGoals: Int,
        awayGoals: Int
    ): Result<Unit> {
        return try {
            val state = currentState ?: return Result.failure(
                IllegalStateException("No active scoreboard state for session $sessionId")
            )
            val updatedState = state.copy(
                score = state.score.copy(
                    homeGoals = homeGoals,
                    awayGoals = awayGoals,
                    fetchedAt = System.currentTimeMillis()
                )
            )
            currentState = updatedState
            overlayRendererPort.updateScoreboard(updatedState)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun setCurrentState(state: ScoreboardState) {
        currentState = state
    }
}

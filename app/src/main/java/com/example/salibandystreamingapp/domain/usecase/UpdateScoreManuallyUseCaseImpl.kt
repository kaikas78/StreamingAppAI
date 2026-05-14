package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.ScoreboardState
import com.example.salibandystreamingapp.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.salibandystreamingapp.domain.port.outbound.OverlayRendererPort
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

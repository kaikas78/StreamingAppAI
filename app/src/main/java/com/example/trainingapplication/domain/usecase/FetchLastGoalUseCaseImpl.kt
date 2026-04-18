package com.example.trainingapplication.domain.usecase

import com.example.trainingapplication.domain.model.GameId
import com.example.trainingapplication.domain.model.GoalEvent
import com.example.trainingapplication.domain.port.inbound.FetchLastGoalUseCase
import com.example.trainingapplication.domain.port.outbound.GameDataPort
import javax.inject.Inject

class FetchLastGoalUseCaseImpl @Inject constructor(
    private val gameDataPort: GameDataPort
) : FetchLastGoalUseCase {
    override suspend fun execute(gameId: GameId): Result<GoalEvent?> =
        gameDataPort.getLastGoal(gameId)
}

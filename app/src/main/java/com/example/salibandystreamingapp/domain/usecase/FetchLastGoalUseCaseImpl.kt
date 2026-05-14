package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastGoalUseCase
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import javax.inject.Inject

class FetchLastGoalUseCaseImpl @Inject constructor(
    private val gameDataPort: GameDataPort
) : FetchLastGoalUseCase {
    override suspend fun execute(gameId: GameId): Result<GoalEvent?> =
        gameDataPort.getLastGoal(gameId)
}

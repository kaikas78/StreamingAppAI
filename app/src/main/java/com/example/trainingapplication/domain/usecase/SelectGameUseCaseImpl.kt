package com.example.trainingapplication.domain.usecase

import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.port.inbound.SelectGameUseCase
import com.example.trainingapplication.domain.port.outbound.GameDataPort
import javax.inject.Inject

class SelectGameUseCaseImpl @Inject constructor(
    private val gameDataPort: GameDataPort
) : SelectGameUseCase {
    override suspend fun execute(): Result<List<Game>> =
        gameDataPort.getUpcomingGames()
}

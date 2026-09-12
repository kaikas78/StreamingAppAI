package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.port.inbound.SelectGameUseCase
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import java.time.LocalDate
import javax.inject.Inject

class SelectGameUseCaseImpl @Inject constructor(
    private val gameDataPort: GameDataPort
) : SelectGameUseCase {
    override suspend fun execute(): Result<List<Game>> =
        gameDataPort.getUpcomingGames()

    override suspend fun executeForDate(date: LocalDate): Result<List<Game>> =
        gameDataPort.getGamesForDate(date)
}

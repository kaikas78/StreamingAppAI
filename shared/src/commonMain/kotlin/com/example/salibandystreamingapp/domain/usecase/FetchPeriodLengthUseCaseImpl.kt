package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.port.inbound.FetchPeriodLengthUseCase
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort

class FetchPeriodLengthUseCaseImpl constructor(
    private val gameDataPort: GameDataPort
) : FetchPeriodLengthUseCase {
    override suspend fun execute(gameId: GameId): Result<Int?> =
        gameDataPort.getPeriodLengthSeconds(gameId)
}

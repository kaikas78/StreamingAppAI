package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastPenaltyUseCase
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import javax.inject.Inject

class FetchLastPenaltyUseCaseImpl @Inject constructor(
    private val gameDataPort: GameDataPort
) : FetchLastPenaltyUseCase {
    override suspend fun execute(gameId: GameId): Result<PenaltyEvent?> =
        gameDataPort.getLastPenalty(gameId)
}

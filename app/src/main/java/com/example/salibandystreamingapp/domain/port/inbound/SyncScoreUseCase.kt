package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.Score
import kotlinx.coroutines.flow.Flow

interface SyncScoreUseCase {
    fun execute(gameId: GameId, intervalSeconds: Int = 30): Flow<Score>
}

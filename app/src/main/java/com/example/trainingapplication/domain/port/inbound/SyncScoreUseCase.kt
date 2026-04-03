package com.example.trainingapplication.domain.port.inbound

import com.example.trainingapplication.domain.model.GameId
import com.example.trainingapplication.domain.model.Score
import kotlinx.coroutines.flow.Flow

interface SyncScoreUseCase {
    fun execute(gameId: GameId, intervalSeconds: Int = 30): Flow<Score>
}

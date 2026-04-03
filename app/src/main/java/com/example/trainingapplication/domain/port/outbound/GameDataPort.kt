package com.example.trainingapplication.domain.port.outbound

import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.GameId
import com.example.trainingapplication.domain.model.Score

interface GameDataPort {
    suspend fun getUpcomingGames(): Result<List<Game>>
    suspend fun getLiveScore(gameId: GameId): Result<Score>
    suspend fun getGameDetail(gameId: GameId): Result<Game>
}

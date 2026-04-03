package com.example.trainingapplication.infrastructure.torneopal

import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.GameId
import com.example.trainingapplication.domain.model.Score
import com.example.trainingapplication.domain.port.outbound.GameDataPort
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

class TorneopalApiAdapter @Inject constructor(
    private val apiService: TorneopalApiService
) : GameDataPort {

    override suspend fun getUpcomingGames(): Result<List<Game>> = runCatching {
        val today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        apiService.getGames(today).games.map { TorneopalMapper.mapGame(it) }
    }

    override suspend fun getLiveScore(gameId: GameId): Result<Score> = runCatching {
        TorneopalMapper.mapScore(apiService.getLiveScore(gameId.value))
    }

    override suspend fun getGameDetail(gameId: GameId): Result<Game> = runCatching {
        TorneopalMapper.mapGame(apiService.getGameDetail(gameId.value))
    }
}

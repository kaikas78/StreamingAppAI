package com.example.trainingapplication.infrastructure.torneopal

import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.GameId
import com.example.trainingapplication.domain.model.GoalEvent
import com.example.trainingapplication.domain.model.Period
import com.example.trainingapplication.domain.model.Score
import com.example.trainingapplication.domain.model.Team
import com.example.trainingapplication.domain.model.TeamId
import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import com.example.trainingapplication.domain.port.outbound.GameDataPort
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

class TorneopalApiAdapter @Inject constructor(
    private val apiService: TorneopalApiService,
    private val configurationPort: ConfigurationPort
) : GameDataPort {

    override suspend fun getUpcomingGames(): Result<List<Game>> {
        if (!configurationPort.isTorneopalEnabled()) return Result.success(MockData.games)
        return runCatching {
            val today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
            apiService.getGames(today).games.map { TorneopalMapper.mapGame(it) }
        }
    }

    override suspend fun getLiveScore(gameId: GameId): Result<Score> {
        if (!configurationPort.isTorneopalEnabled()) {
            return Result.success(MockData.score(gameId))
        }
        return runCatching {
            TorneopalMapper.mapScore(apiService.getLiveScore(gameId.value))
        }
    }

    override suspend fun getGameDetail(gameId: GameId): Result<Game> {
        if (!configurationPort.isTorneopalEnabled()) {
            return Result.success(MockData.games.first { it.id == gameId })
        }
        return runCatching {
            TorneopalMapper.mapGame(apiService.getGameDetail(gameId.value))
        }
    }

    override suspend fun getLastGoal(gameId: GameId): Result<GoalEvent?> {
        // When Torneopal is disabled there is no API to query — return null (no player info).
        if (!configurationPort.isTorneopalEnabled()) return Result.success(null)
        return runCatching {
            apiService.getGoals(gameId.value).goals
                .lastOrNull()
                ?.let { TorneopalMapper.mapGoalEvent(it) }
        }
    }

    // ── Mock data used when Torneopal is disabled ──────────────────────────
    private object MockData {
        private fun team(id: String, name: String, short: String) =
            Team(TeamId(id), name, short, logoUri = null)

        val games: List<Game> = listOf(
            Game(
                id = GameId("mock-1"),
                homeTeam = team("t1", "Classic Helsinki", "CLA"),
                awayTeam = team("t2", "SB-Pro Tampere", "SBP"),
                scheduledStart = System.currentTimeMillis(),
                venue = "Helsinki Ice Hall",
                tournamentName = "Salibandyliiga [MOCK]"
            ),
            Game(
                id = GameId("mock-2"),
                homeTeam = team("t3", "EräViikingit", "EV"),
                awayTeam = team("t4", "Westend Indians", "WIN"),
                scheduledStart = System.currentTimeMillis() + 3_600_000L,
                venue = "Espoo Sportspark",
                tournamentName = "Salibandyliiga [MOCK]"
            ),
            Game(
                id = GameId("mock-3"),
                homeTeam = team("t5", "Happee Jyväskylä", "HAP"),
                awayTeam = team("t6", "FBC Turku", "FBC"),
                scheduledStart = System.currentTimeMillis() + 7_200_000L,
                venue = "Jyväskylä Arena",
                tournamentName = "Salibandyliiga [MOCK]"
            )
        )

        fun score(gameId: GameId): Score = Score(
            homeGoals = 0,
            awayGoals = 0,
            period = Period.NotStarted,
            gameTimeSeconds = 0,
            fetchedAt = System.currentTimeMillis()
        )
    }
}

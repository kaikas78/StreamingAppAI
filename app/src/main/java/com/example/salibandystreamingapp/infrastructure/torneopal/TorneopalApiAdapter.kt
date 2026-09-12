package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

class TorneopalApiAdapter @Inject constructor(
    private val apiService: TorneopalApiService,
    private val configurationPort: ConfigurationPort
) : GameDataPort {

    override suspend fun getUpcomingGames(): Result<List<Game>> =
        getGamesForDate(LocalDate.now())

    override suspend fun getGamesForDate(date: LocalDate): Result<List<Game>> {
        if (!configurationPort.isTorneopalEnabled()) return Result.success(MockData.games)
        return runCatching {
            val dateStr = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
            apiService.getGames(dateStr)?.games.orEmpty().map { TorneopalMapper.mapGame(it) }
        }
    }

    override suspend fun getLiveScore(gameId: GameId): Result<Score> {
        if (!configurationPort.isTorneopalEnabled()) {
            return Result.success(MockData.score(gameId))
        }
        return runCatching {
            val dto = apiService.getLiveScore(gameId.value)
                ?: return Result.failure(IllegalStateException("No score data for game ${gameId.value}"))
            TorneopalMapper.mapScore(dto)
        }
    }

    override suspend fun getGameDetail(gameId: GameId): Result<Game> {
        if (!configurationPort.isTorneopalEnabled()) {
            return Result.success(MockData.games.first { it.id == gameId })
        }
        return runCatching {
            val dto = apiService.getGameDetail(gameId.value)
                ?: return Result.failure(IllegalStateException("No game data for game ${gameId.value}"))
            TorneopalMapper.mapGame(dto)
        }
    }

    override suspend fun getLastGoal(gameId: GameId): Result<GoalEvent?> {
        // When Torneopal is disabled there is no API to query — return null (no player info).
        if (!configurationPort.isTorneopalEnabled()) return Result.success(null)
        return runCatching {
            apiService.getGoals(gameId.value)?.goals.orEmpty()
                .lastOrNull()
                ?.let { TorneopalMapper.mapGoalEvent(it) }
        }
    }

    override suspend fun getTeamRoster(teamId: TeamId): Result<List<Player>> {
        if (!configurationPort.isTorneopalEnabled()) {
            return Result.success(MockData.roster(teamId))
        }
        return runCatching {
            val dto = apiService.getTeam(teamId.value)
                ?: return Result.failure(IllegalStateException("No roster data for team ${teamId.value}"))
            TorneopalMapper.mapRoster(dto)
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

        fun roster(teamId: TeamId): List<Player> = listOf(
            Player(1, "Maalivahti [MOCK]"),
            Player(7, "Mäkinen [MOCK]"),
            Player(15, "Virtanen [MOCK]"),
        )
    }
}

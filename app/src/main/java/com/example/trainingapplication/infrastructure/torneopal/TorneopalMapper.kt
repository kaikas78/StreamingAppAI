package com.example.trainingapplication.infrastructure.torneopal

import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.GameId
import com.example.trainingapplication.domain.model.Period
import com.example.trainingapplication.domain.model.Score
import com.example.trainingapplication.domain.model.Team
import com.example.trainingapplication.domain.model.TeamId
import com.example.trainingapplication.infrastructure.torneopal.dto.GameDto
import com.example.trainingapplication.infrastructure.torneopal.dto.ScoreDto
import com.example.trainingapplication.infrastructure.torneopal.dto.TeamDto

object TorneopalMapper {

    fun mapTeam(dto: TeamDto): Team = Team(
        id = TeamId(dto.id),
        name = dto.name,
        shortName = dto.shortName ?: dto.name.take(3).uppercase(),
        logoUri = dto.logoUrl
    )

    fun mapGame(dto: GameDto): Game = Game(
        id = GameId(dto.id),
        homeTeam = mapTeam(dto.homeTeam),
        awayTeam = mapTeam(dto.awayTeam),
        scheduledStart = dto.scheduledStart,
        venue = dto.venue ?: "",
        tournamentName = dto.tournamentName ?: ""
    )

    fun mapScore(dto: ScoreDto): Score = Score(
        homeGoals = dto.homeGoals,
        awayGoals = dto.awayGoals,
        period = mapPeriod(dto.period, dto.periodStatus),
        gameTimeSeconds = dto.gameTimeSeconds,
        fetchedAt = dto.fetchedAt
    )

    private fun mapPeriod(periodNumber: Int, status: String?): Period = when {
        status == "finished" -> Period.Finished
        status == "intermission" -> Period.Intermission
        status == "not_started" || periodNumber == 0 -> Period.NotStarted
        else -> Period.InProgress(periodNumber)
    }
}

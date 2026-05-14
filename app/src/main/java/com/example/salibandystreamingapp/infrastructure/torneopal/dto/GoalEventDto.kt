package com.example.salibandystreamingapp.infrastructure.torneopal.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PlayerDto(
    @SerialName("number") val number: Int,
    @SerialName("name")   val name: String,
)

@Serializable
data class GoalEventDto(
    @SerialName("scorer")            val scorer: PlayerDto,
    @SerialName("assist")            val assist: PlayerDto? = null,
    @SerialName("home_goals")        val homeGoals: Int,
    @SerialName("away_goals")        val awayGoals: Int,
    @SerialName("period")            val period: Int,
    @SerialName("game_time_seconds") val gameTimeSeconds: Int = 0,
)

@Serializable
data class GoalsResponse(
    @SerialName("goals") val goals: List<GoalEventDto> = emptyList(),
)

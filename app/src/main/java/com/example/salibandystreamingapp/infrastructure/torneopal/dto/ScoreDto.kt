package com.example.salibandystreamingapp.infrastructure.torneopal.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ScoreDto(
    @SerialName("home_goals") val homeGoals: Int,
    @SerialName("away_goals") val awayGoals: Int,
    @SerialName("period") val period: Int,
    @SerialName("period_status") val periodStatus: String? = null,
    @SerialName("game_time_seconds") val gameTimeSeconds: Int = 0,
    @SerialName("fetched_at") val fetchedAt: Long = System.currentTimeMillis()
)

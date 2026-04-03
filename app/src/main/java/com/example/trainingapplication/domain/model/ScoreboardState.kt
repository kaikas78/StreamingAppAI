package com.example.trainingapplication.domain.model

data class ScoreboardState(
    val homeTeam: Team,
    val awayTeam: Team,
    val score: Score,
    val currentAdIndex: Int,
    val ads: List<Advertisement>
)

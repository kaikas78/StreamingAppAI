package com.example.salibandystreamingapp.domain.model

data class Score(
    val homeGoals: Int,
    val awayGoals: Int,
    val period: Period,
    val gameTimeSeconds: Int,
    val fetchedAt: Long
)

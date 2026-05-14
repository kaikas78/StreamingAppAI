package com.example.salibandystreamingapp.domain.model

data class ScoreboardState(
    val homeTeam: Team,
    val awayTeam: Team,
    val score: Score,
    val currentAdIndex: Int,
    val ads: List<Advertisement>,
    /** Whether the period/round label ("Erä N") is shown in the stream overlay. */
    val roundDisplayVisible: Boolean = true,
    /** Whether the game clock ("MM:SS") is shown in the stream overlay. */
    val clockVisible: Boolean = true,
)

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
    /**
     * ARGB hex color for the scoreboard background, e.g. "#CC000000". Also
     * the fallback used for any zone (home, away, score/clock) that has no
     * color of its own set.
     */
    val bgColorHex: String = "#CC000000",
    /** ARGB hex color for all scoreboard text, e.g. "#FFFFFFFF". */
    val textColorHex: String = "#FFFFFFFF",
    /**
     * ARGB hex color for the background behind the score number and the
     * period/clock section. Null/blank falls back to [bgColorHex]. Per-team
     * colors live on [homeTeam]/[awayTeam] instead (Team.bgColorHex), since
     * they travel with the team, not the scoreboard as a whole.
     */
    val scoreClockBgColorHex: String? = null,
)

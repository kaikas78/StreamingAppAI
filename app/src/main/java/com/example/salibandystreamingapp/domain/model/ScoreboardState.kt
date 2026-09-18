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
     * When true, the rendered clock text shows TOTAL elapsed time since
     * kickoff instead of resetting to 0:00 at the start of each erä —
     * [score]'s own gameTimeSeconds stays per-erä regardless; this only
     * affects what [com.example.salibandystreamingapp.infrastructure.overlay.ScoreboardRenderer]
     * draws. See [maxRoundTimeSeconds] for the value it adds back per
     * completed prior erä.
     */
    val showTotalGameClock: Boolean = false,
    /** Configured max erä length, used to convert per-erä time into total time when [showTotalGameClock] is true. */
    val maxRoundTimeSeconds: Int = 1200,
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

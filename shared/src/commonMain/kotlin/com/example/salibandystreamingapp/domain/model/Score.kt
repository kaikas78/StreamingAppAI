package com.example.salibandystreamingapp.domain.model

data class Score(
    val homeGoals: Int,
    val awayGoals: Int,
    val period: Period,
    val gameTimeSeconds: Int,
    val fetchedAt: Long,
    /**
     * Whether the OFFICIAL game clock (the scorekeeper's timer in Torneopal)
     * was running at [fetchedAt]: true/false when the source reports it
     * (Torneopal `getScore`'s `live_timer_on`), null when it doesn't (the
     * `getMatches` fallback, mock data, manual scores). A non-null value also
     * marks [gameTimeSeconds] as fresh, uncached official time.
     */
    val clockRunning: Boolean? = null,
)

package com.example.salibandystreamingapp.domain.model

data class TeamId(val value: String)

data class Team(
    val id: TeamId,
    val name: String,
    val shortName: String,
    val logoUri: String?,
    /**
     * ARGB hex color (e.g. "#CC1976D2") for the background behind this team's
     * logo/name on the scoreboard. Null/blank means "use the default
     * scoreboard background color" (ScoreboardState.bgColorHex).
     */
    val bgColorHex: String? = null
)

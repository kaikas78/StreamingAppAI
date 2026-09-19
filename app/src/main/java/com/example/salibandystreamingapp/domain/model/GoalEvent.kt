package com.example.salibandystreamingapp.domain.model

/**
 * A player identified by shirt number and full name.
 * Used in goal/assist reporting.
 */
data class Player(
    val number: Int,
    val name: String,
)

/**
 * Which side an event belongs to — matches Torneopal's own "A" (home) /
 * "B" (away) event field. Shared by [GoalEvent] and
 * [com.example.salibandystreamingapp.domain.model.PenaltyEvent]; not
 * goal-specific despite [GoalEvent] being the first place it was needed.
 */
enum class MatchTeamSide { HOME, AWAY }

/**
 * A single goal event returned by the Torneopal goals endpoint.
 *
 * @param scorer   Player who scored the goal.
 * @param assist   Player who made the assisting pass, if any.
 * @param homeGoals Cumulative home score after this goal.
 * @param awayGoals Cumulative away score after this goal.
 * @param period   Period in which the goal was scored.
 * @param gameTimeSeconds  Time within the period at which the goal was scored.
 * @param scoringTeam  Which side scored, if Torneopal reported it. Null when
 *   the source event didn't include a recognizable team side (e.g. manual
 *   score mode, or an unexpected API value) — the goal banner just omits
 *   the team name in that case rather than guessing.
 */
data class GoalEvent(
    val scorer: Player,
    val assist: Player?,
    val homeGoals: Int,
    val awayGoals: Int,
    val period: Period,
    val gameTimeSeconds: Int,
    val scoringTeam: MatchTeamSide? = null,
)

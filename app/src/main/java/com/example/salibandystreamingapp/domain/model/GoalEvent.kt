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
 * A single goal event returned by the Torneopal goals endpoint.
 *
 * @param scorer   Player who scored the goal.
 * @param assist   Player who made the assisting pass, if any.
 * @param homeGoals Cumulative home score after this goal.
 * @param awayGoals Cumulative away score after this goal.
 * @param period   Period in which the goal was scored.
 * @param gameTimeSeconds  Time within the period at which the goal was scored.
 */
data class GoalEvent(
    val scorer: Player,
    val assist: Player?,
    val homeGoals: Int,
    val awayGoals: Int,
    val period: Period,
    val gameTimeSeconds: Int,
)

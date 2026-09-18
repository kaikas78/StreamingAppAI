package com.example.salibandystreamingapp.domain.model

/**
 * A named Torneopal API key the operator has saved for quick reuse — e.g.
 * one per club whose games this app streams. A single key can have several
 * [SavedTorneopalTeamId] entries related to it (a club/tournament host can
 * run multiple teams under one key), so team_ids are stored separately and
 * reference this entry's [id]. Mirrors [SavedStreamKey]'s role for YouTube
 * stream keys.
 */
data class SavedTorneopalApiKey(
    val id: String,
    val name: String,
    val apiKey: String
)

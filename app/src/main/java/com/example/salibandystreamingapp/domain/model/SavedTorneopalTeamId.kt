package com.example.salibandystreamingapp.domain.model

/**
 * A named Torneopal team_id the operator has saved for quick reuse, related
 * to the [SavedTorneopalApiKey] (by [apiKeyId]) it belongs to — a team_id is
 * only meaningful in the context of the club/key that issued it, and one key
 * may have several teams saved under it.
 */
data class SavedTorneopalTeamId(
    val id: String,
    val apiKeyId: String,
    val name: String,
    val teamId: String
)

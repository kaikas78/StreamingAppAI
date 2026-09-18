package com.example.salibandystreamingapp.domain.model

/**
 * A named Torneopal API key + team_id pair the operator has saved for quick
 * reuse. The two are stored together — not as separate saved lists — because
 * a team_id is only meaningful in the context of the club/key it belongs to
 * (e.g. one club's key + team_id for the home club, another pair for a
 * tournament host club). Mirrors [SavedStreamKey]'s role for YouTube stream
 * keys.
 */
data class SavedTorneopalCredential(
    val id: String,
    val name: String,
    val apiKey: String,
    val teamId: String
)

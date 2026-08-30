package com.example.salibandystreamingapp.domain.model

/**
 * Metadata for an instant-replay clip that was also muxed into its own local
 * MP4 file (video-only — same as a live replay, no audio track) so it can be
 * played back into the live stream again later, e.g. to fill an intermission
 * with a reel of the game's replays instead of only the last one captured.
 */
data class SavedReplay(
    val id: String,
    val filePath: String,
    val createdAtMs: Long,
    val durationMs: Long,
    /** Shown in the Saved Replays list, e.g. "Replay 3". */
    val label: String,
)

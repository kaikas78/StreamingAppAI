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
    /**
     * Which game period (era) this clip was captured during, e.g. 1, 2, 3 —
     * null when that wasn't known at capture time (game clock not in a
     * numbered period), or when the entry was rebuilt from a leftover file
     * on disk after a process restart (see
     * MediaMuxerReplayStorage.ensureIndexLoaded(), which only has the file
     * itself to go on). Used to group the Saved Replays list by period and
     * to offer "play all from this period".
     */
    val periodNumber: Int? = null,
)

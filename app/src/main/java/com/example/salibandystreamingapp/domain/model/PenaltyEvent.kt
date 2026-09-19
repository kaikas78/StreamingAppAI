package com.example.salibandystreamingapp.domain.model

/**
 * A single penalty ("jäähy") event returned by the Torneopal match events
 * endpoint.
 *
 * There is no dedicated penalties endpoint — this is built from the same
 * `getMatch` event log used to look up the last goal's assist, filtered to
 * penalty-coded entries (see `TorneopalMapper.mapPenaltyEvent`).
 *
 * @param player          Penalized player (shirt number + name).
 * @param reasonCode      Torneopal's short code for the penalty, e.g.
 *   "2min (MRK)" (`code_fi`). Shown alongside [reasonText] in the banner
 *   header, verbatim as Torneopal reports it — not translated or reworded.
 * @param reasonText      Torneopal's human-readable reason, e.g. "Mailarike"
 *   (`description_text`).
 * @param penalizedTeam   Which side was penalized, if Torneopal reported it.
 *   Null when the source event didn't include a recognizable team side —
 *   the banner just omits the team name in that case rather than guessing.
 * @param period          Period in which the penalty occurred.
 * @param gameTimeSeconds Time within the period at which the penalty occurred.
 */
data class PenaltyEvent(
    val player: Player,
    val reasonCode: String,
    val reasonText: String,
    val penalizedTeam: MatchTeamSide? = null,
    val period: Period,
    val gameTimeSeconds: Int,
    /**
     * Torneopal's own event_id for this penalty, used only to tell one
     * penalty apart from the next when auto-detecting a new one on every
     * score-sync poll tick (see StreamingViewModel.checkForNewPenalty) —
     * there's no score-delta equivalent for penalties the way there is for
     * goals. Empty for a manually-entered penalty (Torneopal disabled),
     * which has no Torneopal event behind it at all.
     */
    val eventId: String = "",
)

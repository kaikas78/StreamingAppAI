package com.example.salibandystreamingapp.infrastructure.torneopal.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A single entry in a match's full event log, as returned by the real
 * `getMatch` call (confirmed by live testing against
 * `salibandy-api.torneopal.net`, September 2026, against an actual finished
 * match with 15 real goals). This replaces an entirely speculative, never-
 * actually-reachable `games/{gameId}/goals` REST endpoint and a made-up flat
 * `{scorer, assist, home_goals, ...}` shape — the real API has no dedicated
 * "goals" endpoint at all. Instead, `getMatch?match_id=<id>` returns the
 * match's full play-by-play under `match.events`, one entry per event
 * ([code] "maali" = goal, "syotto" = assist, plus many others this app
 * doesn't need — `ignoreUnknownKeys` on the shared [kotlinx.serialization.json.Json]
 * skips everything unmapped here). An assist event immediately follows its
 * goal and points back at it via [connectedEventId] == the goal's own
 * [eventId]; a goal with no assist simply has no "syotto" event pointing at
 * it. [scoreA]/[scoreB] (cumulative score after this event) were observed
 * sent as a bare JSON number on a "maali" event but as a quoted JSON string
 * on its paired "syotto" event — genuinely inconsistent typing from the API
 * itself, not a guess — so both are modeled as [String] and parsed
 * defensively, the same pattern already used for [RosterPlayerDto.shirtNumber].
 */
@Serializable
data class MatchEventDto(
    @SerialName("event_id") val eventId: String? = null,
    @SerialName("code") val code: String? = null,
    /** "A" (team_A / home) or "B" (team_B / away) — matches [MatchDto.teamAId]/[MatchDto.teamBId]. */
    @SerialName("team") val team: String? = null,
    @SerialName("player_name") val playerName: String? = null,
    @SerialName("shirt_number") val shirtNumber: String? = null,
    /** Elapsed time within the period this event happened in, "mm:ss". */
    @SerialName("time") val time: String? = null,
    @SerialName("period") val period: String? = null,
    /** On a "syotto" (assist) event, the [eventId] of the "maali" (goal) it belongs to. */
    @SerialName("connected_event_id") val connectedEventId: String? = null,
    @SerialName("s_A") val scoreA: String? = null,
    @SerialName("s_B") val scoreB: String? = null,
    /** Finnish-language short code for this event, e.g. "2min (MRK)" on a penalty. */
    @SerialName("code_fi") val codeFi: String? = null,
    /** Human-readable reason text, e.g. "Mailarike" on a penalty. */
    @SerialName("description_text") val descriptionText: String? = null,
)

@Serializable
data class MatchDetailDto(
    @SerialName("team_A_id") val teamAId: String? = null,
    @SerialName("team_B_id") val teamBId: String? = null,
    /**
     * The match's full play-by-play, largest field in the response by far
     * (~100KB+ for a full game — every substitution, save, penalty etc., not
     * just goals). Only fetched right after a goal is detected via the much
     * smaller `getMatches` poll, never continuously.
     */
    @SerialName("events") val events: List<MatchEventDto> = emptyList(),
    /**
     * Length of each period in seconds, index 0 is an unused placeholder
     * (observed as `0`) with the real per-period lengths starting at index
     * 1 — e.g. `[0, 900, 900, 900]` for three 15-minute (900s) periods.
     * Confirmed by live testing against a real in-progress match (September
     * 2026); Torneopal also exposes the same value pre-multiplied in
     * minutes as top-level `period_min`, but the array is what the operator
     * asked this to read from, and it's the form that could in principle
     * vary per period (e.g. a shorter overtime) even though that's never
     * been observed. See [TorneopalMapper] for how this becomes the app's
     * single `maxRoundTimeSeconds` value — every period is still assumed
     * uniform length, same as the rest of the app's clock model.
     */
    @SerialName("period_lengths_sec") val periodLengthsSec: List<Int> = emptyList(),
)

/** Envelope for `getMatch`: `{"call": {...}, "match": {...}}` — same shape as every other real Taso API method. */
@Serializable
data class MatchDetailResponse(
    @SerialName("call") val call: TorneopalCallInfo? = null,
    @SerialName("match") val match: MatchDetailDto? = null,
)

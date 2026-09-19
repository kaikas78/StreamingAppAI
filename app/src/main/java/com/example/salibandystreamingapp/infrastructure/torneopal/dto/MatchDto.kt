package com.example.salibandystreamingapp.infrastructure.torneopal.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A single match as returned by Torneopal's real "Taso" REST API `getMatches`
 * method (confirmed by live testing against `salibandy-api.torneopal.net`,
 * September 2026 — see specs notes). This is a *different* schema from the
 * speculative [GameDto]/[GamesResponse] pair, which was never actually
 * verified against production and used field/method names that don't exist
 * on the real API (that mismatch was the root cause of games never showing
 * up). Only the fields the app currently needs are modeled; the real
 * response has ~150 fields total (`ignoreUnknownKeys` on the shared [Json]
 * instance means the rest are safely skipped).
 */
@Serializable
data class MatchDto(
    @SerialName("match_id") val matchId: String,
    /** ISO date, e.g. "2026-09-13". */
    @SerialName("date") val date: String,
    /** 24h time, e.g. "15:00:00". */
    @SerialName("time") val time: String,
    @SerialName("club_A_id") val clubAId: String? = null,
    @SerialName("team_A_id") val teamAId: String,
    @SerialName("team_A_name") val teamAName: String,
    @SerialName("team_A_abbrevation") val teamAAbbrevation: String? = null,
    @SerialName("club_A_crest") val clubACrest: String? = null,
    @SerialName("club_B_id") val clubBId: String? = null,
    @SerialName("team_B_id") val teamBId: String,
    @SerialName("team_B_name") val teamBName: String,
    @SerialName("team_B_abbrevation") val teamBAbbrevation: String? = null,
    @SerialName("club_B_crest") val clubBCrest: String? = null,
    @SerialName("venue_name") val venueName: String? = null,
    @SerialName("competition_name") val competitionName: String? = null,
    /** "Fixture" (upcoming/not started), "Played", "Walkover", etc. */
    @SerialName("status") val status: String? = null,
    /** Final score once [status] is "Played" (or similar) — empty string beforehand. */
    @SerialName("fs_A") val finalScoreA: String? = null,
    @SerialName("fs_B") val finalScoreB: String? = null,
    /**
     * Running score while the match is in progress. Confirmed against a
     * real live match, September 2026, including into periods 2 and 3 —
     * see [TorneopalMapper.mapMatchToScore]'s KDoc for the erä-time bug
     * that live testing caught and fixed.
     */
    @SerialName("live_A") val liveA: String? = null,
    @SerialName("live_B") val liveB: String? = null,
    /** Current period number while live; "-1" before the match starts. */
    @SerialName("live_period") val livePeriod: String? = null,
    /**
     * Elapsed time within the CURRENT period, "mm:ss" — resets to "00:00"
     * at the start of every erä, confirmed against a real live match
     * (periods 2 and 3 specifically — see [TorneopalMapper.mapMatchToScore]'s
     * KDoc). NOT cumulative since kickoff, despite an earlier, unconfirmed
     * assumption in this codebase to the contrary.
     */
    @SerialName("live_time") val liveTime: String? = null,
)

/**
 * Envelope for `getMatches`: `{"call": {...status/error/paging...}, "matches": [...]}`.
 * This wrapper shape (a `call` metadata object alongside a result-set key
 * named after the resource) is how every real Taso API method responds —
 * confirmed for `getMatches`, `getClubs`, `getClub`, `getTeams`, `getTeam`,
 * `getCategory` during live testing. The old [GamesResponse] assumed a flat
 * `{"games": [...]}" body with no envelope at all, which is why a real
 * response was silently parsed as empty instead of throwing.
 */
@Serializable
data class MatchesResponse(
    @SerialName("call") val call: TorneopalCallInfo? = null,
    @SerialName("matches") val matches: List<MatchDto> = emptyList(),
)

@Serializable
data class TorneopalCallInfo(
    @SerialName("status") val status: String? = null,
    @SerialName("error") val error: String? = null,
)

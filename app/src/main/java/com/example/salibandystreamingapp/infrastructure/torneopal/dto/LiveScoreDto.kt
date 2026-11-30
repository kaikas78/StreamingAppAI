package com.example.salibandystreamingapp.infrastructure.torneopal.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Envelope for Torneopal's `getScore`: `{"score": {...}}` (per the Taso API
 * help page, https://spl.torneopal.fi/taso/rest/help). Unlike `getMatches`
 * — which Torneopal caches for up to a minute — `getScore` is documented as
 * "never cached and can be polled frequently (max rate 1 per second)", so
 * it is the source for the live game clock.
 */
@Serializable
data class LiveScoreResponse(
    @SerialName("score") val score: LiveScoreDto? = null,
)

/**
 * The subset of `getScore`'s `score` object this app uses. All values come
 * back as strings in the documented example; the app's Json is lenient, so
 * a bare number would also decode.
 *
 * NOT YET VERIFIED against a live floorball match — field meanings below
 * are from the help page's field table:
 * - [liveTime]: "Current playing time (HH:MM:SS) when match is live"
 * - [liveTimeMmss]: "Current playing time (MM:SS) when match is live"
 * - [liveTimerOn]: "Timer running status (0=stopped, 1=running)"
 * - [liveTimerStart]: "Timer start timestamp", e.g. "2026-11-29 18:04:12"
 * - [liveTimerStartTime]: "Timer start time" — taken to be the clock value
 *   at [liveTimerStart], e.g. "00:12:30"
 * - [venueTimeZoneOffset]: e.g. "+02:00", used to interpret [liveTimerStart]
 */
@Serializable
data class LiveScoreDto(
    @SerialName("match_id") val matchId: String? = null,
    @SerialName("status") val status: String? = null,
    @SerialName("fs_A") val finalScoreA: String? = null,
    @SerialName("fs_B") val finalScoreB: String? = null,
    @SerialName("live_A") val liveA: String? = null,
    @SerialName("live_B") val liveB: String? = null,
    @SerialName("live_period") val livePeriod: String? = null,
    @SerialName("live_time") val liveTime: String? = null,
    @SerialName("live_time_mmss") val liveTimeMmss: String? = null,
    @SerialName("live_timer_on") val liveTimerOn: String? = null,
    @SerialName("live_timer_start") val liveTimerStart: String? = null,
    @SerialName("live_timer_start_time") val liveTimerStartTime: String? = null,
    @SerialName("venue_time_zone_offset") val venueTimeZoneOffset: String? = null,
)

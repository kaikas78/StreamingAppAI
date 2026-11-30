package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.OverlayConfig

interface ConfigurationPort {
    suspend fun getDefaultOverlayConfig(): OverlayConfig
    suspend fun saveDefaultOverlayConfig(config: OverlayConfig)
    suspend fun getYouTubeStreamKey(): String?
    suspend fun saveYouTubeStreamKey(key: String)
    suspend fun getTorneopalApiKey(): String?
    suspend fun saveTorneopalApiKey(key: String)
    suspend fun isTorneopalEnabled(): Boolean
    suspend fun setTorneopalEnabled(enabled: Boolean)
    /**
     * The Torneopal `team_id` for this club's own team (e.g. "4758" for
     * O2-Jyväskylä's U18 tytöt SM-sarja squad) — required for `getMatches`,
     * since that's the only filter parameter this integration's api_key is
     * authorized to use alone. Null/blank when not yet configured.
     */
    suspend fun getTorneopalTeamId(): String?
    suspend fun saveTorneopalTeamId(teamId: String)
    /**
     * How often (seconds) [StreamingViewModel.startScoreSync] polls
     * Torneopal's `getLiveScore` for score/clock updates and automatic goal
     * detection (10–120). Default: 30. Re-read fresh on every poll tick
     * (see that function's KDoc) rather than cached, so a change made here
     * from Overlay Settings takes effect on the live stream immediately —
     * no need to stop/restart. Does NOT affect the short, fixed 5 s "just
     * happened" catch-up poll the ⚽/goal button starts (GOAL_POLL_INTERVAL_SECONDS)
     * — that one is a bounded burst tied to an explicit operator action, not
     * a continuous background poll.
     *
     * Penalties ("jäähy") are NOT polled at all, regardless of this setting
     * — there is no lightweight signal to detect a new one automatically
     * (unlike a goal, which shows up as a score change), so they're only
     * fetched on-demand when the operator presses the penalty button.
     */
    suspend fun getEventPollIntervalSeconds(): Int
    suspend fun setEventPollIntervalSeconds(seconds: Int)
    /**
     * How often (seconds, 2–30) the game clock is re-synced from Torneopal's
     * uncached `getScore` while streaming — a separate, lightweight loop from
     * [getEventPollIntervalSeconds]'s score/goal/penalty poll, so the clock
     * (time AND running/stopped state) can follow the official timer closely
     * without also re-running the heavier goal/penalty checks that often.
     * Re-read on every tick. Default: 5.
     */
    suspend fun getClockSyncIntervalSeconds(): Int
    suspend fun setClockSyncIntervalSeconds(seconds: Int)

    // ── Goal scorer/assist lookup reliability ───────────────────────────
    /**
     * Torneopal updates its live-score endpoint (what [getEventPollIntervalSeconds]
     * polls) and its full match-event log (what the goal banner's scorer/
     * assist/team come from) independently on their backend, so the event
     * log can briefly still be one goal behind right after a score change.
     * [StreamingViewModel.fetchGoalAndShowBanner] re-fetches the event log
     * up to this many times, waiting [getGoalEventMatchRetryDelaySeconds]
     * between attempts, until it actually matches the score already on the
     * scoreboard — rather than ever showing a banner for the wrong goal.
     * Range 1–10. Default: 4.
     */
    suspend fun getGoalEventMatchMaxAttempts(): Int
    suspend fun setGoalEventMatchMaxAttempts(attempts: Int)

    /**
     * Delay in seconds between the retries counted by
     * [getGoalEventMatchMaxAttempts]. Range 1–15. Default: 3.
     */
    suspend fun getGoalEventMatchRetryDelaySeconds(): Int
    suspend fun setGoalEventMatchRetryDelaySeconds(seconds: Int)

    /**
     * How many times the bounded catch-up poll started by the ⚽/goal
     * button ([StreamingViewModel.toggleGoalDetailPoll]) checks Torneopal
     * before giving up on ever seeing the score move past its baseline.
     * See [getGoalPollIntervalSeconds] for the gap between checks — the two
     * together bound the total wait (the defaults, 24 × 5 s, wait up to
     * 2 minutes). Range 1–120. Default: 24.
     */
    suspend fun getGoalPollMaxAttempts(): Int
    suspend fun setGoalPollMaxAttempts(attempts: Int)

    /**
     * How often, in seconds, the ⚽/goal button's catch-up poll
     * ([StreamingViewModel.toggleGoalDetailPoll]) checks Torneopal for the
     * score to move past its baseline. Independent of
     * [getEventPollIntervalSeconds] — this is a short, bounded burst tied
     * to an explicit operator action, not the continuous background poll.
     * Range 1–30. Default: 5.
     */
    suspend fun getGoalPollIntervalSeconds(): Int
    suspend fun setGoalPollIntervalSeconds(seconds: Int)

    // ── Scoreboard appearance ─────────────────────────────────────────────
    suspend fun getHomeTeamLogoUrl(): String
    suspend fun saveHomeTeamLogoUrl(url: String)
    suspend fun getAwayTeamLogoUrl(): String
    suspend fun saveAwayTeamLogoUrl(url: String)
    /** ARGB hex color, e.g. "#CC1976D2". Blank = use the default scoreboard background. */
    suspend fun getHomeTeamBgColor(): String
    suspend fun saveHomeTeamBgColor(color: String)
    suspend fun getAwayTeamBgColor(): String
    suspend fun saveAwayTeamBgColor(color: String)
    /** Background color for the score number + period/clock section. Blank = default. */
    suspend fun getScoreClockBgColor(): String
    suspend fun saveScoreClockBgColor(color: String)
    /** Hex color string, e.g. "#CC000000". Default: semi-transparent black. */
    suspend fun getScoreboardBgColor(): String
    suspend fun saveScoreboardBgColor(color: String)
    /** Hex color string, e.g. "#FFFFFFFF". Default: white. */
    suspend fun getScoreboardTextColor(): String
    suspend fun saveScoreboardTextColor(color: String)

    // ── Game clock ───────────────────────────────────────────────────────
    /** Maximum round (erä) duration in minutes (10–25). Default: 20. */
    suspend fun getMaxRoundTimeMinutes(): Int
    suspend fun saveMaxRoundTimeMinutes(minutes: Int)
    /** Whether the round label ("Erä N") is shown in the scoreboard overlay. Default: true. */
    suspend fun isRoundDisplayVisible(): Boolean
    suspend fun setRoundDisplayVisible(visible: Boolean)
    /** Whether the game clock is shown in the scoreboard overlay. Default: true. */
    suspend fun isClockVisible(): Boolean
    suspend fun setClockVisible(visible: Boolean)
    /**
     * Whether the on-screen game clock shows TOTAL elapsed time since
     * kickoff (Torneopal's own convention — keeps counting up across erä
     * boundaries, e.g. 20:00-40:00 through erä 2 with 20-minute eräs)
     * instead of resetting to 0:00 at the start of each erä. Toggleable
     * live during streaming (tap the clock display's swap icon). Default:
     * false (0:00 up to the max round time, within each erä).
     */
    suspend fun isTotalGameClockDisplayEnabled(): Boolean
    suspend fun setTotalGameClockDisplayEnabled(enabled: Boolean)

    // ── Replay ────────────────────────────────────────────────────────────
    /** Duration of the instant replay in seconds (5–20). Default: 10. */
    suspend fun getReplayDurationSeconds(): Int
    suspend fun saveReplayDurationSeconds(seconds: Int)
    /**
     * Whether opening the goal-scorer panel automatically starts an instant
     * replay, without the operator having to also tap the replay button.
     * Changeable mid-game from Overlay Settings. Default: true.
     */
    suspend fun isAutoReplayOnGoalEnabled(): Boolean
    suspend fun setAutoReplayOnGoalEnabled(enabled: Boolean)
    /**
     * How long (0–20 s) to wait after the goal button is pressed before the
     * automatic goal replay starts playing, so viewers see some of the live
     * celebration first. The replayed clip is still the [getReplayDurationSeconds]
     * leading up to the button press — only its start is postponed. Applies to
     * the goal-triggered auto replay only; the manual replay button stays
     * instant. Changeable mid-game from Overlay Settings. Default: 0 (instant).
     */
    suspend fun getGoalReplayDelaySeconds(): Int
    suspend fun setGoalReplayDelaySeconds(seconds: Int)
    /**
     * Only used while [isAutoReplayOnGoalEnabled] is false: whether the goal
     * button still captures the goal clip (the [getReplayDurationSeconds]
     * before the press) into Saved Replays — without playing it — so the
     * operator can start it manually from the Saved Replays panel whenever
     * suits. Changeable mid-game from Overlay Settings. Default: false (the
     * goal button captures nothing when auto replay is off, as before).
     */
    suspend fun isSaveGoalReplayWithoutPlayingEnabled(): Boolean
    suspend fun setSaveGoalReplayWithoutPlayingEnabled(enabled: Boolean)

    // ── Player rosters (CSV: "number,name" per line) ─────────────────────
    /** Raw CSV text for the home team roster. Default: empty string. */
    suspend fun getHomeTeamRosterCsv(): String
    suspend fun saveHomeTeamRosterCsv(csv: String)
    /** Raw CSV text for the away team roster. Default: empty string. */
    suspend fun getAwayTeamRosterCsv(): String
    suspend fun saveAwayTeamRosterCsv(csv: String)

    // ── Goal banner visibility duration ──────────────────────────────────
    /** How many seconds the goal banner stays visible (5–60). Default: 15. */
    suspend fun getGoalBannerDurationSeconds(): Int
    suspend fun saveGoalBannerDurationSeconds(seconds: Int)

    // ── Goal notification banner ──────────────────────────────────────────
    /** Whether the goal scorer / assist banner should be shown after each goal. */
    suspend fun isGoalNotificationEnabled(): Boolean
    suspend fun setGoalNotificationEnabled(enabled: Boolean)
    /**
     * Whether the penalty (jaahy) banner should be shown automatically when
     * StreamingViewModel.startScoreSync notices a new one in Torneopal's
     * event log, the same way isGoalNotificationEnabled gates the automatic
     * goal banner. Unlike goals, checking for a new penalty on every poll
     * tick means an extra getMatch fetch (the full ~100KB event log) every
     * tick instead of only right after a goal — this switch is the escape
     * hatch for that added load. Manually recording a penalty from the
     * penalty picker is never affected by this setting. Default: true.
     */
    suspend fun isPenaltyNotificationEnabled(): Boolean
    suspend fun setPenaltyNotificationEnabled(enabled: Boolean)
    /** Hex color string for the banner background. Default: semi-transparent black. */
    suspend fun getGoalBannerBgColor(): String
    suspend fun saveGoalBannerBgColor(color: String)
    /** Hex color string for the banner text. Default: white. */
    suspend fun getGoalBannerTextColor(): String
    suspend fun saveGoalBannerTextColor(color: String)

    // ── YouTube OAuth2 ───────────────────────────────────────────────────────
    /** OAuth2 client ID (Desktop-app type) from Google Cloud Console. */
    suspend fun getYouTubeOAuthClientId(): String
    suspend fun saveYouTubeOAuthClientId(clientId: String)
    /** YouTube broadcast ID for the currently selected scheduled broadcast. Null if not set. */
    suspend fun getYouTubeBroadcastId(): String?
    suspend fun saveYouTubeBroadcastId(id: String)
    /** Short-lived access token. Empty string when not connected. */
    suspend fun getYouTubeAccessToken(): String
    suspend fun saveYouTubeAccessToken(token: String)
    /** Long-lived refresh token used to renew the access token. */
    suspend fun getYouTubeRefreshToken(): String
    suspend fun saveYouTubeRefreshToken(token: String)
    /** Clear both tokens (disconnect). */
    suspend fun clearYouTubeTokens()

    // ── Camera ───────────────────────────────────────────────────────────
    /**
     * Which camera to prefer for streaming — built-in back/front, or an
     * external USB/UVC camera. Default: [CameraSource.AUTO] (use an external
     * camera if one is connected, otherwise the back camera).
     */
    suspend fun getCameraSource(): CameraSource
    suspend fun setCameraSource(source: CameraSource)
}

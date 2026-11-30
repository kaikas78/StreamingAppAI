package com.example.salibandystreamingapp.presentation.streaming

import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.CameraOption
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.SavedReplay
import com.example.salibandystreamingapp.domain.model.SavedTeam
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.StreamSession
import com.example.salibandystreamingapp.domain.model.StreamStatus

/** Two-step state machine for the manual goal picker. */
enum class GoalSelectionStep {
    IDLE,              // picker is closed
    SELECTING_SCORER,  // waiting for the scorer to be tapped
    SELECTING_PASSER,  // scorer confirmed, waiting for passer (or "no passer")
}

data class StreamingUiState(
    val game: Game? = null,
    val streamStatus: StreamStatus = StreamStatus.Idle,
    val currentScore: Score? = null,
    val session: StreamSession? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    /** False when Torneopal is disabled in Settings — enables manual score controls. */
    val torneopalEnabled: Boolean = true,
    /**
     * Operator-triggered override, only meaningful while [torneopalEnabled] is
     * true: when set, Torneopal's automatic score/clock/goal-banner updates
     * are ignored and the manual score +/- and period +/- controls are shown
     * instead, for use when the Torneopal connection is unreliable during a
     * live stream. The goal (⚽) button behaves differently while this is on:
     * it skips the scorer/assist picker and instead starts/stops a bounded
     * background poll of Torneopal (see [goalPollActive]) that tries to fill
     * in the real scorer once Torneopal's data catches up.
     */
    val manualScoreOverrideEnabled: Boolean = false,
    /** True while the bounded post-goal Torneopal detail poll (started from
     *  the ⚽ button whenever [torneopalEnabled] is on, automatic scoring or
     *  under [manualScoreOverrideEnabled]) is actively running. */
    val goalPollActive: Boolean = false,
    /**
     * True from the moment the game clock is stopped for a goal (see
     * StreamingViewModel.toggleGoalDetailPoll) until it starts again — which
     * only happens two ways: the operator presses play, or the regular
     * Torneopal time-sync notices the reported game time has actually moved
     * past what it was when the goal happened (real play has resumed on the
     * field). Neither the goal-detail poll finishing/timing out nor being
     * cancelled resumes the clock by itself. While this is true the clock's
     * play/pause button is enabled even under fully-automatic Torneopal mode
     * (where it's normally disabled) so the operator can resume by hand the
     * moment they see play restart, without waiting on Torneopal's own data.
     */
    val clockPausedForGoal: Boolean = false,
    /** True while the scoreboard is tapped open to show +/− controls. */
    val scoreboardExpanded: Boolean = false,
    // ── Scoreboard appearance (loaded from Settings) ──────────────────────
    val homeTeamLogoUrl: String = "",
    val awayTeamLogoUrl: String = "",
    val scoreboardBgColor: String = "#CC000000",
    val scoreboardTextColor: String = "#FFFFFFFF",
    /** Background color for the score number + period/clock zone. Blank = use scoreboardBgColor. */
    val scoreClockBgColor: String = "",
    // ── Advertisement overlay ─────────────────────────────────────────────
    val availableAds: List<Advertisement> = emptyList(),
    val selectedAd: Advertisement? = null,
    val adVisible: Boolean = false,
    val adLoading: Boolean = false,
    /** True while the automatic ad-rotation slideshow is actively cycling
     *  through the ads flagged [Advertisement.includeInRotation] — started
     *  and stopped explicitly by the operator (the rotation button next to
     *  the ad picker), independent of the Overlay Settings on/off switch,
     *  which only gates whether rotation is available at all. False (the
     *  default) just shows whichever single ad is selected, unchanging. */
    val adRotationActive: Boolean = false,
    // ── Goal notification banner ──────────────────────────────────────────
    val lastGoalEvent: GoalEvent? = null,
    /**
     * [lastGoalEvent]'s scoring side resolved against the current [game]'s
     * actual team short name (e.g. "O2JKL") — [GoalEvent] itself only
     * records which SIDE scored, not team names, since the Torneopal event
     * data that produces it doesn't include them. Null when the scoring
     * side is unknown or there's no current game. Shown in the goal banner
     * header alongside "MAALI!".
     */
    val goalScoringTeamShortName: String? = null,
    val goalBannerVisible: Boolean = false,
    val goalNotificationEnabled: Boolean = true,
    val goalBannerBgColor: String = "#CC000000",
    val goalBannerTextColor: String = "#FFFFFFFF",
    /** How long (ms) the banner stays visible before auto-dismissing. */
    val goalBannerDurationMs: Long = 15_000L,
    // ── Penalty ("jäähy") notification banner ───────────────────────────────
    /**
     * Fetched on-demand (operator presses a button after seeing a penalty on
     * the ice) rather than auto-detected like goals — unlike a score change,
     * a penalty has no signal the app can poll for cheaply.
     */
    val lastPenaltyEvent: PenaltyEvent? = null,
    /**
     * [lastPenaltyEvent]'s penalized side resolved against the current
     * [game]'s actual team short name (e.g. "O2JKL") — same pattern as
     * [goalScoringTeamShortName]. Null when the penalized side is unknown or
     * there's no current game. Shown in the penalty banner header alongside
     * "Jäähy".
     */
    val penaltyTeamShortName: String? = null,
    val penaltyBannerVisible: Boolean = false,
    /** True while the bounded "wait for a new penalty" Torneopal poll started from the penalty button is running. */
    val penaltyPollActive: Boolean = false,
    /** See ConfigurationPort.isPenaltyNotificationEnabled — gates only the automatic banner, never the manual penalty picker. */
    val penaltyNotificationEnabled: Boolean = true,
    // ── Game clock ────────────────────────────────────────────────────────
    val clockRunning: Boolean = false,
    val maxRoundTimeSeconds: Int = 1200,
    val roundDisplayVisible: Boolean = true,
    val clockVisible: Boolean = true,
    /**
     * When true, the game-clock display (operator UI and the broadcast
     * overlay) shows TOTAL elapsed time since kickoff instead of resetting
     * to 0:00 at the start of each erä. [Score.gameTimeSeconds] itself is
     * always the per-erä value (0..maxRoundTimeSeconds) regardless of this
     * flag — clock ticking, corrections and manual edits all keep working
     * against that; this only changes what's rendered. Toggleable live
     * during streaming, persisted via ConfigurationPort. Default: false.
     */
    val showTotalGameClock: Boolean = false,
    /**
     * Operator-triggered override, independent of [manualScoreOverrideEnabled]:
     * when set, Torneopal's automatic game-clock corrections are ignored —
     * the clock only moves via the local start/stop/+/- controls — while
     * goals/score keep syncing from Torneopal as normal. For when the
     * Torneopal-reported clock itself is wrong/laggy but the score is fine.
     */
    val manualClockOverrideEnabled: Boolean = false,
    /**
     * Set when the operator explicitly presses pause while Torneopal is
     * otherwise driving the clock automatically (see StreamingScreen's
     * clockManuallyControllable, now always true, and StreamingViewModel's
     * toggleClock/startClock). Without this, the very next startScoreSync
     * poll tick would see period == InProgress and gameTimeSeconds > 0 and
     * immediately start the clock right back up, fighting the operator's
     * own pause. Cleared the moment the clock actually starts again, by
     * whatever means (operator's own play press, a goal-pause resume,
     * etc.) — see startClock().
     */
    val clockOperatorPaused: Boolean = false,
    // ── Instant Replay ────────────────────────────────────────────────────
    val isReplaying: Boolean = false,
    /**
     * True from the moment any replay is requested — a single instant or
     * saved replay, or an in-progress "play all"/"play period" queue — until
     * it finishes or is stopped early. Unlike [isReplaying] (true only while
     * packets for the *current* clip are actively being sent), this stays
     * true through the brief gap between clips in a queue too, so the
     * replay button can offer "stop and return to live" for the whole run,
     * not just whichever clip happens to be in flight right now.
     */
    val replayJobActive: Boolean = false,
    /**
     * Whole seconds left before a delayed goal replay starts playing (see
     * ConfigurationPort.getGoalReplayDelaySeconds), or null when no replay is
     * waiting to start. [replayJobActive] is already true during this wait, so
     * tapping the replay button cancels the pending replay.
     */
    val replayStartsInSeconds: Int? = null,
    /**
     * True while the "stop replay and return to live?" confirmation is open —
     * shown when the replay button is tapped during an active replay. Cleared
     * automatically when the replay ends on its own.
     */
    val stopReplayConfirmationVisible: Boolean = false,
    val replayProgress: Float = 0f,
    val replayDurationSeconds: Int = 10,
    /** Replays auto-saved to their own file this session, most recent first. */
    val savedReplays: List<SavedReplay> = emptyList(),
    /** Whether the Saved Replays panel is expanded on screen. */
    val savedReplaysExpanded: Boolean = false,
    // ── Player rosters & manual goal tracker ─────────────────────────────
    /** Home team roster loaded from Settings CSV, sorted by number. */
    val homeRoster: List<Player> = emptyList(),
    /** Away team roster loaded from Settings CSV, sorted by number. */
    val awayRoster: List<Player> = emptyList(),
    /** Whether the goal tracker chip is expanded on screen. */
    val goalTrackerExpanded: Boolean = false,
    /** Current step in the two-step goal entry flow. */
    val goalSelectionStep: GoalSelectionStep = GoalSelectionStep.IDLE,
    /** Scorer confirmed in step 1; cleared when the full entry is submitted or cancelled. */
    val pendingGoalScorer: Player? = null,
    /** True = scorer is on the home team; false = away; null = not yet determined. */
    val pendingGoalIsHome: Boolean? = null,
    /** Whether the game clock was running at the moment the goal tracker was opened.
     *  Used to restore the clock state when the flow is cancelled or completed. */
    val clockWasRunningBeforeGoal: Boolean = false,
    /** Whether the manual penalty picker chip is expanded on screen — mirrors [goalTrackerExpanded]. */
    val penaltyTrackerExpanded: Boolean = false,
    /** Whether the game clock was running when the penalty picker was opened — mirrors [clockWasRunningBeforeGoal]. */
    val clockWasRunningBeforePenalty: Boolean = false,
    /**
     * Committed but not-yet-applied score increment from the last goal entry.
     * true = home team scored, false = away team scored, null = nothing pending.
     * The increment is applied to the scoreboard only when the game clock is
     * restarted, so the score changes at the exact moment play resumes.
     */
    val pendingScoreIsHome: Boolean? = null,
    // ── Camera zoom ───────────────────────────────────────────────────────
    /** Current zoom ratio (1.0 = no zoom). */
    val zoomRatio: Float = 1.0f,
    /** Maximum digital zoom supported by the device camera (1.0 = not supported). */
    val maxZoomRatio: Float = 1.0f,
    // ── Camera source (changeable live, including mid-stream) ────────────
    /** Which camera is currently active/preferred — see StreamingViewModel.switchCameraSource. */
    val cameraSource: CameraSource = CameraSource.AUTO,
    /** Cameras currently detected as available (built-in + any connected external/USB) — refreshed via refreshAvailableCameras(). */
    val availableCameras: List<CameraOption> = emptyList(),
    /** Whether the on-screen camera-picker panel is expanded. */
    val cameraPickerExpanded: Boolean = false,
    // ── Microphone ────────────────────────────────────────────────────────
    /**
     * True when the operator has muted the microphone via the top bar's
     * mic button. The audio pipeline itself keeps running either way —
     * see StreamingViewModel.toggleMicMuted's KDoc for why silence is
     * substituted rather than the audio track being stopped.
     */
    val micMuted: Boolean = false,
    // ── Live team-name correction ────────────────────────────────────────
    /**
     * Which team's "edit name" dialog is open: true = home, false = away,
     * null = closed. Lets the operator fix a typo or a wrong-team selection
     * on the scoreboard without stopping the stream.
     */
    val editingTeamIsHome: Boolean? = null,
    /** Teams saved from the pre-stream setup screen — offered as a quick pick
     *  when correcting a team, since selecting one also swaps in that team's
     *  saved roster so the goal-scorer picker stays consistent. */
    val savedTeams: List<SavedTeam> = emptyList(),
)

package com.example.salibandystreamingapp.presentation.streaming

import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GoalEvent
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
     *  the ⚽ button under [manualScoreOverrideEnabled]) is actively running. */
    val goalPollActive: Boolean = false,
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
    val goalBannerVisible: Boolean = false,
    val goalNotificationEnabled: Boolean = true,
    val goalBannerBgColor: String = "#CC000000",
    val goalBannerTextColor: String = "#FFFFFFFF",
    /** How long (ms) the banner stays visible before auto-dismissing. */
    val goalBannerDurationMs: Long = 15_000L,
    // ── Game clock ────────────────────────────────────────────────────────
    val clockRunning: Boolean = false,
    val maxRoundTimeSeconds: Int = 1200,
    val roundDisplayVisible: Boolean = true,
    val clockVisible: Boolean = true,
    /**
     * Operator-triggered override, independent of [manualScoreOverrideEnabled]:
     * when set, Torneopal's automatic game-clock corrections are ignored —
     * the clock only moves via the local start/stop/+/- controls — while
     * goals/score keep syncing from Torneopal as normal. For when the
     * Torneopal-reported clock itself is wrong/laggy but the score is fine.
     */
    val manualClockOverrideEnabled: Boolean = false,
    // ── Instant Replay ────────────────────────────────────────────────────
    val isReplaying: Boolean = false,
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

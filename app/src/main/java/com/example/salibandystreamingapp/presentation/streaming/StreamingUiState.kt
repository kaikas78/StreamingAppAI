package com.example.salibandystreamingapp.presentation.streaming

import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.StreamSession
import com.example.salibandystreamingapp.domain.model.StreamStatus

data class StreamingUiState(
    val game: Game? = null,
    val streamStatus: StreamStatus = StreamStatus.Idle,
    val currentScore: Score? = null,
    val session: StreamSession? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    /** False when Torneopal is disabled in Settings — enables manual score controls. */
    val torneopalEnabled: Boolean = true,
    /** True while the scoreboard is tapped open to show +/− controls. */
    val scoreboardExpanded: Boolean = false,
    // ── Scoreboard appearance (loaded from Settings) ──────────────────────
    val homeTeamLogoUrl: String = "",
    val awayTeamLogoUrl: String = "",
    val scoreboardBgColor: String = "#CC000000",
    val scoreboardTextColor: String = "#FFFFFFFF",
    // ── Advertisement overlay ─────────────────────────────────────────────
    /** All saved advertisements available for activation. */
    val availableAds: List<Advertisement> = emptyList(),
    /**
     * The advertisement that is currently selected. Stays set even when the ad
     * is hidden, so the operator can toggle visibility with one tap.
     * Auto-set to the first available ad when ads are loaded.
     */
    val selectedAd: Advertisement? = null,
    /** Whether the selected ad is currently visible in the stream. */
    val adVisible: Boolean = false,
    /** True while the selected ad image is being downloaded. */
    val adLoading: Boolean = false,
    // ── Goal notification banner ──────────────────────────────────────────
    /** Most recent goal event fetched after a score change; null = no goal yet. */
    val lastGoalEvent: GoalEvent? = null,
    /** True while the goal banner should be shown on screen. */
    val goalBannerVisible: Boolean = false,
    /** Whether goal notifications are enabled (from Settings). */
    val goalNotificationEnabled: Boolean = true,
    /** Banner background color hex (from Settings). */
    val goalBannerBgColor: String = "#CC000000",
    /** Banner text color hex (from Settings). */
    val goalBannerTextColor: String = "#FFFFFFFF",
)

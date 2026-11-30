package com.example.salibandystreamingapp.presentation.overlaysettings

import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.OverlayConfig

data class OverlaySettingsUiState(
    val config: OverlayConfig = OverlayConfig(),
    val advertisements: List<Advertisement> = emptyList(),
    /** Whether opening the goal-scorer panel auto-starts an instant replay. */
    val autoReplayOnGoalEnabled: Boolean = true,
    /** See ConfigurationPort.getGoalReplayDelaySeconds — wait before the goal replay starts (0-20s). */
    val goalReplayDelaySeconds: Int = 0,
    /** See ConfigurationPort.isSaveGoalReplayWithoutPlayingEnabled — only applies while auto replay is off. */
    val saveGoalReplayWithoutPlaying: Boolean = false,
    /** See ConfigurationPort.getEventPollIntervalSeconds — Torneopal score/goal poll interval (10-120s). */
    val eventPollIntervalSeconds: Int = 30,
    /** See ConfigurationPort.getClockSyncIntervalSeconds — official-clock sync from Torneopal (2-30s). */
    val clockSyncIntervalSeconds: Int = 5,
    /** See ConfigurationPort.getGoalEventMatchMaxAttempts (1-10). */
    val goalEventMatchMaxAttempts: Int = 4,
    /** See ConfigurationPort.getGoalEventMatchRetryDelaySeconds (1-15s). */
    val goalEventMatchRetryDelaySeconds: Int = 3,
    /** See ConfigurationPort.getGoalPollMaxAttempts — ⚽ button catch-up poll (1-120). */
    val goalPollMaxAttempts: Int = 24,
    /** See ConfigurationPort.getGoalPollIntervalSeconds — ⚽ button catch-up poll (1-30s). */
    val goalPollIntervalSeconds: Int = 5,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

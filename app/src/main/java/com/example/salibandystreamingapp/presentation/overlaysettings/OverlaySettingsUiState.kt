package com.example.salibandystreamingapp.presentation.overlaysettings

import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.OverlayConfig

data class OverlaySettingsUiState(
    val config: OverlayConfig = OverlayConfig(),
    val advertisements: List<Advertisement> = emptyList(),
    /** Whether opening the goal-scorer panel auto-starts an instant replay. */
    val autoReplayOnGoalEnabled: Boolean = true,
    /** See ConfigurationPort.getEventPollIntervalSeconds — Torneopal score/goal poll interval (10-120s). */
    val eventPollIntervalSeconds: Int = 30,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

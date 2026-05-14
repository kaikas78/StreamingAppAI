package com.example.salibandystreamingapp.presentation.overlaysettings

import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.OverlayConfig

data class OverlaySettingsUiState(
    val config: OverlayConfig = OverlayConfig(),
    val advertisements: List<Advertisement> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

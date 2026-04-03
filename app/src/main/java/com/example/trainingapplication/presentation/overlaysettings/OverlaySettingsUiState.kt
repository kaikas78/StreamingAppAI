package com.example.trainingapplication.presentation.overlaysettings

import com.example.trainingapplication.domain.model.Advertisement
import com.example.trainingapplication.domain.model.OverlayConfig

data class OverlaySettingsUiState(
    val config: OverlayConfig = OverlayConfig(),
    val advertisements: List<Advertisement> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

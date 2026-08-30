package com.example.salibandystreamingapp.presentation.overlaysettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.port.inbound.ConfigureOverlayUseCase
import com.example.salibandystreamingapp.domain.port.inbound.ManageAdvertisementsUseCase
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OverlaySettingsViewModel @Inject constructor(
    private val configureOverlayUseCase: ConfigureOverlayUseCase,
    private val manageAdvertisementsUseCase: ManageAdvertisementsUseCase,
    private val configurationPort: ConfigurationPort
) : ViewModel() {

    private val _uiState = MutableStateFlow(OverlaySettingsUiState())
    val uiState: StateFlow<OverlaySettingsUiState> = _uiState.asStateFlow()

    init { loadSettings() }

    fun loadSettings() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val config = configurationPort.getDefaultOverlayConfig()
            val autoReplayOnGoal = configurationPort.isAutoReplayOnGoalEnabled()
            manageAdvertisementsUseCase.getAll()
                .onSuccess { ads ->
                    _uiState.update {
                        it.copy(config = config, advertisements = ads, autoReplayOnGoalEnabled = autoReplayOnGoal, isLoading = false)
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(config = config, autoReplayOnGoalEnabled = autoReplayOnGoal, isLoading = false) }
                }
        }
    }

    fun updateConfig(config: OverlayConfig) {
        viewModelScope.launch {
            configureOverlayUseCase.execute("current", config)
                .onSuccess { _uiState.update { it.copy(config = config) } }
        }
    }

    /**
     * Turns auto-replay-on-goal-panel-open on/off. Persisted immediately so it
     * can be changed mid-game — [StreamingViewModel] re-reads this setting
     * fresh each time the goal panel is opened rather than caching it.
     */
    fun setAutoReplayOnGoalEnabled(enabled: Boolean) {
        viewModelScope.launch {
            configurationPort.setAutoReplayOnGoalEnabled(enabled)
            _uiState.update { it.copy(autoReplayOnGoalEnabled = enabled) }
        }
    }

    fun addAdvertisement(ad: Advertisement) {
        viewModelScope.launch {
            manageAdvertisementsUseCase.add(ad).onSuccess { loadSettings() }
        }
    }

    fun removeAdvertisement(adId: String) {
        viewModelScope.launch {
            manageAdvertisementsUseCase.remove(adId).onSuccess { loadSettings() }
        }
    }
}

package com.example.salibandystreamingapp.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val youtubeStreamKey: String = "",
    val torneopalApiKey: String = "",
    val torneopalEnabled: Boolean = true,
    // Scoreboard appearance
    val homeTeamLogoUrl: String = "",
    val awayTeamLogoUrl: String = "",
    val scoreboardBgColor: String = "#CC000000",
    val scoreboardTextColor: String = "#FFFFFFFF",
    // Goal notification banner
    val goalNotificationEnabled: Boolean = true,
    val goalBannerBgColor: String = "#CC000000",
    val goalBannerTextColor: String = "#FFFFFFFF",
    val isSaved: Boolean = false
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val configurationPort: ConfigurationPort
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init { loadSettings() }

    private fun loadSettings() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    youtubeStreamKey  = configurationPort.getYouTubeStreamKey() ?: "",
                    torneopalApiKey   = configurationPort.getTorneopalApiKey() ?: "",
                    torneopalEnabled  = configurationPort.isTorneopalEnabled(),
                    homeTeamLogoUrl   = configurationPort.getHomeTeamLogoUrl(),
                    awayTeamLogoUrl   = configurationPort.getAwayTeamLogoUrl(),
                    scoreboardBgColor        = configurationPort.getScoreboardBgColor(),
                    scoreboardTextColor      = configurationPort.getScoreboardTextColor(),
                    goalNotificationEnabled  = configurationPort.isGoalNotificationEnabled(),
                    goalBannerBgColor        = configurationPort.getGoalBannerBgColor(),
                    goalBannerTextColor      = configurationPort.getGoalBannerTextColor(),
                )
            }
        }
    }

    fun onYoutubeStreamKeyChange(key: String)     { _uiState.update { it.copy(youtubeStreamKey = key, isSaved = false) } }
    fun onTorneopalApiKeyChange(key: String)       { _uiState.update { it.copy(torneopalApiKey = key, isSaved = false) } }
    fun onTorneopalEnabledChange(enabled: Boolean) { _uiState.update { it.copy(torneopalEnabled = enabled, isSaved = false) } }
    fun onHomeTeamLogoUrlChange(url: String)       { _uiState.update { it.copy(homeTeamLogoUrl = url, isSaved = false) } }
    fun onAwayTeamLogoUrlChange(url: String)       { _uiState.update { it.copy(awayTeamLogoUrl = url, isSaved = false) } }
    fun onScoreboardBgColorChange(color: String)        { _uiState.update { it.copy(scoreboardBgColor = color, isSaved = false) } }
    fun onScoreboardTextColorChange(color: String)      { _uiState.update { it.copy(scoreboardTextColor = color, isSaved = false) } }
    fun onGoalNotificationEnabledChange(enabled: Boolean) { _uiState.update { it.copy(goalNotificationEnabled = enabled, isSaved = false) } }
    fun onGoalBannerBgColorChange(color: String)        { _uiState.update { it.copy(goalBannerBgColor = color, isSaved = false) } }
    fun onGoalBannerTextColorChange(color: String)      { _uiState.update { it.copy(goalBannerTextColor = color, isSaved = false) } }

    fun saveSettings() {
        viewModelScope.launch {
            with(_uiState.value) {
                configurationPort.saveYouTubeStreamKey(youtubeStreamKey)
                configurationPort.saveTorneopalApiKey(torneopalApiKey)
                configurationPort.setTorneopalEnabled(torneopalEnabled)
                configurationPort.saveHomeTeamLogoUrl(homeTeamLogoUrl)
                configurationPort.saveAwayTeamLogoUrl(awayTeamLogoUrl)
                configurationPort.saveScoreboardBgColor(scoreboardBgColor)
                configurationPort.saveScoreboardTextColor(scoreboardTextColor)
                configurationPort.setGoalNotificationEnabled(goalNotificationEnabled)
                configurationPort.saveGoalBannerBgColor(goalBannerBgColor)
                configurationPort.saveGoalBannerTextColor(goalBannerTextColor)
            }
            _uiState.update { it.copy(isSaved = true) }
        }
    }
}

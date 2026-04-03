package com.example.trainingapplication.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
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
            val youtubeKey = configurationPort.getYouTubeStreamKey() ?: ""
            val torneopalKey = configurationPort.getTorneopalApiKey() ?: ""
            _uiState.update { it.copy(youtubeStreamKey = youtubeKey, torneopalApiKey = torneopalKey) }
        }
    }

    fun onYoutubeStreamKeyChange(key: String) {
        _uiState.update { it.copy(youtubeStreamKey = key, isSaved = false) }
    }

    fun onTorneopalApiKeyChange(key: String) {
        _uiState.update { it.copy(torneopalApiKey = key, isSaved = false) }
    }

    fun saveSettings() {
        viewModelScope.launch {
            configurationPort.saveYouTubeStreamKey(_uiState.value.youtubeStreamKey)
            configurationPort.saveTorneopalApiKey(_uiState.value.torneopalApiKey)
            _uiState.update { it.copy(isSaved = true) }
        }
    }
}

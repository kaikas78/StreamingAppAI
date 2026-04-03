package com.example.trainingapplication.presentation.gameselection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.trainingapplication.domain.port.inbound.SelectGameUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class GameSelectionViewModel @Inject constructor(
    private val selectGameUseCase: SelectGameUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow<GameSelectionUiState>(GameSelectionUiState.Loading)
    val uiState: StateFlow<GameSelectionUiState> = _uiState.asStateFlow()

    init { loadGames() }

    fun loadGames() {
        viewModelScope.launch {
            _uiState.value = GameSelectionUiState.Loading
            selectGameUseCase.execute()
                .onSuccess { games -> _uiState.value = GameSelectionUiState.Success(games) }
                .onFailure { error ->
                    _uiState.value = GameSelectionUiState.Error(error.message ?: "Failed to load games")
                }
        }
    }
}

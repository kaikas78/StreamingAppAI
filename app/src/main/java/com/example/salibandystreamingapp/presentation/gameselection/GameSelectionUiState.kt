package com.example.salibandystreamingapp.presentation.gameselection

import com.example.salibandystreamingapp.domain.model.Game

sealed class GameSelectionUiState {
    object Loading : GameSelectionUiState()
    data class Success(val games: List<Game>) : GameSelectionUiState()
    data class Error(val message: String) : GameSelectionUiState()
}

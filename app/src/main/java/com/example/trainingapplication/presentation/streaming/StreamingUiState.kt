package com.example.trainingapplication.presentation.streaming

import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.Score
import com.example.trainingapplication.domain.model.StreamSession
import com.example.trainingapplication.domain.model.StreamStatus

data class StreamingUiState(
    val game: Game? = null,
    val streamStatus: StreamStatus = StreamStatus.Idle,
    val currentScore: Score? = null,
    val session: StreamSession? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

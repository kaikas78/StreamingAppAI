package com.example.trainingapplication.presentation.streaming

import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.RtmpTarget
import com.example.trainingapplication.domain.model.StreamStatus
import com.example.trainingapplication.domain.port.inbound.StartStreamUseCase
import com.example.trainingapplication.domain.port.inbound.StopStreamUseCase
import com.example.trainingapplication.domain.port.inbound.SyncScoreUseCase
import com.example.trainingapplication.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import com.example.trainingapplication.domain.port.outbound.StreamPublisherPort
import com.example.trainingapplication.domain.port.outbound.VideoCapturePort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class StreamingViewModel @Inject constructor(
    private val startStreamUseCase: StartStreamUseCase,
    private val stopStreamUseCase: StopStreamUseCase,
    private val syncScoreUseCase: SyncScoreUseCase,
    private val updateScoreManuallyUseCase: UpdateScoreManuallyUseCase,
    private val configurationPort: ConfigurationPort,
    private val streamPublisherPort: StreamPublisherPort,
    private val videoCapturePort: VideoCapturePort
) : ViewModel() {

    private val _uiState = MutableStateFlow(StreamingUiState())
    val uiState: StateFlow<StreamingUiState> = _uiState.asStateFlow()

    init { observeConnectionStatus() }

    fun setGame(game: Game) {
        _uiState.update { it.copy(game = game) }
    }

    /** Called by the Composable when its preview SurfaceView becomes available. */
    fun startCameraPreview(surface: Surface) {
        videoCapturePort.startPreview(surface)
    }

    /** Called by the Composable when its preview SurfaceView is destroyed. */
    fun stopCameraPreview() {
        videoCapturePort.stopPreview()
    }

    fun startStream() {
        val game = _uiState.value.game ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val streamKey = configurationPort.getYouTubeStreamKey() ?: ""
            val target = RtmpTarget(url = "rtmp://a.rtmp.youtube.com/live2", streamKey = streamKey)
            val overlayConfig = configurationPort.getDefaultOverlayConfig()

            startStreamUseCase.execute(game, target, overlayConfig)
                .onSuccess { session ->
                    _uiState.update {
                        it.copy(session = session, streamStatus = StreamStatus.Connecting, isLoading = false)
                    }
                    startScoreSync(game)
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = error.message ?: "Failed to start stream")
                    }
                }
        }
    }

    fun stopStream() {
        val sessionId = _uiState.value.session?.id ?: return
        viewModelScope.launch {
            stopStreamUseCase.execute(sessionId)
                .onSuccess { _uiState.update { it.copy(streamStatus = StreamStatus.Stopped, session = null) } }
                .onFailure { error -> _uiState.update { it.copy(errorMessage = error.message) } }
        }
    }

    fun updateScoreManually(homeGoals: Int, awayGoals: Int) {
        val sessionId = _uiState.value.session?.id ?: return
        viewModelScope.launch {
            updateScoreManuallyUseCase.execute(sessionId, homeGoals, awayGoals)
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        videoCapturePort.stopPreview()
    }

    private fun startScoreSync(game: Game) {
        syncScoreUseCase.execute(game.id, intervalSeconds = 30)
            .onEach { score -> _uiState.update { it.copy(currentScore = score) } }
            .catch { /* score sync is best-effort */ }
            .launchIn(viewModelScope)
    }

    private fun observeConnectionStatus() {
        streamPublisherPort.connectionStatus
            .onEach { status -> _uiState.update { it.copy(streamStatus = status) } }
            .catch { }
            .launchIn(viewModelScope)
    }
}

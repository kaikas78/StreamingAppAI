package com.example.salibandystreamingapp.presentation.cameraphone

import android.util.Log
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraInfo
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraState
import com.example.salibandystreamingapp.domain.panorama.VideoLinkProtocol
import com.example.salibandystreamingapp.domain.port.outbound.RemoteCameraSenderPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort
import com.example.salibandystreamingapp.infrastructure.camera.CameraFovEstimator
import com.example.salibandystreamingapp.infrastructure.storage.PanoramaSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CameraPhoneUiState(
    val host: String = "",
    val linkState: RemoteCameraState = RemoteCameraState.IDLE,
    val sending: Boolean = false,
    val error: String? = null,
)

/**
 * The "other" phone of the panorama rig: shows a camera preview and, once
 * started, encodes the camera and pushes it to the main phone (which does all the
 * stitching, AI and YouTube streaming).
 */
@HiltViewModel
class CameraPhoneViewModel @Inject constructor(
    private val videoCapture: VideoCapturePort,
    private val sender: RemoteCameraSenderPort,
    private val settings: PanoramaSettingsStore,
    private val fovEstimator: CameraFovEstimator,
) : ViewModel() {

    private val _state = MutableStateFlow(CameraPhoneUiState())
    val state: StateFlow<CameraPhoneUiState> = _state.asStateFlow()

    private var preview: Surface? = null
    private var encoderSurface: Surface? = null

    init {
        viewModelScope.launch {
            val host = settings.getLastMainPhoneHost()
            _state.update { it.copy(host = host) }
        }
        sender.state.onEach { s -> _state.update { it.copy(linkState = s) } }.launchIn(viewModelScope)
    }

    fun onHostChange(host: String) = _state.update { it.copy(host = host.trim(), error = null) }

    fun onSurfaceReady(surface: Surface) {
        preview = surface
        restartCapture()
    }

    fun onSurfaceDestroyed() {
        preview = null
        videoCapture.stopPreview()
    }

    fun start() {
        val host = _state.value.host
        if (host.isBlank()) {
            _state.update { it.copy(error = "Enter the main phone's IP address (shown in its PANO panel).") }
            return
        }
        viewModelScope.launch {
            try {
                settings.setLastMainPhoneHost(host)
                encoderSurface = sender.prepare(WIDTH, HEIGHT, BITRATE, FPS)
                restartCapture()
                val info = RemoteCameraInfo(
                    width = WIDTH,
                    height = HEIGHT,
                    // Always 0: the encoder ignores the camera's buffer-rotation tag,
                    // so encoded frames are already in sensor (landscape) orientation —
                    // the same orientation the main phone's own camera ends up in after
                    // its compositor correction. Sending SENSOR_ORIENTATION (90) here
                    // made the main phone turn this picture sideways.
                    rotationDeg = 0,
                    hfovDeg = fovEstimator.backCameraHfovDeg() ?: 70f,
                )
                sender.connect(host, VideoLinkProtocol.DEFAULT_PORT, info)
                _state.update { it.copy(sending = true, error = null) }
            } catch (e: Exception) {
                Log.e("CameraPhone", "Start failed", e)
                _state.update { it.copy(error = "Couldn't start: ${e.message}") }
                stop()
            }
        }
    }

    fun stop() {
        sender.stop()
        encoderSurface = null
        _state.update { it.copy(sending = false) }
        restartCapture()
    }

    private fun restartCapture() {
        val surfaces = listOfNotNull(preview, encoderSurface)
        videoCapture.stopPreview()
        if (surfaces.isNotEmpty()) videoCapture.startPreview(surfaces)
    }

    override fun onCleared() {
        sender.stop()
        videoCapture.stopPreview()
    }

    private companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
        const val BITRATE = 8_000_000
        const val FPS = 30
    }
}

package com.example.trainingapplication.domain.port.outbound

import android.view.Surface
import com.example.trainingapplication.domain.model.VideoFrame
import com.example.trainingapplication.domain.model.VideoResolution
import kotlinx.coroutines.flow.Flow

interface VideoCapturePort {
    fun startPreview(surface: Surface)
    fun stopPreview()
    val frames: Flow<VideoFrame>
    val availableResolutions: List<VideoResolution>
    fun setResolution(resolution: VideoResolution)
}

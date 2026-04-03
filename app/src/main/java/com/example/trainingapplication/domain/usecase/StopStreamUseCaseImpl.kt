package com.example.trainingapplication.domain.usecase

import com.example.trainingapplication.domain.port.inbound.StopStreamUseCase
import com.example.trainingapplication.domain.port.outbound.StreamPublisherPort
import com.example.trainingapplication.domain.port.outbound.VideoCapturePort
import com.example.trainingapplication.domain.port.outbound.VideoEncoderPort
import javax.inject.Inject

class StopStreamUseCaseImpl @Inject constructor(
    private val streamPublisherPort: StreamPublisherPort,
    private val videoEncoderPort: VideoEncoderPort,
    private val videoCapturePort: VideoCapturePort
) : StopStreamUseCase {

    override suspend fun execute(sessionId: String): Result<Unit> {
        return try {
            streamPublisherPort.disconnect()
            videoEncoderPort.stop()
            videoCapturePort.stopPreview()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

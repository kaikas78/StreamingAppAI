package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.port.inbound.StopStreamUseCase
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import javax.inject.Inject

class StopStreamUseCaseImpl @Inject constructor(
    private val streamPublisherPort: StreamPublisherPort,
    private val videoEncoderPort: VideoEncoderPort,
    // NOTE: camera is intentionally NOT stopped here.
    // The camera keeps running so the operator can see a live preview
    // after the stream ends. It is stopped only when the streaming
    // screen is destroyed (StreamingViewModel.onCleared).
) : StopStreamUseCase {

    override suspend fun execute(sessionId: String): Result<Unit> {
        return try {
            streamPublisherPort.disconnect()
            videoEncoderPort.stop()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

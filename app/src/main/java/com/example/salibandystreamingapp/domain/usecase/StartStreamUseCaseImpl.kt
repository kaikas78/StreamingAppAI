package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.EncoderConfig
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.StreamSession
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.domain.port.inbound.StartStreamUseCase
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import java.util.UUID
import javax.inject.Inject

class StartStreamUseCaseImpl @Inject constructor(
    private val videoEncoderPort: VideoEncoderPort,
    private val streamPublisherPort: StreamPublisherPort
) : StartStreamUseCase {

    override suspend fun execute(
        game: Game,
        target: RtmpTarget,
        config: OverlayConfig
    ): Result<StreamSession> {
        return try {
            videoEncoderPort.configure(EncoderConfig())
            videoEncoderPort.start()

            streamPublisherPort.connect(target).getOrThrow()

            Result.success(
                StreamSession(
                    id = UUID.randomUUID().toString(),
                    game = game,
                    target = target,
                    status = StreamStatus.Connecting,
                    startedAt = System.currentTimeMillis(),
                    overlayConfig = config
                )
            )
        } catch (e: Exception) {
            // Use runCatching so that a secondary exception from stop() (e.g. codec
            // was never started) does not shadow the original error or crash the app.
            runCatching { videoEncoderPort.stop() }
            Result.failure(e)
        }
    }
}

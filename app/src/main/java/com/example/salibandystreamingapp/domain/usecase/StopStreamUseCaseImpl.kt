package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.port.inbound.StopStreamUseCase
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.YouTubeApiPort
import javax.inject.Inject

class StopStreamUseCaseImpl @Inject constructor(
    private val streamPublisherPort: StreamPublisherPort,
    private val videoEncoderPort: VideoEncoderPort,
    private val youTubeApiPort: YouTubeApiPort,
    private val configurationPort: ConfigurationPort,
    // NOTE: camera is intentionally NOT stopped here.
    // The camera keeps running so the operator can see a live preview
    // after the stream ends. It is stopped only when the streaming
    // screen is destroyed (StreamingViewModel.onCleared).
) : StopStreamUseCase {

    override suspend fun execute(sessionId: String): Result<Unit> {
        return try {
            streamPublisherPort.disconnect()
            videoEncoderPort.stop()
            transitionYouTubeBroadcastToComplete()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Best-effort: ask YouTube to end the broadcast immediately.
     * If the access token has expired, refresh it once and retry.
     * Any failure is silently swallowed — the local stream stop always succeeds.
     */
    private suspend fun transitionYouTubeBroadcastToComplete() {
        try {
            val broadcastId = configurationPort.getYouTubeBroadcastId()
                ?.takeIf { it.isNotBlank() } ?: return

            var accessToken = configurationPort.getYouTubeAccessToken()
                .takeIf { it.isNotBlank() } ?: return

            val result = youTubeApiPort.transitionBroadcastToComplete(accessToken, broadcastId)
            if (result.isSuccess) return

            // Attempt a token refresh and retry once
            val refreshToken = configurationPort.getYouTubeRefreshToken()
                .takeIf { it.isNotBlank() } ?: return
            val clientId = configurationPort.getYouTubeOAuthClientId()
                .takeIf { it.isNotBlank() } ?: return

            val newToken = youTubeApiPort.refreshAccessToken(refreshToken, clientId)
                .getOrNull() ?: return
            configurationPort.saveYouTubeAccessToken(newToken)
            youTubeApiPort.transitionBroadcastToComplete(newToken, broadcastId)
            // result of the retry is intentionally ignored — failure is non-fatal
        } finally {
            // Always clear the stored broadcast ID once stop is requested.
            // A completed broadcast cannot be reused; the user must select a new
            // scheduled broadcast in Settings before the next stream session.
            configurationPort.saveYouTubeBroadcastId("")
        }
    }
}

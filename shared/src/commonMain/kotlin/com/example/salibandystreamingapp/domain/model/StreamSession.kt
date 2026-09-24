package com.example.salibandystreamingapp.domain.model

data class RtmpTarget(
    val url: String,
    val streamKey: String
)

sealed class StreamStatus {
    object Idle : StreamStatus()
    object Connecting : StreamStatus()
    object Live : StreamStatus()
    data class Error(val message: String, val retryCount: Int) : StreamStatus()
    object Stopped : StreamStatus()
}

data class StreamSession(
    val id: String,
    val game: Game,
    val target: RtmpTarget,
    val status: StreamStatus,
    val startedAt: Long?,
    val overlayConfig: OverlayConfig
)

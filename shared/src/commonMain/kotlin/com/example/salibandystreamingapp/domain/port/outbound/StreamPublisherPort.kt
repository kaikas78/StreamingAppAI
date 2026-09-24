package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.StreamStatus
import kotlinx.coroutines.flow.Flow

interface StreamPublisherPort {
    suspend fun connect(target: RtmpTarget): Result<Unit>
    suspend fun disconnect()

    /**
     * Reset the low-level connection after a reconnect attempt has been
     * abandoned as stuck (see the reconnect timeout watchdog in
     * StreamingViewModel.scheduleReconnect()), then report [StreamStatus.Error]
     * so the retry loop schedules another attempt.
     *
     * Deliberately distinct from [disconnect]: that call also clears the
     * cached SPS/PPS/audio parameters, which is correct for a genuine manual
     * stop but wrong here — the encoder keeps running through an automatic
     * reconnect and will not emit a fresh format-change event to repopulate
     * them, so clearing them here would leave every later reconnect attempt
     * silently missing its decoder config even after the RTMP handshake
     * itself succeeds.
     */
    suspend fun abortStuckConnection()

    fun publish(packet: EncodedPacket)

    /**
     * Send H.264 SPS + PPS to the RTMP client so it can build the
     * AVC decoder-configuration record required before any video frames.
     * Must be called once after [connect] and before the first [publish].
     */
    fun setVideoInfo(sps: ByteArray, pps: ByteArray)

    /**
     * Send AAC audio parameters to the RTMP client so it can build the
     * AAC sequence header required before any audio frames.
     * YouTube Live will not show the stream at all without a valid audio track.
     * Must be called after [connect] and before the first audio [publish].
     */
    fun setAudioInfo(sampleRate: Int, isStereo: Boolean)

    /**
     * Re-arm the IDR key-frame gate so the publisher drops all incoming video
     * packets until the next IDR frame arrives. Call this immediately before
     * resuming live video after a replay segment, so YouTube only receives a
     * fully self-contained frame as the first live video packet.
     */
    fun armKeyFrameGate()

    val connectionStatus: Flow<StreamStatus>
}

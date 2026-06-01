package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.StreamStatus
import kotlinx.coroutines.flow.Flow

interface StreamPublisherPort {
    suspend fun connect(target: RtmpTarget): Result<Unit>
    suspend fun disconnect()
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

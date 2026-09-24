package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.platform.PlatformSurface
import com.example.salibandystreamingapp.domain.model.EncoderConfig
import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.VideoFrame
import kotlinx.coroutines.flow.Flow

interface VideoEncoderPort {
    fun configure(config: EncoderConfig)
    fun start()
    fun stop()
    fun queueFrame(frame: VideoFrame)

    /** Encoded video/audio packets ready to be forwarded to the stream publisher. */
    val encodedPackets: Flow<EncodedPacket>

    /**
     * H.264 SPS + PPS codec-configuration pair.
     * Emitted once after [configure] + [start] when the codec produces its first output
     * format. Must be forwarded to the RTMP client via [StreamPublisherPort.setVideoInfo]
     * before any video packets are sent.
     */
    val videoInfo: Flow<Pair<ByteArray, ByteArray>>

    /**
     * The [PlatformSurface] the camera (or GL compositor) must draw into to feed this encoder.
     * Available after [configure], null before that.
     */
    fun getInputSurface(): PlatformSurface?

    /**
     * Ask the encoder to produce an IDR (key) frame as soon as possible.
     * Call this immediately before the live stream resumes after a replay so
     * that YouTube can decode the first live frame without waiting for the next
     * natural key-frame interval.
     */
    fun requestKeyFrame()
}
